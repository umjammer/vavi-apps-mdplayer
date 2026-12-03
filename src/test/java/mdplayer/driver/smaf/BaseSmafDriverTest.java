/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.smaf;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;


/**
 * BaseSmafDriverTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
class BaseSmafDriverTest {

    /** what the run was started with, for the tests after these */
    private String saved;

    @BeforeEach
    void setUp() {
        saved = System.clearProperty(BaseSmafDriver.DRIVER_KEY);
    }

    @AfterEach
    void tearDown() {
        if (saved != null) {
            System.setProperty(BaseSmafDriver.DRIVER_KEY, saved);
        } else {
            System.clearProperty(BaseSmafDriver.DRIVER_KEY);
        }
    }

    @Test
    void testDefault() {
        assertInstanceOf(SmafDriver2.class, BaseSmafDriver.newInstance(null));
    }

    @Test
    void testDriver1() {
        System.setProperty(BaseSmafDriver.DRIVER_KEY, "1");
        assertInstanceOf(SmafDriver.class, BaseSmafDriver.newInstance(null));
    }
}
