package com.soundfunnel.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveAudioQueueTest {
    private long now;
    @Test public void congestionKeepsOnlyLatestSixtyMilliseconds() throws Exception {
        LiveAudioQueue queue = new LiveAudioQueue(() -> now);
        for (int i = 0; i < 20; i++) { byte[] frame = new byte[960]; frame[0] = (byte)i; queue.offer(frame); }
        for (int i = 8; i < 20; i++) assertEquals(i, queue.poll(1).data[0]);
        assertNull(queue.poll(1));
    }
    @Test public void legacyTenMillisecondPacketsHaveSameTimeBudget() throws Exception {
        LiveAudioQueue queue = new LiveAudioQueue(() -> now);
        for (int i = 0; i < 6; i++) queue.offer(new byte[1920]);
        byte[] latest = new byte[960]; latest[0] = 7; queue.offer(latest);
        for (int i = 0; i < 5; i++) assertEquals(1920, queue.poll(1).data.length);
        assertEquals(7, queue.poll(1).data[0]); assertNull(queue.poll(1));
    }
    @Test public void playbackStallDropsOldAudioEvenWithoutNewArrivals() throws Exception {
        LiveAudioQueue queue = new LiveAudioQueue(() -> now);
        queue.offer(new byte[960]);
        LiveAudioQueue.Frame inFlight = queue.poll(1);
        queue.offer(new byte[960]); now = 121;
        assertTrue(queue.expired(inFlight)); assertNull(queue.poll(1));
        queue.offer(new byte[960]); assertNotNull(queue.poll(1));
    }
}
