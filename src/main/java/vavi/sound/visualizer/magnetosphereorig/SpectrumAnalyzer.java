/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphereorig;

import java.util.Arrays;


/**
 * Turns stereo samples into the {@code uint8_t[2][512]} spectrum the library takes a frame, the
 * way the library's own app makes it (AudioSpectrumBridge): per channel a 1024 point
 * {@code vDSP_HANN_NORM} window, {@code vDSP_fft_zrip}, {@code sqrt(|X|^2) * 2.5}.
 * <p>
 * vDSP_fft_zrip gives twice the plain DFT and vDSP_HANN_NORM is the plain hann times
 * {@code 2 * 0.8165}, so the plain DFT of a plain hann is scaled by {@link #SCALE}.
 * <p>
 * One thread pushes, another reads: a torn window only shows as one odd frame.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public class SpectrumAnalyzer {

    /** bins a channel */
    public static final int BINS = Magnetosphere.BINS;

    private static final int FFT_SIZE = 1024;
    private static final int RING_SIZE = 8192;
    /** zrip's 2, HANN_NORM's 2 * 0.8165, the app's 2.5 */
    static final float SCALE = (float) (2 * 2 * 0.8165 * 2.5);
    /** how much of the last frame is kept a frame when nothing new came in */
    private static final float FADE = 0.9f;

    /** samples in [-1..1] a channel */
    private final float[][] ring = new float[2][RING_SIZE];
    private volatile int writeIndex;
    private volatile long pushed;
    private long lastPushed;

    private final float[] hann = new float[FFT_SIZE];
    private final float[] re = new float[FFT_SIZE];
    private final float[] im = new float[FFT_SIZE];
    /** the last frame, unrounded so fading reaches 0 smoothly */
    private final float[][] levels = new float[2][BINS];

    public SpectrumAnalyzer() {
        // vDSP's hann is periodic: over N, not N - 1
        for (int i = 0; i < FFT_SIZE; i++) {
            hann[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / FFT_SIZE));
        }
    }

    /** one stereo sample in [-1..1] */
    public void push(float left, float right) {
        int i = writeIndex;
        ring[0][i] = left;
        ring[1][i] = right;
        writeIndex = (i + 1) % RING_SIZE;
        pushed++;
    }

    /** one 16 bit stereo sample */
    public void push(short left, short right) {
        push(left / 32768f, right / 32768f);
    }

    /** forgets what was pushed, as a new song starts */
    public void reset() {
        Arrays.fill(ring[0], 0);
        Arrays.fill(ring[1], 0);
    }

    /**
     * Makes the next frame in {@code spectrum}. When nothing was pushed since the last one, or
     * {@code hold} is set, the last frame fades instead.
     *
     * @param spectrum {@code 2 * }{@link #BINS} long: left then right
     */
    public void update(byte[] spectrum, boolean hold) {
        long p = pushed;
        boolean fade = hold || p == lastPushed;
        lastPushed = p;
        int end = writeIndex;
        for (int ch = 0; ch < 2; ch++) {
            float[] level = levels[ch];
            if (fade) {
                for (int i = 0; i < BINS; i++) level[i] *= FADE;
            } else {
                analyze(ring[ch], end, level);
            }
            for (int i = 0; i < BINS; i++) {
                spectrum[ch * BINS + i] = (byte) Math.min(255, Math.max(0, (int) level[i]));
            }
        }
    }

    private void analyze(float[] samples, int end, float[] level) {
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = samples[(end - FFT_SIZE + i + RING_SIZE) % RING_SIZE] * hann[i];
            im[i] = 0;
        }
        fft(re, im);
        for (int k = 0; k < BINS; k++) {
            level[k] = (float) Math.sqrt(re[k] * re[k] + im[k] * im[k]) * SCALE;
        }
    }

    /** in place radix-2; the length must be a power of 2 */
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
