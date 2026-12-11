package com.soundfunnel.app;

import java.util.ArrayDeque;
import java.util.function.LongSupplier;

/** Keep live audio fresh, including after a paused/stalled playback worker. */
final class LiveAudioQueue {
    // 60 ms rides out normal Wi-Fi jitter; older audio is dropped so delay cannot build up.
    static final int MAX_BYTES = 11520;
    static final long MAX_AGE_MS = 120;
    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    private final LongSupplier clock;
    private int bytes;
    LiveAudioQueue(LongSupplier clock) { this.clock = clock; }
    static final class Frame {
        final byte[] data;
        final long received;
        Frame(byte[] data, long received) { this.data = data; this.received = received; }
    }
    synchronized void offer(byte[] data) {
        if (data.length == 0 || data.length > 1920 || data.length % 4 != 0)
            throw new IllegalArgumentException("Invalid PCM frame");
        while (bytes + data.length > MAX_BYTES) remove();
        frames.addLast(new Frame(data, clock.getAsLong())); bytes += data.length;
        notifyAll();
    }
    synchronized Frame poll(long timeoutMs) throws InterruptedException {
        if (frames.isEmpty()) wait(timeoutMs);
        while (!frames.isEmpty()) {
            Frame frame = remove();
            if (!expired(frame)) return frame;
        }
        return null;
    }
    boolean expired(Frame frame) { return clock.getAsLong() - frame.received > MAX_AGE_MS; }
    private Frame remove() { Frame frame = frames.removeFirst(); bytes -= frame.data.length; return frame; }
}
