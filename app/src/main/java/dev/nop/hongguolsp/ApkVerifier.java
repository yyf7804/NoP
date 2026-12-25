package dev.nop.hongguolsp;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Uses Android's archive parser and installed signing identity before offering installation. */
final class ApkVerifier {
    static final String PACKAGE_NAME = "dev.nop.hongguolsp";

    private ApkVerifier() {
    }

    @SuppressWarnings("deprecation")
    static void verify(Context context, File apk, UpdateInfo expected) throws IOException {
        if (expected == null || expected.versionCode <= 0 || expected.minSdk > Build.VERSION.SDK_INT
                || expected.size <= 0 || expected.size > UpdatePolicy.MAX_APK_SIZE
                || !apk.isFile() || apk.length() != expected.size) {
            throw new IOException("Invalid update package metadata");
        }
        PackageManager manager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo candidate = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (candidate == null || !PACKAGE_NAME.equals(candidate.packageName)
                || versionCode(candidate) != expected.versionCode
                || !expected.versionName.equals(candidate.versionName)) {
            throw new IOException("Update archive does not match release metadata");
        }
        if (candidate.applicationInfo != null
                && candidate.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT) {
            throw new IOException("Update is incompatible with this Android version");
        }

        PackageInfo installed;
        try {
            installed = manager.getPackageInfo(PACKAGE_NAME, flags);
        } catch (PackageManager.NameNotFoundException error) {
            throw new IOException("Installed NoP package unavailable", error);
        }
        if (versionCode(candidate) <= versionCode(installed)) {
            throw new IOException("Update must be newer than the installed version");
        }
        Signature[] candidateSignatures = signatures(candidate);
        Signature[] installedSignatures = signatures(installed);
        if (candidateSignatures == null || installedSignatures == null
                || candidateSignatures.length == 0 || installedSignatures.length == 0) {
            throw new IOException("Signing identity unavailable");
        }
        for (Signature signature : candidateSignatures) {
            if (signature == null) {
                throw new IOException("Update signing identity unavailable");
            }
        }
        for (Signature signature : installedSignatures) {
            if (signature == null) {
                throw new IOException("Installed signing identity unavailable");
            }
        }
        Set<Signature> expectedSigners = new HashSet<>(Arrays.asList(installedSignatures));
        Set<Signature> actualSigners = new HashSet<>(Arrays.asList(candidateSignatures));
        if (!actualSigners.equals(expectedSigners)) {
            throw new IOException("Update signing identity differs from installed NoP");
        }
    }

    @SuppressWarnings("deprecation")
    private static Signature[] signatures(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) {
            return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        }
        return info.signatures;
    }

    @SuppressWarnings("deprecation")
    static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
