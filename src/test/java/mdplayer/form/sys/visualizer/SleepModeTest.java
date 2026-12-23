/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.form.sys.visualizer;

import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * When {@link SleepMode} sleeps and wakes, without a window or a player.
 */
class SleepModeTest {

    private long now;
    private boolean playing;
    private final List<Boolean> calls = new ArrayList<>();
    private final SleepMode mode = new SleepMode(calls::add, () -> playing, () -> now);

    @BeforeEach
    void setup() {
        mode.opened();
    }

    @AfterEach
    void teardown() {
        mode.closed();
    }

    private void pollAfter(long ms) {
        now += ms;
        mode.poll();
    }

    private void start() throws Exception {
        mode.started(); // not on the EDT, as the player may call it
        SwingUtilities.invokeAndWait(() -> {});
    }

    @Test
    void sleepsAfterStop() {
        playing = true;
        pollAfter(60_000);
        playing = false;
        pollAfter(SleepMode.STOP_DELAY - 1);
        assertFalse(mode.isSleeping());
        pollAfter(1);
        assertTrue(mode.isSleeping());
        pollAfter(1000);
        assertEquals(List.of(true), calls);
    }

    /** on the EDT, as the focus manager tells it */
    private void active(boolean... states) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (boolean state : states) mode.activeChanged(state);
        });
    }

    private void settle() throws Exception {
        Thread.sleep(SleepMode.SETTLE_DELAY + 200);
        SwingUtilities.invokeAndWait(() -> {});
    }

    @Test
    void sleepsBehindAndWakesInFrontOnlyWhilePlaying() throws Exception {
        playing = true;
        active(false);
        settle();
        assertTrue(mode.isSleeping());
        pollAfter(1000); // playing on does not wake one that is behind
        assertTrue(mode.isSleeping());
        active(true);
        assertFalse(mode.isSleeping());

        active(false);
        settle();
        playing = false;
        active(true);
        assertTrue(mode.isSleeping());
    }

    /** raising the windows together passes the activation around, which is not going behind */
    @Test
    void activationPassedAroundIsIgnored() throws Exception {
        playing = true;
        active(false, true, false, true, false, true);
        settle();
        assertEquals(List.of(), calls);

        // coming up from behind wakes it once, and it stays awake
        active(false);
        settle();
        active(true, false, true, false, true);
        settle();
        assertEquals(List.of(true, false), calls);
    }

    @Test
    void minimizedSleepsUntilRestored() throws Exception {
        playing = true;
        mode.iconified(true);
        active(false, true); // another window of the player takes over
        assertTrue(mode.isSleeping());
        mode.iconified(false);
        assertFalse(mode.isSleeping());
    }

    @Test
    void songStartWakes() throws Exception {
        pollAfter(SleepMode.STOP_DELAY);
        assertTrue(mode.isSleeping());
        start();
        assertFalse(mode.isSleeping());
        // the whole delay again from the start
        pollAfter(SleepMode.STOP_DELAY - 1);
        assertFalse(mode.isSleeping());
    }

    /** the play list going on to the next song */
    @Test
    void songStartOutOfSightDoesNotWake() throws Exception {
        playing = true;
        active(false);
        settle();
        playing = false;
        start();
        playing = true;
        pollAfter(1000);
        assertEquals(List.of(true), calls);
        active(true);
        assertFalse(mode.isSleeping());

        mode.iconified(true);
        start();
        pollAfter(1000);
        assertTrue(mode.isSleeping());
        mode.iconified(false);
        assertFalse(mode.isSleeping());
    }

    /** asleep since the player stopped, then sent behind: a song does not wake it there either */
    @Test
    void stoppedThenBehindStaysAsleep() throws Exception {
        pollAfter(SleepMode.STOP_DELAY);
        active(false);
        settle();
        start();
        playing = true;
        pollAfter(1000);
        assertEquals(List.of(true), calls);
    }

    @Test
    void comingToFrontWhileLoadingWakesOncePlaying() throws Exception {
        active(false);
        settle();
        start();
        active(true);
        assertTrue(mode.isSleeping());
        playing = true;
        pollAfter(1000);
        assertFalse(mode.isSleeping());
    }

    @Test
    void songSlowToLoadWakes() throws Exception {
        start();
        pollAfter(SleepMode.STOP_DELAY);
        assertTrue(mode.isSleeping());
        playing = true;
        pollAfter(1000);
        assertFalse(mode.isSleeping());
    }

    @Test
    void closedIsLeftAlone() throws Exception {
        playing = true;
        mode.closed();
        active(false);
        settle();
        start();
        assertEquals(List.of(), calls);
    }
}
