package dev.nop.hongguolsp;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** All HTTP responses are in-memory fakes; these tests never access the network. */
public final class UpdateClientTest {
    @Test
    public void returnsAnAlreadyConnectedSuccessfulResponseWithBoundedTimeouts() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(response(200));
        HttpURLConnection connection = UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL));
        FakeConnection result = handler.opened.get(0);
        assertSame(result, connection);
        assertTrue(result.wasConnected);
        assertFalse(result.disconnected);
        assertFalse(result.getInstanceFollowRedirects());
        assertEquals(15_000, result.getConnectTimeout());
        assertEquals(20_000, result.getReadTimeout());
        assertFalse(result.getUseCaches());
        assertEquals("identity", result.requestHeaders.get("Accept-Encoding"));
    }

    @Test
    public void acceptsTheWholeTwoHundredStatusRange() throws Exception {
        for (int status : new int[] {200, 201, 204, 206, 299}) {
            ScriptedHandler handler = new ScriptedHandler(response(status));
            HttpURLConnection connection = UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL));
            assertSame(handler.opened.get(0), connection);
        }
    }

    @Test
    public void followsEachRecognizedRedirectStatusAndDisconnectsThePreviousHop() throws Exception {
        for (int status : new int[] {301, 302, 303, 307, 308}) {
            ScriptedHandler handler = new ScriptedHandler(redirect(status, releaseManifest()), response(200));
            HttpURLConnection result = UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL));
            assertEquals(2, handler.opened.size());
            assertTrue(handler.opened.get(0).disconnected);
            assertFalse(handler.opened.get(1).disconnected);
            assertSame(handler.opened.get(1), result);
        }
    }

    @Test
    public void resolvesARepositoryRelativeRedirectBeforeValidation() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(
                redirect(302, "/yyf7804/NoP/releases/download/v1/update.json"), response(200));
        HttpURLConnection result = UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL));
        assertEquals(releaseManifest(), result.getURL().toExternalForm());
    }

    @Test
    public void followsFiveRedirectsButNoMore() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(
                redirect(302, releaseManifest()), redirect(302, releaseManifest()),
                redirect(302, releaseManifest()), redirect(302, releaseManifest()),
                redirect(302, releaseManifest()), response(200));
        UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL));
        assertEquals(6, handler.opened.size());
        for (int index = 0; index < 5; index++) {
            assertTrue(handler.opened.get(index).disconnected);
        }
        assertFalse(handler.opened.get(5).disconnected);
    }

    @Test
    public void excessiveRedirectsCloseEveryOpenedConnection() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(
                redirect(302, releaseManifest()), redirect(302, releaseManifest()),
                redirect(302, releaseManifest()), redirect(302, releaseManifest()),
                redirect(302, releaseManifest()), redirect(302, releaseManifest()));
        expectIo(() -> UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)));
        assertEquals(6, handler.opened.size());
        for (FakeConnection connection : handler.opened) {
            assertTrue(connection.disconnected);
        }
    }

    @Test
    public void redirectsToHttpOrOtherHostsAreBlockedBeforeOpeningThem() throws Exception {
        for (String location : new String[] {"http://github.com/yyf7804/NoP/releases/download/v1/update.json",
                "https://evil.test/update.json", "https://github.com/other/repo/releases/download/v1/update.json"}) {
            ScriptedHandler handler = new ScriptedHandler(redirect(302, location));
            expectIo(() -> UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)));
            assertEquals(1, handler.opened.size());
            assertTrue(handler.opened.get(0).disconnected);
        }
    }

    @Test
    public void missingOrWhitespaceRedirectLocationsAreRejected() throws Exception {
        for (String location : new String[] {null, "", " " + releaseManifest(), releaseManifest() + " "}) {
            ScriptedHandler handler = new ScriptedHandler(redirect(302, location));
            expectIo(() -> UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)));
            assertTrue(handler.opened.get(0).disconnected);
        }
    }

    @Test
    public void signedGitHubAssetRedirectIsAllowed() throws Exception {
        String asset = "https://release-assets.githubusercontent.com/github-production-release-asset/1/file?sig=a&se=b";
        ScriptedHandler handler = new ScriptedHandler(redirect(302, asset), response(200));
        assertEquals(asset, UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)).getURL().toExternalForm());
    }

    @Test
    public void unsuccessfulAndUnsupportedStatusCodesCloseTheirConnections() throws Exception {
        for (int status : new int[] {199, 300, 304, 400, 404, 429, 500}) {
            ScriptedHandler handler = new ScriptedHandler(response(status));
            expectIo(() -> UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)));
            assertTrue(handler.opened.get(0).disconnected);
        }
    }

    @Test
    public void connectFailureStillDisconnects() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(new Response(200, null, true));
        expectIo(() -> UpdateClient.open(handler.url(UpdateClient.MANIFEST_URL)));
        assertTrue(handler.opened.get(0).disconnected);
    }

    @Test
    public void disallowedInitialUrlIsNeverOpened() throws Exception {
        ScriptedHandler handler = new ScriptedHandler(response(200));
        expectIo(() -> UpdateClient.open(handler.url("https://evil.test/update.json")));
        assertTrue(handler.opened.isEmpty());
    }

    @Test
    public void metadataReaderAcceptsExactlySixtyFourKiB() throws Exception {
        byte[] bytes = new byte[UpdateClient.MAX_MANIFEST_BYTES];
        Arrays.fill(bytes, (byte) 'a');
        assertEquals(bytes.length, UpdateClient.readManifest(new ByteArrayInputStream(bytes)).length());
    }

    @Test
    public void metadataReaderRejectsMoreThanSixtyFourKiBWithoutContentLength() {
        byte[] bytes = new byte[UpdateClient.MAX_MANIFEST_BYTES + 1];
        expectIo(() -> UpdateClient.readManifest(new ByteArrayInputStream(bytes)));
    }

    @Test
    public void metadataReaderRejectsMalformedUtf8() {
        expectIo(() -> UpdateClient.readManifest(new ByteArrayInputStream(
                new byte[] {(byte) 0xC0, (byte) 0xAF})));
    }

    @Test
    public void metadataReaderAcceptsUnicodeAndAnOptionalUtf8Bom() throws Exception {
        byte[] bytes = "\uFEFF{\"notes\":\"自动更新\"}".getBytes(StandardCharsets.UTF_8);
        assertEquals("{\"notes\":\"自动更新\"}",
                UpdateClient.readManifest(new ByteArrayInputStream(bytes)));
    }

    private static String releaseManifest() {
        return "https://github.com/yyf7804/NoP/releases/download/v1/update.json";
    }

    private static Response response(int status) {
        return new Response(status, null, false);
    }

    private static Response redirect(int status, String location) {
        return new Response(status, location, false);
    }

    private static void expectIo(ThrowingAction action) {
        try {
            action.run();
            fail("Invalid HTTP response or metadata must be rejected");
        } catch (IOException expected) {
            // Expected: all network behavior in this class is mocked.
        }
    }

    private interface ThrowingAction {
        void run() throws IOException;
    }

    private static final class Response {
        final int status;
        final String location;
        final boolean connectFailure;

        Response(int status, String location, boolean connectFailure) {
            this.status = status;
            this.location = location;
            this.connectFailure = connectFailure;
        }
    }

    private static final class ScriptedHandler extends URLStreamHandler {
        final ArrayDeque<Response> responses = new ArrayDeque<>();
        final List<FakeConnection> opened = new ArrayList<>();

        ScriptedHandler(Response... responses) {
            this.responses.addAll(Arrays.asList(responses));
        }

        URL url(String value) throws IOException {
            return new URL(null, value, this);
        }

        @Override
        protected URLConnection openConnection(URL url) throws IOException {
            if (responses.isEmpty()) {
                throw new IOException("Unexpected fake connection");
            }
            FakeConnection connection = new FakeConnection(url, responses.removeFirst());
            opened.add(connection);
            return connection;
        }
    }

    private static final class FakeConnection extends HttpURLConnection {
        final Response response;
        final Map<String, String> requestHeaders = new HashMap<>();
        boolean wasConnected;
        boolean disconnected;

        FakeConnection(URL url, Response response) {
            super(url);
            this.response = response;
        }

        @Override
        public void connect() throws IOException {
            if (response.connectFailure) {
                throw new IOException("Fake connection failure");
            }
            wasConnected = true;
            connected = true;
        }

        @Override
        public void setRequestProperty(String key, String value) {
            super.setRequestProperty(key, value);
            requestHeaders.put(key, value);
        }

        @Override
        public int getResponseCode() {
            return response.status;
        }

        @Override
        public String getHeaderField(String name) {
            return "Location".equalsIgnoreCase(name) ? response.location : null;
        }

        @Override
        public void disconnect() {
            disconnected = true;
            connected = false;
        }

        @Override
        public boolean usingProxy() {
            return false;
        }
    }
}
