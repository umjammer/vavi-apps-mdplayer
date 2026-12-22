/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.form.sys.visualizer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import mdplayer.Audio;
import mdplayer.Setting;
import mdplayer.form.VisualizerProvider;
import mdplayer.form.sys.FormMain;
import vavi.sound.visualizer.magnetosphereorig.Magnetosphere;
import vavi.sound.visualizer.magnetosphereorig.MagnetosphereOrigVisualizer;


/**
 * The window of {@link MagnetosphereOrigVisualizer}: feeds it the player's samples, and keeps its
 * place, size and settings.
 * <p>
 * keys: the plugin's own (m mode, h palette, a/s particles, +/- sensitivity, p slow-mo,
 * c auto-cycle, r reset, / help, i track info), space pause, esc leaves fullscreen, or closes when
 * not in it.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public class FormMagnetosphereOrig extends JFrame {

    private static final Logger logger = System.getLogger(FormMagnetosphereOrig.class.getName());

    /** the key its position and size are kept under in {@link Setting.Location} */
    static final String KEY = "vis.magnetosphereorig";

    /** the keys the plugin itself takes */
    private static final String PLUGIN_KEYS = "mhcaspri/?+=-";

    final MagnetosphereOrigVisualizer view = new MagnetosphereOrigVisualizer();

    /** the window's bounds when it last was not fullscreen: what is remembered */
    private Rectangle normalBounds;
    /** takes the bounds once they stop changing: the fullscreen animation passes through others */
    private final Timer boundsSettle = new Timer(1000, e -> keepBounds());

    private final SleepMode sleepMode = new SleepMode(this, view::setSleeping);

    /** pauses the player as the main window does, set by {@link #open} */
    private Runnable pause;

    public FormMagnetosphereOrig() {
        boundsSettle.setRepeats(false);

        this.setTitle("Magnetosphere 2007");
        this.setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        this.setLayout(new BorderLayout());
        this.add(view, BorderLayout.CENTER);
        this.pack();

        view.setOnFailure(() -> SwingUtilities.invokeLater(this::close));

        KeyAdapter keys = new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_SPACE -> { if (pause != null) pause.run(); }
                    case KeyEvent.VK_ESCAPE -> { if (isFullScreen()) toggleFullScreen(); else close(); }
                    default -> {}
                }
            }

            @Override
            public void keyTyped(KeyEvent e) {
                char c = Character.toLowerCase(e.getKeyChar());
                if (!e.isMetaDown() && PLUGIN_KEYS.indexOf(c) >= 0) view.keyPressed(c);
            }
        };
        this.addKeyListener(keys);
        view.addKeyListener(keys);
        this.addComponentListener(new ComponentAdapter() {
            @Override public void componentMoved(ComponentEvent e) { boundsSettle.restart(); }
            @Override public void componentResized(ComponentEvent e) { boundsSettle.restart(); }
        });
        this.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });
    }

    /** the bounds to remember: fullscreen ones are the screen's, not the window's */
    private void keepBounds() {
        if (isShowing() && !isFullScreen()) normalBounds = getBounds();
    }

    boolean isFullScreen() {
        return MacFullScreen.isFullScreen(this);
    }

    void toggleFullScreen() {
        MacFullScreen.toggle(this);
    }

    /** the settings, and where and how large this was when not fullscreen, for the next open */
    void remember(Setting.Location location) {
        if (view.getSettings() != null) location.getViewParams().put(KEY, view.getSettings().toString());
        if (normalBounds == null) return;
        location.setPos(KEY, 0, normalBounds.getLocation());
        location.setSize(KEY, normalBounds.getSize());
    }

    boolean isOpen() {
        return view.isRunning();
    }

    /**
     * @param at where to put the window, null to centre it
     * @param size how large to make it, null for the default
     */
    public void open(Audio audio, Runnable pause, Point at, Dimension size) {
        if (view.isRunning()) {
            this.toFront();
            this.requestFocus();
            return;
        }
        try {
            Magnetosphere.getInstance();
        } catch (UnsatisfiedLinkError e) {
            logger.log(Level.ERROR, e.getMessage(), e);
            JOptionPane.showMessageDialog(null, "libMagnetosphereOrig.dylib is not found.\n" +
                    "set -D" + Magnetosphere.LIB_PROPERTY + "=/path/to/libMagnetosphereOrig.dylib",
                    "Magnetosphere 2007", JOptionPane.ERROR_MESSAGE);
            return;
        }

        this.pause = pause;
        view.setPaused(audio.isPaused());
        view.reset();
        this.setTitle(title(audio));
        if (size != null) this.setSize(size); else this.pack();
        if (at != null) this.setLocation(at); else this.setLocationRelativeTo(null);
        normalBounds = getBounds();

        view.start(MagnetosphereOrigVisualizer.Settings.parse(Setting.getInstance().getLocation().getViewParams().get(KEY)));
        sleepMode.opened();
        this.setVisible(true);
        view.requestFocusInWindow();
    }

    /** releases what {@link #open} took; does nothing when this is not open */
    public void close() {
        if (!view.isRunning()) return;
        boundsSettle.stop();
        keepBounds();
        remember(Setting.getInstance().getLocation());

        sleepMode.closed();
        view.stop();
        this.setVisible(false);
        this.dispose();
    }

    public void pause(Audio audio) {
        view.setPaused(audio.isPaused());
    }

    public void start(Audio audio) {
        if (!view.isRunning()) return;
        view.reset();
        sleepMode.started();
        this.setTitle(title(audio));
    }

    private static String title(Audio audio) {
        return (audio.plugin != null && audio.plugin.playingFileName != null ? audio.plugin.playingFileName : "") + " - magnetosphere 2007";
    }

    /** the {@link VisualizerProvider} registration; the window is made on the first open */
    public static class Provider implements VisualizerProvider {

        private FormMagnetosphereOrig form;

        @Override public String id() { return "magnetosphereorig"; }
        @Override public String menuText() { return "Magnetosphere 2007"; }
        @Override public String key() { return KEY; }

        @Override public void open(FormMain main) {
            if (form == null) form = new FormMagnetosphereOrig();
            Dimension size = Setting.getInstance().getLocation().size(key());
            form.open(Audio.getInstance(), main::pause, savedLocation(), size);
        }

        @Override public void remember(Setting.Location location) {
            boolean open = form != null && form.isOpen();
            location.setOpen(key(), 0, open);
            if (open) form.remember(location);
        }

        @Override public void close() { if (form != null) form.close(); }
        @Override public Window window() { return form != null && form.isOpen() ? form : null; }
        @Override public void start(Audio audio) { if (form != null) form.start(audio); }
        @Override public void pause(Audio audio) { if (form != null) form.pause(audio); }
        @Override public void push(short left, short right) { if (form != null && form.isOpen()) form.view.push(left, right); }
    }
}
