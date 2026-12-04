/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur.platform;

import java.util.Arrays;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTableManager;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import mdplayer.lib.es5506.Es5506;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Ensoniq ES5506 (port of platform/es5506.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}
 * on {@link Es5506}.
 * <p>
 * registers are 32 bit, paged: a write goes to the chip as 4 bytes to (reg &lt;&lt; 2) + 0..3, the page register is 0xf.
 */
public class PlatformES5506 extends DivDispatch {

    /** DIV_SAMPLE_LOOP_MAX: no loop */
    private static final int LOOP_NONE = 3;

    private static final int MEM_CAPACITY = 16777216; // 2Mword x 16bit * 4 banks
    private static final int MEM_OFFSET = 128;

    /** modified GUSVolumeTable from Impulse Tracker (SoundDrivers/GUS.INC) */
    private static final int[] AMIGA_VOL_TABLE = {
            0x000, 0x8FF, 0x9FF, 0xA80, 0xAFF, 0xB40, 0xB80, 0xBC0,
            0xBFF, 0xC20, 0xC40, 0xC60, 0xC80, 0xCA0, 0xCC0, 0xCE0,
            0xCFF, 0xD10, 0xD20, 0xD30, 0xD40, 0xD50, 0xD60, 0xD70,
            0xD80, 0xD90, 0xDA0, 0xDB0, 0xDC0, 0xDD0, 0xDE0, 0xDF0,
            0xDFF, 0xE08, 0xE10, 0xE18, 0xE20, 0xE28, 0xE30, 0xE38,
            0xE40, 0xE48, 0xE50, 0xE58, 0xE60, 0xE68, 0xE70, 0xE78,
            0xE80, 0xE88, 0xE90, 0xE98, 0xEA0, 0xEA8, 0xEB0, 0xEB8,
            0xEC0, 0xEC8, 0xED0, 0xED8, 0xEE0, 0xEE8, 0xEF0, 0xEF8,
            0xEFF
    };

    /** same thing */
    private static final int[] AMIGA_PAN_TABLE = {
            0x000, 0x8FF, 0x9FF, 0xA80, 0xAFF, 0xB40, 0xB80, 0xBC0,
            0xBFF, 0xC20, 0xC40, 0xC60, 0xC80, 0xCA0, 0xCC0, 0xCE0,
            0xCFF, 0xD10, 0xD20, 0xD30, 0xD40, 0xD50, 0xD60, 0xD70,
            0xD80, 0xD90, 0xDA0, 0xDB0, 0xDC0, 0xDD0, 0xDE0, 0xDF0,
            0xDFF, 0xE08, 0xE10, 0xE18, 0xE20, 0xE28, 0xE30, 0xE38,
            0xE40, 0xE48, 0xE50, 0xE58, 0xE60, 0xE68, 0xE70, 0xE78,
            0xE80, 0xE88, 0xE90, 0xE98, 0xEA0, 0xEA8, 0xEB0, 0xEB8,
            0xEC0, 0xEC8, 0xED0, 0xED8, 0xEE0, 0xEE8, 0xEF0, 0xEF8,
            0xEFF, 0xF04, 0xF08, 0xF0C, 0xF10, 0xF14, 0xF18, 0xF1C,
            0xF20, 0xF24, 0xF28, 0xF2C, 0xF30, 0xF34, 0xF38, 0xF3C,
            0xF40, 0xF44, 0xF48, 0xF4C, 0xF50, 0xF54, 0xF58, 0xF5C,
            0xF60, 0xF64, 0xF68, 0xF6C, 0xF70, 0xF74, 0xF78, 0xF7C,
            0xF80, 0xF84, 0xF88, 0xF8C, 0xF90, 0xF94, 0xF98, 0xF9C,
            0xFA0, 0xFA4, 0xFA8, 0xFAC, 0xFB0, 0xFB4, 0xFB8, 0xFBC,
            0xFC0, 0xFC4, 0xFC8, 0xFCC, 0xFD0, 0xFD4, 0xFD8, 0xFDC,
            0xFE0, 0xFE4, 0xFE8, 0xFEC, 0xFF0, 0xFF4, 0xFF8, 0xFFF
    };

    static class Filter {
        int mode = 3; // LPK2_LPK1
        int k1 = 0xffff, k2 = 0xffff;

        Filter copy() {
            Filter f = new Filter();
            f.mode = mode;
            f.k1 = k1;
            f.k2 = k2;
            return f;
        }

        static Filter of(DivInstrument.ES5506 e) {
            Filter f = new Filter();
            f.mode = e.filterMode;
            f.k1 = e.k1;
            f.k2 = e.k2;
            return f;
        }
    }

    static class Envelope {
        int ecount;
        /** signed char */
        int lVRamp, rVRamp, k1Ramp, k2Ramp;
        boolean k1Slow, k2Slow;

        static Envelope of(DivInstrument.ES5506 e) {
            Envelope v = new Envelope();
            v.ecount = e.ecount;
            v.lVRamp = (byte) e.lVRamp;
            v.rVRamp = (byte) e.rVRamp;
            v.k1Ramp = (byte) e.k1Ramp;
            v.k2Ramp = (byte) e.k2Ramp;
            v.k1Slow = e.k1Slow;
            v.k2Slow = e.k2Slow;
            return v;
        }
    }

    static class PCM {
        boolean isNoteMap;
        int index = -1, next = -1;
        int note;
        double freqOffs = 1.0, nextFreqOffs = 1.0;
        boolean pause, direction;
        // unsigned int in furnace
        int bank, start, end, length, loopStart, loopEnd, nextPos;
        boolean setPos;
        int loopMode = LOOP_NONE;
    }

    static class Channel extends SharedChannel {
        final PCM pcm = new PCM();
        int nextFreq, nextNote, currNote;
        int volMacroMax = 0xfff, panMacroMax = 0xfff;
        /** unsigned short */
        int cr, crWriteVal, crDirVal;
        boolean crChanged, crDirValChanged, crDirValInit = true;

        // the changed flags of furnace, one boolean a bit
        boolean ncOffs, ncNote, ncFreq;
        boolean vcLVol, vcRVol, vcCa;
        boolean fcMode, fcK1, fcK2;
        boolean ecEcount, ecLVRamp, ecRVRamp, ecK1Ramp, ecK2Ramp;
        boolean pcIndex, pcSlice, pcPosition, pcLoopBank;

