/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphere;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

import com.sun.jna.Memory;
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
 * MagnetosphereVisualizerTest.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
@EnabledOnOs(OS.MAC)
class MagnetosphereVisualizerTest {

    @Test
    void fftFindsTheTone() {
        int n = 1024;
        float[] re = new float[n], im = new float[n];
        for (int i = 0; i < n; i++) re[i] = (float) Math.sin(2 * Math.PI * 64 * i / n);
        SpectrumAnalyzer.fft(re, im);
        int peak = 0;
        double max = 0;
        for (int k = 0; k < n / 2; k++) {
            double m = re[k] * re[k] + im[k] * im[k];
            if (m > max) { max = m; peak = k; }
        }
        assertEquals(64, peak);
    }

    /** a tone in the middle of the band lights the bins around it */
    @Test
    void analyzerFindsTheTone() {
        SpectrumAnalyzer a = new SpectrumAnalyzer();
        for (int i = 0; i < 2048; i++) a.push((float) Math.sin(2 * Math.PI * 64 * i / 1024.0) * 0.5f);
        float[] s = new float[SpectrumAnalyzer.BINS];
        a.update(s, false);
        int peak = 0;
        for (int k = 0; k < s.length; k++) if (s[k] > s[peak]) peak = k;
        assertEquals(32, peak); // fft bin 64, two a bin
        float before = s[peak];
        a.update(s, false); // nothing new: fades
        assertEquals(before * 0.9f, s[peak], 1e-3);
    }

    /** renders frames through JNA into tmp/magnetosphere.png */
    @Test
    void render() throws Exception {
        MusicVisualizer lib;
        try {
            lib = MusicVisualizer.getInstance();
        } catch (UnsatisfiedLinkError e) {
            assumeTrue(false, "no libMusicVisualizer.dylib: " + e.getMessage());
            return;
        }
        Pointer h = lib.mv_create_with_assets(System.getProperty(MagnetosphereVisualizer.ASSETS_PROPERTY));
        assertNotNull(h);
        try {
            int w = 640, hh = 400;
            Memory px = new Memory((long) w * hh * 4);
            float[] spectrum = new float[256];
            for (int f = 0; f < 240; f++) {
                for (int k = 0; k < 256; k++) {
                    spectrum[k] = (float) (k < 32 ? 200 * Math.abs(Math.sin(f * 0.2 + k * 0.1)) : 60 * Math.random());
                }
                assertEquals(1, lib.mv_render_rgba(h, px, w, hh, spectrum, spectrum.length));
            }
            BufferedImage image = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
            byte[] b = px.getByteArray(0, w * hh * 4);
            long sum = 0;
            for (int i = 0; i < w * hh; i++) {
                int r = b[i * 4] & 0xff, g = b[i * 4 + 1] & 0xff, bl = b[i * 4 + 2] & 0xff;
                image.setRGB(i % w, i / w, r << 16 | g << 8 | bl);
                sum += r + g + bl;
            }
            new File("tmp").mkdirs();
            ImageIO.write(image, "png", new File("tmp/magnetosphere.png"));
            assertTrue(sum > 0, "frame is black");
        } finally {
            lib.mv_destroy(h);
        }
    }

    /** asleep no frame is made and the last one stays, awake they come again */
    @Test
    void sleepStopsTheFrames() throws Exception {
        try {
            MusicVisualizer.getInstance();
        } catch (UnsatisfiedLinkError e) {
            assumeTrue(false, "no library: " + e.getMessage());
        }
        MagnetosphereVisualizer v = new MagnetosphereVisualizer();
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

    private static void awaitOtherFrame(MagnetosphereVisualizer v, BufferedImage than) throws Exception {
        long end = System.nanoTime() + 10_000_000_000L;
        while (v.getFrame() == than) {
            assertTrue(System.nanoTime() < end, "no frame");
            Thread.sleep(1);
        }
    }

    /** what the keys set comes back in the next renderer, through the text it is saved as */
    @Test
    void settingsComeBack() throws Exception {
        try {
            MusicVisualizer.getInstance();
        } catch (UnsatisfiedLinkError e) {
            assumeTrue(false, "no library: " + e.getMessage());
        }
        assertNull(MagnetosphereVisualizer.Settings.parse(null));
        assertNull(MagnetosphereVisualizer.Settings.parse("x,true"));
        MagnetosphereVisualizer v = new MagnetosphereVisualizer();
        v.setSize(320, 200);
        v.start();
        v.setMode(4);
        v.cycleMode();
        v.toggleNebula();
        var expected = new MagnetosphereVisualizer.Settings(5, false);
        awaitSettings(v, expected);
        v.stop();
        String saved = v.getSettings().toString();

        v = new MagnetosphereVisualizer();
        v.setSize(320, 200);
        v.start(MagnetosphereVisualizer.Settings.parse(saved));
        try {
            awaitOtherFrame(v, null); // by now they are the renderer's, not the ones given
            assertEquals(expected, v.getSettings());
        } finally {
            v.stop();
        }
    }

    private static void awaitSettings(MagnetosphereVisualizer v, MagnetosphereVisualizer.Settings s) throws Exception {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!s.equals(v.getSettings())) {
            assertTrue(System.nanoTime() < end, "settings are " + v.getSettings());
            Thread.sleep(1);
        }
    }
}
