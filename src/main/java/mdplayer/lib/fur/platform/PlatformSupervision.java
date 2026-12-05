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
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.supervision.SupervisionSound;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Watara Supervision (port of platform/supervision.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformSupervision extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    static class Channel extends SharedChannel {
        int duty, pan = 3;
        boolean pcm;
        int sample, hasOffset;
        boolean kon, initWrite = true;

        Channel(boolean linear) {
            super(63, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final WriteQueue writes = new WriteQueue(512);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final SupervisionSound sv = new SupervisionSound();
    private final int[] sampleOff = new int[32768], sampleLen = new int[32768];
    private final int[] noiseReg = new int[3];
    private int dutySwap, otherFlags, sampleOffset;
    private final int[] lr = new int[2];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    @Override
    public void acquire(short[][] buf, int len) {
        int maskBits = 0;
        for (int i = 0; i < 4; i++) maskBits |= isMuted[i] ? 0 : 8 >> i;
        sv.setMuteMask(maskBits);
        for (int h = 0; h < len; h++) {
            while (!writes.isEmpty()) {
                sv.write(writes.addr() | 0x2000, writes.val());
                writes.pop();
            }
            sv.update(lr);
            int l = (lr[0] - 128) * 256, r = (lr[1] - 128) * 256;
            l = (l >> 1) + (l >> 2);
            r = (r >> 1) + (r >> 2);
            buf[0][h] = (short) Math.clamp(l, -32768, 32767);
            buf[1][h] = (short) Math.clamp(r, -32768, 32767);
        }
    }

    private int noiseFreq(Channel c) {
        if (c.rawFreq) return c.baseFreq & 15;
        int ntPos = c.baseFreq;
        if (newArpStrat()) {
            if (c.fixedArp) ntPos = c.baseNoteOverride;
            else ntPos += c.arpOff;
        }
        ntPos += c.pitch2;
        ntPos -= 60;
        return 15 - (ntPos & 15);
    }

    private boolean sampleOk(int sNum) {
        return sNum >= 0 && sNum < parent.song.sample.size() && parent.getSample(sNum) != null;
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    int f = parent.calcArp(c.note, c.std.arp.val);
                    if (i == 2 || i == 3) {
                        c.baseFreq = Math.max(0, f);
                    } else {
                        c.baseFreq = c.calcBaseFreq(f);
                    }
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) c.duty = c.std.duty.val;
            if (c.std.panL.had) c.pan = c.std.panL.val & 3;
            if (c.std.pitch.had) {
                if (c.std.pitch.mode != 0) {
                    c.pitch2 += c.std.pitch.val;
                    c.pitch2 = Math.clamp(c.pitch2, -32768, 32767);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (i < 2) {
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) c.freq = Math.clamp(c.freq, 1, 2047);
                    if (c.freqChanged || c.initWrite) {
                        w(0x10 | (i << 2), c.freq & 0xff);
                        w(0x11 | (i << 2), (c.freq >> 8) & 7);
                    }
                    c.initWrite = false;
                } else if (i == 3) {
                    c.freq = noiseFreq(c);
                    int r = ((c.freq << 4) | (c.outVol & 0xf)) & 0xff;
                    w(0x28, r);
                    noiseReg[0] = r;
                    w(0x29, 0xc8);
                    r = ((c.duty & 1) ^ dutySwap) | 0x12 | (c.pan << 2);
                    w(0x2a, r);
                }
                if (c.keyOn && i == 2 && c.pcm) {
                    int ntPos = c.sampleNote + c.pitch2 - 60;
                    c.freq = 3 - (ntPos & 3);
                    int sNum = c.sample;
                    if (sampleOk(sNum)) {
                        int off = Math.min(sampleOff[sNum] + c.hasOffset, sampleOff[sNum] + sampleLen[sNum]);
                        int len = Math.max(sampleLen[sNum] - c.hasOffset, 0);
                        if (len != 0) {
                            w(0x18, off & 0xff);
                            w(0x19, ((off >> 8) & 0x3f) | 0x80);
                            w(0x1a, Math.min(len >> 4, 255));
                            w(0x1b, c.freq | ((c.pan & 3) << 2) | (((off >> 14) & 7) << 4));
                            w(0x1c, 0x80);
                        }
                        sampleOffset = c.hasOffset;
                        c.hasOffset = 0;
                    }
                }
                if (c.keyOff && i == 2 && c.pcm) {
                    int ntPos = c.sampleNote + c.pitch2 - 60;
                    c.freq = 3 - (ntPos & 3);
                    if (sampleOk(c.sample)) w(0x1c, 0);
                }
                if (c.keyOn) c.kon = true;
                if (c.keyOff) c.kon = false;
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (c.kon) {
                if (i < 2) {
                    w(0x12 | (i << 2), (c.outVol & 0xf) | ((c.duty & 3) << 4));
                    w(0x13 | (i << 2), 0xc8);
                } else if (i == 3) {
                    c.freq = noiseFreq(c);
                    int r = ((c.freq << 4) | (c.outVol & 0xf)) & 0xff;
                    if (noiseReg[0] != r) w(0x28, r);
                    noiseReg[0] = r;
                    w(0x29, 0xc8);
                    r = ((c.duty & 1) ^ dutySwap) | 0x12 | (c.pan << 2);
                    if (noiseReg[2] != r) w(0x2a, r);
                    noiseReg[2] = r;
                } else if (c.pcm) {
                    int ntPos = c.sampleNote + c.pitch2 - 60;
                    c.freq = 3 - (ntPos & 3);
                    int sNum = c.sample;
                    if (sampleOk(sNum)) {
                        int off = Math.min(sampleOff[sNum] + sampleOffset, sampleOff[sNum] + sampleLen[sNum]);
                        int len = Math.max(sampleLen[sNum] - sampleOffset, 0);
                        if (len != 0) {
                            w(0x1a, Math.min(len >> 4, 255));
                            if (c.outVol == 0) {
                                w(0x1b, c.freq | (((off >> 14) & 7) << 4));
                            } else {
                                w(0x1b, c.freq | ((c.pan & 3) << 2) | (((off >> 14) & 7) << 4));
                            }
                        }
                    }
                }
            } else {
                if (i < 2) {
                    w(0x12 | (i << 2), 0);
                    w(0x13 | (i << 2), 0xc8);
                } else if (i == 3) {
                    w(0x29, 0);
                    if (noiseReg[2] != 0) w(0x2a, 0);
                    noiseReg[2] = 0;
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SUPERVISION);
                ch.pcm = ins.type == DivInstrument.INS_AMIGA || ins.amiga.useSample;
                int value = c.value;
                if (ch.pcm) {
                    if (value != NOTE_NULL) {
                        ch.sample = ins.amiga.getSample(value);
                        ch.sampleNote = value;
                        if (c.chan == 2) {
                            value = ins.amiga.getFreq(value);
                            ch.sampleNote = value;
                        }
                    }
                } else {
                    ch.sampleNote = NOTE_NULL;
                    ch.sampleNoteDelta = 0;
                }
                if (value != NOTE_NULL) {
                    if (c.chan == 3) {
                        ch.baseFreq = value & ~NOTE_RAW_FLAG;
                        ch.rawFreq = (value & NOTE_RAW_FLAG) != 0;
                    } else {
                        ch.baseFreq = ch.calcBaseFreq(value);
                    }
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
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
                    if (!ch.std.vol.has) ch.outVol = c.value;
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
                int destFreq = ch.calcBaseFreq(c.value2 + ch.sampleNoteDelta);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value;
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
            case STD_NOISE_MODE:
                ch.duty = c.value;
                break;
            case SAMPLE_POS:
                ch.hasOffset = c.value;
                ch.keyOn = true;
                break;
            case PANNING:
                ch.pan = 0;
                if ((c.value & 0xf0) != 0) ch.pan |= 2;
                if ((c.value2 >> 4) != 0) ch.pan |= 1;
                if (ch.pan == 0) ch.pan = 3;
                break;
            case LEGATO:
                if (c.chan == 3) {
                    ch.baseFreq = c.value & ~NOTE_RAW_FLAG;
                    ch.rawFreq = (c.value & NOTE_RAW_FLAG) != 0;
                } else {
                    ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                }
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SUPERVISION));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 15;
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
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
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
        writes.clear();
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        sv.reset();
        Arrays.fill(noiseReg, 0);
        noiseReg[2] = 0xff;
        sampleOffset = 0;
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
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x7ff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch == 3) return 15;
        if (ch == 2) return 3;
        return 0x7ff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        dutySwap = flags.getInt("swapDuty", 1) != 0 ? 1 : 0;
        otherFlags = flags.getInt("sqStereo", 0) != 0 ? 1 : 0;
        chipClock = 4000000;
        checkCustomClock(flags);
        rate = chipClock / 64;
        sv.setClock(chipClock);
        sv.setFlags(otherFlags);
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? 65536 : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        byte[] mem = sv.dmaMem;
        Arrays.fill(mem, (byte) 0);
        int memPos = 0;
        int cap = 65536;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            byte[] d8 = s.data8();
            int length8 = d8 == null ? 0 : Math.min(s.length8(), d8.length);
            int paddedLen = ((length8 >> 1) + 31) & ~0x1f;
            if (paddedLen >= 4096) paddedLen = 4096;
            if ((memPos & ~0x3fff) != ((memPos + paddedLen) & ~0x3fff)) memPos = (memPos + 0x3fff) & ~0x3fff;
            if (memPos >= cap) break;
            int len = memPos + paddedLen >= cap ? (cap - memPos) >> 1 : Math.min(length8 >> 1, paddedLen);
            sampleLen[i] = len;
            for (int k = 0; k < len && k * 2 + 1 < length8; k++) {
                mem[memPos + k] = (byte) ((((d8[k * 2] + 128) >> 4) << 4 & 0xf0) | (((d8[k * 2 + 1] + 128) >> 4) & 0xf));
            }
            sampleOff[i] = memPos;
            memPos += paddedLen;
        }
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
        dutySwap = 0;
        otherFlags = 0;
        sampleOffset = 0;
        setFlags(flags);
        reset();
        return 4;
    }

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
