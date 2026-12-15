/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphere;

import java.util.Arrays;


/**
 * Turns samples into the 256 linear spectrum bins in [0..255] the library takes a frame, the way
 * the library's own app makes them (AudioEngine.update's raw256): a 1024 point hann FFT, pairs of
 * bins, {@code log1p(sqrt(p) * 4) * 48}.
 * <p>
 * One thread pushes, another reads: a torn window only shows as one odd frame.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
public class SpectrumAnalyzer {

    /** bins a frame */
    public static final int BINS = 256;

    private static final int FFT_SIZE = 1024;
    private static final int RING_SIZE = 8192;
    /** how much of the last frame is kept a frame when nothing new came in */
    private static final float FADE = 0.9f;

    /** mono samples, in [-1..1] */
    private final float[] ring = new float[RING_SIZE];
    private volatile int writeIndex;
    private volatile long pushed;
    private long lastPushed;

    private final float[] hann = new float[FFT_SIZE];
    private final float[] re = new float[FFT_SIZE];
    private final float[] im = new float[FFT_SIZE];

    public SpectrumAnalyzer() {
        for (int i = 0; i < FFT_SIZE; i++) {
            hann[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FFT_SIZE - 1)));
        }
    }

    /** one sample in [-1..1] */
    public void push(float sample) {
        int i = writeIndex;
        ring[i] = sample;
        writeIndex = (i + 1) % RING_SIZE;
        pushed++;
    }

    /** one 16 bit stereo sample, mixed down */
    public void push(short left, short right) {
        push((left + right) / 65536f);
    }

    /** forgets what was pushed, as a new song starts */
    public void reset() {
        Arrays.fill(ring, 0);
    }

    /**
     * Makes the next frame in {@code spectrum}. When nothing was pushed since the last one, or
     * {@code hold} is set, the last frame fades instead, as the library's own app does without
     * input.
     *
     * @param spectrum the last frame, {@link #BINS} long, overwritten with the next one
     */
    public void update(float[] spectrum, boolean hold) {
        long p = pushed;
        if (hold || p == lastPushed) {
            for (int i = 0; i < BINS; i++) spectrum[i] *= FADE;
        } else {
            analyze(spectrum);
        }
        lastPushed = p;
    }

    private void analyze(float[] spectrum) {
        int end = writeIndex;
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = ring[(end - FFT_SIZE + i + RING_SIZE) % RING_SIZE] * hann[i];
            im[i] = 0;
        }
        fft(re, im);
        int half = FFT_SIZE / 2;
        for (int k = 0; k < BINS; k++) {
            int k0 = Math.min(half - 1, k * 2);
            int k1 = Math.min(half - 1, k * 2 + 1);
            float m0 = re[k0] * re[k0] + im[k0] * im[k0];
            float m1 = re[k1] * re[k1] + im[k1] * im[k1];
            float pwr = (float) Math.sqrt(Math.max(0, (m0 + m1) * 0.5f));
            spectrum[k] = (float) Math.min(255, Math.log1p(pwr * 4) * 48);
        }
    }

    /** in place radix-2, as AudioEngine.fftMagnitudes; the length must be a power of 2 */
    static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            while ((j & bit) != 0) { j ^= bit; bit >>= 1; }
            j ^= bit;
            if (i < j) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            float wr = (float) Math.cos(ang), wi = (float) Math.sin(ang);
            int h = len / 2;
            for (int i = 0; i < n; i += len) {
                float cwr = 1, cwi = 0;
                for (int k = 0; k < h; k++) {
                    float ur = re[i + k], ui = im[i + k];
                    float vr = re[i + k + h] * cwr - im[i + k + h] * cwi;
                    float vi = re[i + k + h] * cwi + im[i + k + h] * cwr;
                    re[i + k] = ur + vr; im[i + k] = ui + vi;
                    re[i + k + h] = ur - vr; im[i + k + h] = ui - vi;
                    float nwr = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr;
                    cwr = nwr;
                }
            }
        }
    }
}