        // overwrite
        Filter owFilter = new Filter();
        Envelope owEnvelope = new Envelope();
        boolean owMode, owK1, owK2, owEcount, owLVRamp, owRVRamp, owK1Ramp, owK2Ramp;

        int ca;
        int k1Offs, k2Offs, k1Slide, k2Slide;
        int k1Prev = 0xffff, k2Prev = 0xffff;
        int lVol = 0xff, rVol = 0xff;
        int outLVol = 0xfff, outRVol = 0xfff;
        int resLVol = 0xfff, resRVol = 0xfff;
        Filter filter = new Filter();
        Envelope envelope = new Envelope();

        Channel(boolean linear) {
            super(0xff, linear);
            outVol = 0xfff;
        }

        void setAllNoteChanged() { ncOffs = ncNote = ncFreq = true; }
        void setAllVolChanged() { vcLVol = vcRVol = vcCa = true; }
        void setAllFilterChanged() { fcMode = fcK1 = fcK2 = true; }
        void setAllEnvChanged() { ecEcount = ecLVRamp = ecRVRamp = ecK1Ramp = ecK2Ramp = true; }
        void setAllPcmChanged() { pcIndex = pcSlice = pcPosition = pcLoopBank = true; }

        boolean anyOverwrite() {
            return owMode || owK1 || owK2 || owEcount || owLVRamp || owRVRamp || owK1Ramp || owK2Ramp;
        }
    }

    private final Channel[] chan = new Channel[32];
    private final boolean[] isMuted = new boolean[32];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private byte[] sampleMem = new byte[MEM_CAPACITY];
    private int sampleMemLen;
    private final int[] sampleOffES5506 = new int[32768];
    private int curPage;
    private int chanMax, initChanMax;
    private int volScale;
    private boolean amigaVol, amigaPitch;

    /** furnace's QueuedHostIntf: a 32 bit register write, and the chip cycles to wait after it */
    private record HostWrite(int addr, int val, int delay) {}

    private final java.util.ArrayDeque<HostWrite> hostIntf32 = new java.util.ArrayDeque<>();
    /** byte steps of the writes: {addr, val, delay, step} */
    private final java.util.ArrayDeque<int[]> hostIntf8 = new java.util.ArrayDeque<>();
    private int cycle;
    private final Es5506 es5506 = new Es5506((bank, address) -> {
        int i = (((bank & 3) << 21) | (address & 0x1fffff)) * 2;
        return i + 1 < sampleMem.length ? (short) ((sampleMem[i] & 0xff) | (sampleMem[i + 1] << 8)) : 0;
    });

