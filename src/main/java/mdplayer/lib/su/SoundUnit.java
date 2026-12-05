/* su.cpp/su.h - Sound Unit emulator
 * Copyright (C) 2015-2023 tildearrow
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package mdplayer.lib.su;

/**
 * tildearrow's Sound Unit (port of furnace's sound/su.cpp).
 * <p>
 * a channel is 32 bytes of registers, little endian as the C struct lays them out; the chip itself
 * changes some of them (the sweeps move freq, vol and cutoff, the PCM position runs, the mix goes
 * to IL1/IL2), so the fields are the registers and {@link #write} sets their bytes.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano port <br>
 */
public class SoundUnit {

    private static final byte[] SC_SINE = new byte[256], SC_TRIANGLE = new byte[256];
    private static final byte[] SC_PANTAB_L = new byte[256], SC_PANTAB_R = new byte[256];

    static {
        for (int i = 0; i < 256; i++) {
            SC_SINE[i] = (byte) (int) (Math.sin((double) (i / 128.0f) * Math.PI) * 127);
            SC_TRIANGLE[i] = (byte) (i > 127 ? 255 - i : i);
            SC_PANTAB_L[i] = 127;
            SC_PANTAB_R[i] = 127;
        }
        for (int i = 0; i < 128; i++) {
            SC_PANTAB_L[i] = (byte) (127 - i);
            SC_PANTAB_R[128 + i] = (byte) (i - 1);
        }
        SC_PANTAB_R[128] = 0;
    }

    // the registers, a channel each
    private final int[] freq = new int[8];         // u16
    private final byte[] vol = new byte[8];        // s8
    private final byte[] pan = new byte[8];        // s8
    private final int[] flags0 = new int[8], flags1 = new int[8]; // u8
    private final int[] cutoff = new int[8];       // u16
    private final int[] duty = new int[8], reson = new int[8]; // u8
    private final int[] pcmpos = new int[8], pcmbnd = new int[8], pcmrst = new int[8]; // u16
    private final int[] swfreqSpeed = new int[8], swfreqAmt = new int[8], swfreqBound = new int[8];
    private final int[] swvolSpeed = new int[8], swvolAmt = new int[8], swvolBound = new int[8];
    private final int[] swcutSpeed = new int[8], swcutAmt = new int[8], swcutBound = new int[8];
    private final int[] special1C = new int[8], special1D = new int[8]; // u8
    private final int[] restimer = new int[8];     // u16

    // the state
    private final int[] ocycle = new int[8], cycle = new int[8], rcycle = new int[8], lfsr = new int[8];
    private final byte[] ns = new byte[8];
    private final short[] fns = new short[8], nsL = new short[8], nsR = new short[8];
    private final short[] nslow = new short[8], nshigh = new short[8], nsband = new short[8];
    private int tnsL, tnsR;
    private int ilBufPeriod;   // u8
    private int ilBufPos;      // u16
    private byte ilFeedback0, ilFeedback1;
    private int pcmSize = 8192;
    private boolean dsOut;
    private int dsChannel;
    private final int[] swvolt = new int[8], swfreqt = new int[8], swcutt = new int[8], pcmdec = new int[8]; // u16

    /** the sample memory, 64 KiB, of which {@link #setConfig} uses 8 or 64 */
    public final byte[] pcm = new byte[65536];

    public SoundUnit() {
        reset();
    }

    /** the size of the sample memory and the PDM output (Init without clearing the memory) */
    public void setConfig(int sampleMemSize, boolean dsOutMode) {
        pcmSize = sampleMemSize;
        dsOut = dsOutMode;
        reset();
    }

