package com.soundfunnel.app;

/**
 * Playback-side jitter control for 48 kHz stereo PCM16, measured in frames (4 bytes each).
 * Playback starts only once {@link #target} frames are buffered; a network underrun raises
 * the target, a long clean run lowers it, and small clock differences between PC and phone
 * are absorbed by dropping or repeating a single frame per packet.
 */
final class JitterBuffer {
    static final int MIN_TARGET = 1920;    // 40 ms
    static final int START_TARGET = 2400;  // 50 ms
    static final int MAX_TARGET = 9600;    // 200 ms
    static final int STEP_UP = 480;        // 10 ms
    static final int STEP_DOWN = 240;      // 5 ms
    static final int BAND = 480;           // ±10 ms around target before drift correction
    static final int SKIP_ABOVE = 4800;    // a burst 100 ms past target is dropped outright
    static final long RELAX_MS = 60000;

    final int maxTarget;
    int target;
    boolean playing;
    private double average = -1;
    private long lastChange;

    JitterBuffer(int capacityFrames, long now) {
        maxTarget = Math.max(MIN_TARGET, Math.min(MAX_TARGET, capacityFrames - 2400));
        target = Math.min(START_TARGET, maxTarget);
        lastChange = now;
    }

    /** Before writing a packet: the bytes to write (maybe one frame shorter/longer), or null to skip it. */
    byte[] shape(byte[] pcm, long buffered) {
        if (!playing) return pcm;
        if (buffered > target + SKIP_ABOVE) return null;
        average = average < 0 ? buffered : average * 0.98 + buffered * 0.02;
        if (pcm.length < 8) return pcm;
        if (average > target + BAND) return dropFrame(pcm);
        if (average < target - BAND) return repeatFrame(pcm);
        return pcm;
    }
    boolean ready(long buffered) { return !playing && buffered >= target; }
    void started() { playing = true; average = -1; }
    void stopped() { playing = false; }
    /** Data resumed right after the track starved: the network was late, so keep more in reserve. */
    void underrun(long now) { target = Math.min(maxTarget, target + STEP_UP); lastChange = now; }
    void tick(long now) {
        if (playing && now - lastChange >= RELAX_MS && target > MIN_TARGET) {
            target = Math.max(MIN_TARGET, target - STEP_DOWN); lastChange = now;
        }
    }

    /** Removes the middle frame, blending it into its neighbour to avoid a step. */
    static byte[] dropFrame(byte[] pcm) {
        int frames = pcm.length / 4, k = frames / 2;
        byte[] out = new byte[pcm.length - 4];
        System.arraycopy(pcm, 0, out, 0, k * 4);
        System.arraycopy(pcm, (k + 1) * 4, out, k * 4, pcm.length - (k + 1) * 4);
        for (int c = 0; c < 2; c++) put(out, (k - 1) * 4 + c * 2, (sample(pcm, (k - 1) * 4 + c * 2) + sample(pcm, k * 4 + c * 2)) / 2);
        return out;
    }
    /** Inserts one interpolated frame in the middle. */
    static byte[] repeatFrame(byte[] pcm) {
        int frames = pcm.length / 4, k = frames / 2;
        byte[] out = new byte[pcm.length + 4];
        System.arraycopy(pcm, 0, out, 0, k * 4);
        for (int c = 0; c < 2; c++) put(out, k * 4 + c * 2, (sample(pcm, (k - 1) * 4 + c * 2) + sample(pcm, k * 4 + c * 2)) / 2);
        System.arraycopy(pcm, k * 4, out, (k + 1) * 4, pcm.length - k * 4);
        return out;
    }
    private static int sample(byte[] b, int i) { return (short) ((b[i] & 255) | (b[i + 1] << 8)); }
    private static void put(byte[] b, int i, int v) { b[i] = (byte) v; b[i + 1] = (byte) (v >> 8); }
}
