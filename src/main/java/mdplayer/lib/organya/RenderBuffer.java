/*
 * Organism, an Organya to wave audio conversion program.
 *
 * Copyright (c) Luna Catkins
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package mdplayer.lib.organya;


/**
 * One DirectSound secondary buffer as Organya uses it: a sample with a
 * playback frequency, a volume and a pan in hundredths of a decibel, and a
 * loop flag.
 *
 * @author Luna Catkins (original rust playback.rs)
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano) java port
 * @version 0.00 2026-12-02 nsano port from organism 0.5.0 <br>
 */
public class RenderBuffer {

    /** where each octave's copy of the wave starts in a wave track's buffer */
    private static final int[] OFFS = {0x000, 0x100, 0x200, 0x280, 0x300, 0x340, 0x360, 0x370};
    /** a higher octave keeps fewer of the wave's 256 points */
    private static final int[] LENS = {256, 256, 128, 128, 64, 32, 16, 8};

    /** in samples, from {@link #basePos} */
    public double position;
    /** samples per second */
    public int frequency;
    /** hundredths of a decibel, -10000..0 */
    public int volume;
    /** hundredths of a decibel, negative attenuates the right, positive the left */
    public int pan;
    /** 8 bit unsigned */
    public final byte[] data;
    public boolean playing;
    public boolean looping;
    public int basePos;
    public int len;
    /** -1 = infinite */
    public int nloops = -1;

    private RenderBuffer(int sampleRate, byte[] data) {
        this.frequency = sampleRate;
        this.data = data;
        this.len = data.length;
    }

    /** a drum */
    public static RenderBuffer of(SoundBank.WavSample sample) {
        return new RenderBuffer(sample.sampleRate(), sample.data());
    }

    /**
     * A wave track: the wave is stored once per octave, decimated so a
     * high octave's copy has fewer points, the way Org Maker builds them.
     */
    public static RenderBuffer ofOrganya(byte[] wave) {
        byte[] data = new byte[0x378];
        int p = 0;
        for (int size : LENS) {
            int step = 256 / size;
            int acc = 0;
            for (int i = 0; i < size; i++) {
                data[p++] = wave[acc];
                acc += step;
                if (acc >= 256) acc = 0;
            }
        }
        return new RenderBuffer(22050, data);
    }

    public RenderBuffer copy() {
        RenderBuffer b = new RenderBuffer(frequency, data);
        b.position = position;
        b.volume = volume;
        b.pan = pan;
        b.playing = playing;
        b.looping = looping;
        b.basePos = basePos;
        b.len = len;
        b.nloops = nloops;
        return b;
    }

    public void organyaSelectOctave(int octave, boolean pipi) {
        basePos = OFFS[octave];
        len = LENS[octave];
        if (pipi && !playing) {
            nloops = (octave + 1) * 4;
        }
    }

    public void setFrequency(int frequency) {
        this.frequency = frequency;
    }

    public void setVolume(int volume) {
        this.volume = Math.clamp(volume, -10000, 0);
    }

    public void setPan(int pan) {
        this.pan = Math.clamp(pan, -10000, 10000);
    }

    public void setPosition(int position) {
        this.position = position;
    }

    /** the wave's pitch: playback rate over the points one cycle has */
    public double pitch() {
        return len == 0 ? 0 : frequency / (double) len;
    }

    // ----

    static float centibelToScale(int a) {
        return (float) Math.pow(10.0, a / 2000.0);
    }

    private float sample(int pos) {
        return ((data[pos] & 0xff) - 128.0f) / 128.0f;
    }

    private static float sinc(float x) {
        if (Math.abs(x) <= Math.ulp(1.0f)) {
            return 1.0f;
        }
        float y = x * (float) Math.PI;
        return (float) Math.sin(y) / y;
    }

    private static float lanczos(float x, float a) {
        if (Math.abs(x) >= a) {
            return 0.0f;
        }
        return sinc(x) * sinc(x / a);
    }

    /** assuming floor(x) = 0 */
    private static float lanczosInterp6(float s1, float s2, float s3, float s4, float s5, float s6, float r) {
        return (s5 * lanczos(r + 2.0f, 3.0f)) +
                (s4 * lanczos(r + 1.0f, 3.0f)) +
                (s1 * lanczos(r, 3.0f)) +
                (s2 * lanczos(r - 1.0f, 3.0f)) +
                (s3 * lanczos(r - 2.0f, 3.0f)) +
                (s6 * lanczos(r - 3.0f, 3.0f));
    }

    private static short saturate(float v) {
        if (Float.isNaN(v)) return 0;
        return (short) Math.clamp((int) v, Short.MIN_VALUE, Short.MAX_VALUE);
    }

    /**
     * Mixes one output frame of this buffer into {@code lr}, saturating.
     * DirectSound appears to resample with something like a windowed sinc,
     * so this does a 6 tap lanczos.
     *
     * @param lr [0] left, [1] right
     * @param outputRate the output sample rate
     */
    public void mixInto(short[] lr, int outputRate) {
        if (!playing) return;

        double advance = frequency / (double) outputRate;
        float vol = centibelToScale(volume);
        float panL, panR;
        int sign = Integer.signum(pan);
        if (sign == 0) {
            panL = 1.0f; panR = 1.0f;
        } else if (sign > 0) {
            panL = centibelToScale(-pan); panR = 1.0f;
        } else {
            panL = 1.0f; panR = centibelToScale(pan);
        }

        int pos = (int) position + basePos;
        int last = basePos + len - 1;
        float s1 = sample(pos);
        float s2 = sample(Math.min(pos + 1, last));
        float s3 = sample(Math.min(pos + 2, last));
        float s4 = sample(Math.max(pos - 1, 0));
        float s5 = sample(Math.max(pos - 2, 0));
        float s6 = sample(Math.min(pos + 3, last));

        float r1 = (float) (position - Math.floor(position));
        float s = lanczosInterp6(s1, s2, s3, s4, s5, s6, r1);

        float sl = s * panL * vol * 32768.0f;
        float sr = s * panR * vol * 32768.0f;

        position += advance;

        if ((int) position >= len) {
            if (looping && nloops != 1) {
                position %= len;
                if (nloops != -1) {
                    nloops--;
                }
            } else {
                position = 0.0;
                playing = false;
                return;
            }
        }

        lr[0] = saturate(lr[0] + (float) saturate(sl));
        lr[1] = saturate(lr[1] + (float) saturate(sr));
    }
}
