/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;

import mdplayer.Common;
import mdplayer.EmulatedPlugin;
import mdplayer.chips.ZxBeepChip;
import mdplayer.driver.BaseDriver;
import mdplayer.fmdsp.FmDspChipReader.Group;
import mdsound.instrument.ZxBeepInst;
import musicDriverInterface.MetaData;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * ZxBeepReaderTest.
 */
class ZxBeepReaderTest {

    private static BaseDriver driver(long counter) {
        BaseDriver driver = new BaseDriver(null) {
            @Override public void init(Common.EnmModel model, int latency, int waitTime, Object... args) {}
            @Override public void processOneFrame() {}
            @Override public MetaData retrieveMetaData(byte[] buf, Object... args) { return null; }
        };
        driver.counter = counter;
        return driver;
    }

    @Test
    @DisplayName("the row comes up at once in a song that follows another")
    void testNextSong() {
        EmulatedPlugin plugin = EmulatedPlugin.of(new ZxBeepInst());
        ZxBeepChip chip = plugin.chipRegister.chip(ZxBeepChip.class);
        BaseDriver last = driver(20L * Common.VGMProcSampleRate);
        BaseDriver next = driver(0);

        ZxBeepReader reader = new ZxBeepReader();
        reader.bind(plugin.chipRegister);
        reader.bind(() -> last);
        reader.reset(); // as the main form does it: before the next song is bound
        reader.bind(() -> next);

        for (int i = 0; i < 12; i++) { // a tenth of a second, at the source's 120 polls
            reader.poll();
            next.counter += Common.VGMProcSampleRate / 120;
            chip.flips[0]++;
        }
        assertTrue(reader.active(Group.SSG));
    }
}
