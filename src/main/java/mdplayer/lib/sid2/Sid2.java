/*
 * This file is part of reSID, a MOS6581 SID emulator engine.
 * Copyright (C) 2004  Dag Lem <resid@nimrod.no>
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * SID2 is furnace's fantasy variant of it (sound/sid2): a filter per voice, noise and mix modes,
 * a volume per voice and a 17 bit frequency.
 */

package mdplayer.lib.sid2;

/**
 * furnace's SID2 (port of sound/sid2).
 */
public class Sid2 {

    // ---- the waveform generator

    static final class Wave {
        Wave syncSource = this, syncDest;
        boolean msbRising;
        int accumulator, shiftRegister, freq, pw, waveform, mixMode, noiseMode, test, ringMod, sync;

        Wave() {
            reset();
        }

        void clock() {
            if (test != 0) return;
            int prev = accumulator;
            accumulator = (accumulator + freq) & 0xffffff;
            msbRising = (prev & 0x800000) == 0 && (accumulator & 0x800000) != 0;
            if ((prev & 0x080000) == 0 && (accumulator & 0x080000) != 0) {
                int bit0 = switch (noiseMode) {
                    case 0 -> ((shiftRegister >> 22) ^ (shiftRegister >> 17)) & 1;
                    case 1 -> ((shiftRegister >> 15) ^ (shiftRegister >> 7)) & 1;
                    case 2 -> ((shiftRegister >> 2) ^ (shiftRegister >> 4)) & 1;
                    case 3 -> ((shiftRegister >> 5) ^ (shiftRegister >> 4)) & 1;
                    default -> -1;
                };
                if (bit0 >= 0) shiftRegister = ((shiftRegister << 1) & 0x7fffff) | bit0;
            }
        }

        void synchronize() {
            if (msbRising && syncDest.sync != 0 && !(sync != 0 && syncSource.msbRising)) {
                syncDest.accumulator = 0;
                syncDest.shiftRegister = 0x7ffff8;
            }
        }

        private int t() {
            int msb = (ringMod != 0 ? accumulator ^ syncSource.accumulator : accumulator) & 0x800000;
            return ((msb != 0 ? ~accumulator : accumulator) >> 11) & 0xfff;
        }

        private int s() {
            return accumulator >>> 12;
        }

        private int p() {
            return test != 0 || (accumulator >>> 12) >= pw ? 0xfff : 0;
        }

        private int n() {
            int r = shiftRegister;
            return ((r & 0x400000) >> 11) | ((r & 0x100000) >> 10) | ((r & 0x010000) >> 7) | ((r & 0x002000) >> 5)
                    | ((r & 0x000800) >> 4) | ((r & 0x000080) >> 1) | ((r & 0x000010) << 1) | ((r & 0x000004) << 2);
        }

        private int mix(int a, int b) {
            return switch (mixMode) {
                case 1 -> a & b;
                case 2 -> a | b;
                case 3 -> a ^ b;
                default -> 0;
            };
        }

        private int mix(int a, int b, int c) {
            return switch (mixMode) {
                case 1 -> a & b & c;
                case 2 -> a | b | c;
                case 3 -> a ^ b ^ c;
                default -> 0;
            };
        }

        private int mix(int a, int b, int c, int d) {
            return switch (mixMode) {
                case 1 -> a & b & c & d;
                case 2 -> a | b | c | d;
                case 3 -> a ^ b ^ c ^ d;
                default -> 0;
            };
        }

