package com.soundfunnel.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class JitterBufferTest {
    private static byte[] ramp(int frames) {
        byte[] pcm = new byte[frames * 4];
        for (int i = 0; i < frames; i++) for (int c = 0; c < 2; c++) {
            int v = i * 100 + c; pcm[i * 4 + c * 2] = (byte) v; pcm[i * 4 + c * 2 + 1] = (byte) (v >> 8);
        }
        return pcm;
    }
    private static int sample(byte[] b, int frame, int channel) {
        int i = frame * 4 + channel * 2; return (short) ((b[i] & 255) | (b[i + 1] << 8));
    }

    @Test public void waitsForTargetBeforePlaying() {
        JitterBuffer jitter = new JitterBuffer(14400, 0);
        assertEquals(JitterBuffer.START_TARGET, jitter.target);
        assertFalse(jitter.ready(jitter.target - 1));
        assertTrue(jitter.ready(jitter.target));
        jitter.started(); assertFalse(jitter.ready(jitter.target * 2));
    }
    @Test public void underrunsRaiseTargetUpToCapacityAndCleanRunsLowerIt() {
        JitterBuffer jitter = new JitterBuffer(14400, 0);
        for (int i = 0; i < 100; i++) jitter.underrun(0);
        assertEquals(JitterBuffer.MAX_TARGET, jitter.target);
        assertEquals(1920, new JitterBuffer(3000, 0).maxTarget);
        jitter.started();
        jitter.tick(JitterBuffer.RELAX_MS - 1); assertEquals(JitterBuffer.MAX_TARGET, jitter.target);
        jitter.tick(JitterBuffer.RELAX_MS); assertEquals(JitterBuffer.MAX_TARGET - JitterBuffer.STEP_DOWN, jitter.target);
    }
    @Test public void driftCorrectionDropsOrRepeatsOneFrame() {
        JitterBuffer jitter = new JitterBuffer(14400, 0); jitter.started();
        byte[] packet = ramp(240);
        assertEquals(packet.length, jitter.shape(packet, jitter.target).length);
        JitterBuffer high = new JitterBuffer(14400, 0); high.started();
        assertEquals(packet.length - 4, high.shape(packet, high.target + JitterBuffer.BAND + 1).length);
        JitterBuffer low = new JitterBuffer(14400, 0); low.started();
        assertEquals(packet.length + 4, low.shape(packet, 0).length);
        assertNull(high.shape(packet, high.target + JitterBuffer.SKIP_ABOVE + 1));
    }
    @Test public void prebufferingLeavesPacketsUntouched() {
        JitterBuffer jitter = new JitterBuffer(14400, 0);
        byte[] packet = ramp(240);
        assertSame(packet, jitter.shape(packet, 100000));
    }
    @Test public void editedFramesBlendNeighbours() {
        byte[] pcm = ramp(4);
        byte[] dropped = JitterBuffer.dropFrame(pcm);
        assertEquals(3 * 4, dropped.length);
        assertEquals((sample(pcm, 1, 0) + sample(pcm, 2, 0)) / 2, sample(dropped, 1, 0));
        assertEquals(sample(pcm, 3, 1), sample(dropped, 2, 1));
        byte[] repeated = JitterBuffer.repeatFrame(pcm);
        assertEquals(5 * 4, repeated.length);
        assertEquals((sample(pcm, 1, 1) + sample(pcm, 2, 1)) / 2, sample(repeated, 2, 1));
        assertEquals(sample(pcm, 2, 0), sample(repeated, 3, 0));
        assertEquals(sample(pcm, 3, 0), sample(repeated, 4, 0));
    }
}
