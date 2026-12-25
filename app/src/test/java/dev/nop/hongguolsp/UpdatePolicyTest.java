package dev.nop.hongguolsp;

import org.junit.Test;

import java.io.IOException;
import java.net.URL;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class UpdatePolicyTest {
    private static final String SOURCE =
            "https://github.com/yyf7804/NoP/releases/download/v1.2.0/NoP-1.2.0.apk";
    private static final String HASH =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    public void validMetadataProducesImmutableReleaseValues() throws Exception {
        UpdateInfo info = validate(1, 8, " 1.2.0 ", 21, SOURCE, HASH.toUpperCase(), 1024, "Fixes\nUI");
        assertEquals(8, info.versionCode);
        assertEquals("1.2.0", info.versionName);
        assertEquals(21, info.minSdk);
        assertEquals(SOURCE, info.apkUrl);
        assertEquals(HASH, info.sha256);
        assertEquals(1024, info.size);
        assertEquals("Fixes\nUI", info.notes);
    }

    @Test
    public void unsupportedSchemasAreRejected() {
        for (int schema : new int[] {-1, 0, 2, Integer.MAX_VALUE}) {
            expectIo(() -> validate(schema, 8, "1.2.0", 21, SOURCE, HASH, 1, ""));
        }
    }

    @Test
    public void releaseVersionCodeMustBePositive() {
        for (int code : new int[] {Integer.MIN_VALUE, -1, 0}) {
            expectIo(() -> validate(1, code, "1.2.0", 21, SOURCE, HASH, 1, ""));
        }
    }

    @Test
    public void minimumSdkMustBePositive() {
        for (int sdk : new int[] {-1, 0}) {
            expectIo(() -> validate(1, 8, "1.2.0", sdk, SOURCE, HASH, 1, ""));
        }
    }

    @Test
    public void versionNameCannotBeMissingOversizedOrMultiline() {
        for (String name : new String[] {null, "", " ", repeat('v', 129), "v1\nextra", "v1\u0000"}) {
            expectIo(() -> validate(1, 8, name, 21, SOURCE, HASH, 1, ""));
        }
    }

    @Test
    public void maximumVersionNameLengthIsAccepted() throws Exception {
        assertEquals(128, validate(1, 8, repeat('v', 128), 21,
                SOURCE, HASH, 1, "").versionName.length());
    }

    @Test
    public void packageSizeAcceptsInclusiveLimits() throws Exception {
        assertEquals(1, validate(1, 8, "v", 21, SOURCE, HASH, 1, "").size);
        assertEquals(UpdatePolicy.MAX_APK_SIZE, validate(1, 8, "v", 21,
                SOURCE, HASH, UpdatePolicy.MAX_APK_SIZE, "").size);
    }

    @Test
    public void zeroNegativeAndOversizedPackagesAreRejected() {
        for (long size : new long[] {-1, 0, UpdatePolicy.MAX_APK_SIZE + 1, Long.MAX_VALUE}) {
            expectIo(() -> validate(1, 8, "v", 21, SOURCE, HASH, size, ""));
        }
    }

    @Test
    public void sha256MustBeExactlySixtyFourHexDigits() {
        for (String hash : new String[] {null, "", HASH.substring(1), HASH + "0",
                HASH.substring(1) + "g", " " + HASH}) {
            expectIo(() -> validate(1, 8, "v", 21, SOURCE, hash, 1, ""));
        }
    }

    @Test
    public void notesAreOptionalAndMayContainBoundedNewlines() throws Exception {
        assertEquals("", validate(1, 8, "v", 21, SOURCE, HASH, 1, null).notes);
        assertEquals(4000, validate(1, 8, "v", 21,
                SOURCE, HASH, 1, repeat('n', 3998) + "\nX").notes.length());
    }

    @Test
    public void oversizedOrNulReleaseNotesAreRejected() {
        expectIo(() -> validate(1, 8, "v", 21, SOURCE, HASH, 1, repeat('n', 4001)));
        expectIo(() -> validate(1, 8, "v", 21, SOURCE, HASH, 1, "bad\u0000notes"));
    }

    @Test
    public void apkSourceMustRemainInsideTheExactRepository() {
        for (String url : new String[] {
                SOURCE.replace("yyf7804", "someone"), SOURCE.replace("/NoP/", "/Other/"),
                SOURCE.replace("/NoP/", "/nop/"),
                "https://release-assets.githubusercontent.com/a/NoP.apk",
                "https://raw.githubusercontent.com/yyf7804/NoP/main/NoP.apk"}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(url));
        }
    }

    @Test
    public void sourceRejectsHttpCredentialsExplicitPortsAndAuthorityTricks() {
        for (String url : new String[] {SOURCE.replace("https:", "http:"),
                SOURCE.replace("github.com", "user@github.com"),
                SOURCE.replace("github.com", "github.com:443"),
                SOURCE.replace("github.com", "github.com:"),
                SOURCE.replace("github.com", "github.com."),
                SOURCE.replace("github.com", "github.com.evil.test"),
                SOURCE.replace("github.com", "%67ithub.com")}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(url));
        }
    }

    @Test
    public void sourceRejectsQueryFragmentsWhitespaceAndBackslashes() {
        for (String url : new String[] {SOURCE + "?download=1", SOURCE + "#fragment",
                " " + SOURCE, SOURCE + "\n", SOURCE.replace("/releases/", "\\releases/")}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(url));
        }
    }

    @Test
    public void sourceRejectsRawEncodedAndDoubleEncodedTraversal() {
        for (String tag : new String[] {".", "..", "%2e", "%2E%2e", "%252e%252e",
                "v1/..", "v1/%2e%2e"}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(SOURCE.replace("v1.2.0/", tag + "/")));
        }
    }

    @Test
    public void sourceRejectsEscapedPathSeparatorsAndControls() {
        for (String tag : new String[] {"v1%2fmore", "v1%5Cmore", "v1%00", "v1%0d%0a",
                "v1%3fmore", "v1%23more", "%20v1", "v1%20"}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(SOURCE.replace("v1.2.0/", tag + "/")));
        }
    }

    @Test
    public void sourceRejectsMalformedEscapesAndMalformedUtf8() {
        for (String tag : new String[] {"v%", "v%2", "v%GG", "%C0%AE", "%ED%A0%80", "%FF"}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(SOURCE.replace("v1.2.0/", tag + "/")));
        }
    }

    @Test
    public void sourceRequiresAnApkFileAndSingleTagAndFilenameSegments() {
        for (String file : new String[] {".apk", "NoP.zip", "NoP.APK", "NoP.apk/", "extra/NoP.apk", ""}) {
            expectIo(() -> UpdatePolicy.validateApkUrl(SOURCE.replace("NoP-1.2.0.apk", file)));
        }
        expectIo(() -> UpdatePolicy.validateApkUrl(SOURCE.replace("/download/", "/latest/download/")));
    }

    @Test
    public void safeUtf8AndLiteralPlusSegmentsRemainValid() throws Exception {
        String encoded = SOURCE.replace("v1.2.0/", "v1.2.0+fix/")
                .replace("NoP-1.2.0.apk", "NoP-%E6%9B%B4%E6%96%B0.apk");
        assertEquals(encoded, UpdatePolicy.validateApkUrl(encoded));
    }

    @Test
    public void connectionAllowsOnlyRepositoryManifestAndReleaseAssetRoutesOnGitHub() throws Exception {
        allowed(UpdateClient.MANIFEST_URL);
        allowed(SOURCE);
        allowed(SOURCE.replace("NoP-1.2.0.apk", "update.json"));
        for (String url : new String[] {"https://github.com/yyf7804/NoP",
                "https://github.com/yyf7804/NoP/releases/latest",
                "https://github.com/someone/Other/releases/download/v1/update.json",
                "https://github.com/yyf7804/NoP/releases/download/v1/secrets.txt"}) {
            expectIo(() -> allowed(url));
        }
    }

    @Test
    public void connectionAllowsGitHubSignedAssetRedirectQueries() throws Exception {
        allowed("https://release-assets.githubusercontent.com/github-production-release-asset/1/abc?sig=x&se=y");
        allowed("https://objects.githubusercontent.com/github-production-release-asset-2e65be/1/abc?jwt=x");
    }

    @Test
    public void connectionRestrictsRawContentToThisRepository() throws Exception {
        allowed("https://raw.githubusercontent.com/yyf7804/NoP/main/update.json");
        expectIo(() -> allowed("https://raw.githubusercontent.com/yyf7804/Other/main/update.json"));
        expectIo(() -> allowed("https://raw.githubusercontent.com/someone/NoP/main/update.json"));
        expectIo(() -> allowed("https://raw.githubusercontent.com/yyf7804/NoP/main/../update.json"));
    }

    @Test
    public void connectionRejectsUnknownLookalikeAndInsecureHosts() {
        for (String url : new String[] {"https://evil.test/update.json",
                "https://release-assets.githubusercontent.com.evil.test/a",
                "https://objects.githubusercontent.com@evil.test/a",
                "http://objects.githubusercontent.com/a",
                "https://objects.githubusercontent.com:443/a"}) {
            expectIo(() -> allowed(url));
        }
        expectIo(() -> UpdatePolicy.validateConnectionUrl(null));
    }

    @Test
    public void versionComparisonUsesCodeRatherThanDisplayName() throws Exception {
        UpdateInfo info = validate(1, 8, "0.0.1", 21, SOURCE, HASH, 1, "");
        assertTrue(UpdatePolicy.isNewer(info, 7));
        assertFalse(UpdatePolicy.isNewer(info, 8));
        assertFalse(UpdatePolicy.isNewer(info, 9));
    }

    @Test
    public void sdkCompatibilityIsInclusiveAndRequiredForAvailability() throws Exception {
        UpdateInfo info = validate(1, 8, "1.2.0", 26, SOURCE, HASH, 1, "");
        assertFalse(UpdatePolicy.isCompatible(info, 25));
        assertTrue(UpdatePolicy.isCompatible(info, 26));
        assertFalse(UpdatePolicy.isUpdateAvailable(info, 7, 25));
        assertTrue(UpdatePolicy.isUpdateAvailable(info, 7, 26));
        assertFalse(UpdatePolicy.isUpdateAvailable(info, 8, 26));
    }

    @Test
    public void missingReleaseIsNeverAnAvailableUpdate() {
        assertFalse(UpdatePolicy.isNewer(null, 1));
        assertFalse(UpdatePolicy.isCompatible(null, 35));
        assertFalse(UpdatePolicy.isUpdateAvailable(null, 1, 35));
    }

    private static UpdateInfo validate(int schema, int versionCode, String versionName, int minSdk,
            String url, String sha256, long size, String notes) throws IOException {
        return UpdatePolicy.validate(schema, versionCode, versionName, minSdk, url, sha256, size, notes);
    }

    private static void allowed(String url) throws IOException {
        UpdatePolicy.validateConnectionUrl(new URL(url));
    }

    private static void expectIo(ThrowingAction action) {
        try {
            action.run();
            fail("Untrusted or invalid update data must be rejected");
        } catch (IOException expected) {
            // Expected: malformed data never reaches the installer or an untrusted host.
        }
    }

    private static String repeat(char value, int count) {
        StringBuilder text = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            text.append(value);
        }
        return text.toString();
    }

    private interface ThrowingAction {
        void run() throws IOException;
    }
}
