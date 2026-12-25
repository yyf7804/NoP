package dev.nop.hongguolsp;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

final class UpdateClient {
    static final String MANIFEST_URL =
            "https://github.com/yyf7804/NoP/releases/latest/download/update.json";
    static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private UpdateClient() {
    }

    static UpdateInfo fetch() throws IOException {
        HttpURLConnection connection = open(new URL(MANIFEST_URL));
        try {
            String length = connection.getHeaderField("Content-Length");
            if (length != null) {
                try {
                    if (Long.parseLong(length) > MAX_MANIFEST_BYTES) {
                        throw new IOException("Update manifest exceeds 64 KiB");
                    }
                } catch (NumberFormatException exception) {
                    throw new IOException("Invalid update manifest length", exception);
                }
            }
            try (InputStream input = connection.getInputStream()) {
                return parseManifest(readManifest(input));
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Caller owns the connected successful response and must disconnect it. */
    static HttpURLConnection open(URL url) throws IOException {
        URL current = url;
        for (int redirects = 0; ; redirects++) {
            UpdatePolicy.validateConnectionUrl(current);
            URLConnection raw = current.openConnection();
            if (!(raw instanceof HttpURLConnection)) {
                throw new IOException("Unsupported update connection");
            }
            HttpURLConnection connection = (HttpURLConnection) raw;
            boolean returned = false;
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(15_000);
                connection.setReadTimeout(20_000);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("User-Agent", "NoP-Updater/1");
                connection.connect();
                int status = connection.getResponseCode();
                if (status >= 200 && status < 300) {
                    returned = true;
                    return connection;
                }
                if (status != 301 && status != 302 && status != 303
                        && status != 307 && status != 308) {
                    throw new IOException("Update server returned HTTP " + status);
                }
                if (redirects >= MAX_REDIRECTS) {
                    throw new IOException("Too many update redirects");
                }
                String location = connection.getHeaderField("Location");
                if (location == null || location.isEmpty() || !location.equals(location.trim())) {
                    throw new IOException("Invalid update redirect");
                }
                current = new URL(current, location);
                UpdatePolicy.validateConnectionUrl(current);
            } finally {
                if (!returned) {
                    connection.disconnect();
                }
            }
        }
    }

    static String readManifest(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        byte[] chunk = new byte[4096];
        int count;
        while ((count = input.read(chunk)) != -1) {
            if (count > MAX_MANIFEST_BYTES - bytes.size()) {
                throw new IOException("Update manifest exceeds 64 KiB");
            }
            bytes.write(chunk, 0, count);
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException exception) {
            throw new IOException("Update manifest is not valid UTF-8", exception);
        }
    }

    private static UpdateInfo parseManifest(String text) throws IOException {
        try {
            JSONTokener tokener = new JSONTokener(text);
            Object parsed = tokener.nextValue();
            if (!(parsed instanceof JSONObject) || tokener.nextClean() != 0) {
                throw new IOException("Update manifest must be one JSON object");
            }
            JSONObject object = (JSONObject) parsed;
            return UpdatePolicy.validate(integer(object, "schemaVersion"),
                    integer(object, "versionCode"), string(object, "versionName"),
                    integer(object, "minSdk"), string(object, "apkUrl"),
                    string(object, "sha256"), longInteger(object, "size"),
                    object.has("notes") ? string(object, "notes") : "");
        } catch (JSONException exception) {
            throw new IOException("Invalid update manifest JSON", exception);
        }
    }

    private static int integer(JSONObject object, String key) throws JSONException, IOException {
        long value = longInteger(object, key);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IOException("Update manifest integer is out of range: " + key);
        }
        return (int) value;
    }

    private static long longInteger(JSONObject object, String key)
            throws JSONException, IOException {
        Object value = object.get(key);
        if (!(value instanceof Integer) && !(value instanceof Long)) {
            throw new IOException("Update manifest field must be an integer: " + key);
        }
        return ((Number) value).longValue();
    }

    private static String string(JSONObject object, String key) throws JSONException, IOException {
        Object value = object.get(key);
        if (!(value instanceof String)) {
            throw new IOException("Update manifest field must be a string: " + key);
        }
        return (String) value;
    }
}
