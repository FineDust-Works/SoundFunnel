package com.soundfunnel.app;

import android.content.pm.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.security.MessageDigest;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=27)
public class AppUpdateTest {
    @Test @Config(sdk=31) public void requestsSelfUpdateWithoutConfirmation() {
        int requested = org.robolectric.util.ReflectionHelpers.getField(
            AppUpdate.installParams("com.soundfunnel.app", 123), "requireUserAction");
        assertEquals(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED, requested);
    }
    @Test public void cancelledInstallUnlocksRetry() {
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        AppUpdate update = AppUpdate.get(context); update.busy = true;
        new AppInstallReceiver().onReceive(context, new android.content.Intent(AppInstallReceiver.ACTION)
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED));
        assertFalse(update.busy); assertEquals("설치를 취소했습니다.",update.status);
    }
    private JSONObject metadata() throws Exception {
        return new JSONObject().put("versionCode", 3).put("versionName", "0.3.0")
            .put("size", 4).put("sha256", AppRelease.hex(MessageDigest.getInstance("SHA-256").digest(new byte[]{1,2,3,4})));
    }
    private PackageInfo pkg(int code, String signature) {
        PackageInfo p = new PackageInfo(); p.packageName = "com.soundfunnel.app";
        p.versionCode = code; p.versionName = "0.3.0"; p.signatures = new Signature[]{new Signature(signature)}; return p;
    }
    @Test public void downloadsTheApkOfTheCheckedReleaseTag() throws Exception {
        assertEquals("https://github.com/FineDust-Works/SoundFunnel/releases/download/v0.3.0/SoundFunnel-android.apk",
            AppUpdate.apkUrl(new AppRelease(metadata().toString())));
    }
    @Test public void githubReleaseIsNotTiedToThePairedPc() {
        AppUpdate update = new AppUpdate(org.robolectric.RuntimeEnvironment.getApplication());
        assertTrue(update.matches("192.168.0.2", "A1B2C3D4"));
        update.fromPc = true; assertFalse(update.matches("192.168.0.2", "A1B2C3D4"));
    }
    @Test public void rejectsInvalidMetadata() throws Exception {
        for (long size : new long[]{0, -1, 51L*1024*1024})
            assertThrows(Exception.class, () -> new AppRelease(metadata().put("size", size).toString()));
        assertThrows(Exception.class, () -> new AppRelease(metadata().put("sha256", "invalid").toString()));
        assertThrows(Exception.class, () -> new AppRelease(metadata().put("versionCode", 0).toString()));
    }
    @Test public void acceptsSameSignerUpgrade() throws Exception {
        AppUpdate.validatePackage(pkg(2,"abcd"),pkg(3,"abcd"),new AppRelease(metadata().toString()));
    }
    @Test public void rejectsWrongSignerPackageVersionAndUnsigned() throws Exception {
        AppRelease release = new AppRelease(metadata().toString()); PackageInfo installed = pkg(2,"abcd");
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,pkg(3,"beef"),release));
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,pkg(2,"abcd"),release));
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,null,release));
        PackageInfo wrong = pkg(3,"abcd"); wrong.packageName = "other.app";
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,wrong,release));
        PackageInfo unsigned = pkg(3,"abcd"); unsigned.signatures = null;
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,unsigned,release));
        PackageInfo badName = pkg(3,"abcd"); badName.versionName = "0.4.0";
        assertThrows(Exception.class, () -> AppUpdate.validatePackage(installed,badName,release));
    }
    @Test public void rejectsCorruptAndTruncatedDownloads() throws Exception {
        AppRelease release = new AppRelease(metadata().toString());
        for (byte[] bytes : new byte[][]{{1,2,3}, {1,2,3,5}})
            assertThrows(Exception.class, () -> AppUpdate.copyVerified(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),release));
    }
    @Test public void copiesValidDownload() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AppUpdate.copyVerified(new ByteArrayInputStream(new byte[]{1,2,3,4}), out, new AppRelease(metadata().toString()));
        assertArrayEquals(new byte[]{1,2,3,4},out.toByteArray());
    }
}