    private void hostWrite(int a, int d, int delay) {
        hostIntf32.add(new HostWrite(a, d, delay));
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            while (!hostIntf32.isEmpty()) {
                HostWrite w = hostIntf32.poll();
                // furnace's write QueuedHostIntf(s, a, v, d) takes the delay and stores delay(0): writes never wait
                for (int st = 0; st < 4; st++) hostIntf8.add(new int[] {w.addr, w.val, 0, st});
            }
            es5506.tickPerf();
            if (cycle > 0) {
                cycle -= 2;
            } else {
                while (!hostIntf8.isEmpty()) {
                    int[] w = hostIntf8.poll();
                    int shift = 24 - (w[3] << 3);
                    es5506.hostW((w[0] << 2) + w[3], (w[1] >>> shift) & 0xff);
                    if (w[3] == 3 && w[2] > 0) cycle += w[2];
                    if (cycle > 0) break;
                }
            }
            for (int o = 0; o < 6; o++) {
                buf[o << 1][h] = (short) es5506.lout(o);
                buf[(o << 1) | 1][h] = (short) es5506.rout(o);
            }
        }
    }

    private double pitchOffset() {
        return 16 * 2048 * (chanMax + 1);
    }

    private void dumpReg(int a, int d) {
        dumpReg(a, d, 0);
    }

    private void dumpReg(int a, int d, int delay) {
        hostWrite(a, d, delay);
        if (dumpWrites) {
            addWrite((a << 2), (d >> 24) & 0xff);
            addWrite((a << 2) | 1, (d >> 16) & 0xff);
            addWrite((a << 2) | 2, (d >> 8) & 0xff);
            addWrite((a << 2) | 3, d & 0xff);
        }
    }

    private void dumpPage() {
        hostWrite(0xf, curPage, 0);
        if (dumpWrites) {
            addWrite(0x3c, 0);
            addWrite(0x3d, 0);
            addWrite(0x3e, 0);
            addWrite(0x3f, curPage);
        }
    }

    private void pageWrite(int p, int a, int d) {
        if (skipRegisterWrites) return;
        if (curPage != p) {
            curPage = p;
            dumpPage();
        }
        dumpReg(a, d);
    }

    private void pageWriteDelayed(int p, int a, int d, int delay) {
        if (skipRegisterWrites) return;
        if (curPage != p) {
            curPage = p;
            dumpPage();
        }
        dumpReg(a, d, delay);
    }

    private void pageWriteMask(int p, int pm, int a, int d) {
        if (skipRegisterWrites) return;
        if ((curPage & pm) != (p & pm)) {
            curPage = (curPage & ~pm) | (p & pm);
            dumpPage();
        }
        dumpReg(a, d);
    }

    private void crWrite(int c, int d) {
        if (skipRegisterWrites) return;
        if ((curPage & 0x5f) != (c & 0x5f)) {
            curPage = (curPage & ~0x5f) | (c & 0x5f);
            dumpPage();
        }
        chan[c].cr = d & 0xffff;
        hostWrite(0, chan[c].cr, 0);
        if (dumpWrites) {
            addWrite(0x0, 0);
            addWrite(0x1, 0);
            addWrite(0x2, (chan[c].cr >> 8) & 0xff);
            addWrite(0x3, chan[c].cr & 0xff);
        }
    }

    private static int loopFlagOf(int loopMode) {
        return switch (loopMode) {
            case DivSample.LOOP_FORWARD -> 0x0008;
            case DivSample.LOOP_PINGPONG -> 0x0018; // hardware support
            default -> 0; // no loop (backward is left out, as in furnace)
        };
    }

    private double freqOffsOf(DivSample s) {
        double center = s.centerRate;
        double off = center < 1 ? 1.0 : center / parent.getCenterRate();
        return ((amigaPitch && parent.song.compatFlags.linearPitch == 0) ? 16 : pitchOffset()) * off;
    }

    private void updateNoteChangesAsNeeded(int ch) {
        Channel c = chan[ch];
        if (c.ncOffs || c.ncNote || c.ncFreq) { // note value changed or frequency offset is changed
            if (c.ncOffs) {
                if (c.pcm.freqOffs != c.pcm.nextFreqOffs) {
                    c.pcm.freqOffs = c.pcm.nextFreqOffs;
                    c.nextFreq = c.calcBaseFreq(c.currNote);
                    c.ncFreq = true;
                    c.freqChanged = true;
                }
            }
            if (c.ncNote) {
                c.currNote = c.nextNote;
                int nextFreq = c.calcBaseFreq(c.nextNote);
                if (c.nextFreq != nextFreq) {
                    c.nextFreq = nextFreq;
                    c.ncFreq = true;
                }
            }
            if (c.ncFreq) {
                if (c.baseFreq != c.nextFreq) {
                    c.baseFreq = c.nextFreq;
                    c.freqChanged = true;
                }
            }
            c.ncOffs = c.ncNote = c.ncFreq = false;
        }
    }

    private void updatePCMChanges(int i) {
        Channel c = chan[i];
        if (!(c.pcIndex || c.pcSlice || c.pcPosition || c.pcLoopBank)) return;
        DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_ES5506);
        if (c.pcIndex) {
            int next = c.pcm.next;
            boolean sampleValid = false;
            if ((ins.amiga.useNoteMap && (next >= 0 && next < 180))
                    || (!ins.amiga.useNoteMap && (next >= 0 && next < parent.song.sample.size()))) {
                int sample = next;
                if (ins.amiga.useNoteMap) {
                    sample = ins.amiga.noteMap[next];
                }
                if (sample >= 0 && sample < parent.song.sample.size()) {
                    int offES5506 = sampleOffES5506[sample];
                    sampleValid = true;
                    c.pcm.index = sample;
                    c.pcm.isNoteMap = ins.amiga.useNoteMap;
                    DivSample s = parent.getSample(sample);
                    int loopMode = s.isLoopable() ? s.loopMode : LOOP_NONE;
                    int start = offES5506 << 10;
                    int length = s.samples - 1;
                    int end = start + (length << 11);
                    int nextBank = (offES5506 >>> 22) & 3;
                    double nextFreqOffs = freqOffsOf(s);
                    c.pcm.loopMode = loopMode;
                    c.pcm.bank = nextBank;
                    c.pcm.start = start;
                    c.pcm.end = end;
                    c.pcm.length = length;
                    // furnace assigns first and compares after, so loopBank is never set here
                    if (c.pcm.nextFreqOffs != nextFreqOffs) {
                        c.pcm.nextFreqOffs = nextFreqOffs;
                        c.ncOffs = true;
                    }
                }
            }
            if (sampleValid) {
                if (!c.keyOn) {
                    pageWrite(0x20 | i, 0x03, c.pcm.direction ? c.pcm.end : c.pcm.start);
                }
                c.pcSlice = true;
            }
            c.pcIndex = false;
        }
        if (c.pcSlice) {
            if (!c.keyOn) {
                if (c.pcm.index >= 0 && c.pcm.index < parent.song.sample.size()) {
                    DivSample s = parent.getSample(c.pcm.index);
                    int start = sampleOffES5506[c.pcm.index] << 10;
                    int nextLoopStart = (start + (s.loopStart << 11)) & 0xfffff800;
                    int nextLoopEnd = (start + (s.loopEnd << 11)) & 0xffffff80;
                    if (c.pcm.loopStart != nextLoopStart || c.pcm.loopEnd != nextLoopEnd) {
                        c.pcm.loopStart = nextLoopStart;
                        c.pcm.loopEnd = nextLoopEnd;
                        c.pcPosition = true;
                    }
                }
            }
            c.pcSlice = false;
        }
        if (c.pcPosition) {
            if (!c.keyOn) {
                pageWrite(0x20 | i, 0x01, c.pcm.loopMode == LOOP_NONE ? c.pcm.start : c.pcm.loopStart);
                pageWrite(0x20 | i, 0x02, c.pcm.loopMode == LOOP_NONE ? c.pcm.end : c.pcm.loopEnd);
            }
            c.pcPosition = false;
        }
        if (c.pcLoopBank) {
            if (!c.keyOn) {
                int loopFlag = (c.pcm.bank << 14) | (c.pcm.direction ? 0x0040 : 0x0000) | loopFlagOf(c.pcm.loopMode);
                c.crDirVal = (c.crDirVal & ~0x0040) | (c.pcm.direction ? 0x0040 : 0x0000);
                c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                c.crWriteVal = ((c.crWriteVal & ~0xe0fd) | loopFlag) & 0xffff;
                c.crDirValChanged = true;
                c.crChanged = true;
            }
            c.pcLoopBank = false;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i <= chanMax; i++) {
            Channel c = chan[i];
            if (c.crDirValInit) {
                c.crDirVal = es5506.regsR(i, 0) & 0x41;
                c.crDirValInit = false;
            }
            if (!c.crDirValChanged) {
                c.crDirVal = es5506.regsR(i, 0) & 0x41;
            }
            c.std.next();
            int k1 = c.k1Prev, k2 = c.k2Prev;
            // volume/panning macros
            if (c.std.vol.had) {
                int nextVol;
                if (amigaVol) {
                    nextVol = volScaleLinear(Math.min(64, c.vol), Math.min(64, c.std.vol.val), 64);
                } else {
                    nextVol = volScaleLog((0xfff * c.vol) / 0xff, (0xfff * c.std.vol.val) / c.volMacroMax, 0xfff);
                }
                if (c.outVol != nextVol) {
                    c.outVol = nextVol;
                    c.vcLVol = true;
                    c.vcRVol = true;
                }
            }
            if (c.std.panL.had) {
                int nextLVol = volScaleLog((0xfff * c.lVol) / 0xff, (0xfff * c.std.panL.val) / c.panMacroMax, 0xfff);
                if (c.outLVol != nextLVol) {
                    c.outLVol = nextLVol;
                    c.vcLVol = true;
                }
            }
            if (c.std.panR.had) {
                int nextRVol = volScaleLog((0xfff * c.rVol) / 0xff, (0xfff * c.std.panR.val) / c.panMacroMax, 0xfff);
                if (c.outRVol != nextRVol) {
                    c.outRVol = nextRVol;
                    c.vcRVol = true;
                }
            }
            // arpeggio/pitch macros, frequency related
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.nextNote = parent.calcArp(c.note, c.std.arp.val);
                }
                c.ncNote = true;
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -2048, 2048);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            // phase reset macro
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    c.keyOn = true;
                }
            }
            // filter macros
            if (c.std.duty.had) {
                if (c.filter.mode != (c.std.duty.val & 3)) {
                    c.filter.mode = c.std.duty.val & 3;
                    c.fcMode = true;
                }
            }
            if (c.std.ex1.had) {
                switch (c.std.ex1.mode) {
                    case 0: // absolute
                        if (c.filter.k1 != (c.std.ex1.val & 0xffff)) {
                            c.filter.k1 = c.std.ex1.val & 0xffff;
                            c.fcK1 = true;
                        }
                        break;
                    case 1: // relative
                        if (c.k1Offs != c.std.ex1.val) {
                            c.k1Offs = c.std.ex1.val;
                            c.fcK1 = true;
                        }
                        break;
                    default:
                        break;
                }
            }
            if (c.std.ex2.had) {
                switch (c.std.ex2.mode) {
                    case 0: // absolute
                        if (c.filter.k2 != (c.std.ex2.val & 0xffff)) {
                            c.filter.k2 = c.std.ex2.val & 0xffff;
                            c.fcK2 = true;
                        }
                        break;
                    case 1: // relative (sic: furnace takes ex1 here)
                        if (c.k2Offs != c.std.ex1.val) {
                            c.k2Offs = c.std.ex1.val;
                            c.fcK2 = true;
                        }
                        break;
                    default:
                        break;
                }
            }
            // envelope macros
            if (c.std.ex3.had) {
                if (c.envelope.ecount != (c.std.ex3.val & 0x1ff)) {
                    c.envelope.ecount = c.std.ex3.val & 0x1ff;
                    c.ecEcount = true;
                }
            }
            if (c.std.ex4.had) {
                if (c.envelope.lVRamp != (byte) c.std.ex4.val) {
                    c.envelope.lVRamp = (byte) c.std.ex4.val;
                    c.ecLVRamp = true;
                }
            }
            if (c.std.ex5.had) {
                if (c.envelope.rVRamp != (byte) c.std.ex5.val) {
                    c.envelope.rVRamp = (byte) c.std.ex5.val;
                    c.ecRVRamp = true;
                }
            }
            if (c.std.ex6.had) {
                if (c.envelope.k1Ramp != (byte) c.std.ex6.val) {
                    c.envelope.k1Ramp = (byte) c.std.ex6.val;
                    c.ecK1Ramp = true;
                }
            }
            if (c.std.ex7.had) {
                if (c.envelope.k2Ramp != (byte) c.std.ex7.val) {
                    c.envelope.k2Ramp = (byte) c.std.ex7.val;
                    c.ecK2Ramp = true;
                }
            }
            if (c.std.ex8.had) {
                if (c.envelope.k1Slow != ((c.std.ex8.val & 1) != 0)) {
                    c.envelope.k1Slow = (c.std.ex8.val & 1) != 0;
                    c.ecK1Ramp = true;
                }
                if (c.envelope.k2Slow != ((c.std.ex8.val & 2) != 0)) {
                    c.envelope.k2Slow = (c.std.ex8.val & 2) != 0;
                    c.ecK2Ramp = true;
                }
            }
            // filter slide
            if (!c.keyOn) {
                if (c.k1Slide != 0) {
                    int next = Math.clamp(c.filter.k1 + c.k1Slide, 0, 65535);
                    if (c.filter.k1 != next) {
                        c.filter.k1 = next;
                        c.fcK1 = true;
                    }
                }
                if (c.k2Slide != 0) {
                    int next = Math.clamp(c.filter.k2 + c.k2Slide, 0, 65535);
                    if (c.filter.k2 != next) {
                        c.filter.k2 = next;
                        c.fcK2 = true;
                    }
                }
            }
            // channel assignment
            if (c.active && c.std.fb.had) {
                int ca = Math.clamp(c.std.fb.val, 0, 5);
                if (c.ca != ca) {
                    c.ca = ca;
                    if (!c.keyOn) {
                        c.vcCa = true;
                    }
                }
            }
            // control macros
            if (c.active && c.std.alg.had) {
                if (c.pcm.pause != ((c.std.alg.val & 1) != 0)) {
                    c.pcm.pause = (c.std.alg.val & 1) != 0;
                    if (!c.keyOn) {
                        c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                        c.crWriteVal = (c.crWriteVal & ~0x0002) | (c.pcm.pause ? 0x0002 : 0x0000);
                        c.crChanged = true;
                    }
                }
                if (c.pcm.direction != ((c.std.alg.val & 2) != 0)) {
                    c.pcm.direction = (c.std.alg.val & 2) != 0;
                    if (!c.keyOn) {
                        c.crDirVal = (c.crDirVal & ~0x0040) | (c.pcm.direction ? 0x0040 : 0x0000);
                        c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                        c.crDirValChanged = true;
                        c.crChanged = true;
                    }
                }
            }
            // update registers
            if (c.vcLVol || c.vcRVol || c.vcCa) {
                // calculate volume (16 bit)
                if (c.vcLVol) {
                    if (amigaVol) {
                        c.resLVol = volScaleLog(AMIGA_VOL_TABLE[Math.clamp(c.outVol, 0, 64)], c.outLVol, 0xfff);
                    } else {
                        c.resLVol = volScaleLog(c.outVol, c.outLVol, 0xfff);
                    }
                    c.resLVol -= volScale;
                    if (c.resLVol < 0) c.resLVol = 0;
                    c.resLVol <<= 4;
                    if (!c.keyOn && c.active) {
                        pageWrite(i, 0x02, c.resLVol);
                    }
                }
                if (c.vcRVol) {
                    if (amigaVol) {
                        c.resRVol = volScaleLog(AMIGA_VOL_TABLE[Math.clamp(c.outVol, 0, 64)], c.outRVol, 0xfff);
                    } else {
                        c.resRVol = volScaleLog(c.outVol, c.outRVol, 0xfff);
                    }
                    c.resRVol -= volScale;
                    if (c.resRVol < 0) c.resRVol = 0;
                    c.resRVol <<= 4;
                    if (!c.keyOn && c.active) {
                        pageWrite(i, 0x04, c.resRVol);
                    }
                }
                if (c.vcCa) {
                    c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                    c.crWriteVal = (c.crWriteVal & ~0x1c00) | (c.ca << 10);
                    c.crChanged = true;
                }
                c.vcLVol = c.vcRVol = c.vcCa = false;
            }
            updatePCMChanges(i);
            if (c.fcMode || c.fcK1 || c.fcK2) {
                if (!c.keyOn) {
                    if (c.fcMode) {
                        c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                        c.crWriteVal = (c.crWriteVal & ~0x0300) | (c.filter.mode << 8);
                        c.crChanged = true;
                    }
                    if (c.fcK2) {
                        if (c.std.ex2.mode != 0) { // relative
                            k2 = Math.clamp(c.filter.k2 + c.k2Offs, 0, 65535);
                        } else {
                            k2 = c.filter.k2;
                        }
                    }
                    if (c.fcK1) {
                        if (c.std.ex1.mode != 0) { // relative
                            k1 = Math.clamp(c.filter.k1 + c.k1Offs, 0, 65535);
                        } else {
                            k1 = c.filter.k1;
                        }
                    }
                }
                c.fcMode = c.fcK1 = c.fcK2 = false;
            }
            if (c.ecEcount || c.ecLVRamp || c.ecRVRamp || c.ecK1Ramp || c.ecK2Ramp) {
                if (!c.keyOn) {
                    if (c.ecLVRamp) {
                        pageWrite(i, 0x03, (c.envelope.lVRamp & 0xff) << 8);
                    }
                    if (c.ecRVRamp) {
                        pageWrite(i, 0x05, (c.envelope.rVRamp & 0xff) << 8);
                    }
                    if (c.ecEcount) {
                        pageWrite(i, 0x06, c.envelope.ecount);
                    }
                    if (c.ecK2Ramp) {
                        pageWrite(i, 0x08, ((c.envelope.k2Ramp & 0xff) << 8) | (c.envelope.k2Slow ? 1 : 0));
                    }
                    if (c.ecK1Ramp) {
                        pageWrite(i, 0x0a, ((c.envelope.k1Ramp & 0xff) << 8) | (c.envelope.k1Slow ? 1 : 0));
                    }
                }
                c.ecEcount = c.ecLVRamp = c.ecRVRamp = c.ecK1Ramp = c.ecK2Ramp = false;
            }
            updateNoteChangesAsNeeded(i);
            if (c.pcm.setPos) {
                if (c.active) {
                    int start = c.pcm.start;
                    int end = c.pcm.length;
                    int pos = c.pcm.direction ? (end - c.pcm.nextPos) : c.pcm.nextPos;
                    if ((c.pcm.direction && pos != 0) || (!c.pcm.direction && Integer.compareUnsigned(pos, end) < 0)) {
                        pageWrite(0x20 | i, 0x03, start + (pos << 11));
                    }
                } else {
                    // force keyon
                    c.keyOn = true;
                }
                c.pcm.setPos = false;
            } else {
                c.pcm.nextPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (amigaPitch && parent.song.compatFlags.linearPitch == 0) {
                    // TODO: why is it 2???
                    c.freq = c.calcFreq(2);
                    if (c.rawFreq) {
                        c.freq &= 65535;
                    }
                    c.freq = c.freq == 0 ? 0x1ffff : (int) (pitchOffset() * (COLOR_NTSC / c.freq) / (chipClock / 16.0));
                    c.freq = Math.clamp(c.freq, 0, 0x1ffff);
                } else {
                    c.freq = c.calcFreq(2);
                    if (!c.rawFreq) {
                        c.freq = Math.clamp(c.freq, 0, 0x1ffff);
                    }
                }
                if (c.keyOn) {
                    if (c.pcm.index >= 0 && c.pcm.index < parent.song.sample.size()) {
                        int ind = c.pcm.index;
                        DivSample s = parent.getSample(ind);
                        c.pcm.loopStart = (c.pcm.start + (s.loopStart << 11)) & 0xfffff800;
                        c.pcm.loopEnd = (c.pcm.start + (s.loopEnd << 11)) & 0xffffff80;
                        c.pcm.freqOffs = freqOffsOf(s);
                        c.pitchTable = samplePitchTable.get(ind);
                        int startPos = c.pcm.direction ? c.pcm.end : c.pcm.start;
                        if (c.pcm.nextPos != 0) {
                            int start = c.pcm.start;
                            int end = c.pcm.length;
                            startPos = start + ((c.pcm.direction ? (end - c.pcm.nextPos) : c.pcm.nextPos) << 11);
                            c.pcm.nextPos = 0;
                        }
                        c.k1Prev = 0xffff;
                        c.k2Prev = 0xffff;
                        crWrite(i, 0x0303); // wipeout CR
                        pageWrite(i, 0x06, 0); // clear ECOUNT
                        pageWrite(0x20 | i, 0x03, startPos); // set ACCUM to start address
                        pageWrite(i, 0x07, 0xffff); // set K1 and K2 to 0xffff
                        pageWriteDelayed(i, 0x09, 0xffff, (chanMax + 1) * 4 * 2); // needs to 4 sample period delay
                        pageWrite(i, 0x01, c.freq);
                        pageWrite(0x20 | i, 0x01, c.pcm.loopMode == LOOP_NONE ? c.pcm.start : c.pcm.loopStart);
                        pageWrite(0x20 | i, 0x02, c.pcm.loopMode == LOOP_NONE ? c.pcm.end : c.pcm.loopEnd);
                        // initialize overwrite
                        if (c.anyOverwrite()) {
                            if (c.owMode) c.filter.mode = c.owFilter.mode;
                            if (c.owK1) c.filter.k1 = c.owFilter.k1;
                            if (c.owK2) c.filter.k2 = c.owFilter.k2;
                            if (c.owEcount) c.envelope.ecount = c.owEnvelope.ecount;
                            if (c.owLVRamp) c.envelope.lVRamp = c.owEnvelope.lVRamp;
                            if (c.owRVRamp) c.envelope.rVRamp = c.owEnvelope.rVRamp;
                            if (c.owK1Ramp) {
                                c.envelope.k1Ramp = c.owEnvelope.k1Ramp;
                                c.envelope.k1Slow = c.owEnvelope.k1Slow;
                            }
                            if (c.owK2Ramp) {
                                c.envelope.k2Ramp = c.owEnvelope.k2Ramp;
                                c.envelope.k2Slow = c.owEnvelope.k2Slow;
                            }
                            c.owMode = c.owK1 = c.owK2 = c.owEcount = c.owLVRamp = c.owRVRamp = c.owK1Ramp = c.owK2Ramp = false;
                        }
                        // initialize envelope
                        pageWrite(i, 0x03, (c.envelope.lVRamp & 0xff) << 8);
                        pageWrite(i, 0x05, (c.envelope.rVRamp & 0xff) << 8);
                        pageWrite(i, 0x0a, ((c.envelope.k1Ramp & 0xff) << 8) | (c.envelope.k1Slow ? 1 : 0));
                        pageWrite(i, 0x08, ((c.envelope.k2Ramp & 0xff) << 8) | (c.envelope.k2Slow ? 1 : 0));
                        // initialize filter
                        c.crWriteVal = (c.crWriteVal & ~0xc300) | ((c.pcm.bank << 14) | (c.filter.mode << 8));
                        c.crChanged = true;
                        if (c.std.ex2.mode != 0 && c.std.ex2.had) {
                            k2 = Math.clamp(c.filter.k2 + c.k2Offs, 0, 65535);
                        } else {
                            k2 = c.filter.k2;
                        }
                        pageWrite(i, 0x07, k2);
                        c.k2Prev = k2;
                        if (c.std.ex1.mode != 0 && c.std.ex1.had) {
                            k1 = Math.clamp(c.filter.k1 + c.k1Offs, 0, 65535);
                        } else {
                            k1 = c.filter.k1;
                        }
                        pageWrite(i, 0x09, k1);
                        c.k1Prev = k1;
                        pageWrite(i, 0x02, c.resLVol);
                        pageWrite(i, 0x04, c.resRVol);
                        int loopFlag = (c.ca << 10) | (c.pcm.direction ? 0x0040 : 0x0000) | loopFlagOf(c.pcm.loopMode);
                        if (c.pcm.pause) {
                            loopFlag |= 0x0002;
                        }
                        // run sample
                        c.crDirVal = (c.crDirVal & ~0x0040) | (c.pcm.direction ? 0x0040 : 0x0000);
                        c.crWriteVal = (c.crWriteVal & ~0x41) | c.crDirVal;
                        c.crWriteVal = ((c.crWriteVal & ~0x3cff) | loopFlag) & 0xffff;
                        c.crDirValChanged = true;
                        c.crChanged = true;
                        pageWrite(i, 0x06, c.envelope.ecount);
                    }
                }
                if (c.keyOff) {
                    c.crWriteVal = 0x0303;
                    c.crChanged = true;
                    crWrite(i, 0x0303); // wipeout CR
                } else if (!c.keyOn && c.active) {
                    pageWrite(i, 0x01, c.freq);
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (!c.keyOn && c.active) {
                if (c.k2Prev != k2) {
                    pageWrite(i, 0x07, k2);
                    c.k2Prev = k2;
                }
                if (c.k1Prev != k1) {
                    pageWrite(i, 0x09, k1);
                    c.k1Prev = k1;
                }
            }
            if (c.crChanged) {
                crWrite(i, c.crWriteVal);
                c.crChanged = false;
                if (c.crDirValChanged) {
                    c.crDirValInit = true;
                    c.crDirValChanged = false;
                }
            }
        }
    }

    private void setFromIns(Channel ch, DivInstrument ins) {
        ch.volMacroMax = (ins.type == DivInstrument.INS_AMIGA || amigaVol) ? 64 : 0xfff;
        ch.panMacroMax = ins.type == DivInstrument.INS_AMIGA ? 127 : 0xfff;
        ch.filter = Filter.of(ins.es5506);
        ch.envelope = Envelope.of(ins.es5506);
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_ES5506);
                boolean sampleValid = false;
                if (value != NOTE_NULL) {
                    int sample = ins.amiga.getSample(value);
                    ch.pitchTable = samplePitchTable.get(sample);
                    ch.sampleNote = value;
                    if (sample >= 0 && sample < parent.song.sample.size()) {
                        sampleValid = true;
                        ch.pcm.next = ins.amiga.useNoteMap ? value : sample;
                        value = ins.amiga.getFreq(value);
                        ch.sampleNoteDelta = value - ch.sampleNote;
                        ch.pcm.note = value;
                        setFromIns(ch, ins);
                    } else {
                        ch.sampleNoteDelta = 0;
                    }
                } else {
                    int sample = ins.amiga.getSample(ch.sampleNote);
                    ch.pitchTable = samplePitchTable.get(sample);
                    if (sample >= 0 && sample < parent.song.sample.size()) {
                        sampleValid = true;
                        ch.pcm.next = ins.amiga.useNoteMap ? ch.sampleNote : sample;
                        value = ins.amiga.getFreq(ch.sampleNote);
                        ch.pcm.note = value;
                        setFromIns(ch, ins);
                    } else {
                        ch.sampleNoteDelta = 0;
                    }
                }
                if (!sampleValid) {
                    ch.pcm.index = ch.pcm.next = -1;
                    ch.sampleNoteDelta = 0;
                    ch.filter = new Filter();
                    ch.envelope = new Envelope();
                }
                if (value != NOTE_NULL) {
                    ch.note = value;
                    ch.nextNote = ch.note;
                    ch.pcm.nextFreqOffs = ch.pcm.freqOffs;
                    ch.freqChanged = true;
                    ch.setAllPcmChanged();
                    ch.setAllNoteChanged();
                    ch.setAllVolChanged();
                    updatePCMChanges(c.chan);
                    updateNoteChangesAsNeeded(c.chan);
                }
                if (!ch.std.vol.will) {
                    ch.outVol = amigaVol ? ch.vol : (0xfff * ch.vol) / 0xff;
                }
                if (amigaVol) {
                    if (!ch.std.panL.will) ch.outLVol = AMIGA_PAN_TABLE[(ch.lVol >> 1) & 127];
                    if (!ch.std.panR.will) ch.outRVol = AMIGA_PAN_TABLE[(ch.rVol >> 1) & 127];
                } else {
                    if (!ch.std.panL.will) ch.outLVol = (0xfff * ch.lVol) / 0xff;
                    if (!ch.std.panR.will) ch.outRVol = (0xfff * ch.rVol) / 0xff;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                break;
            }
            case NOTE_OFF:
                ch.filter = new Filter();
                ch.envelope = new Envelope();
                ch.active = false;
                ch.keyOff = true;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = amigaVol ? c.value : (0xfff * c.value) / 0xff;
                        ch.setAllVolChanged();
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PANNING:
                if (ch.ca != 0) {
                    ch.ca = 0;
                    ch.vcCa = true;
                }
                if (ch.lVol != c.value) {
                    ch.lVol = c.value;
                    if (!ch.std.panL.has) {
                        ch.outLVol = amigaVol ? AMIGA_PAN_TABLE[(c.value >> 1) & 127] : (0xfff * c.value) / 0xff;
                        ch.vcLVol = true;
                    }
                }
                if (ch.rVol != c.value2) {
                    ch.rVol = c.value2;
                    if (!ch.std.panR.has) {
                        ch.outRVol = amigaVol ? AMIGA_PAN_TABLE[(c.value2 >> 1) & 127] : (0xfff * c.value2) / 0xff;
                        ch.vcRVol = true;
                    }
                }
                break;
            case SURROUND_PANNING: {
                int ca = Math.clamp(c.value >> 1, 0, 5);
                if (ch.ca != ca) {
                    ch.ca = ca;
                    ch.vcCa = true;
                }
                if ((c.value & 1) == 0) {
                    if (ch.lVol != c.value2) {
                        ch.lVol = c.value2;
                        if (!ch.std.panL.has) {
                            ch.outLVol = (0xfff * c.value2) / 0xff;
                            ch.vcLVol = true;
                        }
                    }
                } else {
                    if (ch.rVol != c.value2) {
                        ch.rVol = c.value2;
                        if (!ch.std.panR.has) {
                            ch.outRVol = (0xfff * c.value2) / 0xff;
                            ch.vcRVol = true;
                        }
                    }
                }
                break;
            }
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            // filter commands
            case ES5506_FILTER_MODE:
                if (!ch.active) {
                    if (!ch.owMode) {
                        ch.owFilter.mode = ch.filter.mode;
                        ch.owMode = true;
                    }
                    ch.owFilter.mode = c.value & 3;
                }
                ch.filter.mode = c.value & 3;
                ch.fcMode = true;
                break;
            case ES5506_FILTER_K1:
                if (!ch.active) {
                    if (!ch.owK1) {
                        ch.owFilter.k1 = ch.filter.k1;
                        ch.owK1 = true;
                    }
                    ch.owFilter.k1 = (ch.owFilter.k1 & ~c.value2) | (c.value & c.value2);
                }
                ch.filter.k1 = (ch.filter.k1 & ~c.value2) | (c.value & c.value2);
                ch.fcK1 = true;
                break;
            case ES5506_FILTER_K2:
                if (!ch.active) {
                    if (!ch.owK2) {
                        ch.owFilter.k2 = ch.filter.k2;
                        ch.owK2 = true;
                    }
                    ch.owFilter.k2 = (ch.owFilter.k2 & ~c.value2) | (c.value & c.value2);
                }
                ch.filter.k2 = (ch.filter.k2 & ~c.value2) | (c.value & c.value2);
                ch.fcK2 = true;
                break;
            case ES5506_FILTER_K1_SLIDE:
                ch.k1Slide = c.value2 != 0 ? -c.value : c.value;
                break;
            case ES5506_FILTER_K2_SLIDE:
                ch.k2Slide = c.value2 != 0 ? -c.value : c.value;
                break;
            // envelope commands
            case ES5506_ENVELOPE_COUNT:
                if (!ch.active) {
                    if (!ch.owEcount) {
                        ch.owEnvelope.ecount = ch.envelope.ecount;
                        ch.owEcount = true;
                    }
                    ch.owEnvelope.ecount = c.value & 0x1ff;
                }
                ch.envelope.ecount = c.value & 0x1ff;
                ch.ecEcount = true;
                break;
            case ES5506_ENVELOPE_LVRAMP:
                if (!ch.active) {
                    if (!ch.owLVRamp) {
                        ch.owEnvelope.lVRamp = ch.envelope.lVRamp;
                        ch.owLVRamp = true;
                    }
                    ch.owEnvelope.lVRamp = (byte) c.value;
                }
                ch.envelope.lVRamp = (byte) c.value;
                ch.ecLVRamp = true;
                break;
            case ES5506_ENVELOPE_RVRAMP:
                if (!ch.active) {
                    if (!ch.owRVRamp) {
                        ch.owEnvelope.rVRamp = ch.envelope.rVRamp;
                        ch.owRVRamp = true;
                    }
                    ch.owEnvelope.rVRamp = (byte) c.value;
                }
                ch.envelope.rVRamp = (byte) c.value;
                ch.ecRVRamp = true;
                break;
            case ES5506_ENVELOPE_K1RAMP:
                if (!ch.active) {
                    if (!ch.owK1Ramp) {
                        ch.owEnvelope.k1Ramp = ch.envelope.k1Ramp;
                        ch.owEnvelope.k1Slow = ch.envelope.k1Slow;
                        ch.owK1Ramp = true;
                    }
                    ch.owEnvelope.k1Ramp = (byte) c.value;
                    ch.owEnvelope.k1Slow = (c.value2 & 1) != 0;
                }
                ch.envelope.k1Ramp = (byte) c.value;
                ch.envelope.k1Slow = (c.value2 & 1) != 0;
                ch.ecK1Ramp = true;
                break;
            case ES5506_ENVELOPE_K2RAMP:
                if (!ch.active) {
                    if (!ch.owK2Ramp) {
                        ch.owEnvelope.k2Ramp = ch.envelope.k2Ramp;
                        ch.owEnvelope.k2Slow = ch.envelope.k2Slow;
                        ch.owK2Ramp = true;
                    }
                    ch.owEnvelope.k2Ramp = (byte) c.value;
                    ch.owEnvelope.k2Slow = (c.value2 & 1) != 0;
                }
                ch.envelope.k2Ramp = (byte) c.value;
                ch.envelope.k2Slow = (c.value2 & 1) != 0;
                ch.ecK2Ramp = true;
                break;
            // controls
            case ES5506_PAUSE:
                if (ch.active) {
                    if (ch.pcm.pause != ((c.value & 1) != 0)) {
                        ch.pcm.pause = (c.value & 1) != 0;
                        ch.crWriteVal = (ch.crWriteVal & ~0x41) | ch.crDirVal;
                        ch.crWriteVal = (ch.crWriteVal & ~0x0002) | (ch.pcm.pause ? 0x0002 : 0x0000);
                        ch.crChanged = true;
                    }
                }
                break;
            case NOTE_PORTA: {
                int value = c.value;
                int nextFreq = ch.baseFreq;
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                boolean return2 = false;
                if (amigaPitch && parent.song.compatFlags.linearPitch == 0) {
                    value *= 16;
                }
                if (destFreq > nextFreq) {
                    nextFreq += value;
                    if (nextFreq >= destFreq) {
                        nextFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    nextFreq -= value;
                    if (nextFreq <= destFreq) {
                        nextFreq = destFreq;
                        return2 = true;
                    }
                }
                ch.nextFreq = nextFreq;
                ch.ncFreq = true;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case LEGATO:
                ch.note = c.value;
                ch.nextNote = ch.note + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0);
                ch.ncNote = true;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_ES5506));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.nextNote = ch.note;
                    ch.ncNote = true;
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.pcm.nextPos = c.value;
                ch.pcm.setPos = true;
                break;
            case SAMPLE_DIR:
                if (ch.pcm.direction != ((c.value & 1) != 0)) {
                    ch.pcm.direction = (c.value & 1) != 0;
                    ch.crDirVal = (ch.crDirVal & ~0x0040) | (ch.pcm.direction ? 0x0040 : 0x0000);
                    ch.crWriteVal = (ch.crWriteVal & ~0x41) | ch.crDirVal;
                    ch.crDirValChanged = true;
                    ch.crChanged = true;
                }
                break;
            case GET_VOLMAX:
                return amigaVol ? 64 : 255;
            case MACRO_OFF:
                ch.std.mask(c.value, true);
                break;
            case MACRO_ON:
                ch.std.mask(c.value, false);
                break;
            case MACRO_RESTART:
                ch.std.restart(c.value);
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        es5506.setMute(ch, mute);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i <= chanMax; i++) {
            Channel c = chan[i];
            c.insChanged = true;
            c.freqChanged = true;
            c.setAllNoteChanged();
            c.setAllVolChanged();
            c.setAllFilterChanged();
            c.setAllEnvChanged();
            c.setAllPcmChanged();
        }
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[ch].std;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 32; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 32; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void reset() {
        hostIntf32.clear();
        hostIntf8.clear();
        for (int i = 0; i < 32; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].vol = amigaVol ? 64 : 255;
            chan[i].outVol = amigaVol ? 64 : 255;
            chan[i].std.setEngine(parent);
        }
        es5506.reset();
        for (int i = 0; i < 32; i++) es5506.setMute(i, isMuted[i]);
        cycle = 0;
        curPage = 0;
        chanMax = initChanMax;
        pageWriteMask(0x00, 0x60, 0x0b, chanMax);
        pageWriteMask(0x00, 0x60, 0x0b, 0x1f);
        // set serial output to I2S-ish, 16 bit
        pageWriteMask(0x20, 0x60, 0x0a, 0x01);
        pageWriteMask(0x20, 0x60, 0x0b, 0x11);
        pageWriteMask(0x20, 0x60, 0x0c, 0x20);
        pageWriteMask(0x00, 0x60, 0x0c, 0x08); // reset serial output
    }

    @Override
    public int getOutputCount() {
        return 12;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        if (amigaPitch && !linear) {
            samplePitchTable.update(chan, parent.song.tuning, COLOR_NTSC, 1, 0xffff, true, linear, sample);
        } else {
            samplePitchTable.update(chan, parent.song.tuning, chipClock, pitchOffset(), 0x1ffff, false, linear, sample);
        }
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1ffff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 16000000;
        checkCustomClock(flags);
        initChanMax = Math.max(4, flags.getInt("channels", 0x1f) & 0x1f);
        volScale = 4095 - flags.getInt("volScale", 4095);
        amigaVol = flags.getBool("amigaVol", false);
        amigaPitch = flags.getBool("amigaPitch", false);
        chanMax = initChanMax;
        pageWriteMask(0x00, 0x60, 0x0b, chanMax);
        rate = chipClock / (16 * (initChanMax + 1)); // 2 E clock tick (16 CLKIN tick) per voice / 4
        notifyPitchTable(-1);
    }

    @Override
    public byte[] getSampleMem(int index) {
        return index == 0 ? sampleMem : null;
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_CAPACITY : 0;
    }

    @Override
    public int getSampleMemUsage(int index) {
        return index == 0 ? sampleMemLen : 0;
    }

    @Override
    public int getSampleMemOffset(int index) {
        return index == 0 ? MEM_OFFSET : 0;
    }

    /** sampleMem is 16 bit words, little endian, at byte position pos */
    private void putWord(int pos, short v) {
        sampleMem[pos] = (byte) v;
        sampleMem[pos + 1] = (byte) (v >> 8);
    }

    @Override
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOffES5506, 0);
        // add silent at begin and end of each bank for reverse playback and add 1 for loop
        int memPos = MEM_OFFSET;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffES5506[i] = 0;
                continue;
            }
            int length = s.length[DivSample.DEPTH_16BIT];
            // fit sample size to single bank size
            if (length > 4194304 - MEM_OFFSET) {
                length = 4194304 - MEM_OFFSET;
            }
            if ((memPos & 0xc00000) != ((memPos + length + MEM_OFFSET) & 0xc00000)) {
                memPos = ((memPos + 0x3fffff) & 0xffc00000) + MEM_OFFSET;
            }
            if (memPos >= MEM_CAPACITY - MEM_OFFSET) {
                break;
            }
            short[] d16 = s.data16;
            int n = memPos + length >= MEM_CAPACITY - MEM_OFFSET ? (MEM_CAPACITY - MEM_OFFSET) - memPos : length;
            if (d16 != null) {
                for (int k = 0; k < n / 2 && k < d16.length; k++) putWord(memPos + k * 2, d16[k]);
            }
            if (memPos + length < MEM_CAPACITY - MEM_OFFSET) {
                // inject loop sample
                if (d16 != null && s.loop && s.loopEnd >= 0 && s.loopEnd <= s.samples && s.loopStart >= 0 && s.loopStart < s.samples) {
                    putWord(memPos + s.loopEnd * 2, d16[s.loopStart]);
                    if (s.loopEnd >= s.samples) length += 2;
                }
            }
            sampleOffES5506[i] = memPos;
            memPos += length;
        }
        sampleMemLen = memPos + 256;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        volScale = 0;
        curPage = 0;
        for (int i = 0; i < 32; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sampleMem = new byte[MEM_CAPACITY];
        sampleMemLen = 0;
        setFlags(flags);
        reset();
        return 32;
    }
}
