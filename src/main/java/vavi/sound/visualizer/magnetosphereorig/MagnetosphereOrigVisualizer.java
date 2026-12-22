/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphereorig;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import javax.swing.JComponent;

import com.sun.jna.Pointer;


/**
 * Draws the 2007 iTunes plugin Magnetosphere from the samples {@link #push}ed to it.
 * <p>
 * A thread of its own makes an {@link OffscreenGL} context and the engine on {@link #start},
 * renders a frame at the component's size {@link #FPS} times a second, and frees both on
 * {@link #stop}; the component only paints the last finished frame. The engine times its scene by
 * the clock, as the plugin did. The render size keeps the component's shape but goes no larger
 * than {@link #MAX_SIZE}; the picture is scaled up from there.
 * <p>
 * The engine lives in the library's globals: one of these runs at a time.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public class MagnetosphereOrigVisualizer extends JComponent {

    private static final Logger logger = System.getLogger(MagnetosphereOrigVisualizer.class.getName());

    /** frames a second; the plugin's own limiter allowed about 60 */
    public static final int FPS = 60;
    /** the render size is the component's, but no larger than this on its longer side */
    public static final int MAX_SIZE = 1920;

    /**
     * What the keys set and the music leaves alone. The palette is not here: the engine changes
     * it on beats.
     *
     * @param sensitivity the engine's sound multiplier
     * @param particles the particles aimed at
     * @param autoCycle whether a new song brings the next mode
     */
    public record Settings(int mode, float sensitivity, int particles, boolean slowMo, boolean autoCycle) {

        /** the record's values in order, comma separated */
        @Override
        public String toString() {
            return mode + "," + sensitivity + "," + particles + "," + slowMo + "," + autoCycle;
        }

        /** the reverse of {@link #toString}, null for null or a text that is not one */
        public static Settings parse(String s) {
            if (s == null) return null;
            String[] a = s.split(",");
            if (a.length != 5) return null;
            try {
                Settings r = new Settings(Integer.parseInt(a[0].trim()), Float.parseFloat(a[1].trim()),
                        Integer.parseInt(a[2].trim()), Boolean.parseBoolean(a[3].trim()), Boolean.parseBoolean(a[4].trim()));
                return r.mode < 0 || !(r.sensitivity > 0) || Float.isInfinite(r.sensitivity) ? null : r;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** the engine's particles at first and after r, a step of a/s, and the most it takes */
    private static final int PARTICLES = 525, PARTICLES_STEP = 100, PARTICLES_MAX = 5000;
    /** a step of +/- */
    private static final float SENSITIVITY_STEP = 1.25f;

    // What the library does not tell, followed key by key. Static as the engine's globals are:
    // they outlive an engine.
    private static int particles = PARTICLES;
    private static boolean autoCycle = true;

    private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer();
    private final byte[] spectrum = new byte[2 * SpectrumAnalyzer.BINS];

    /** the context and the engine, made, used and freed on {@link #executor} only */
    private OffscreenGL gl;
    private Pointer engine;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> task;
    /** written on {@link #executor} after each control */
    private volatile Settings settings;

    /** the last finished frame, swapped with {@link #back} */
    private volatile BufferedImage front;
    private BufferedImage back;

    private volatile boolean paused;
    private volatile boolean running;

    /** told when there is no OpenGL context to be had */
    private Runnable onFailure;

    public MagnetosphereOrigVisualizer() {
        setPreferredSize(new Dimension(Magnetosphere.DEFAULT_WIDTH * 2 / 3, Magnetosphere.DEFAULT_HEIGHT * 2 / 3));
        setFocusable(true);
    }

    /** called on the render thread when {@link #start} could not make the context */
    public void setOnFailure(Runnable onFailure) {
        this.onFailure = onFailure;
    }

    /** {@link #start(Settings)} with the engine's own settings */
    public void start() {
        start(null);
    }

    /**
     * Starts rendering; does nothing when it is running.
     *
     * @param initial what {@link #getSettings} gave before, null for the engine's own
     * @throws UnsatisfiedLinkError when the library is nowhere
     */
    public void start(Settings initial) {
        if (running) return;
        settings = initial;
        Magnetosphere lib = Magnetosphere.getInstance();
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "magnetosphere-orig");
            t.setDaemon(true);
            return t;
        });
        executor.execute(() -> {
            try {
                Dimension size = renderSize();
                if (size == null) size = new Dimension(Magnetosphere.DEFAULT_WIDTH, Magnetosphere.DEFAULT_HEIGHT);
                gl = new OffscreenGL(size.width, size.height);
                engine = lib.magnetosphere_create(size.width, size.height);
                lib.magnetosphere_setup_gl(engine, false);
                if (initial != null) restore(lib, engine, initial);
                settings = current(lib, engine);
            } catch (Throwable t) {
                logger.log(Level.ERROR, "no OpenGL context: " + t.getMessage(), t);
                if (gl != null) gl.close();
                gl = null;
                if (onFailure != null) onFailure.run();
            }
        });
        schedule();
    }

    private void schedule() {
        task = executor.scheduleAtFixedRate(this::frame, 0, 1_000_000 / FPS, TimeUnit.MICROSECONDS);
    }

    /**
     * Stops or resumes making frames, between {@link #start} and {@link #stop}. Asleep the
     * renderer is kept and the last frame stays up.
     */
    public void setSleeping(boolean sleeping) {
        if (!running || sleeping == task.isCancelled()) return;
        if (sleeping) task.cancel(false); else schedule();
    }

    /** stops rendering and frees the engine; does nothing when it is not running */
    public void stop() {
        if (!running) return;
        running = false;

        task.cancel(false);
        executor.execute(() -> {
            if (engine != null) {
                // with the context current: it deletes its textures and lists
                Magnetosphere.getInstance().magnetosphere_destroy(engine);
                engine = null;
            }
            if (gl != null) {
                gl.close();
                gl = null;
            }
        });
        executor.shutdown();
        try {
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) logger.log(Level.WARNING, "render thread did not stop");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor = null;
        front = null;
        back = null;
        repaint();
    }

    public boolean isRunning() {
        return running;
    }

    /** one rendered sample */
    public void push(short left, short right) {
        analyzer.push(left, right);
    }

    /** one sample in [-1..1] */
    public void push(float left, float right) {
        analyzer.push(left, right);
    }

    /** while paused the picture calms down as if the music had stopped */
    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    /** forgets the samples so far and tells the engine, as a new song starts */
    public void reset() {
        analyzer.reset();
        call(Magnetosphere::magnetosphere_track_changed);
    }

    /** the settings as they are now, or as they last were when stopped; null before the first start */
    public Settings getSettings() {
        return settings;
    }

    /** the last finished frame, or null before the first one */
    public BufferedImage getFrame() {
        return front;
    }

    /**
     * The plugin's own keys: m mode, h palette, a/s more/fewer particles, +/- sensitivity,
     * p slow-mo, c auto-cycle on song change, r reset, / or ? the help panel, i track info.
     */
    public void keyPressed(char key) {
        call((lib, e) -> press(lib, e, key));
    }

    public void setMode(int mode) {
        call((lib, e) -> lib.magnetosphere_set_mode(e, mode));
    }

    /** runs a control on the render thread, where the context is current */
    private void call(BiConsumer<Magnetosphere, Pointer> c) {
        ScheduledExecutorService ex = executor;
        if (ex == null) return;
        ex.execute(() -> {
            if (engine == null) return;
            Magnetosphere lib = Magnetosphere.getInstance();
            c.accept(lib, engine);
            settings = current(lib, engine);
        });
    }

    /** sends a key, following what it does to the values the library does not tell */
    private static void press(Magnetosphere lib, Pointer engine, char key) {
        lib.magnetosphere_key_pressed(engine, (byte) key);
        switch (key) {
            case 'a' -> particles = Math.min(particles + PARTICLES_STEP, PARTICLES_MAX);
            case 's' -> { if (particles > PARTICLES_STEP) particles -= PARTICLES_STEP; }
            case 'r' -> particles = PARTICLES;
            case 'c' -> autoCycle = !autoCycle;
            default -> {}
        }
    }

    private static Settings current(Magnetosphere lib, Pointer engine) {
        return new Settings(lib.magnetosphere_get_mode(engine), lib.magnetosphere_get_sound_multi(engine),
                particles, Magnetosphere.isSlowMo(), autoCycle);
    }

    /** brings the engine, whatever an earlier one left in the globals, to {@code s} by its keys */
    private static void restore(Magnetosphere lib, Pointer engine, Settings s) {
        lib.magnetosphere_set_mode(engine, s.mode());
        if (Magnetosphere.isSlowMo() != s.slowMo()) press(lib, engine, 'p');
        if (autoCycle != s.autoCycle()) press(lib, engine, 'c');
        long steps = Math.round(Math.log(s.sensitivity() / lib.magnetosphere_get_sound_multi(engine)) / Math.log(SENSITIVITY_STEP));
        for (long i = Math.min(Math.abs(steps), 100); i > 0; i--) press(lib, engine, steps > 0 ? '+' : '-');
        int target = Math.clamp(s.particles(), 0, PARTICLES_MAX);
        while (target - particles > PARTICLES_STEP / 2) press(lib, engine, 'a');
        while (particles - target > PARTICLES_STEP / 2 && particles > PARTICLES_STEP) press(lib, engine, 's');
    }

    @Override
    protected void paintComponent(Graphics g) {
        BufferedImage image = front;
        if (image != null) {
            g.drawImage(image, 0, 0, getWidth(), getHeight(), null);
        } else {
            g.setColor(Color.black);
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }

    /** the component's size scaled down to {@link #MAX_SIZE}, null when it has none */
    private Dimension renderSize() {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return null;
        // one scale for both directions, or painting stretches it out of shape
        double scale = Math.min(1, (double) MAX_SIZE / Math.max(vw, vh));
        return new Dimension(Math.max(1, (int) Math.round(vw * scale)), Math.max(1, (int) Math.round(vh * scale)));
    }

    /** on the render thread: makes the spectrum, renders, hands the image to paint */
    private void frame() {
        try {
            if (engine == null) return;
            Dimension size = renderSize();
            if (size == null) return;
            int w = size.width, h = size.height;
            Magnetosphere lib = Magnetosphere.getInstance();
            if (w != gl.getWidth() || h != gl.getHeight()) {
                gl.resize(w, h);
                lib.magnetosphere_resize(engine, w, h, false);
            }

            analyzer.update(spectrum, paused);
            lib.magnetosphere_update_spectrum(engine, spectrum);
            // the plugin's limiter sleeps the thread; the schedule paces it here
            lib.magnetosphere_render_frame(engine, true);

            BufferedImage image = back;
            if (image == null || image.getWidth() != w || image.getHeight() != h) {
                image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            }
            gl.read(((DataBufferInt) image.getRaster().getDataBuffer()).getData());
            back = front;
            front = image;
            repaint();
        } catch (Throwable t) {
            // an exception would cancel the schedule for good
            logger.log(Level.ERROR, t.getMessage(), t);
        }
    }
}