    public void reset() {
        for (int i = 0; i < 8; i++) {
            ocycle[i] = 0;
            cycle[i] = 0;
            rcycle[i] = 0;
            ns[i] = 0;
            fns[i] = 0;
            nsL[i] = 0;
            nsR[i] = 0;
            nslow[i] = 0;
            nshigh[i] = 0;
            nsband[i] = 0;
            swvolt[i] = 1;
            swfreqt[i] = 1;
            swcutt[i] = 1;
            lfsr[i] = 0xaaaa;
            pcmdec[i] = 0;
            for (int r = 0; r < 32; r++) write((i << 5) | r, 0);
        }
        dsChannel = 0;
        tnsL = 0;
        tnsR = 0;
        ilBufPos = 0;
        ilBufPeriod = 0;
        ilFeedback0 = 0;
        ilFeedback1 = 0;
    }

    private static int lo(int v, int d) {
        return (v & 0xff00) | d;
    }

    private static int hi(int v, int d) {
        return (v & 0xff) | (d << 8);
    }

    /** a byte of the registers, as {@code ((unsigned char*) chan)[addr] = data} */
    public void write(int addr, int data) {
        int i = (addr >> 5) & 7;
        data &= 0xff;
        switch (addr & 31) {
            case 0 -> freq[i] = lo(freq[i], data);
            case 1 -> freq[i] = hi(freq[i], data);
            case 2 -> vol[i] = (byte) data;
            case 3 -> pan[i] = (byte) data;
            case 4 -> flags0[i] = data;
            case 5 -> flags1[i] = data;
            case 6 -> cutoff[i] = lo(cutoff[i], data);
            case 7 -> cutoff[i] = hi(cutoff[i], data);
            case 8 -> duty[i] = data;
            case 9 -> reson[i] = data;
            case 10 -> pcmpos[i] = lo(pcmpos[i], data);
            case 11 -> pcmpos[i] = hi(pcmpos[i], data);
            case 12 -> pcmbnd[i] = lo(pcmbnd[i], data);
            case 13 -> pcmbnd[i] = hi(pcmbnd[i], data);
            case 14 -> pcmrst[i] = lo(pcmrst[i], data);
            case 15 -> pcmrst[i] = hi(pcmrst[i], data);
            case 16 -> swfreqSpeed[i] = lo(swfreqSpeed[i], data);
            case 17 -> swfreqSpeed[i] = hi(swfreqSpeed[i], data);
            case 18 -> swfreqAmt[i] = data;
            case 19 -> swfreqBound[i] = data;
            case 20 -> swvolSpeed[i] = lo(swvolSpeed[i], data);
            case 21 -> swvolSpeed[i] = hi(swvolSpeed[i], data);
            case 22 -> swvolAmt[i] = data;
            case 23 -> swvolBound[i] = data;
            case 24 -> swcutSpeed[i] = lo(swcutSpeed[i], data);
            case 25 -> swcutSpeed[i] = hi(swcutSpeed[i], data);
            case 26 -> swcutAmt[i] = data;
            case 27 -> swcutBound[i] = data;
            case 28 -> special1C[i] = data;
            case 29 -> special1D[i] = data;
            case 30 -> restimer[i] = lo(restimer[i], data);
            case 31 -> restimer[i] = hi(restimer[i], data);
        }
    }

    // FILVOL chan[4].special1C, ILCTRL chan[4].special1D, ILSIZE chan[5].special1C, FIL1 chan[5].special1D,
    // IL1 chan[6].special1C, IL2 chan[6].special1D, IL0 chan[7].special1C

    private static short clampS(int v) {
        return (short) Math.min(32767, Math.max(-32767, v));
    }

    /** writes the echo buffer from an input line, the feedback read before */
    private byte ilWrite(int in) {
        byte fb = pcm[ilBufPos];
        int next = (byte) in + ((pcm[ilBufPos] * (special1D[5] & 15)) >> 4);
        if (next < -128) next = -128;
        if (next > 127) next = 127;
        pcm[ilBufPos] = (byte) next;
        ilBufPos = (ilBufPos + 1) & 0xffff;
        return fb;
    }

