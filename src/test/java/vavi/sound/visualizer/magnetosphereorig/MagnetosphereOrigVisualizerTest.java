/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphereorig;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import javax.imageio.ImageIO;

import com.sun.jna.Pointer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;


/**
 * MagnetosphereOrigVisualizerTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
@EnabledOnOs(OS.MAC)
class MagnetosphereOrigVisualizerTest {

    static Magnetosphere lib() {
        try {
            return Magnetosphere.getInstance();
        } catch (UnsatisfiedLinkError e) {
            assumeTrue(false, "no libMagnetosphereOrig.dylib: " + e.getMessage());
            return null;
        }
    }

    static long sum(int[] rgb) {
        long sum = 0;
        for (int p : rgb) sum += (p >> 16 & 0xff) + (p >> 8 & 0xff) + (p & 0xff);
        return sum;
    }

    /** a tone lands in its own bin, scaled as the app's vDSP does, on its own channel */
    @Test
    void analyzerFindsTheTone() {
        SpectrumAnalyzer a = new SpectrumAnalyzer();
        float amp = 0.01f;
        for (int i = 0; i < 2048; i++) a.push((float) Math.sin(2 * Math.PI * 64 * i / 1024.0) * amp, 0);
        byte[] s = new byte[2 * SpectrumAnalyzer.BINS];
        a.update(s, false);
        int peak = 0;
        for (int k = 0; k < SpectrumAnalyzer.BINS; k++) if ((s[k] & 0xff) > (s[peak] & 0xff)) peak = k;
        assertEquals(64, peak);
        // a hann window keeps a quarter of N: amp * N / 4 * SCALE
        assertEquals(amp * 1024 / 4 * SpectrumAnalyzer.SCALE, s[peak] & 0xff, 1.5);
        for (int k = 0; k < SpectrumAnalyzer.BINS; k++) assertEquals(0, s[SpectrumAnalyzer.BINS + k]);
        int before = s[peak] & 0xff;
        a.update(s, false); // nothing new: fades
        assertEquals((int) (before * 0.9f), s[peak] & 0xff, 1);
    }

    /** renders frames in an offscreen context into tmp/magnetosphereorig.png */
    @Test
    void render() throws Exception {
        Magnetosphere lib = lib();
        int w = 640, h = 400;
        try (OffscreenGL gl = new OffscreenGL(w, h)) {
            Pointer e = lib.magnetosphere_create(w, h);
            assertNotNull(e);
            try {
                lib.magnetosphere_setup_gl(e, false);
                byte[] spectrum = new byte[2 * Magnetosphere.BINS];
                for (int f = 0; f < 240; f++) {
                    double beat = Math.pow(Math.max(0, Math.sin(f / 60.0 * 4.5)), 4);
                    for (int k = 0; k < 255; k++) {
                        int v = (int) (k < 32 ? (140 + 115 * beat) * Math.exp(-k * 0.06) : 30 * Math.random());
                        spectrum[k] = spectrum[Magnetosphere.BINS + k] = (byte) Math.min(255, v);
                    }
                    lib.magnetosphere_update_spectrum(e, spectrum);
                    lib.magnetosphere_render_frame(e, true);
                }
                BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] rgb = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
                gl.read(rgb);
                new File("tmp").mkdirs();
                ImageIO.write(image, "png", new File("tmp/magnetosphereorig.png"));
                System.err.printf("mode %d, particles %d, gravities %d%n", lib.magnetosphere_get_mode(e),
                        lib.magnetosphere_get_particle_count(e), lib.magnetosphere_get_gravity_count(e));
                assertTrue(sum(rgb) > 0, "frame is black");
            } finally {
                lib.magnetosphere_destroy(e);
            }
        }
    }

    /** the component's own thread renders at its size, and a resize follows */
    @Test
    void component() throws Exception {
        lib();
        MagnetosphereOrigVisualizer v = new MagnetosphereOrigVisualizer();
        v.setSize(480, 300);
        v.start();
        try {
            for (int i = 0; i < 44100; i++) {
                float s = (float) Math.sin(2 * Math.PI * 100 * i / 44100.0) * 0.3f;
                v.push(s, s);
            }
            Thread.sleep(1000);
            BufferedImage f = v.getFrame();
            assertNotNull(f);
            assertEquals(480, f.getWidth());
            assertEquals(300, f.getHeight());

            v.setSize(3200, 1800); // past MAX_SIZE: scaled to 1920 on the long side
            Thread.sleep(500);
            f = v.getFrame();
            assertEquals(1920, f.getWidth());
            assertEquals(1080, f.getHeight());
            assertTrue(sum(((DataBufferInt) f.getRaster().getDataBuffer()).getData()) > 0, "frame is black");
        } finally {
            v.stop();
        }
    }

    /** asleep no frame is made and the last one stays, awake they come again */
    @Test
    void sleepStopsTheFrames() throws Exception {
        try {
            Magnetosphere.getInstance();
        } catch (UnsatisfiedLinkError e) {
            assumeTrue(false, "no library: " + e.getMessage());
        }
        MagnetosphereOrigVisualizer v = new MagnetosphereOrigVisualizer();
        v.setSize(320, 200);
        v.start();
        try {
            awaitOtherFrame(v, null);
            v.setSleeping(true);
            Thread.sleep(200); // one may have been under way
            BufferedImage last = v.getFrame();
            assertNotNull(last);
            Thread.sleep(300);
            assertSame(last, v.getFrame());
            v.setSleeping(false);
            awaitOtherFrame(v, last);
        } finally {
            v.stop();
        }
    }

    private static void awaitOtherFrame(MagnetosphereOrigVisualizer v, BufferedImage than) throws Exception {
        long end = System.nanoTime() + 10_000_000_000L;
        while (v.getFrame() == than) {
            assertTrue(System.nanoTime() < end, "no frame");
            Thread.sleep(1);
        }
    }

    /** what the keys set comes back in the next engine, whatever is in the globals by then */
    @Test
    void settingsComeBack() throws Exception {
        lib();
        assertNull(MagnetosphereOrigVisualizer.Settings.parse(null));
        assertNull(MagnetosphereOrigVisualizer.Settings.parse("1,NaN,525,false,true"));
        MagnetosphereOrigVisualizer v = new MagnetosphereOrigVisualizer();
        v.setSize(320, 200);
        // the engine's own at first
        v.start(new MagnetosphereOrigVisualizer.Settings(0, 0.5f, 525, false, true));
        v.setMode(3);
        for (char c : "++aaapc".toCharArray()) v.keyPressed(c);
        var expected = new MagnetosphereOrigVisualizer.Settings(3, 0.5f * 1.25f * 1.25f, 825, true, false);
        awaitSettings(v, expected);
        v.reset(); // a new song: no auto-cycle, the mode stays
        String saved = v.getSettings().toString();
        for (char c : "r--sssspcm".toCharArray()) v.keyPressed(c); // spoil the globals
        v.stop();
        assertEquals(125, v.getSettings().particles());
        assertEquals(4, v.getSettings().mode());

        v = new MagnetosphereOrigVisualizer();
        v.setSize(320, 200);
        v.start(MagnetosphereOrigVisualizer.Settings.parse(saved));
        try {
            awaitOtherFrame(v, null);
            var s = v.getSettings();
            assertEquals(expected.sensitivity(), s.sensitivity(), 1e-4);
            assertEquals(expected, new MagnetosphereOrigVisualizer.Settings(s.mode(), expected.sensitivity(), s.particles(), s.slowMo(), s.autoCycle()));
            // the particles followed here are the engine's: it makes them over the next frames
            long end = System.nanoTime() + 10_000_000_000L;
            while (Magnetosphere.getInstance().magnetosphere_get_particle_count(null) != 825) {
                assertTrue(System.nanoTime() < end, "particles " + Magnetosphere.getInstance().magnetosphere_get_particle_count(null));
                Thread.sleep(10);
            }
        } finally {
            v.stop();
        }
    }

    private static void awaitSettings(MagnetosphereOrigVisualizer v, MagnetosphereOrigVisualizer.Settings s) throws Exception {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!s.equals(v.getSettings())) {
            assertTrue(System.nanoTime() < end, "settings are " + v.getSettings());
            Thread.sleep(1);
        }
    }
}
