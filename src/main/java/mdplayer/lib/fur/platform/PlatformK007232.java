/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * The chip is vgsound_emu's k007232 (zlib, cam900).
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
 * Konami K007232 (port of platform/k007232.cpp and vgsound_emu's core). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformK007232 extends DivDispatch {

    private static final int CHIP_DIVIDER = 64;
    private static final int MEM_CAPACITY = 16777216;

    /** vgsound_emu's k007232_core::voice_t */
    private final class Voice {
        boolean busy, loop;
        int pitch, start, counter, addr, data, out;

        void reset() {
            busy = loop = false;
            pitch = start = counter = addr = data = out = 0;
        }

        void tick(int ne, int cycles) {
            if (busy) {
                boolean is4bit = ((pitch >> 13) & 1) != 0;
                boolean is8bit = ((pitch >> 12) & 1) != 0;
                if (is4bit) {
                    counter = (counter & ~0x0ff) | (((counter & 0xff) + cycles) & 0xff);
                    counter = (counter & ~0xf00) | (((((counter >> 8) & 0xf) + cycles) & 0xf) << 8);
                } else {
                    counter = (counter + cycles) & 0xffff;
                }
                boolean carry = is8bit ? (counter & 0xff) == 0 : is4bit ? ((counter >> 8) & 0xf) == 0 : (counter & 0xfff) == 0;
                if (carry) {
                    counter = pitch & 0xfff;
                    if (is4bit) {
                        addr = (addr & ~0x0000f) | (((addr & 0xf) + 1) & 0xf);
                        addr = (addr & ~0x000f0) | (((((addr >> 4) & 0xf) + 1) & 0xf) << 4);
                        addr = (addr & ~0x00f00) | (((((addr >> 8) & 0xf) + 1) & 0xf) << 8);
                        addr = (addr & ~0x1f000) | (((((addr >> 12) & 0x1f) + 1) & 0x1f) << 12);
                    } else {
                        addr = (addr + 1) & 0x1ffff;
                    }
                }
                data = readSample(ne, addr & 0x1ffff);
                if ((data & 0x80) != 0) {
                    if (loop) addr = start;
                    else busy = false;
                }
                out = (byte) (data & 0x7f) - 0x40;
            } else {
                out = 0;
            }
        }

        void write(int address, int d) {
            switch (address) {
                case 0 -> pitch = (pitch & ~0x00ff) | d;
                case 1 -> pitch = (pitch & ~0x3f00) | ((d & 0x3f) << 8);
                case 2 -> start = (start & ~0x000ff) | d;
                case 3 -> start = (start & ~0x0ff00) | (d << 8);
                case 4 -> start = (start & ~0x10000) | ((d & 1) << 16);
                case 5 -> keyon();
            }
        }

        void keyon() {
            busy = true;
            counter = pitch & 0xfff;
            addr = start;
        }
    }

    private final Voice[] voice = {new Voice(), new Voice()};

    private void chipWrite(int address, int d) {
        address &= 0xf;
        switch (address) {
            case 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 0xa, 0xb -> voice[(address / 6) & 1].write(address % 6, d);
            case 0xd -> {
                voice[0].loop = (d & 1) != 0;
                voice[1].loop = (d & 2) != 0;
            }
            default -> {}
        }
    }

    static class Channel extends SharedChannel {
        int prevFreq = -1, audPos, prevBank = -1, sample = -1, panning = 255, prevPan = -1;
        boolean volumeChanged, setPos;
        int resVol = 15, lvol = 15, rvol = 15, macroVolMul = 64;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[2];
    private final boolean[] isMuted = new boolean[2];
    private final WriteQueue writes = new WriteQueue(256);
    private final DivPitchTableManager samplePitchTable = new DivPitchTableManager();
    private final int[] regPool = new int[20];
    private byte[] sampleMem;
    private final int[] sampleOff = new int[32768];
    private int lastLoop, lastVolume;
    private boolean stereo;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private int readSample(int ne, int address) {
        if (sampleMem != null && address < MEM_CAPACITY) {
            return sampleMem[((regPool[0x12 + (ne & 1)] << 17) | (address & 0x1ffff)) & 0xffffff] & 0xff;
        }
        return 0;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    private void chWrite(int ch, int addr, int val) {
        if (!skipRegisterWrites && ch < 2 && addr < 6) w(ch * 6 + (addr & 7), val);
    }

    private int[] output() {
        if (stereo) {
            int vol1 = regPool[0x10], vol2 = regPool[0x11];
            int outL = (voice[0].out * (vol1 & 0xf) + voice[1].out * (vol2 & 0xf)) << 4;
            int outR = (voice[0].out * ((vol1 >> 4) & 0xf) + voice[1].out * ((vol2 >> 4) & 0xf)) << 4;
            return new int[] {outL, outR};
        } else {
            int vol = regPool[0xc];
            int o = (voice[0].out * (vol & 0xf) + voice[1].out * ((vol >> 4) & 0xf)) << 4;
            return new int[] {o, o};
        }
    }

    private int lastL, lastR;

    @Override
    public void acquire(short[][] buf, int len) {
        int h0 = 0;
        for (int h = 0; h < len; h++) {
            int advance = len - h;
            if (!writes.isEmpty()) {
                advance = 1;
                int a = writes.addr(), v = writes.val();
                if (a <= 0xd) chipWrite(a, v);
                regPool[a] = v;
                writes.pop();
            } else {
                for (int i = 0; i < 2; i++) {
                    if (voice[i].busy) {
                        int remain = 4096 - voice[i].counter;
                        if (remain < advance) advance = remain;
                    }
                }
                if (advance < 1) advance = 1;
            }
            voice[0].tick(0, advance);
            voice[1].tick(1, advance);
            h += advance - 1;
            // the value changes at h
            for (; h0 < h && h0 < len; h0++) {
                buf[0][h0] = (short) lastL;
                if (stereo) buf[1][h0] = (short) lastR;
            }
            int[] o = output();
            lastL = o[0];
            lastR = o[1];
        }
        for (; h0 < len; h0++) {
            buf[0][h0] = (short) lastL;
            if (stereo) buf[1][h0] = (short) lastR;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 2; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                int macroVol = (byte) (((c.vol & 0xf) * Math.min(c.macroVolMul, c.std.vol.val)) / c.macroVolMul);
                if (!isMuted[i] && macroVol != c.outVol) {
                    c.outVol = macroVol;
                    c.volumeChanged = true;
                }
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
            if (c.std.panL.had) {
                c.panning &= 0xf0;
                c.panning |= c.std.panL.val & 15;
                if (!isMuted[i] && stereo) c.volumeChanged = true;
            }
            if (c.std.panR.had) {
                c.panning &= 0x0f;
                c.panning |= (c.std.panR.val & 15) << 4;
                if (!isMuted[i] && stereo) c.volumeChanged = true;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    c.audPos = 0;
                    c.setPos = true;
                }
            }
            if (c.volumeChanged) {
                c.resVol = isMuted[i] ? 0 : c.outVol & 0xf;
                if (stereo) {
                    c.lvol = ((c.resVol & 0xf) * (c.panning & 0xf)) / 15;
                    c.rvol = ((c.resVol & 0xf) * ((c.panning >> 4) & 0xf)) / 15;
                    int newPan = (c.lvol & 0xf) | ((c.rvol & 0xf) << 4);
                    if (c.prevPan != newPan) {
                        w(0x10 + i, newPan);
                        c.prevPan = newPan;
                    }
                } else {
                    int prevVolume = lastVolume;
                    lastVolume = ((lastVolume & ~(0xf << (i << 2))) | ((c.resVol & 0xf) << (i << 2))) & 0xff;
                    if (prevVolume != lastVolume) w(0xc, lastVolume);
                }
                c.volumeChanged = false;
            }
            if (c.setPos) {
                c.keyOn = true;
                c.setPos = false;
            } else {
                c.audPos = 0;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                DivSample s = parent.getSample(c.sample);
                c.freq = c.calcFreq();
                if (!c.rawFreq) c.freq = Math.clamp(0x1000 - c.freq, 0, 4095);
                if (c.keyOn) {
                    int bank = 0, start = 0, loop = 0;
                    int cap = Math.min(MEM_CAPACITY, 131072) - 1;
                    if (c.sample >= 0 && c.sample < parent.song.sample.size()) {
                        bank = sampleOff[c.sample] >>> 17;
                        start = sampleOff[c.sample] & 0x1ffff;
                        loop = start + s.length8();
                    }
                    if (c.audPos > 0) start = start + Math.min(c.audPos, Math.min(131072 - 1, s.length8()));
                    start = Math.min(start, cap);
                    loop = Math.min(loop, cap);
                    chWrite(i, 2, 0xff);
                    chWrite(i, 3, 0xff);
                    chWrite(i, 4, 1);
                    chWrite(i, 5, 0);
                    int prevLoop = lastLoop;
                    if (s.isLoopable()) {
                        loop = start + s.loopStart;
                        lastLoop |= 1 << i;
                    } else {
                        lastLoop &= ~(1 << i);
                    }
                    if (prevLoop != lastLoop) w(0xd, lastLoop);
                    if (c.prevBank != bank) {
                        w(0x12 + i, bank);
                        c.prevBank = bank;
                    }
                    if (c.prevFreq != c.freq) {
                        chWrite(i, 0, c.freq & 0xff);
                        chWrite(i, 1, (c.freq >> 8) & 0xf);
                        c.prevFreq = c.freq;
                    }
                    chWrite(i, 2, start & 0xff);
                    chWrite(i, 3, start >> 8);
                    chWrite(i, 4, start >> 16);
                    chWrite(i, 5, 0);
                    if (s.isLoopable() && start != loop) {
                        chWrite(i, 2, loop & 0xff);
                        chWrite(i, 3, loop >> 8);
                        chWrite(i, 4, loop >> 16);
                    }
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        if (!isMuted[i]) c.volumeChanged = true;
                    }
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    chWrite(i, 2, 0xff);
                    chWrite(i, 3, 0xff);
                    chWrite(i, 4, 1);
                    chWrite(i, 5, 0);
                    int prevLoop = lastLoop;
                    lastLoop &= ~(1 << i);
                    if (prevLoop != lastLoop) w(0xd, lastLoop);
                    c.keyOff = false;
                }
                if (c.freqChanged) {
                    if (c.prevFreq != c.freq) {
                        chWrite(i, 0, c.freq & 0xff);
                        chWrite(i, 1, (c.freq >> 8) & 0xf);
                        c.prevFreq = c.freq;
                    }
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_AMIGA);
                ch.macroVolMul = ins.type == DivInstrument.INS_AMIGA ? 64 : 15;
                int value = c.value;
                if (value != NOTE_NULL) {
                    ch.sample = ins.amiga.getSample(value);
                    ch.pitchTable = samplePitchTable.get(ch.sample);
                    ch.sampleNote = value;
                    value = ins.amiga.getFreq(value);
                    ch.sampleNoteDelta = value - ch.sampleNote;
                    ch.baseFreq = ch.calcBaseFreq(value);
                }
                if (ch.sample < 0 || ch.sample >= parent.song.sample.size()) ch.sample = -1;
                if (value != NOTE_NULL) {
                    ch.freqChanged = true;
                    ch.note = value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                    if (!isMuted[c.chan]) ch.volumeChanged = true;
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
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        if (!isMuted[c.chan]) ch.volumeChanged = true;
                    }
                }
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PANNING:
                ch.panning = (c.value >> 4) | (c.value2 & 0xf0);
                if (!isMuted[c.chan] && stereo) ch.volumeChanged = true;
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
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case SAMPLE_POS:
                ch.audPos = c.value;
                ch.setPos = true;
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
        chan[ch].volumeChanged = true;
    }

    @Override
    public void forceIns() {
        writes.clear();
        for (int i = 0; i < 2; i++) {
            chan[i].insChanged = true;
            chan[i].volumeChanged = true;
            chan[i].freqChanged = true;
            chan[i].prevFreq = -1;
            chan[i].prevBank = -1;
        }
        lastLoop = 0;
        lastVolume = 0;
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
        Arrays.fill(regPool, 0);
        voice[0].reset();
        voice[1].reset();
        lastLoop = 0;
        lastVolume = 0;
        lastL = lastR = 0;
        for (int i = 0; i < 2; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = samplePitchTable.get(-1);
            chan[i].std.setEngine(parent);
            chWrite(i, 0, 0);
            chWrite(i, 1, 0);
            chWrite(i, 2, 0xff);
            chWrite(i, 3, 0xff);
            chWrite(i, 4, 1);
            chWrite(i, 5, 0);
        }
    }

    @Override
    public int getOutputCount() {
        return stereo ? 2 : 1;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 2; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        samplePitchTable.update(chan, parent.song.tuning, chipClock, CHIP_DIVIDER, 0x1000, true, parent.song.compatFlags.linearPitch != 0, sample);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = (int) COLOR_NTSC;
        checkCustomClock(flags);
        rate = chipClock / 4;
        stereo = flags.getBool("stereo", false);
        for (int i = 0; i < 2; i++) if (chan[i] != null) chan[i].volumeChanged = true;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        w(addr & 0x1f, val);
    }

    @Override
    public int getSampleMemCapacity(int index) {
        return index == 0 ? MEM_CAPACITY : 0;
    }

    @Override
    public void renderSamples(int sysID) {
        if (sampleMem == null) sampleMem = new byte[MEM_CAPACITY];
        Arrays.fill(sampleMem, (byte) 0xc0);
        Arrays.fill(sampleOff, 0);
        int memPos = 0;
        for (int i = 0; i < parent.song.sample.size(); i++) {
            DivSample s = parent.song.sample.get(i);
            if (!s.renderOn[0][sysID]) {
                sampleOff[i] = 0;
                continue;
            }
            int length = s.getLoopEndPosition(DivSample.DEPTH_8BIT);
            byte[] d8 = s.data8();
            int actualLength = Math.min(MEM_CAPACITY - memPos - 2, length);
            if (actualLength > 0 && d8 != null) {
                if (actualLength > 131072 - 2) actualLength = 131072 - 2;
                if ((memPos & 0xfe0000) != ((memPos + actualLength + 1) & 0xfe0000)) memPos = (memPos + 0x1ffff) & 0xfe0000;
                sampleOff[i] = memPos;
                for (int j = 0; j < actualLength; j++) {
                    int val = (j < d8.length ? d8[j] & 0xff : 0) ^ 0x80;
                    sampleMem[memPos++] = (byte) ((val >> 1) & 0x7f);
                }
                sampleMem[memPos++] = (byte) 0xc0;
            }
            if (memPos + Math.max(actualLength, 0) >= MEM_CAPACITY - 1) break;
        }
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        samplePitchTable.init(parent);
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 2; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        if (sampleMem == null) sampleMem = new byte[MEM_CAPACITY];
        setFlags(flags);
        reset();
        return 2;
    }
}
