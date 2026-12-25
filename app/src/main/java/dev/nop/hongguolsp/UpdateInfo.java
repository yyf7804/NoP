package dev.nop.hongguolsp;

/** Validated release metadata; authenticity of the APK is also checked before installation. */
final class UpdateInfo {
    final int versionCode;
    final int minSdk;
    final String versionName;
    final String apkUrl;
    final String sha256;
    final String notes;
    final long size;

    UpdateInfo(int versionCode, String versionName, int minSdk, String apkUrl,
            String sha256, long size, String notes) {
        this.versionCode = versionCode;
        this.versionName = versionName;
        this.minSdk = minSdk;
        this.apkUrl = apkUrl;
        this.sha256 = sha256;
        this.size = size;
        this.notes = notes;
    }
}
