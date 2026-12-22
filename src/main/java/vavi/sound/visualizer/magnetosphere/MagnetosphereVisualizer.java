/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphere;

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
import javax.swing.JComponent;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;


/**
 * Draws Music.app's Magnetosphere from the samples {@link #push}ed to it.
 * <p>
 * A thread of its own makes the native renderer on {@link #start}, renders a frame at the
 * component's size {@link #FPS} times a second, and frees the renderer on {@link #stop}; the
 * component only paints the last finished frame. The library advances its scene by a fixed
 * 1/60 s a frame, so the frame rate is the speed. The render size keeps the component's shape but
 * goes no larger than {@link #MAX_SIZE}; the picture is scaled up from there.
 * <p>
 * The textures are looked for at {@code -Dvavi.sound.visualizer.magnetosphere.assets} when set,
 * else where the library looks itself ({@code $MV_ASSET_DIR}, then beside the dylib).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
public class MagnetosphereVisualizer extends JComponent {

    private static final Logger logger = System.getLogger(MagnetosphereVisualizer.class.getName());

    /** the system property naming the textures' folder */
    public static final String ASSETS_PROPERTY = "vavi.sound.visualizer.magnetosphere.assets";

    /** frames a second, which is also the scene's speed */
    public static final int FPS = 60;
    /** the render size is the component's, but no larger than this on its longer side */
    public static final int MAX_SIZE = 1920;

    /**
     * What the keys set and the music leaves alone. The palette and the sensitivity are not here:
     * the engine changes the one on beats and steers the other by the loudness.
     */
    public record Settings(int mode, boolean nebula) {

        /** {@code "mode,nebula"} */
        @Override
        public String toString() {
            return mode + "," + nebula;
        }

        /** the reverse of {@link #toString}, null for null or a text that is not one */
        public static Settings parse(String s) {
            if (s == null) return null;
            String[] a = s.split(",");
            if (a.length != 2) return null;
            try {
                int mode = Integer.parseInt(a[0].trim());
                return mode < 0 ? null : new Settings(mode, Boolean.parseBoolean(a[1].trim()));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer();
    private final float[] spectrum = new float[SpectrumAnalyzer.BINS];

    /** the native renderer, made, used and freed on {@link #executor} only */
    private Pointer handle;
    private Memory pixels;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> task;
    /** the nebula switch, which the library does not tell; on {@link #executor} only */
    private boolean nebula;
    /** written on {@link #executor} after each control */
    private volatile Settings settings;

    /** the last finished frame, swapped with {@link #back} */
    private volatile BufferedImage front;
    private BufferedImage back;

    private volatile boolean paused;
    private volatile boolean running;

    /** told when the renderer could not be made: no Metal device, or no textures */
    private Runnable onFailure;

    public MagnetosphereVisualizer() {
        setPreferredSize(new Dimension(800, 500));
        setFocusable(true);
    }

    /** called on the render thread when {@link #start} could not make the renderer */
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
        MusicVisualizer lib = MusicVisualizer.getInstance();
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "magnetosphere");
            t.setDaemon(true);
            return t;
        });
        executor.execute(() -> {
            handle = lib.mv_create_with_assets(System.getProperty(ASSETS_PROPERTY));
            if (handle == null) {
                logger.log(Level.ERROR, "mv_create failed: no Metal device or Magnetosphere assets");
                if (onFailure != null) onFailure.run();
                return;
            }
            nebula = true; // a new renderer's
            if (initial != null) {
                lib.mv_set_mode(handle, initial.mode());
                if (!initial.nebula()) toggleNebula(lib, handle);
            }
            settings = new Settings(lib.mv_get_mode(handle), nebula);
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

    /** stops rendering and frees the renderer; does nothing when it is not running */
    public void stop() {
        if (!running) return;
        running = false;

        task.cancel(false);
        executor.execute(() -> {
            if (handle != null) {
                MusicVisualizer.getInstance().mv_destroy(handle);
                handle = null;
            }
            pixels = null;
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
    public void push(float sample) {
        analyzer.push(sample);
    }

    /** while paused the picture calms down as if the music had stopped */
    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    /** forgets the samples so far, as a new song starts */
    public void reset() {
        analyzer.reset();
    }

    /** the settings as they are now, or as they last were when stopped; null before the first start */
    public Settings getSettings() {
        return settings;
    }

    /** the last finished frame, or null before the first one */
    public BufferedImage getFrame() {
        return front;
    }

    public void cyclePalette() { call(MusicVisualizer::mv_cycle_palette); }
    public void cycleMode() { call(MusicVisualizer::mv_cycle_mode); }
    public void setMode(int mode) { call((lib, h) -> lib.mv_set_mode(h, mode)); }
    public void toggleNebula() { call(this::toggleNebula); }
    public void burstParticles() { call(MusicVisualizer::mv_burst_particles); }
    public void randomizeOrbs() { call(MusicVisualizer::mv_randomize_orbs); }
    /** multiplies the sensitivity by {@code factor} */
    public void adjustSensitivity(float factor) { call((lib, h) -> lib.mv_adjust_sensitivity(h, factor)); }

    /** runs a control on the render thread, where the handle lives */
    private void call(java.util.function.BiConsumer<MusicVisualizer, Pointer> c) {
        ScheduledExecutorService ex = executor;
        if (ex == null) return;
        ex.execute(() -> {
            if (handle == null) return;
            MusicVisualizer lib = MusicVisualizer.getInstance();
            c.accept(lib, handle);
            settings = new Settings(lib.mv_get_mode(handle), nebula);
        });
    }

    private void toggleNebula(MusicVisualizer lib, Pointer handle) {
        lib.mv_toggle_nebula(handle);
        nebula = !nebula;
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

    /** on the render thread: makes the spectrum, renders, hands the image to paint */
    private void frame() {
        try {
            if (handle == null) return;
            int vw = getWidth(), vh = getHeight();
            if (vw <= 0 || vh <= 0) return;
            // one scale for both directions, or painting stretches it out of shape
            double scale = Math.min(1, (double) MAX_SIZE / Math.max(vw, vh));
            int w = Math.max(1, (int) Math.round(vw * scale));
            int h = Math.max(1, (int) Math.round(vh * scale));

            analyzer.update(spectrum, paused);

            long bytes = (long) w * h * 4;
            if (pixels == null || pixels.size() != bytes) pixels = new Memory(bytes);
            if (MusicVisualizer.getInstance().mv_render_rgba(handle, pixels, w, h, spectrum, spectrum.length) == 0) return;

            BufferedImage image = back;
            if (image == null || image.getWidth() != w || image.getHeight() != h) {
                image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            }
            int[] dst = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            byte[] src = pixels.getByteArray(0, (int) bytes);
            for (int i = 0, j = 0; i < dst.length; i++, j += 4) {
                dst[i] = (src[j] & 0xff) << 16 | (src[j + 1] & 0xff) << 8 | (src[j + 2] & 0xff);
            }
            back = front;
            front = image;
            repaint();
        } catch (Throwable t) {
            // an exception would cancel the schedule for good
            logger.log(Level.ERROR, t.getMessage(), t);
        }
    }
}
