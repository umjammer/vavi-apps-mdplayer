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

    private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer();
    private final byte[] spectrum = new byte[2 * SpectrumAnalyzer.BINS];

    /** the context and the engine, made, used and freed on {@link #executor} only */
    private OffscreenGL gl;
    private Pointer engine;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> task;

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

    /**
     * Starts rendering; does nothing when it is running.
     *
     * @throws UnsatisfiedLinkError when the library is nowhere
     */
    public void start() {
        if (running) return;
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

    /** the last finished frame, or null before the first one */
    public BufferedImage getFrame() {
        return front;
    }

    /**
     * The plugin's own keys: m mode, h palette, a/s more/fewer particles, +/- sensitivity,
     * p slow-mo, c auto-cycle on song change, r reset, / or ? the help panel, i track info.
     */
    public void keyPressed(char key) {
        call((lib, e) -> lib.magnetosphere_key_pressed(e, (byte) key));
    }

    public void setMode(int mode) {
        call((lib, e) -> lib.magnetosphere_set_mode(e, mode));
    }

    /** runs a control on the render thread, where the context is current */
    private void call(BiConsumer<Magnetosphere, Pointer> c) {
        ScheduledExecutorService ex = executor;
        if (ex == null) return;
        ex.execute(() -> { if (engine != null) c.accept(Magnetosphere.getInstance(), engine); });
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