        int output() {
            return switch (waveform) {
                case 0x1 -> t();
                case 0x2 -> s();
                case 0x3 -> mixMode == 0 ? Wave8580.WXST[s()] << 4 : mix(s(), t());
                case 0x4 -> p();
                case 0x5 -> mixMode == 0 ? (Wave8580.WPXT[t() >> 1] << 4) & p() : mix(t(), p());
                case 0x6 -> mixMode == 0 ? (Wave8580.WPSX[s()] << 4) & p() : mix(s(), p());
                case 0x7 -> mixMode == 0 ? (Wave8580.WPST[s()] << 4) & p() : mix(s(), p(), t());
                case 0x8 -> n();
                case 0x9 -> mix(t(), n());
                case 0xa -> mix(s(), n());
                case 0xb -> mix(s(), n(), t());
                case 0xc -> mix(p(), n());
                case 0xd -> mix(p(), n(), t());
                case 0xe -> mix(p(), n(), s());
                case 0xf -> mix(p(), n(), s(), t());
                default -> 0;
            };
        }

        void writeFreqLo(int v) {
            freq = (freq & 0x1ff00) | (v & 0xff);
        }

        void writeFreqHi(int v) {
            freq = ((v << 8) & 0xff00) | (freq & 0x100ff);
        }

        void writeFreqHighest(int v) {
            freq = ((v << 16) & 0x10000) | (freq & 0xffff);
        }

        void writePwLo(int v) {
            pw = (pw & 0xf00) | (v & 0xff);
        }

        void writePwHi(int v) {
            pw = ((v << 8) & 0xf00) | (pw & 0xff);
        }

        void writeControl(int control) {
            waveform = (control >> 4) & 0x0f;
            ringMod = control & 0x04;
            sync = control & 0x02;
            int testNext = control & 0x08;
            if (testNext != 0) {
                accumulator = 0;
                shiftRegister = 0;
            } else if (test != 0) {
                shiftRegister = 0x7ffff8;
            }
            test = testNext;
        }

        void writeNoiseMode(int v) {
            if (noiseMode != v) shiftRegister = 0x7ffff8;
            noiseMode = v;
        }

        void reset() {
            accumulator = 0;
            shiftRegister = 0x7ffff8;
            freq = pw = test = ringMod = sync = 0;
            msbRising = false;
            mixMode = 0;
            noiseMode = 3;
        }
    }

    // ---- the envelope generator

    private static final int ATTACK = 0, DECAY_SUSTAIN = 1, RELEASE = 2;
    private static final int[] RATE_COUNTER_PERIOD = {
        9, 32, 63, 95, 149, 220, 267, 313, 392, 977, 1954, 3126, 3907, 11720, 19532, 31251
    };
    private static final int[] SUSTAIN_LEVEL = {
        0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xaa, 0xbb, 0xcc, 0xdd, 0xee, 0xff
    };

    static final class Envelope {
        int rateCounter, ratePeriod, exponentialCounter, exponentialCounterPeriod, envelopeCounter;
        boolean holdZero;
        int attack, decay, sustain, release, gate, volume, state;

        Envelope() {
            reset();
        }

        void clock() {
            if (rateCounter < ratePeriod) rateCounter++;
            if (rateCounter > ratePeriod) rateCounter = ratePeriod;
            if (rateCounter != ratePeriod) return;
            rateCounter = 0;
            if (state == ATTACK || ++exponentialCounter == exponentialCounterPeriod) {
                exponentialCounter = 0;
                if (holdZero) return;
                switch (state) {
                    case ATTACK -> {
                        envelopeCounter = (envelopeCounter + 1) & 0xff;
                        if (envelopeCounter == 0xff) {
                            state = DECAY_SUSTAIN;
                            ratePeriod = RATE_COUNTER_PERIOD[decay];
                        }
                    }
                    case DECAY_SUSTAIN -> {
                        if (envelopeCounter != SUSTAIN_LEVEL[sustain]) envelopeCounter--;
                    }
                    case RELEASE -> envelopeCounter--;
                }
                switch (envelopeCounter) {
                    case 0xff -> exponentialCounterPeriod = 1;
                    case 0x5d -> exponentialCounterPeriod = 2;
                    case 0x36 -> exponentialCounterPeriod = 4;
                    case 0x1a -> exponentialCounterPeriod = 8;
                    case 0x0e -> exponentialCounterPeriod = 16;
                    case 0x06 -> exponentialCounterPeriod = 30;
                    case 0x00 -> {
                        exponentialCounterPeriod = 1;
                        holdZero = true;
                    }
                }
            }
        }

