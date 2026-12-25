package dev.nop.hongguolsp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Pure Java release validation, independent of the host app and Android framework. */
final class UpdatePolicy {
    static final long MAX_APK_SIZE = 50L * 1024 * 1024;
    private static final String OWNER = "yyf7804";
    private static final String REPOSITORY = "NoP";

    private UpdatePolicy() {
    }

    static UpdateInfo validate(int schemaVersion, int versionCode, String versionName, int minSdk,
            String apkUrl, String sha256, long size, String notes) throws IOException {
        if (schemaVersion != 1) {
            throw new IOException("Unsupported update manifest schema");
        }
        if (versionCode <= 0 || minSdk <= 0) {
            throw new IOException("Invalid update version or minimum SDK");
        }
        if (versionName == null || versionName.trim().isEmpty() || versionName.length() > 128
                || hasControlCharacter(versionName)) {
            throw new IOException("Invalid update version name");
        }
        if (size <= 0 || size > MAX_APK_SIZE) {
            throw new IOException("Invalid update package size");
        }
        if (sha256 == null || !sha256.matches("[0-9a-fA-F]{64}")) {
            throw new IOException("Invalid update SHA-256");
        }
        if (notes == null) {
            notes = "";
        }
        if (notes.length() > 4000 || notes.indexOf('\u0000') >= 0) {
            throw new IOException("Invalid update release notes");
        }
        String source = validateApkUrl(apkUrl);
        return new UpdateInfo(versionCode, versionName.trim(), minSdk, source,
                sha256.toLowerCase(Locale.ROOT), size, notes);
    }

    static boolean isNewer(UpdateInfo update, int installedVersionCode) {
        return update != null && update.versionCode > installedVersionCode;
    }

    static boolean isCompatible(UpdateInfo update, int deviceSdk) {
        return update != null && deviceSdk >= update.minSdk;
    }

    static boolean isUpdateAvailable(UpdateInfo update, int installedVersionCode, int deviceSdk) {
        return isNewer(update, installedVersionCode) && isCompatible(update, deviceSdk);
    }

    static String validateApkUrl(String value) throws IOException {
        URI uri = parse(value);
        String[] path = pathSegments(uri);
        if (!"github.com".equalsIgnoreCase(uri.getHost()) || uri.getRawQuery() != null
                || !isRepositoryReleaseDownload(path) || !path[5].endsWith(".apk")
                || path[5].length() <= 4) {
            throw new IOException("Update APK must be a release asset of yyf7804/NoP");
        }
        return uri.toASCIIString();
    }

    static void validateConnectionUrl(URL value) throws IOException {
        if (value == null) {
            throw new IOException("Missing update URL");
        }
        URI uri = parse(value.toExternalForm());
        String[] path = pathSegments(uri);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if ("github.com".equals(host)) {
            boolean manifest = path.length == 6 && isRepository(path)
                    && "releases".equals(path[2]) && "latest".equals(path[3])
                    && "download".equals(path[4]) && "update.json".equals(path[5]);
            boolean releaseAsset = isRepositoryReleaseDownload(path)
                    && ("update.json".equals(path[5])
                    || (path[5].endsWith(".apk") && path[5].length() > 4));
            if (uri.getRawQuery() != null || (!manifest && !releaseAsset)) {
                throw new IOException("Update URL is outside this repository's release assets");
            }
            return;
        }
        if ("release-assets.githubusercontent.com".equals(host)
                || "objects.githubusercontent.com".equals(host)) {
            if (path.length == 0) {
                throw new IOException("Missing GitHub asset path");
            }
            // GitHub signs these redirect URLs with a query string; preserve it verbatim.
            return;
        }
        if ("raw.githubusercontent.com".equals(host) && path.length >= 4
                && isRepository(path) && uri.getRawQuery() == null) {
            return;
        }
        throw new IOException("Update URL has an untrusted host");
    }

    private static boolean isRepositoryReleaseDownload(String[] path) {
        return path.length == 6 && isRepository(path)
                && "releases".equals(path[2]) && "download".equals(path[3]);
    }

    private static boolean isRepository(String[] path) {
        return path.length >= 2 && OWNER.equals(path[0]) && REPOSITORY.equals(path[1]);
    }

    private static URI parse(String value) throws IOException {
        if (value == null || value.isEmpty() || !value.equals(value.trim())
                || hasControlCharacter(value) || value.indexOf('\\') >= 0) {
            throw new IOException("Malformed update URL");
        }
        try {
            URI uri = new URI(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getPort() != -1
                    || uri.getRawFragment() != null || uri.isOpaque()) {
                throw new IOException("Update URLs must use HTTPS without credentials or ports");
            }
            // A colon with an empty port is also an explicit (and ambiguous) authority suffix.
            if (!uri.getRawAuthority().equalsIgnoreCase(uri.getHost())) {
                throw new IOException("Invalid update URL authority");
            }
            return uri;
        } catch (URISyntaxException exception) {
            throw new IOException("Malformed update URL", exception);
        }
    }

    private static String[] pathSegments(URI uri) throws IOException {
        String rawPath = uri.getRawPath();
        if (rawPath == null || !rawPath.startsWith("/") || rawPath.length() == 1) {
            throw new IOException("Missing update URL path");
        }
        String[] parts = rawPath.substring(1).split("/", -1);
        for (int index = 0; index < parts.length; index++) {
            String decoded = decodeSegment(parts[index]);
            if (decoded.isEmpty() || ".".equals(decoded) || "..".equals(decoded)
                    || decoded.indexOf('/') >= 0 || decoded.indexOf('\\') >= 0
                    || decoded.indexOf('%') >= 0 || decoded.indexOf('?') >= 0
                    || decoded.indexOf('#') >= 0 || hasControlCharacter(decoded)
                    || !decoded.equals(decoded.trim())) {
                throw new IOException("Unsafe update URL path");
            }
            parts[index] = decoded;
        }
        return parts;
    }

    private static String decodeSegment(String value) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(value.length());
        for (int index = 0; index < value.length();) {
            char next = value.charAt(index);
            if (next == '%') {
                if (index + 2 >= value.length()) {
                    throw new IOException("Invalid URL escape");
                }
                int high = Character.digit(value.charAt(index + 1), 16);
                int low = Character.digit(value.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    throw new IOException("Invalid URL escape");
                }
                bytes.write((high << 4) | low);
                index += 3;
            } else {
                int codePoint = value.codePointAt(index);
                byte[] encoded = new String(Character.toChars(codePoint))
                        .getBytes(StandardCharsets.UTF_8);
                bytes.write(encoded, 0, encoded.length);
                index += Character.charCount(codePoint);
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        } catch (CharacterCodingException exception) {
            throw new IOException("Invalid UTF-8 URL escape", exception);
        }
    }

    private static boolean hasControlCharacter(String value) {
        for (int index = 0; index < value.length(); index++) {
            char next = value.charAt(index);
            if (Character.isISOControl(next) || next == '\u2028' || next == '\u2029') {
                return true;
            }
        }
        return false;
    }
}
