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

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Ricoh RF5C68 / RF5C164 (port of platform/rf5c68.cpp, register dump only).
 */
public class PlatformRF5C68 extends DivDispatch {

    private static final int CHIP_FREQBASE = 786432;
    private static final int MEM_CAPACITY = 65536;

    static class Channel extends SharedChannel {
        int audPos;
        int sample = -1;
        int panning = 255;
        boolean setPos;
        int macroVolMul = 64;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] regPool = new int[144];
    private final int[] sampleOffRFC = new int[32768];
    private byte[] sampleMem = new byte[MEM_CAPACITY];
    private int sampleMemLen;
    /** uninitialized in furnace, -1 selects the channel on the first write */
    private int curChan = -1;
    private int chipType;

    private void rw(int a, int v) {
        if (!skipRegisterWrites) {
            regPool[a] = v & 0xff;
            rWrite(a, v & 0xff);
        }
    }

    private void chWrite(int ch, int addr, int val) {
        if (!skipRegisterWrites) {
            if (curChan != ch) {
                curChan = ch;
                rw(7, curChan | 0xc0);
            }
            regPool[16 + (ch << 4) + (addr & 0x0f)] = val & 0xff;
            rw(addr, val);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 0xff) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul;
                chWrite(i, 0, c.outVol);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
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
            // panning registers are reversed in this chip
            if (c.std.panL.had) {
                c.panning &= 0xf0;
                c.panning |= c.std.panL.val & 15;
            }
            if (c.std.panR.had) {
                c.panning &= 0x0f;
                c.panning |= (c.std.panR.val & 15) << 4;
            }
            if (c.std.panL.had || c.std.panR.had) {
                chWrite(i, 1, isMuted[i] ? 0 : c.panning);
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                }
            }
            if (c.setPos) {
                // force keyon
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                int keyon = regPool[8] & ~(1 << i) & 0xff;
                int keyoff = keyon | (1 << i);
                DivSample s = parent.getSample(c.sample);
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 65535) c.freq = 65535;
                }
                if (c.keyOn) {
                    int start = 0;
                    int loop = 0;
                    int length8 = s.length[DivSample.DEPTH_8BIT];
                    if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        start = sampleOffRFC[c.sample];
                        loop = start + length8;
                    }
                    if (c.audPos > 0) {
                        start = start + Math.min(c.audPos, length8);
                    }
                    if (s.isLoopable()) {
                        loop = start + s.loopStart;
                    }
                    start = Math.min(start, MEM_CAPACITY - 32);
                    loop = Math.min(loop, MEM_CAPACITY - 32);
                    rw(8, keyoff); // force keyoff first
                    chWrite(i, 6, start >> 8);
                    chWrite(i, 4, loop & 0xff);
                    chWrite(i, 5, loop >> 8);
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        chWrite(i, 0, c.outVol);
                    }
                    rw(8, keyon);
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    rw(8, keyoff);
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    chWrite(i, 2, c.freq & 0xff);
                    chWrite(i, 3, (c.freq >> 8) & 0xff);
                    c.freqChanged = false;
                }
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                int value = c.value;
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 255;
                if (value != NOTE_NULL) {
                    ch.sample = ins.amiga.getSample(value);
                    ch.pitchTable = samplePitchTable.get(ch.sample);
                    ch.sampleNote = value;
                    value = ins.amiga.getFreq(value);
                    ch.sampleNoteDelta = value - ch.sampleNote;
                }
                if (value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(value);
                }
                if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) {
                    ch.sample = -1;
                }
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            }
            case NOTE_OFF:
                ch.sample = -1;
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
                        ch.outVol = c.value;
                        chWrite(c.chan, 0, ch.outVol);
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) {
                    return ch.vol;
                }
                return ch.outVol;
            case PANNING:
                ch.panning = (c.value >> 4) | (c.value2 & 0xf0);
                chWrite(c.chan, 1, isMuted[c.chan] ? 0 : ch.panning);
                break;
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
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + ch.sampleNoteDelta + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_AMIGA));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat()) {
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                }
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.audPos = c.value;
                ch.setPos = true;
                break;
            case GET_VOLMAX:
                return 255;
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
        chWrite(ch, 1, mute ? 0 : chan[ch].panning);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            chan[i].sample = -1;
            chWrite(i, 1, isMuted[i] ? 0 : chan[i].panning);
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
        for (int i = 0; i < 8; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void reset() {
        Arrays.fill(regPool, 0);
        rw(0x08, 0xff); // keyoff all channels
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(linear);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chWrite(i, 0, 255);
            chWrite(i, 1, isMuted[i] ? 0 : 255);
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void poke(int addr, int val) {
        rw(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> 10000000;
            case 2 -> 12500000;
            default -> 8000000;
        };
        checkCustomClock(flags);
        chipType = flags.getInt("chipType", 0);
        rate = chipClock / 384;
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
    public void renderSamples(int sysID) {
        sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleOffRFC, 0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOffRFC[i] = 0;
                continue;
            }
            int length = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
            int actualLength = Math.min(MEM_CAPACITY - memPos - 32, length);
            if (actualLength > 0) {
                sampleOffRFC[i] = memPos;
                byte[] d8 = s.data8();
                for (int j = 0; j < actualLength; j++) {
                    // convert to signed magnitude
                    int val = d8 != null && j < d8.length ? d8[j] : 0;
                    val = Math.clamp(val, -127, 126);
                    sampleMem[memPos++] = (byte) (val > 0 ? (val | 0x80) : -val);
                }
                // write end of sample marker
                Arrays.fill(sampleMem, memPos, memPos + 32, (byte) 0xff);
                memPos += 32;
            }
            if (actualLength < length) {
                break;
            }
            // align memPos to 256-byte boundary
            memPos = (memPos + 0xff) & ~0xff;
        }
        sampleMemLen = memPos;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        sampleMemLen = 0;
        setFlags(flags);
        reset();
        return 8;
    }
}