        int output() {
            return (int) ((((long) envelopeCounter * volume) & 0xffffffffL) / 0xf);
        }

        void reset() {
            envelopeCounter = 0;
            attack = decay = sustain = release = 0;
            volume = 0;
            gate = 0;
            rateCounter = 0;
            exponentialCounter = 0;
            exponentialCounterPeriod = 1;
            state = RELEASE;
            ratePeriod = RATE_COUNTER_PERIOD[release];
            holdZero = true;
        }

        void writeControl(int control) {
            int gateNext = control & 1;
            if (gate == 0 && gateNext != 0) {
                state = ATTACK;
                ratePeriod = RATE_COUNTER_PERIOD[attack];
                holdZero = false;
                rateCounter = 0;
                exponentialCounter = 0;
                if (envelopeCounter == SUSTAIN_LEVEL[0xf]) envelopeCounter--;
            } else if (gate != 0 && gateNext == 0) {
                state = RELEASE;
                ratePeriod = RATE_COUNTER_PERIOD[release];
                rateCounter = 0;
                exponentialCounter = 0;
            }
            gate = gateNext;
        }

        void writeAttackDecay(int v) {
            attack = (v >> 4) & 0x0f;
            decay = v & 0x0f;
            if (state == ATTACK) ratePeriod = RATE_COUNTER_PERIOD[attack];
            else if (state == DECAY_SUSTAIN) ratePeriod = RATE_COUNTER_PERIOD[decay];
        }

        void writeSustainRelease(int v) {
            int prevSus = sustain;
            sustain = (v >> 4) & 0x0f;
            release = v & 0x0f;
            if (state == RELEASE) ratePeriod = RATE_COUNTER_PERIOD[release];
            if (envelopeCounter != SUSTAIN_LEVEL[sustain] && envelopeCounter == SUSTAIN_LEVEL[prevSus] && state == DECAY_SUSTAIN) {
                envelopeCounter = SUSTAIN_LEVEL[sustain];
            }
        }

        void writeVol(int v) {
            volume = (v & 0xff) >> 4;
        }
    }

    // ---- the filter

    private static final double[][] F0_POINTS_8580 = {
        {0, 0}, {0, 0}, {128 * 2, 800}, {256 * 2, 1600}, {384 * 2, 2500}, {512 * 2, 3300}, {640 * 2, 4100},
        {768 * 2, 4800}, {896 * 2, 5600}, {1024 * 2, 6500}, {1152 * 2, 7500}, {1280 * 2, 8400}, {1408 * 2, 9200},
        {1536 * 2, 9800}, {1664 * 2, 10500}, {1792 * 2, 11000}, {1920 * 2, 11700}, {4095, 12500}, {4095, 12500}
    };
    private static final int[] F0_8580 = new int[4096];

