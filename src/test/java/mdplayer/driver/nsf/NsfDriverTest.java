/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.nsf;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;


/**
 * NsfDriverTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-13 nsano initial version <br>
 */
class NsfDriverTest {

    /** what the run was started with, for the tests after these */
    private String saved;

    @BeforeEach
    void setUp() {
        saved = System.clearProperty("mdplayer.nsf.driver");
    }

    @AfterEach
    void tearDown() {
        if (saved != null) {
            System.setProperty("mdplayer.nsf.driver", saved);
        } else {
            System.clearProperty("mdplayer.nsf.driver");
        }
    }

    @Test
    void testDefault() {
        assertInstanceOf(NsfMdDriver.class, NsfDriver.newInstance(null));
    }

    @Test
    void testDriver2() {
        System.setProperty("mdplayer.nsf.driver", "2");
        assertInstanceOf(NsfMdDriver2.class, NsfDriver.newInstance(null));
    }
}
