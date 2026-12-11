package com.soundfunnel.app;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Process-scoped work retains only application context, so rotation cannot lose a download. */
final class AppUpdate {
    private static AppUpdate instance;
    static synchronized AppUpdate get(Context context) {
        if (instance == null) instance = new AppUpdate(context.getApplicationContext());
        return instance;
    }
    final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    static final String RELEASES = "https://github.com/FineDust-Works/SoundFunnel/releases";
    volatile String status = "GitHub 릴리즈에서 새 앱 버전을 확인합니다.";
    volatile boolean busy;
    volatile AppRelease release;
    volatile File apk;
    /** True when the pending release came from the paired PC rather than GitHub. */
    volatile boolean fromPc;
    private String host, key;
    AppUpdate(Context context) { this.context = context; }
    boolean matches(String address, String code) { return !fromPc || (address.equals(host) && code.equals(key)); }
    private Socket open(String command) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, 45781), 3000); socket.setSoTimeout(10000);
            socket.getOutputStream().write((command + key + "\n").getBytes(StandardCharsets.US_ASCII));
            DataInputStream input = new DataInputStream(socket.getInputStream());
            byte[] reply = new byte[4]; input.readFully(reply);
            if (!Arrays.equals(reply, command.getBytes(StandardCharsets.US_ASCII))) throw new IOException("업데이트 미지원");
            return socket;
        } catch (IOException ex) { socket.close(); throw ex; }
    }
    static HttpURLConnection get(String url) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        http.setConnectTimeout(10000); http.setReadTimeout(15000); http.setInstanceFollowRedirects(true);
        http.setRequestProperty("User-Agent", "SoundFunnel-Android");
        if (http.getResponseCode() != 200) { http.disconnect(); throw new IOException("HTTP " + http.getResponseCode()); }
        return http;
    }
    static AppRelease fetchGitHub() throws Exception {
        HttpURLConnection http = get(RELEASES + "/latest/download/app-update.json");
        try (InputStream in = http.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] buffer = new byte[4096]; int n;
            while ((n = in.read(buffer)) > 0) { bytes.write(buffer, 0, n); if (bytes.size() > 8192) throw new IOException("업데이트 정보 크기 오류"); }
            return new AppRelease(bytes.toString("UTF-8"));
        } finally { http.disconnect(); }
    }
    private AppRelease fetchPc() throws Exception {
        try (Socket socket = open("SFU1")) {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            int count = input.readInt();
            if (count < 1 || count > 8192) throw new IOException("업데이트 정보 크기 오류");
            byte[] bytes = new byte[count]; input.readFully(bytes);
            return new AppRelease(new String(bytes, StandardCharsets.UTF_8));
        }
    }
    /** GitHub releases first; the paired PC (when given) is the fallback for offline LANs. */
    void check(String address, String code) {
        if (busy) return;
        busy = true; release = null; apk = null; fromPc = false; host = address; key = code;
        status = "앱 업데이트 확인 중…";
        worker.execute(() -> {
            AppRelease next = null; boolean pc = false;
            try { next = fetchGitHub(); }
            catch (Exception github) {
                if (address != null && code != null) try { next = fetchPc(); pc = true; } catch (Exception ignored) { }
            }
            try {
                if (next == null) { finish("확인 실패 · 인터넷 연결을 확인하세요."); return; }
                if (next.code > code(context.getPackageManager().getPackageInfo(context.getPackageName(), 0))) {
                    fromPc = pc; release = next;
                    finish("새 버전 " + next.version + (pc ? " (PC 제공)" : "") + " · 다운로드할 수 있습니다.");
                } else finish("최신 버전을 사용하고 있습니다.");
            } catch (Exception ex) { finish("확인 실패 · 다시 시도하세요."); }
        });
    }
    void download() {
        if (busy || release == null) return;
        busy = true; apk = null; status = "앱 다운로드 중…";
        AppRelease expected = release; boolean pc = fromPc;
        worker.execute(() -> {
            File dir = new File(context.getCacheDir(), "app-updates");
            File part = new File(dir, "download.part");
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("저장 공간 오류");
                if (pc) try (Socket socket = open("SFD1")) {
                    DataInputStream input = new DataInputStream(socket.getInputStream());
                    if (input.readInt() != expected.size) throw new IOException("파일 크기 변경");
                    try (OutputStream out = new FileOutputStream(part)) { copyVerified(input, out, expected); }
                } else {
                    HttpURLConnection http = get(apkUrl(expected));
                    try (InputStream input = http.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                        long length = http.getContentLengthLong();
                        if (length >= 0 && length != expected.size) throw new IOException("파일 크기 변경");
                        copyVerified(input, out, expected);
                    } finally { http.disconnect(); }
                }
                verifyPackage(part, expected);
                File target = new File(dir, "update.apk");
                if (target.exists() && !target.delete()) throw new IOException("이전 파일 삭제 실패");
                if (!part.renameTo(target)) throw new IOException("파일 저장 실패");
                apk = target; finish("버전 " + expected.version + " 준비됨 · 설치하면 PC 소리 수신이 종료됩니다.");
            } catch (Exception ex) { part.delete(); apk = null; release = null; finish("다운로드 또는 파일 검증 실패 · 업데이트를 다시 확인하세요."); }
        });
    }
    static String apkUrl(AppRelease release) { return RELEASES + "/download/v" + release.version + "/SoundFunnel-android.apk"; }
    static void copyVerified(InputStream in, OutputStream out, AppRelease expected) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[32768]; long count = 0;
        long deadline = android.os.SystemClock.elapsedRealtime() + 180000;
        while (count < expected.size) {
            if (android.os.SystemClock.elapsedRealtime() > deadline) throw new IOException("다운로드 시간 초과");
            int n = in.read(buffer, 0, (int)Math.min(buffer.length, expected.size - count));
            if (n < 0) throw new EOFException("불완전한 파일");
            out.write(buffer, 0, n); digest.update(buffer, 0, n); count += n;
        }
        if (!AppRelease.hex(digest.digest()).equals(expected.sha256)) throw new IOException("파일 해시 불일치");
    }
    @SuppressWarnings("deprecation")
    void verifyPackage(File file, AppRelease expected) throws Exception {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        validatePackage(pm.getPackageInfo(context.getPackageName(), flags), pm.getPackageArchiveInfo(file.getAbsolutePath(), flags), expected);
    }
    static long code(PackageInfo info) { return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode; }
    static void validatePackage(PackageInfo installed, PackageInfo incoming, AppRelease expected) throws IOException {
        if (incoming == null || !installed.packageName.equals(incoming.packageName)
            || code(incoming) != expected.code || code(incoming) <= code(installed)
            || !expected.version.equals(incoming.versionName) || signatures(installed).isEmpty()
            || !signatures(installed).equals(signatures(incoming))) throw new IOException("앱 ID·버전·서명 불일치");
    }
    @SuppressWarnings("deprecation")
    static Set<String> signatures(PackageInfo info) {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
            ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners()) : info.signatures;
        Set<String> result = new HashSet<>();
        if (signatures != null) for (Signature signature : signatures) result.add(signature.toCharsString());
        return result;
    }
    void install() {
        if (busy || apk == null || release == null) return;
        busy = true; status = "앱 업데이트 설치 중…";
        File file = apk; AppRelease expected = release;
        worker.execute(() -> {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller(); int sessionId = -1;
            try {
                verifyPackage(file, expected);
                PackageInstaller.SessionParams params = installParams(context.getPackageName(), file.length());
                sessionId = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(sessionId)) {
                    try (InputStream input = new FileInputStream(file); OutputStream out = session.openWrite("base.apk", 0, file.length())) {
                        copyVerified(input, out, expected); session.fsync(out);
                    }
                    Intent result = new Intent(context, AppInstallReceiver.class).setAction(AppInstallReceiver.ACTION);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    // Stop only this app's audio immediately before replacing its package.
                    ReceiverService.disconnect(context);
                    status = "설치 진행 중 · 완료 후 앱을 다시 열어 PC에 연결하세요.";
                    session.commit(PendingIntent.getBroadcast(context, sessionId, result, flags).getIntentSender());
                }
                // The result receiver owns completion, preventing duplicate install sessions.
            } catch (Exception ex) {
                if (sessionId >= 0) try { installer.abandonSession(sessionId); } catch (RuntimeException ignored) { }
                finish("설치 시작 실패 · 설치 권한과 저장 공간을 확인하세요.");
            }
        });
    }
    static PackageInstaller.SessionParams installParams(String packageName, long size) {
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(packageName); params.setSize(size);
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        return params;
    }
    void finish(String message) { status = message; busy = false; }
}