    static {
        // reSID's interpolate (forward differences, res 1)
        double[][] p = F0_POINTS_8580;
        for (int i = 0; i + 3 < p.length; i++) {
            double[] p0 = p[i], p1 = p[i + 1], p2 = p[i + 2], p3 = p[i + 3];
            if (p1[0] == p2[0]) continue;
            double k1, k2;
            if (p0[0] == p1[0] && p2[0] == p3[0]) {
                k1 = k2 = (p2[1] - p1[1]) / (p2[0] - p1[0]);
            } else if (p0[0] == p1[0]) {
                k2 = (p3[1] - p1[1]) / (p3[0] - p1[0]);
                k1 = (3 * (p2[1] - p1[1]) / (p2[0] - p1[0]) - k2) / 2;
            } else if (p2[0] == p3[0]) {
                k1 = (p2[1] - p0[1]) / (p2[0] - p0[0]);
                k2 = (3 * (p2[1] - p1[1]) / (p2[0] - p1[0]) - k1) / 2;
            } else {
                k1 = (p2[1] - p0[1]) / (p2[0] - p0[0]);
                k2 = (p3[1] - p1[1]) / (p3[0] - p1[0]);
            }
            double x1 = p1[0], y1 = p1[1], x2 = p2[0], y2 = p2[1], res = 1.0;
            double dx = x2 - x1, dyy = y2 - y1;
            double a = ((k1 + k2) - 2 * dyy / dx) / (dx * dx);
            double b = ((k2 - k1) / dx - 3 * (x1 + x2) * a) / 2;
            double c = k1 - (3 * x1 * a + 2 * b) * x1;
            double d = y1 - ((x1 * a + b) * x1 + c) * x1;
            double y = ((a * x1 + b) * x1 + c) * x1 + d;
            double dy = (3 * a * (x1 + res) + 2 * b) * x1 * res + ((a * res + b) * res + c) * res;
            double d2y = (6 * a * (x1 + res) + 2 * b) * res * res;
            double d3y = 6 * a * res * res * res;
            for (double x = x1; x <= x2; x += res) {
                F0_8580[(int) x] = (int) Math.max(y, 0);
                y += dy;
                dy += d2y;
                d2y += d3y;
            }
        }
    }

    static final class Filter {
        int fc, res, filt, hpBpLp;
        float vhp, vbp, vlp;
        int vnf;
        float w0, w0Ceil1, div1024Q;

        Filter() {
            reset();
        }

        void clock(int voice) {
            voice >>= 3;
            float vi;
            if (filt != 0) {
                vnf = 0;
                vi = voice;
            } else {
                vnf = voice;
                return;
            }
            float dVbp = w0Ceil1 * vhp;
            float dVlp = w0Ceil1 * vbp;
            vbp -= dVbp;
            vlp -= dVlp;
            vhp = (vbp * div1024Q) - vlp - vi;
        }

        int output() {
            int vf = switch (hpBpLp) {
                case 1 -> (int) vlp;
                case 2 -> (int) vbp;
                case 3 -> (int) (vlp + vbp);
                case 4 -> (int) vhp;
                case 5 -> (int) (vlp + vhp);
                case 6 -> (int) (vbp + vhp);
                case 7 -> (int) (vlp + vbp + vhp);
                default -> 0;
            };
            return vnf + vf;
        }

        void reset() {
            fc = res = filt = hpBpLp = 0;
            vhp = vbp = vlp = 0;
            vnf = 0;
            setW0();
            setQ();
        }

        void writeFcLo(int v) {
            fc = (fc & 0xff0) | (v & 0xf);
            setW0();
        }

        void writeFcHi(int v) {
            fc = (fc & 0xf) | ((v & 0xff) << 4);
            setW0();
        }

        void writeRes(int v) {
            res = v & 0xff;
            setQ();
        }

        void writeModeVol(int v) {
            hpBpLp = (v >> 4) & 7;
            filt = (v & 0xff) >> 7;
        }

        private void setW0() {
            double pi = 3.1415926535897932385;
            w0 = (float) ((2.0 * pi * (float) F0_8580[fc]) / 1000000.0);
            float w0Max1 = (float) ((2.0 * pi * 16000.0) / 1000000.0);
            w0Ceil1 = w0 <= w0Max1 ? w0 : w0Max1;
        }

        private void setQ() {
            div1024Q = (float) (1.0 / (0.707 + 2.5 * (float) res / (float) 0xff));
        }
    }

    // ---- the chip

    private final Wave[] wave = {new Wave(), new Wave(), new Wave()};
    private final Envelope[] envelope = {new Envelope(), new Envelope(), new Envelope()};
    private final Filter[] filter = {new Filter(), new Filter(), new Filter()};
    private final boolean[] isMuted = new boolean[3];
    public final int[] chanOut = new int[3];

