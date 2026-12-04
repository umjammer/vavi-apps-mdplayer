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

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.pwrnoise.PowerNoise;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Power Noise (port of platform/powernoise.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPowerNoise extends DivDispatch {

    /** pnQualityRender's default, 3 */
    private static final int CORE_QUALITY = 32;

    static class SlopePortion {
        int len, offset;
        boolean clip, reset, dir;

        SlopePortion(int l, int o) {
            len = l;
            offset = o;
        }
    }

    static class Channel extends SharedChannel {
        int fNum;
        int initLFSR = 0x5555;
        int octave, pan = 255, tapA = 1, tapB = 2, octaveOff;
        boolean slope, am, tapBEnable;
        SlopePortion slopeA = new SlopePortion(255, 1), slopeB = new SlopePortion(0, 0);

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable(), slopePitchTable = new DivPitchTable();
    private final PowerNoise pn = new PowerNoise();
    private final short[] lr = new short[2];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        if (skipRegisterWrites) return;
        pn.write(a & 0xff, v & 0xff);
    }

    private void chWrite(int c, int a, int v) {
        w((c << 3) | (a + 1), v);
    }

    private static int noiseCtl(boolean enable, boolean am, boolean tapB) {
        return (enable ? 0x80 : 0) | (am ? 0x02 : 0) | (tapB ? 0x01 : 0);
    }

    private static int slopeCtl(boolean enable, boolean rst, SlopePortion a, SlopePortion b) {
        return (enable ? 0x80 : 0) | (rst ? 0x40 : 0) | (a.clip ? 0x20 : 0) | (b.clip ? 0x10 : 0)
                | (a.reset ? 0x08 : 0) | (b.reset ? 0x04 : 0) | (a.dir ? 0x02 : 0) | (b.dir ? 0x01 : 0);
    }

    private static int volPan(int v, int p) {
        return ((v * (p >> 4) / 15) << 4) | ((v * (p & 0xf) / 15) & 0xf);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            pn.step(CORE_QUALITY, lr);
            buf[0][h] = lr[0];
            buf[1][h] = lr[1];
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.ex1.had) {
                int val = c.std.ex1.val;
                if (c.slope) {
                    c.slopeA.clip = (val & 0x20) != 0;
                    c.slopeB.clip = (val & 0x10) != 0;
                    c.slopeA.reset = (val & 0x08) != 0;
                    c.slopeB.reset = (val & 0x04) != 0;
                    c.slopeA.dir = (val & 0x02) != 0;
                    c.slopeB.dir = (val & 0x01) != 0;
                    chWrite(i, 0, slopeCtl(c.active, false, c.slopeA, c.slopeB));
                } else {
                    c.am = (val & 0x02) != 0;
                    c.tapBEnable = (val & 0x01) != 0;
                    chWrite(i, 0, noiseCtl(c.active, c.am, c.tapBEnable));
                }
            }
            if (c.slope) {
                if (c.std.ex2.had) {
                    c.slopeA.len = c.std.ex2.val & 0xff;
                    chWrite(i, 3, c.std.ex2.val);
                }
                if (c.std.ex3.had) {
                    c.slopeB.len = c.std.ex3.val & 0xff;
                    chWrite(i, 4, c.std.ex3.val);
                }
                if (c.std.ex6.had) c.slopeA.offset = c.std.ex6.val & 0xff;
                if (c.std.ex7.had) c.slopeB.offset = c.std.ex7.val & 0xff;
                if (c.std.ex6.had || c.std.ex7.had) chWrite(i, 5, (c.slopeA.offset << 4) | c.slopeB.offset);
            } else {
                if (c.std.ex4.had) c.tapA = c.std.ex4.val & 0xff;
                if (c.std.ex5.had) c.tapB = c.std.ex5.val & 0xff;
                if (c.std.ex4.had || c.std.ex5.had) chWrite(i, 5, (c.tapA << 4) | c.tapB);
                if (c.std.ex8.had) {
                    if (c.initLFSR != (c.std.ex8.val & 0xffff)) {
                        c.initLFSR = c.std.ex8.val & 0xffff;
                        chWrite(i, 3, c.std.ex8.val & 0xff);
                        chWrite(i, 4, (c.std.ex8.val >> 8) & 0xff);
                    }
                }
            }
            if (c.std.vol.had) {
                c.outVol = Math.max(0, volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15));
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.std.panL.had) {
                c.pan &= 0x0f;
                c.pan |= (c.std.panL.val & 15) << 4;
            }
            if (c.std.panR.had) {
                c.pan &= 0xf0;
                c.pan |= c.std.panR.val & 15;
            }
            if (c.std.vol.had || c.std.panL.had || c.std.panR.had) {
                chWrite(i, 6, isMuted[i] ? 0 : volPan(c.outVol, c.pan));
            }
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -32768, 32767);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.std.phaseReset.had && c.std.phaseReset.val == 1) {
                if (c.slope) {
                    chWrite(i, 0, slopeCtl(c.active, true, c.slopeA, c.slopeB));
                    c.keyOn = true;
                } else {
                    chWrite(i, 3, c.initLFSR & 0xff);
                    chWrite(i, 4, c.initLFSR >> 8);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.rawFreq) {
                    c.fNum = c.freq & 0xfff;
                    c.octave = (c.freq >> 12) & 15;
                } else {
                    c.freq >>= c.octaveOff;
                    c.freq = Math.clamp(c.freq, 0, 0x7ffffff);
                    int bsr32 = c.freq != 0 ? 32 - Integer.numberOfLeadingZeros(c.freq) : -1;
                    c.octave = Math.min(Math.max(bsr32 - 12, 0), 15);
                    c.fNum = Math.clamp(0x1000 - (c.freq >> c.octave), 0, 4095);
                }
                chWrite(i, 1, c.fNum & 0xff);
                chWrite(i, 2, (c.fNum >> 8) | (c.octave << 4));
                if (c.keyOn) {
                    chWrite(i, 0, c.slope ? slopeCtl(true, false, c.slopeA, c.slopeB) : noiseCtl(true, c.am, c.tapBEnable));
                }
                if (c.keyOff) {
                    chWrite(i, 0, c.slope ? slopeCtl(false, false, c.slopeA, c.slopeB) : noiseCtl(false, c.am, c.tapBEnable));
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_POWERNOISE);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                if (ch.insChanged) ch.octaveOff = ins.powernoiseOctave & 0xff;
                ch.active = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
                ch.keyOn = true;
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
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
                    ch.insChanged = true;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        chWrite(c.chan, 6, isMuted[c.chan] ? 0 : volPan(ch.outVol, ch.pan));
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value;
                    if (ch.baseFreq > 0x7ffffff) ch.baseFreq = 0x7ffffff;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value;
                    if (ch.baseFreq < 0) ch.baseFreq = 0;
                    if (ch.baseFreq <= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                }
                ch.freqChanged = true;
                if (return2) {
                    ch.inPorta = false;
                    return 2;
                }
                break;
            }
            case PANNING:
                ch.pan = (c.value & 0xf0) | (c.value2 >> 4);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_POWERNOISE));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 15;
            case POWERNOISE_COUNTER_LOAD:
                if (ch.slope && c.value == 0) {
                    w(0x18, c.value2 & 0x7f);
                } else if (!ch.slope) {
                    chWrite(c.chan, 3 + c.value, c.value2);
                }
                break;
            case POWERNOISE_IO_WRITE:
                w(0x08 + (c.value << 3), c.value2);
                break;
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
        chWrite(ch, 6, isMuted[ch] ? 0 : volPan(chan[ch].outVol, chan[ch].pan));
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            if (i < 3) {
                chWrite(i, 3, chan[i].initLFSR & 0xff);
                chWrite(i, 4, chan[i].initLFSR >> 8);
            }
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
    public void reset() {
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].slope = i == 3;
            chan[i].pitchTable = i == 3 ? slopePitchTable : pitchTable;
            chan[i].std.setEngine(parent);
        }
        pn.reset();
        w(0, 0x87);
        for (int i = 0; i < 4; i++) chWrite(i, 6, isMuted[i] ? 0 : volPan(chan[i].outVol, chan[i].pan));
        for (int i = 0; i < 3; i++) {
            chWrite(i, 3, chan[i].initLFSR & 0xff);
            chWrite(i, 4, chan[i].initLFSR >> 8);
            chWrite(i, 5, (chan[i].tapA << 4) | chan[i].tapB);
        }
        chWrite(3, 3, chan[3].slopeA.len);
        chWrite(3, 4, chan[3].slopeB.len);
        chWrite(3, 5, (chan[3].slopeA.offset << 4) | chan[3].slopeB.offset);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, 2, 0x7ffffff, true, linear);
        slopePitchTable.init(parent.song.tuning, chipClock, 128, 0x7ffffff, true, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 16000000;
        checkCustomClock(flags);
        rate = chipClock / CORE_QUALITY;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
