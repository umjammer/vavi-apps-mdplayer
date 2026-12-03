/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.sid;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;


/**
 * SidDriverTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-13 nsano initial version <br>
 */
class SidDriverTest {

    /** what the run was started with, for the tests after these */
    private String saved;

    @BeforeEach
    void setUp() {
        saved = System.clearProperty("mdplayer.sid.driver");
    }

    @AfterEach
    void tearDown() {
        if (saved != null) {
            System.setProperty("mdplayer.sid.driver", saved);
        } else {
            System.clearProperty("mdplayer.sid.driver");
        }
    }

    @Test
    void testDefault() {
        assertInstanceOf(SidMdDriver.class, SidDriver.newInstance(null));
    }

    @Test
    void testDriver2() {
        System.setProperty("mdplayer.sid.driver", "2");
        assertInstanceOf(SidMdDriver2.class, SidDriver.newInstance(null));
    }
}
