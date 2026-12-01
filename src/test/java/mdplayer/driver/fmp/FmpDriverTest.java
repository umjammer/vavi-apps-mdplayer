/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fmp;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import mdplayer.lib.fmp.fmplayer98.FmDriverFmp;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * FmpDriverTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
class FmpDriverTest {

    /** what the run was started with, for the tests after these */
    private String saved;

    @BeforeEach
    void setUp() {
        saved = System.clearProperty("mdplayer.fmp.driver");
    }

    @AfterEach
    void tearDown() {
        if (saved != null) {
            System.setProperty("mdplayer.fmp.driver", saved);
        } else {
            System.clearProperty("mdplayer.fmp.driver");
        }
    }

    @Test
    void testDefault() {
        assertInstanceOf(FmpDriver.class, BaseFmpDriver.newInstance(null));
    }

    @Test
    void testDriver2() {
        System.setProperty("mdplayer.fmp.driver", "2");
        assertInstanceOf(FmpDriver2.class, BaseFmpDriver.newInstance(null));
    }

    /** a format 2 song: the 98fmplayer port read 8 bits of every 16 bit header pointer */
    @Test
    void testLoad() {
        byte[] data = new byte[0x120];
        int offset = 0x110; // past 0xff, so a truncated pointer misses the "FMC" tag
        data[0] = (byte) offset;
        data[1] = (byte) (offset >> 8);
        data[offset] = 'F';
        data[offset + 1] = 'M';
        data[offset + 2] = 'C';
        data[offset + 3] = 0x47;
        assertTrue(FmDriverFmp.fmp_load(new FmDriverFmp.DriverFmp(), data, data.length));
    }
}
