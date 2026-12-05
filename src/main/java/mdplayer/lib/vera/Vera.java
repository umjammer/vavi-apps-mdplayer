// Commander X16 Emulator
// Copyright (c) 2020 Frank van den Hoef
// All rights reserved. License: 2-clause BSD

package mdplayer.lib.vera;

/**
 * The Commander X16's VERA sound: its PSG (16 channels) and its PCM FIFO, ported from the x16
 * emulator's vera_psg.c and vera_pcm.c as furnace carries them, mixed as furnace's VERA does,
 * {@code (psg + pcm) / 2}.
 * <p>
 * Chip types (revisions of the PSG): 0 V0.3.0, 1 V47.0.2 (9 bit volume, phase reset on mute),
 * 2 V48.0.1 (the pulse width XORs the saw and the triangle), 3 the noise as the current hardware
 * clocks it.
 * <p>
 * Furnace keeps the FIFO fed from its samples on its own ({@code acquire()}); {@link #feed} does the
 * same from a sample in {@link #ram}, so a VGM carries the sample once instead of every byte.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano port of vera_psg.c / vera_pcm.c <br>
 */
public class Vera {

    private static final int WF_PULSE = 0, WF_SAWTOOTH = 1, WF_TRIANGLE = 2, WF_NOISE = 3;

    private static final int[] VOLUME_LUT = {
            0, 1, 1, 1, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 6, 6, 7, 7, 7, 8, 8, 9, 9,
            10, 11, 11, 12, 13, 14, 14, 15, 16, 17, 18, 19, 21, 22, 23, 25, 26, 28, 29, 31, 33, 35, 37, 39, 42, 44,
            47, 50, 52, 56, 59, 63
    };

    private static final int[] VOLUME_LUT_47 = {
            0, 4, 8, 12,
            16, 17, 18, 20, 21, 22, 23, 25, 26, 28, 30, 31,
            33, 35, 37, 40, 42, 45, 47, 50, 53, 56, 60, 63,
            67, 71, 75, 80, 85, 90, 95, 101, 107, 113, 120, 127,
            135, 143, 151, 160, 170, 180, 191, 202, 214, 227, 241, 255,
            270, 286, 303, 321, 341, 361, 382, 405, 429, 455, 482, 511
    };

    private static final int[] PCM_VOLUME_LUT = {0, 1, 2, 3, 4, 5, 6, 8, 11, 14, 18, 23, 30, 38, 49, 64};

    // psg

    private int chipType = 3;
    private int noiseState = 1, noiseOut;
    private final int[] freq = new int[16], volume = new int[16], pw = new int[16], waveform = new int[16];
    private final int[] phase = new int[16], lastOut = new int[16], noiseval = new int[16];
    private final boolean[] left = new boolean[16], right = new boolean[16];

    // pcm

    private static final int FIFO_SIZE = 4096 - 1;
    private final byte[] fifo = new byte[FIFO_SIZE];
    private int fifoWr, fifoRd, fifoCnt;
    private int ctrl, rate;
    private short curL, curR;
    private int pcmPhase;

    // the feed (furnace's acquire())

    /** the samples, 8 bit signed or 16 bit little endian */
    public byte[] ram = new byte[0];
    private boolean feeding, depth16, loopable;
    private int base, samples, loopStart, loopEnd, pos, pan = 3;

    public Vera(int chipType) {
        this.chipType = chipType;
        noiseState = 1;
    }

    public void setChipType(int chipType) {
        this.chipType = chipType;
    }

    /** psg_writereg */
    public void writePsg(int reg, int val) {
        reg &= 0x3f;
        int ch = reg / 4;
        switch (reg & 3) {
            case 0 -> freq[ch] = (freq[ch] & 0xff00) | val;
            case 1 -> freq[ch] = (freq[ch] & 0x00ff) | (val << 8);
            case 2 -> {
                right[ch] = (val & 0x80) != 0;
                left[ch] = (val & 0x40) != 0;
                volume[ch] = (chipType < 1 ? VOLUME_LUT : VOLUME_LUT_47)[val & 0x3f];
            }
            case 3 -> {
                pw[ch] = val & 0x3f;
                waveform[ch] = (val >> 6) & 3;
            }
        }
    }

    /** pcm_write_ctrl */
    public void writeCtrl(int val) {
        if ((val & 0x80) != 0) {
            fifoWr = fifoRd = fifoCnt = 0;
            java.util.Arrays.fill(fifo, (byte) 0);
        }
        ctrl = val & 0x3f;
    }

    /** pcm_write_rate */
    public void writeRate(int val) {
        rate = val & 0xff;
    }

    /** pcm_write_fifo */
    public void writeFifo(int val) {
        if (fifoCnt < FIFO_SIZE) {
            fifo[fifoWr++] = (byte) val;
            if (fifoWr == FIFO_SIZE) fifoWr = 0;
            fifoCnt++;
        }
    }

    private int readFifo() {
        if (fifoCnt == 0) return 0;
        int result = fifo[fifoRd++] & 0xff;
        if (fifoRd == FIFO_SIZE) fifoRd = 0;
        fifoCnt--;
        return result;
    }

    /** where the feed reads next, in frames */
    public void setFeedPos(int pos) {
        this.pos = pos;
    }

    /** the feed's pan: bit 0 left, bit 1 right */
    public void setFeedPan(int pan) {
        this.pan = pan & 3;
    }

