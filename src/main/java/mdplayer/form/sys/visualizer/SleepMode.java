/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.form.sys.visualizer;

import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import mdplayer.Audio;


/**
 * Puts a visualizer to sleep while there is nobody or nothing to draw for. Asleep it draws
 * nothing and leaves its last picture up.
 * <p>
 * It falls asleep {@link #STOP_DELAY} after the player stopped, and when the player goes behind
 * another application or its own window is minimized. It wakes up when a song starts, and when the
 * player comes to the front, or its own window is restored, while a song is playing; a paused song
 * counts as playing.
 * <p>
 * Which of the player's windows is the active one makes no difference: {@link
 * mdplayer.form.WindowGroup} brings them all to the front together. Doing so passes the activation
 * around between them, and so does every change from one to another, with no window active in
 * between; only when none has become active for {@link #SETTLE_DELAY} is the player behind.
 * <p>
 * Everything here happens on the event dispatch thread, but {@link #started} may be called from
 * any.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-18 nsano initial version <br>
 */
class SleepMode {

    /** how long after the player stopped a visualizer falls asleep [ms] */
    static final int STOP_DELAY = 20_000;

    /** how often the player is asked whether it is playing [ms] */
    private static final int POLL_INTERVAL = 1000;

    /** how long no window of the player has to be active for the player to be behind [ms] */
    static final int SETTLE_DELAY = 300;

    /** the property of {@link KeyboardFocusManager} holding the player's active window, or null */
    private static final String ACTIVE_WINDOW = "activeWindow";

    /** told true to stop drawing, false to draw again */
    private final Consumer<Boolean> sleeper;
    private final BooleanSupplier playing;
    /** [ms], only differences matter */
    private final LongSupplier clock;

    private final Timer poll = new Timer(POLL_INTERVAL, e -> poll());
    private final Timer settle = new Timer(SETTLE_DELAY, e -> hidden());

    /** any window of the player, dialogs too */
    private final PropertyChangeListener activeWindowListener = e -> activeChanged(e.getNewValue() != null);

    /** the window is minimized */
    private boolean iconified;

    /** between {@link #opened} and {@link #closed} */
    private boolean open;
    private boolean sleeping;
    /** asleep because the player stopped, so a song that turns out to be playing wakes it */
    private boolean byStop;
    /** when a song was last known to be playing, or this was opened */
    private long lastPlaying;

    /**
     * @param window the visualizer's
     * @param sleeper told true to stop drawing, false to draw again
     */
    SleepMode(Window window, Consumer<Boolean> sleeper) {
        this(sleeper, () -> Audio.getInstance().isRendering(), () -> System.nanoTime() / 1_000_000);
        window.addWindowListener(new WindowAdapter() {
            @Override public void windowIconified(WindowEvent e) { iconified(true); }
            @Override public void windowDeiconified(WindowEvent e) { iconified(false); }
        });
    }

    /** for tests */
    SleepMode(Consumer<Boolean> sleeper, BooleanSupplier playing, LongSupplier clock) {
        this.sleeper = sleeper;
        this.playing = playing;
        this.clock = clock;
        settle.setRepeats(false);
    }

    /** the visualizer was opened, and is drawing */
    void opened() {
        open = true;
        sleeping = false;
        byStop = false;
        iconified = false;
        lastPlaying = clock.getAsLong();
        poll.start();
        KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        kfm.removePropertyChangeListener(ACTIVE_WINDOW, activeWindowListener);
        kfm.addPropertyChangeListener(ACTIVE_WINDOW, activeWindowListener);
    }

    /** the visualizer is being closed; the sleeper is not called any more */
    void closed() {
        open = false;
        poll.stop();
        settle.stop();
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .removePropertyChangeListener(ACTIVE_WINDOW, activeWindowListener);
    }

    /** a song is about to play */
    void started() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::started);
            return;
        }
        // it may take a while to load, the delay is counted from here again
        lastPlaying = clock.getAsLong();
        wake();
    }

    /** @param active whether one of the player's windows is the active one now */
    void activeChanged(boolean active) {
        if (active) {
            settle.stop();
            if (!iconified) shown();
        } else if (open) {
            settle.restart();
        }
    }

    void iconified(boolean iconified) {
        this.iconified = iconified;
        if (iconified) hidden(); else shown();
    }

    private void shown() {
        if (playing.getAsBoolean()) {
            lastPlaying = clock.getAsLong();
            wake();
        }
    }

    private void hidden() {
        sleep(false);
    }

    void poll() {
        if (playing.getAsBoolean()) {
            lastPlaying = clock.getAsLong();
            // it took longer than the delay to load
            if (byStop) wake();
        } else if (clock.getAsLong() - lastPlaying >= STOP_DELAY) {
            sleep(true);
        }
    }

    boolean isSleeping() {
        return sleeping;
    }

    private void sleep(boolean byStop) {
        if (!open || sleeping) return;
        sleeping = true;
        this.byStop = byStop;
        sleeper.accept(true);
    }

    private void wake() {
        if (!open || !sleeping) return;
        sleeping = false;
        byStop = false;
        sleeper.accept(false);
    }
}
