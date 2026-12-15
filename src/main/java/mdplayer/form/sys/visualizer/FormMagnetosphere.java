/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.form.sys.visualizer;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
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
import vavi.sound.visualizer.magnetosphere.MagnetosphereVisualizer;
import vavi.sound.visualizer.magnetosphere.MusicVisualizer;


/**
 * The window of {@link MagnetosphereVisualizer}: feeds it the player's samples, and keeps its
 * place and size.
 * <p>
 * keys: p palette, m mode, n nebula, b burst, o orbs, up/down sensitivity, space pause, esc leaves
 * fullscreen, or closes when not in it. Leaving the native fullscreen goes through
 * {@code com.apple.eawt}, so it needs {@code --add-exports java.desktop/com.apple.eawt=ALL-UNNAMED}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
public class FormMagnetosphere extends JFrame {

    private static final Logger logger = System.getLogger(FormMagnetosphere.class.getName());

    /** the key its position and size are kept under in {@link Setting.Location} */
    static final String KEY = "vis.magnetosphere";

    final MagnetosphereVisualizer view = new MagnetosphereVisualizer();

    /** the window's bounds when it last was not fullscreen: what is remembered */
    private Rectangle normalBounds;
    /** takes the bounds once they stop changing: the fullscreen animation passes through others */
    private final Timer boundsSettle = new Timer(1000, e -> keepBounds());

    /** pauses the player as the main window does, set by {@link #open} */
    private Runnable pause;

    public FormMagnetosphere() {
        boundsSettle.setRepeats(false);

        this.setTitle("Magnetosphere");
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
                    case KeyEvent.VK_P -> view.cyclePalette();
                    case KeyEvent.VK_M -> view.cycleMode();
                    case KeyEvent.VK_N -> view.toggleNebula();
                    case KeyEvent.VK_B -> view.burstParticles();
                    case KeyEvent.VK_O -> view.randomizeOrbs();
                    case KeyEvent.VK_UP -> view.adjustSensitivity(1.25f);
                    case KeyEvent.VK_DOWN -> view.adjustSensitivity(0.8f);
                    case KeyEvent.VK_ESCAPE -> { if (isFullScreen()) toggleFullScreen(); else close(); }
                    default -> {}
                }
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

    /** macOS native fullscreen (the green button) gives the window the whole screen, menu bar too */
    boolean isFullScreen() {
        GraphicsConfiguration gc = getGraphicsConfiguration();
        return gc != null && getBounds().equals(gc.getBounds());
    }

    /** enters or leaves the macOS native fullscreen, as the green button does */
    void toggleFullScreen() {
        try {
            Class<?> c = Class.forName("com.apple.eawt.Application");
            Object app = c.getMethod("getApplication").invoke(null);
            c.getMethod("requestToggleFullScreen", Window.class).invoke(app, this);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "cannot leave fullscreen, add --add-exports java.desktop/com.apple.eawt=ALL-UNNAMED: " + e);
        }
    }

    /** where and how large this was when not fullscreen, for the next open */
    void remember(Setting.Location location) {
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
            MusicVisualizer.getInstance();
        } catch (UnsatisfiedLinkError e) {
            logger.log(Level.ERROR, e.getMessage(), e);
            JOptionPane.showMessageDialog(null, "libMusicVisualizer.dylib is not found.\n" +
                    "set -D" + MusicVisualizer.LIB_PROPERTY + "=/path/to/libMusicVisualizer.dylib",
                    "Magnetosphere", JOptionPane.ERROR_MESSAGE);
            return;
        }

        this.pause = pause;
        view.setPaused(audio.isPaused());
        view.reset();
        this.setTitle(title(audio));
        if (size != null) this.setSize(size); else this.pack();
        if (at != null) this.setLocation(at); else this.setLocationRelativeTo(null);
        normalBounds = getBounds();

        view.start();
        this.setVisible(true);
        view.requestFocusInWindow();
    }

    /** releases what {@link #open} took; does nothing when this is not open */
    public void close() {
        if (!view.isRunning()) return;
        boundsSettle.stop();
        keepBounds();
        remember(Setting.getInstance().getLocation());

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
        this.setTitle(title(audio));
    }

    private static String title(Audio audio) {
        return (audio.plugin != null && audio.plugin.playingFileName != null ? audio.plugin.playingFileName : "") + " - magnetosphere";
    }

    /** the {@link VisualizerProvider} registration; the window is made on the first open */
    public static class Provider implements VisualizerProvider {

        private FormMagnetosphere form;

        @Override public String id() { return "magnetosphere"; }
        @Override public String menuText() { return "Magnetosphere"; }
        @Override public String key() { return KEY; }

        @Override public void open(FormMain main) {
            if (form == null) form = new FormMagnetosphere();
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