    /** one sample, at clock / 4 */
    public void nextSample(int[] out) {
        for (int i = 0; i < 8; i++) {
            if (vol[i] == 0 && (flags1[i] & 32) == 0) {
                fns[i] = 0;
                continue;
            }
            int c = cycle[i];
            if ((flags0[i] & 8) != 0) {
                ns[i] = pcm[pcmpos[i]];
            } else {
                int pulse = (((c >>> 15) & 127) > duty[i]) ? 127 : 0;
                ns[i] = switch (flags0[i] & 7) {
                    case 0 -> (byte) pulse;
                    case 1 -> (byte) (c >>> 14);
                    case 2 -> SC_SINE[(c >>> 14) & 255];
                    case 3 -> SC_TRIANGLE[(c >>> 14) & 255];
                    case 4, 5 -> (byte) ((lfsr[i] & 1) * 127);
                    case 6 -> (byte) (pulse ^ SC_SINE[(c >>> 14) & 255]);
                    default -> (byte) (pulse ^ SC_TRIANGLE[(c >>> 14) & 255]);
                };
            }

            // ring mod
            if ((flags0[i] & 16) != 0) {
                ns[i] = (byte) ((ns[i] * ns[(i + 1) & 7]) >> 7);
            }

            if ((flags0[i] & 8) != 0) { // PCM
                if (freq[i] > 0x8000) {
                    pcmdec[i] = (pcmdec[i] + 0x8000) & 0xffff;
                } else {
                    pcmdec[i] = (pcmdec[i] + freq[i]) & 0xffff;
                }
                if (pcmdec[i] >= 32768) {
                    pcmdec[i] -= 32768;
                    if (pcmpos[i] < pcmbnd[i]) {
                        pcmpos[i] = (pcmpos[i] + 1) & 0xffff;
                        if (pcmpos[i] == pcmbnd[i]) {
                            if ((flags1[i] & 4) != 0) {
                                pcmpos[i] = pcmrst[i];
                            }
                        }
                        pcmpos[i] &= pcmSize - 1;
                    } else if ((flags1[i] & 4) != 0) {
                        pcmpos[i] = pcmrst[i];
                    }
                }
            } else {
                ocycle[i] = cycle[i];
                int f = freq[i];
                if ((flags0[i] & 7) == 5) {
                    cycle[i] += f * (1 << ((duty[i] >> 4) & 3)) - (f >> 3);
                } else {
                    cycle[i] += f;
                }
                if ((cycle[i] & 0xf80000) != (ocycle[i] & 0xf80000)) {
                    int l = lfsr[i];
                    if ((flags0[i] & 7) == 4) {
                        l = (l >>> 1) | (((l ^ (l >>> 2) ^ (l >>> 3) ^ (l >>> 5)) & 1) << 31);
                    } else {
                        l = switch ((duty[i] >> 4) & 3) {
                            case 0 -> (l >>> 1) | ((((l >>> 3) ^ (l >>> 4)) & 1) << 5);
                            case 1 -> (l >>> 1) | ((((l >>> 2) ^ (l >>> 3)) & 1) << 5);
                            case 2 -> (l >>> 1) | (((l ^ (l >>> 2) ^ (l >>> 3)) & 1) << 5);
                            default -> (l >>> 1) | (((l ^ (l >>> 2) ^ (l >>> 3) ^ (l >>> 5)) & 1) << 5);
                        };
                        if ((l & 63) == 0) {
                            l = 0xaaaa;
                        }
                    }
                    lfsr[i] = l;
                }
                if ((flags1[i] & 8) != 0) {
                    if (--rcycle[i] <= 0) {
                        cycle[i] = 0;
                        rcycle[i] = restimer[i];
                        lfsr[i] = 0xaaaa;
                    }
                }
            }
            fns[i] = (short) (ns[i] * vol[i]);
            if ((flags0[i] & 8) == 0) fns[i] >>= 1;
            if ((flags0[i] & 0xe0) != 0) {
                int ff = cutoff[i];
                nslow[i] = (short) (nslow[i] + ((ff * nsband[i]) >> 16));
                nshigh[i] = (short) (fns[i] - nslow[i] - (((256 - reson[i]) * nsband[i]) >> 8));
                nsband[i] = (short) (((ff * nshigh[i]) >> 16) + nsband[i]);
                fns[i] = (short) (((flags0[i] & 32) != 0 ? nslow[i] : 0) + ((flags0[i] & 64) != 0 ? nshigh[i] : 0) + ((flags0[i] & 128) != 0 ? nsband[i] : 0));
            }
            nsL[i] = (short) ((fns[i] * SC_PANTAB_L[pan[i] & 0xff]) >> 8);
            nsR[i] = (short) ((fns[i] * SC_PANTAB_R[pan[i] & 0xff]) >> 8);
            if ((flags1[i] & 32) != 0) {
                swvolt[i] = (swvolt[i] - 1) & 0xffff;
                if (swvolt[i] == 0) {
                    swvolt[i] = swvolSpeed[i];
                    int amt = swvolAmt[i];
                    if ((amt & 32) != 0) {
                        vol[i] = (byte) (vol[i] + (amt & 31));
                        if (vol[i] > swvolBound[i] && (amt & 64) == 0) {
                            vol[i] = (byte) swvolBound[i];
                        }
                        if ((vol[i] & 0x80) != 0) {
                            if ((amt & 64) != 0) {
                                if ((amt & 128) != 0) {
                                    swvolAmt[i] ^= 32;
                                    vol[i] = (byte) (0xff - vol[i]);
                                } else {
                                    vol[i] = (byte) (vol[i] & 0x7f);
                                }
                            } else {
                                vol[i] = 0x7f;
                            }
                        }
                    } else {
                        vol[i] = (byte) (vol[i] - (amt & 31));
                        if ((vol[i] & 0x80) != 0) {
                            if ((amt & 64) != 0) {
                                if ((amt & 128) != 0) {
                                    swvolAmt[i] ^= 32;
                                    vol[i] = (byte) -vol[i];
                                } else {
                                    vol[i] = (byte) (vol[i] & 0x7f);
                                }
                            } else {
                                vol[i] = 0;
                            }
                        }
                        if (vol[i] < swvolBound[i] && (amt & 64) == 0) {
                            vol[i] = (byte) swvolBound[i];
                        }
                    }
                }
            }
            if ((flags1[i] & 16) != 0) {
                swfreqt[i] = (swfreqt[i] - 1) & 0xffff;
                if (swfreqt[i] == 0) {
                    swfreqt[i] = swfreqSpeed[i];
                    int amt = swfreqAmt[i];
                    if ((amt & 128) != 0) {
                        if (freq[i] > (0xffff - (amt & 127))) {
                            freq[i] = 0xffff;
                        } else {
                            freq[i] = ((freq[i] * (0x80 + (amt & 127))) >> 7) & 0xffff;
                            if ((freq[i] >> 8) > swfreqBound[i]) {
                                freq[i] = (swfreqBound[i] << 8) & 0xffff;
                            }
                        }
                    } else {
                        if (freq[i] < (amt & 127)) {
                            freq[i] = 0;
                        } else {
                            freq[i] = ((freq[i] * (0xff - (amt & 127))) >> 8) & 0xffff;
                            if ((freq[i] >> 8) < swfreqBound[i]) {
                                freq[i] = (swfreqBound[i] << 8) & 0xffff;
                            }
                        }
                    }
                }
            }
            if ((flags1[i] & 64) != 0) {
                swcutt[i] = (swcutt[i] - 1) & 0xffff;
                if (swcutt[i] == 0) {
                    swcutt[i] = swcutSpeed[i];
                    int amt = swcutAmt[i];
                    if ((amt & 128) != 0) {
                        if (cutoff[i] > (0xffff - (amt & 127))) {
                            cutoff[i] = 0xffff;
                        } else {
                            cutoff[i] = (cutoff[i] + (amt & 127)) & 0xffff;
                            if ((cutoff[i] >> 8) > swcutBound[i]) {
                                cutoff[i] = (swcutBound[i] << 8) & 0xffff;
                            }
                        }
                    } else {
                        if (cutoff[i] < (amt & 127)) {
                            cutoff[i] = 0;
                        } else {
                            cutoff[i] = (int) (((2048L - (amt & 127)) * cutoff[i]) >>> 11) & 0xffff;
                            if ((cutoff[i] >> 8) < swcutBound[i]) {
                                cutoff[i] = (swcutBound[i] << 8) & 0xffff;
                            }
                        }
                    }
                }
            }
            if ((flags1[i] & 1) != 0) {
                cycle[i] = 0;
                rcycle[i] = restimer[i];
                ocycle[i] = 0;
                flags1[i] &= ~1;
            }
        }

        // mix
        if (dsOut) {
            tnsL = nsL[dsChannel] << 3;
            tnsR = nsR[dsChannel] << 3;
            dsChannel = (dsChannel + 1) & 7;
        } else {
            tnsL = nsL[0] + nsL[1] + nsL[2] + nsL[3] + nsL[4] + nsL[5] + nsL[6] + nsL[7];
            tnsR = nsR[0] + nsR[1] + nsR[2] + nsR[3] + nsR[4] + nsR[5] + nsR[6] + nsR[7];
            special1C[6] = (clampS(tnsL) >> 8) & 0xff;
            special1D[6] = (clampS(tnsR) >> 8) & 0xff;
        }

        // write input lines to sample memory
        int ilSize = special1C[5], fil1 = special1D[5], ilCtrl = special1D[4];
        if ((ilSize & 64) != 0) {
            ilBufPeriod = (ilBufPeriod + 1) & 0xff;
            if (ilBufPeriod >= ((1 + (fil1 >> 4)) << 2)) {
                ilBufPeriod = 0;
                int ilLowerBound = (pcmSize - ((1 + (ilSize & 63)) << 7)) & 0xffff;
                if (ilBufPos < ilLowerBound) ilBufPos = ilLowerBound;
                switch (ilCtrl & 3) {
                    case 0, 1, 2 -> {
                        int in = (ilCtrl & 3) == 0 ? special1C[7] : (ilCtrl & 3) == 1 ? special1C[6] : special1D[6];
                        ilFeedback0 = ilFeedback1 = ilWrite(in);
                        if (ilBufPos >= pcmSize) ilBufPos = ilLowerBound;
                    }
                    default -> {
                        ilFeedback0 = ilWrite(special1C[6]);
                        if (ilBufPos >= pcmSize) ilBufPos = ilLowerBound;
                        ilFeedback1 = ilWrite(special1D[6]);
                        if (ilBufPos >= pcmSize) ilBufPos = ilLowerBound;
                    }
                }
            }
            if ((ilCtrl & 4) != 0) {
                byte filVol = (byte) special1C[4];
                if ((ilSize & 128) != 0) {
                    tnsL += ilFeedback1 * filVol;
                    tnsR += ilFeedback0 * filVol;
                } else {
                    tnsL += ilFeedback0 * filVol;
                    tnsR += ilFeedback1 * filVol;
                }
            }
        }

        if (dsOut) {
            out[0] = (short) (clampS(tnsL) & 0xff00);
            out[1] = (short) (clampS(tnsR) & 0xff00);
        } else {
            out[0] = clampS(tnsL);
            out[1] = clampS(tnsR);
        }
    }

    /** a channel's output, for a level meter */
    public int getSample(int ch) {
        int ret = (nsL[ch] + nsR[ch]) >> 1;
        return Math.clamp(ret, -32768, 32767);
    }
}