    /** starts feeding a sample at the current position */
    public void startFeed(int base, int samples, int loopStart, int loopEnd, boolean loopable, boolean depth16) {
        this.base = base;
        this.samples = samples;
        this.loopStart = loopStart;
        this.loopEnd = loopEnd;
        this.loopable = loopable;
        this.depth16 = depth16;
        feeding = true;
    }

    public void stopFeed() {
        feeding = false;
    }

    private int sampleAt(int p) {
        if (depth16) {
            int a = base + p * 2;
            if (a + 1 >= ram.length) return 0;
            return (short) ((ram[a] & 0xff) | (ram[a + 1] << 8));
        }
        int a = base + p;
        return a < ram.length ? ram[a] : 0;
    }

    /** furnace's acquire(): tops the FIFO up while it is almost empty */
    private void feed() {
        if (!feeding) return;
        if (samples > 0 && pos < samples) {
            while (fifoCnt < 1024) {
                int l = sampleAt(pos);
                int r = l;
                if ((pan & 1) == 0) l = 0;
                if ((pan & 2) == 0) r = 0;
                if (depth16) {
                    writeFifo(l & 0xff);
                    writeFifo((l >> 8) & 0xff);
                    writeFifo(r & 0xff);
                    writeFifo((r >> 8) & 0xff);
                } else {
                    writeFifo(l & 0xff);
                    writeFifo(r & 0xff);
                }
                pos++;
                if (loopable && pos >= loopEnd) {
                    pos = loopStart;
                } else if (pos >= samples) {
                    feeding = false;
                    break;
                }
            }
        } else {
            feeding = false;
        }
    }

    /** one psg sample, left and right as int16 */
    private void renderPsg(int[] out) {
        int l = 0;
        int r = 0;
        for (int i = 0; i < 16; i++) {
            noiseOut = ((noiseOut << 1) | (noiseState & 1)) & 63;
            noiseState = (noiseState << 1) | (((noiseState >>> 1) ^ (noiseState >>> 2) ^ (noiseState >>> 4) ^ (noiseState >>> 15)) & 1);

            int newPhase = (phase[i] + freq[i]) & 0x1ffff;
            if (chipType >= 1 && !left[i] && !right[i]) {
                newPhase = 0;
            }
            if (chipType < 3 ? (phase[i] & 0x10000) != (newPhase & 0x10000) : (phase[i] & 0x10000) != 0 && (newPhase & 0x10000) == 0) {
                noiseval[i] = chipType < 1 ? noiseOut : (noiseState >>> 1) & 0x3f;
            }
            phase[i] = newPhase;

            int xor = chipType < 2 ? 0 : (pw[i] ^ 0x3f) & 0x3f;
            int v = switch (waveform[i]) {
                case WF_PULSE -> (phase[i] >> 10) > pw[i] ? 0 : 63;
                case WF_SAWTOOTH -> ((phase[i] >> 11) ^ xor) & 0xff;
                case WF_TRIANGLE -> ((phase[i] & 0x10000) != 0 ? (~(phase[i] >> 10) & 0x3f) : ((phase[i] >> 10) & 0x3f)) ^ xor;
                default -> noiseval[i];
            };
            int sv = (byte) (v ^ 0x20);
            if ((sv & 0x20) != 0) sv = (byte) (sv | 0xc0);

            int val = sv * volume[i];
            if (left[i]) l += chipType < 1 ? val : val >> 3;
            if (right[i]) r += chipType < 1 ? val : val >> 3;
            lastOut[i] = left[i] || right[i] ? (chipType < 1 ? val << 3 : val) : 0;
        }
        out[0] = (short) l;
        out[1] = (short) r;
    }

    /** one pcm sample, left and right as int16 */
    private void renderPcm(int[] out) {
        int oldPhase = pcmPhase;
        pcmPhase = (pcmPhase + rate) & 0xff;
        if ((oldPhase & 0x80) != (pcmPhase & 0x80)) {
            switch ((ctrl >> 4) & 3) {
                case 0 -> { // mono 8-bit
                    curL = (short) (readFifo() << 8);
                    curR = curL;
                }
                case 1 -> { // stereo 8-bit
                    curL = (short) (readFifo() << 8);
                    curR = (short) (readFifo() << 8);
                }
                case 2 -> { // mono 16-bit
                    int lo = readFifo();
                    curL = (short) (lo | (readFifo() << 8));
                    curR = curL;
                }
                default -> { // stereo 16-bit
                    int lo = readFifo();
                    curL = (short) (lo | (readFifo() << 8));
                    lo = readFifo();
                    curR = (short) (lo | (readFifo() << 8));
                }
            }
        }
        int v = PCM_VOLUME_LUT[ctrl & 0xf];
        out[0] = (short) ((curL * v) >> 6);
        out[1] = (short) ((curR * v) >> 6);
    }

    private final int[] psgOut = new int[2], pcmOut = new int[2];

    /** one sample (clock / 512) as furnace mixes it */
    public void generate(int[] buf) {
        feed();
        renderPcm(pcmOut);
        renderPsg(psgOut);
        buf[0] = (short) ((psgOut[0] + pcmOut[0]) / 2);
        buf[1] = (short) ((psgOut[1] + pcmOut[1]) / 2);
    }

    /** a psg channel's last output (16 for the pcm), for a level meter */
    public int channelOutput(int ch) {
        if (ch < 16) return lastOut[ch];
        return (pcmOut[0] + pcmOut[1]) >> 1;
    }
}
