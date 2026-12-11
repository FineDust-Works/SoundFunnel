package com.soundfunnel.app;

import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class ReceiverService extends Service {
    public static volatile String status = "연결 대기";
    public static volatile boolean active;
    public static volatile boolean connected;
    private static final int TRACK_CAPACITY_FRAMES = 14400; // 300 ms of room for the jitter buffer
    private static final long IDLE_MS = 400;
    private volatile boolean running;
    private volatile Socket socket;
    private Thread worker;
    private PowerManager.WakeLock wakeLock;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private final Object retrySignal = new Object();
    private volatile boolean retryRequested;
    public static void disconnect(Context context) {
        context.getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("keepReceiving", false).commit();
        context.stopService(new Intent(context, ReceiverService.class));
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        var prefs = getSharedPreferences("settings", MODE_PRIVATE);
        if (intent != null && "stop".equals(intent.getAction())) {
            prefs.edit().putBoolean("keepReceiving", false).commit(); stopSelf(); return START_NOT_STICKY;
        }
        if (intent == null && !prefs.getBoolean("keepReceiving", false)) { stopSelf(); return START_NOT_STICKY; }
        if (running) {
            if (intent != null && "retry".equals(intent.getAction())) {
                synchronized (retrySignal) { retryRequested = true; retrySignal.notifyAll(); }
                closeSocket();
            }
            return START_STICKY;
        }
        String host = intent == null ? prefs.getString("host", "") : intent.getStringExtra("host");
        String code = intent == null ? prefs.getString("code", "") : intent.getStringExtra("code");
        try { new PairingInfo(host, code); } catch (Exception ex) { stopSelf(); return START_NOT_STICKY; }
        prefs.edit().putString("host", host).putString("code", code).putBoolean("keepReceiving", true).commit();
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("audio", "PC 소리 수신", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ReceiverService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "audio").setContentTitle("SoundFunnel")
            .setContentText("PC 연결 유지 중 · 눌러서 상태 확인")
            .setSmallIcon(R.drawable.ic_soundfunnel_notification).setContentIntent(open).setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "연결 해제", stop).build()).build());
        running = true; active = true; connected = false; status = "PC에 연결 중…";
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoundFunnel:receiver");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(10 * 60 * 1000L);
        acquireWifiLock();
        startReceiver(host, code);
        return START_STICKY;
    }
    protected void startReceiver(String host, String code) {
        worker = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
            int attempts = 0;
            String address = host;
            while (running) {
                synchronized (retrySignal) { retryRequested = false; }
                try { receive(address, code); }
                catch (Exception ex) {
                    if (!running) break;
                    connected = false;
                    if (retryRequested) continue;
                    status = "IP가 바뀌었는지 저장한 PC를 찾는 중…";
                    try {
                        String found = PcDiscovery.find(code, () -> running && !retryRequested);
                        if (!running) break;
                        if (found != null && PairingInfo.validAddress(found) && !found.equals(address)) {
                            address = found; attempts = 0;
                            status = "새 PC 주소로 연결 중…";
                            continue;
                        }
                    } catch (IOException | SecurityException ignored) { /* Keep the saved address as fallback. */ }
                    int delay = Math.min(15, 1 << Math.min(attempts++, 4));
                    status = "PC 연결을 기다리는 중 · " + delay + "초 후 재시도";
                    try { synchronized (retrySignal) { if (running && !retryRequested) retrySignal.wait(delay * 1000L); } }
                    catch (InterruptedException interrupted) { break; }
                }
            }
        }, "SoundFunnel-receiver"); worker.start();
    }
    private void receive(String host, String code) throws Exception {
        AudioTrack track = null;
        Thread reader = null;
        try {
            Socket connection = new Socket(); socket = connection;
            if (!running) return;
            connection.connect(new InetSocketAddress(host, 45781), 3000);
            connection.setTcpNoDelay(true); connection.setSoTimeout(3500);
            DataInputStream input = new DataInputStream(connection.getInputStream());
            connection.getOutputStream().write(("SF02" + code + "\n").getBytes(StandardCharsets.US_ASCII));
            byte[] reply = new byte[4]; input.readFully(reply);
            if (!java.util.Arrays.equals(reply, "SF02".getBytes(StandardCharsets.US_ASCII))) throw new IOException("PC 송신기를 업데이트하세요");
            if (!running) return;
            getSharedPreferences("settings", MODE_PRIVATE).edit().putString("host", host).apply();
            int minimum = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IOException("오디오 형식 미지원");
            track = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(Math.max(minimum, 4 * TRACK_CAPACITY_FRAMES))
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setTransferMode(AudioTrack.MODE_STREAM).build();
            if (track.getState() != AudioTrack.STATE_INITIALIZED) throw new IOException("오디오 초기화 실패");
            // The whole track buffer is ours; JitterBuffer decides how much of it to keep filled.
            int capacity = track.getBufferCapacityInFrames();
            // The smallest buffer this device allows is also the least we must queue before starting.
            int minimumStart = Math.max(1, track.setBufferSizeInFrames(1));
            int granted = track.setBufferSizeInFrames(capacity);
            if (granted > 0) capacity = granted;
            JitterBuffer jitter = new JitterBuffer(capacity, SystemClock.elapsedRealtime());
            // Intentionally no audio-focus request: leave the music app's focus alone.
            LiveAudioQueue queue = new LiveAudioQueue(SystemClock::elapsedRealtime);
            java.util.concurrent.atomic.AtomicReference<Exception> failure = new java.util.concurrent.atomic.AtomicReference<>();
            reader = new Thread(() -> {
                try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO); } catch (RuntimeException ignored) { }
                try { while (running) {
                    int count = input.readUnsignedShort();
                    if (count == 0) continue;
                    if (count > 1920 || count % 4 != 0) throw new IOException("잘못된 오디오 프레임");
                    byte[] bytes = new byte[count]; input.readFully(bytes);
                    queue.offer(bytes);
                } } catch (Exception ex) { failure.set(ex); }
            }, "SoundFunnel-network"); reader.start();
            if (!running) return;
            wakeLock.acquire(10 * 60 * 1000L);
            connected = true; status = host + " · PC 소리를 받고 있어요";
            var prefs = getSharedPreferences("settings", MODE_PRIVATE);
            long renewed = SystemClock.elapsedRealtime();
            long reported = 0;
            boolean previousPlaying = false;
            float volume = -1;
            long written = 0, head = 0;      // frames handed to / played by the track
            int lastHead = 0;
            int underruns = track.getUnderrunCount();
            long starvedAt = -1;              // when the track ran dry; -1 when not starved
            java.util.ArrayDeque<byte[]> pending = new java.util.ArrayDeque<>();
            int pendingFrames = 0;
            long startedAt = -1;              // head position at play(); buffer grows once playback moves
            while (running) {
                long now = SystemClock.elapsedRealtime();
                boolean playing = !prefs.getBoolean("mute", false) && prefs.getInt("volume", 80) > 0;
                if (now - reported >= 1000 || playing != previousPlaying) {
                    connection.getOutputStream().write(playing ? 1 : 0);
                    reported = now; previousPlaying = playing;
                }
                float nextVolume = playing ? prefs.getInt("volume", 80) / 100f : 0f;
                if (nextVolume != volume) { track.setVolume(nextVolume); volume = nextVolume; }
                if (now - renewed > 60000) { wakeLock.acquire(10 * 60 * 1000L); renewed = now; }
                if (failure.get() != null) throw new IOException("PC 연결 종료", failure.get());

                int raw = track.getPlaybackHeadPosition();
                head += (raw - lastHead) & 0xFFFFFFFFL; lastHead = raw;
                if (startedAt >= 0 && head > startedAt) {
                    // Only now give bursts room: enlarging before the track starts would make it wait to fill again.
                    track.setBufferSizeInFrames(capacity); startedAt = -1;
                }
                if (jitter.playing && track.getUnderrunCount() != underruns) {
                    // Ran dry: pause and refill to the target instead of stuttering packet by packet.
                    track.pause(); jitter.stopped(); starvedAt = now; startedAt = -1;
                    android.util.Log.i("SoundFunnel", "playback ran dry; refilling to " + jitter.target / 48 + " ms");
                }
                jitter.tick(now);

                LiveAudioQueue.Frame packet = queue.poll(10);
                now = SystemClock.elapsedRealtime();
                if (packet == null) {
                    // The sender keeps silence flowing for a while after sound stops, so a long gap means idle.
                    if (starvedAt >= 0 && now - starvedAt > IDLE_MS) starvedAt = -1;
                    continue;
                }
                if (starvedAt >= 0) {
                    jitter.underrun(now); starvedAt = -1;
                    android.util.Log.i("SoundFunnel", "network underrun; target now " + jitter.target / 48 + " ms");
                }
                long buffered = Math.max(0, written - head);
                byte[] pcm = jitter.shape(packet.data, buffered);
                if (pcm == null) continue;
                if (!jitter.playing) {
                    // Prebuffer here, not in the track: a track only starts once its buffer is full.
                    pending.addLast(pcm); pendingFrames += pcm.length / 4;
                    if (!jitter.ready(pendingFrames) || pendingFrames < minimumStart) continue;
                    track.setBufferSizeInFrames(pendingFrames);
                    track.play();
                    while (!pending.isEmpty()) written += writeAll(track, pending.removeFirst());
                    pendingFrames = 0; startedAt = head;
                    jitter.started(); underruns = track.getUnderrunCount();
                    android.util.Log.i("SoundFunnel", "playing with " + jitter.target / 48 + " ms buffered");
                    continue;
                }
                written += writeAll(track, pcm);
            }
        } finally {
            connected = false;
            closeSocket();
            if (reader != null) { try { reader.join(1000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); } }
            if (track != null) { try { if (track.getState() == AudioTrack.STATE_INITIALIZED) { track.pause(); track.flush(); } } finally { track.release(); } }
        }
    }
    /** Wi-Fi power save batches packets every ~100 ms, which is the main source of choppy audio. */
    @SuppressWarnings("deprecation")
    private void acquireWifiLock() {
        try {
            var wifi = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wifi == null) return;
            int mode = Build.VERSION.SDK_INT >= 29 ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wifi.createWifiLock(mode, "SoundFunnel:audio");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } catch (RuntimeException ignored) { wifiLock = null; }
    }
    /** Blocking write of a whole packet; returns frames written. */
    private int writeAll(AudioTrack track, byte[] pcm) throws IOException {
        int offset = 0;
        while (running && offset < pcm.length) {
            int done = track.write(pcm, offset, pcm.length - offset, AudioTrack.WRITE_BLOCKING);
            if (done < 0) throw new IOException("오디오 출력 실패: " + done);
            offset += done;
        }
        return offset / 4;
    }
    private void closeSocket() { Socket current = socket; if (current != null) try { current.close(); } catch (IOException ignored) {} }
    @Override public void onDestroy() {
        running = false; closeSocket();
        if (worker != null) { worker.interrupt(); try { worker.join(1500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); } }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        active = false; connected = false; status = "연결 해제됨";
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
}