    public Sid2() {
        // voice[0].set_sync_source(&voice[2]) etc.
        setSync(0, 2);
        setSync(1, 0);
        setSync(2, 1);
    }

    private void setSync(int v, int source) {
        wave[v].syncSource = wave[source];
        wave[source].syncDest = wave[v];
    }

    public void setMuted(int ch, boolean b) {
        if (ch >= 0 && ch < 3) isMuted[ch] = b;
    }

    public void reset() {
        for (int i = 0; i < 3; i++) {
            wave[i].reset();
            envelope[i].reset();
            filter[i].reset();
        }
    }

    private int voiceOutput(int i) {
        return (wave[i].output() - 0x800) * envelope[i].output();
    }

    public int output() {
        int range = 1 << 16;
        int half = range >> 1;
        int sample = (filter[0].output() + filter[1].output() + filter[2].output()) / ((4095 * 255 >> 7) * 3 * 15 * 2 / range);
        if (sample >= half) return half - 1;
        if (sample < -half) return -half;
        return sample;
    }

    public void write(int offset, int value) {
        value &= 0xff;
        switch (offset) {
            case 0x00, 0x07, 0x0e -> wave[offset / 7].writeFreqLo(value);
            case 0x01, 0x08, 0x0f -> wave[offset / 7].writeFreqHi(value);
            case 0x02, 0x09, 0x10 -> wave[offset / 7].writePwLo(value);
            case 0x03, 0x0a, 0x11 -> {
                wave[offset / 7].writePwHi(value);
                envelope[offset / 7].writeVol(value);
            }
            case 0x04, 0x0b, 0x12 -> {
                wave[offset / 7].writeControl(value);
                envelope[offset / 7].writeControl(value);
            }
            case 0x05, 0x0c, 0x13 -> envelope[offset / 7].writeAttackDecay(value);
            case 0x06, 0x0d, 0x14 -> envelope[offset / 7].writeSustainRelease(value);
            case 0x15, 0x18, 0x1b -> {
                filter[(offset - 0x15) / 3].writeFcLo(value);
                filter[(offset - 0x15) / 3].writeModeVol(value);
            }
            case 0x16, 0x19, 0x1c -> filter[(offset - 0x15) / 3].writeFcHi(value);
            case 0x17, 0x1a, 0x1d -> filter[(offset - 0x15) / 3].writeRes(value);
            case 0x1e -> {
                wave[0].writeNoiseMode(value & 3);
                wave[1].writeNoiseMode((value >> 2) & 3);
                wave[2].writeNoiseMode((value >> 4) & 3);
                wave[0].writeFreqHighest((value >> 6) & 1);
                wave[1].writeFreqHighest((value >> 7) & 1);
            }
            case 0x1f -> {
                wave[0].mixMode = value & 3;
                wave[1].mixMode = (value >> 2) & 3;
                wave[2].mixMode = (value >> 4) & 3;
                wave[2].writeFreqHighest((value >> 6) & 1);
            }
            default -> {}
        }
    }

    public void clock() {
        for (int i = 0; i < 3; i++) envelope[i].clock();
        for (int i = 0; i < 3; i++) wave[i].clock();
        for (int i = 0; i < 3; i++) wave[i].synchronize();
        for (int i = 0; i < 3; i++) {
            int last = isMuted[i] ? 0 : voiceOutput(i);
            Filter f = filter[i];
            if (envelope[i].envelopeCounter != 0 && envelope[i].volume != 0 && !isMuted[i]) {
                f.clock(last);
            } else if (f.filt != 0) {
                if (f.vbp > 0) f.vbp--;
                if (f.vhp > 0) f.vhp--;
                if (f.vlp > 0) f.vlp--;
                if (f.vbp < 0) f.vbp++;
                if (f.vhp < 0) f.vhp++;
                if (f.vlp < 0) f.vlp++;
            }
        }
        for (int i = 0; i < 3; i++) chanOut[i] = filter[i].output();
    }
}
