/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * VsuReaderTest.
 */
class VsuReaderTest {

    static final int CLOCK = 5_000_000;

    @Test
    void testFrequencyOf() {
        assertEquals(CLOCK / 32.0, VsuReader.frequencyOf(2047, CLOCK), 1e-9);
        assertEquals(CLOCK / 64.0, VsuReader.frequencyOf(2046, CLOCK), 1e-9);
    }

    @Test
    void testNote() {
        // 5000000 / 32 / 440 = 355.1, so freq 2048 - 355 is A4
        assertEquals(57, Notes.noteOf(VsuReader.frequencyOf(2048 - 355, CLOCK)));
    }
}
