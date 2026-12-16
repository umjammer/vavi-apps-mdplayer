/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class SilenceDetectorTest {

    static final int rate = 1000;

    /** feeds seconds of stereo frames, a square wave of amplitude or a flat dc level */
    static boolean feed(SilenceDetector sd, double seconds, int amplitude, int dc) {
        boolean r = false;
        short[] buf = new short[2];
        for (int i = 0; i < seconds * rate; i++) {
            short s = (short) (dc + ((i & 1) == 0 ? amplitude : -amplitude));
            buf[0] = buf[1] = s;
            r = sd.update(buf, 0, 2);
        }
        return r;
    }

    @Test
    void endsAfterSoundThenSilence() {
        SilenceDetector sd = new SilenceDetector(10);
        sd.reset(rate);
        assertFalse(feed(sd, 5, 3000, 0));
        assertFalse(feed(sd, 9.5, 0, 0));
        assertTrue(feed(sd, 1, 0, 0));
    }

    @Test
    void dcLevelCountsAsSilence() {
        SilenceDetector sd = new SilenceDetector(10);
        sd.reset(rate);
        feed(sd, 1, 3000, 0);
        assertTrue(feed(sd, 11, 0, 1234));
    }

    @Test
    void silenceBeforeFirstSoundDoesNotCount() {
        SilenceDetector sd = new SilenceDetector(10);
        sd.reset(rate);
        assertFalse(feed(sd, 30, 0, 0)); // e.g. midi played outside this mix
        assertFalse(feed(sd, 1, 3000, 0));
        assertFalse(feed(sd, 9, 0, 0));
    }

    @Test
    void pauseShorterThanTheLimitDoesNotEnd() {
        SilenceDetector sd = new SilenceDetector(10);
        sd.reset(rate);
        for (int i = 0; i < 5; i++) {
            assertFalse(feed(sd, 1, 3000, 0));
            assertFalse(feed(sd, 8, 0, 0));
        }
    }

    @Test
    void disabled() {
        SilenceDetector sd = new SilenceDetector(0);
        sd.reset(rate);
        feed(sd, 1, 3000, 0);
        assertFalse(feed(sd, 60, 0, 0));
    }
}
