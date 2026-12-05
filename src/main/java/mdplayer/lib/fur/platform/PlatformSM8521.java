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
import mdplayer.lib.fur.DivWaveSynth;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Sharp SM8521 (port of platform/sm8521.cpp, with its chip, cam900's SM8521 emulator as modified
 * by tildearrow: zlib license). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformSM8521 extends DivDispatch {

    private static final int CHIP_DIVIDER = 32;
    private static final int[] VOL_MAP = {0x42, 0x44, 0x4a};
    private static final int[][] FREQ_MAP = {{0x46, 0x47}, {0x48, 0x49}, {0x4c, 0x4d}};

    static class Channel extends SharedChannel {
        int antiClickPeriodCount, antiClickWavePos;
        int wave = -1;
        boolean volumeChanged;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(31, linear);
        }
    }

    /** the chip */
    private static final class Sg {
        int t, level, out, counter;
        int addr;
        final int[] wave = new int[16];
        long lfsr;
    }

    private final Sg[] sg = {new Sg(), new Sg(), new Sg()}; // the third is the noise
    private int sgOut, sgda, sgc;

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final WriteQueue writes = new WriteQueue(128);
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final int[] regPool = new int[256];
    private int lastOut;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    private void chipReset() {
        for (Sg s : sg) {
            s.t = s.level = s.out = s.counter = s.addr = 0;
            java.util.Arrays.fill(s.wave, 0);
        }
        sg[2].lfsr = 0x89abcdefL;
        sgOut = 0;
        sgda = 0;
        sgc = 0;
    }

    private void chipWrite(int a, int d) {
        a &= 0xff;
        d &= 0xff;
        if ((a & 0xe0) == 0x60) {
            if ((a & 0x10) != 0 && (sgc & 2) == 0) {
                sg[1].wave[a & 0xf] = d;
            } else if ((a & 0x10) == 0 && (sgc & 1) == 0) {
                sg[0].wave[a & 0xf] = d;
            }
            return;
        }
        switch (a) {
            case 0x40 -> sgc = d;
            case 0x42 -> sg[0].level = d & 0x1f;
            case 0x44 -> sg[1].level = d & 0x1f;
            case 0x46 -> sg[0].t = (sg[0].t & 0x0ff) | ((d << 8) & 0xf00);
            case 0x47 -> sg[0].t = (sg[0].t & 0xf00) | d;
            case 0x48 -> sg[1].t = (sg[1].t & 0x0ff) | ((d << 8) & 0xf00);
            case 0x49 -> sg[1].t = (sg[1].t & 0xf00) | d;
            case 0x4a -> sg[2].level = d & 0x1f;
            case 0x4c -> sg[2].t = (sg[2].t & 0x0ff) | ((d << 8) & 0xf00);
            case 0x4d -> sg[2].t = (sg[2].t & 0xf00) | d;
            case 0x4e -> sgda = (byte) d;
        }
    }

    private static void waveTick(Sg s, int cycle) {
        s.counter += cycle;
        while (s.counter >= s.t + 1) {
            s.addr = (s.addr + 1) & 0xff;
            s.counter -= s.t + 1;
        }
        int wave = (s.wave[(s.addr >> 1) & 0xf] >> ((s.addr & 1) << 2)) & 0xf;
        if ((wave & 0x8) != 0) wave = -(0x8 - (wave & 0x7));
        s.out = (short) ((wave * s.level) >> 1);
    }

    private static void noiseTick(Sg s, int cycle) {
        s.counter += cycle;
        while (s.counter >= s.t + 1) {
            long l = s.lfsr;
            s.lfsr = ((l >>> 1) | (((l ^ (l >>> 5) ^ (l >>> 8) ^ (l >>> 13)) & 1) << 31)) & 0xffffffffL;
            s.counter -= s.t + 1;
        }
        s.out = (short) ((((s.lfsr & 1) != 0 ? 7 : -8) * s.level) >> 1);
    }

    private void soundTick(int cycle) {
        int out = 0;
        if ((sgc & 0x80) != 0) {
            if ((sgc & 0x08) != 0) {
                out = sgda - 0x80;
            } else {
                if ((sgc & 1) != 0) {
                    waveTick(sg[0], cycle);
                    out += sg[0].out;
                }
                if ((sgc & 2) != 0) {
                    waveTick(sg[1], cycle);
                    out += sg[1].out;
                }
                if ((sgc & 4) != 0) {
                    noiseTick(sg[2], cycle);
                    out += sg[2].out;
                }
                out = Math.clamp(out, -0x80, 0x7f);
            }
        }
        sgOut = out;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        while (!writes.isEmpty()) {
            chipWrite(writes.addr(), writes.val());
            regPool[writes.addr() & 0xff] = writes.val() & 0xff;
            writes.pop();
        }
        int h0 = 0;
        for (int h = 0; h < len; h++) {
            int advance = len - h;
            for (int i = 0; i < 3; i++) {
                if ((sgc & (1 << i)) != 0) {
                    int remain = (sg[i].t + 1) - sg[i].counter;
                    if (remain < advance) advance = remain;
                }
            }
            if (advance < 1) advance = 1;
            soundTick(advance);
            h += advance - 1;
            for (; h0 < h && h0 < len; h0++) buf[0][h0] = (short) lastOut;
            lastOut = sgOut << 6;
        }
        for (; h0 < len; h0++) buf[0][h0] = (short) lastOut;
    }

    private void updateWave(int ch) {
        if (ch < 2) {
            int temp = regPool[0x40];
            w(0x40, temp & ~(1 << ch));
            Channel c = chan[ch];
            for (int i = 0; i < 16; i++) {
                int nibble1 = (c.ws.output[((i << 1) + c.antiClickWavePos - 1) & 31] - 8) & 0xf;
                int nibble2 = (c.ws.output[((1 + (i << 1)) + c.antiClickWavePos - 1) & 31] - 8) & 0xf;
                w(0x60 + i + (ch * 16), (nibble2 << 4) | nibble1);
            }
            if (c.active) {
                w(0x40, temp | (1 << ch));
            }
            c.antiClickWavePos &= 31;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        int keyState = 0x80;
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = ((c.vol & 31) * Math.min(31, c.std.vol.val)) >> 5;
                if (!isMuted[i]) c.volumeChanged = true;
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (c.volumeChanged) {
                w(VOL_MAP[i], isMuted[i] ? 0 : c.outVol & 0x1f);
                c.volumeChanged = false;
            }
            if (c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    if (!c.keyOff) c.keyOn = true;
                }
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
                c.antiClickWavePos = 0;
                c.antiClickPeriodCount = 0;
            }
            if (c.active) {
                if (c.ws.tick() || (c.std.phaseReset.had && c.std.phaseReset.val == 1)) {
                    updateWave(i);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    c.freq = Math.clamp(c.freq - 1, 1, 4095);
                }
                w(FREQ_MAP[i][0], c.freq >> 8);
                w(FREQ_MAP[i][1], c.freq & 0xff);
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (!isMuted[i] && c.active) {
                keyState |= 1 << i;
            } else {
                keyState &= ~(1 << i);
            }
        }
        if (regPool[0x40] != keyState) {
            w(0x40, keyState);
            regPool[0x40] = keyState;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SM8521);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.wave < 0) {
                    ch.wave = 0;
                    ch.ws.changeWave1(ch.wave);
                }
                ch.ws.init(ins, 32, 15, ch.insChanged);
                ch.insChanged = false;
                if (!isMuted[c.chan]) ch.volumeChanged = true;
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
                        if (!isMuted[c.chan]) ch.volumeChanged = true;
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
            case WAVE:
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                ch.keyOn = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
                int step = c.value * (parent.song.compatFlags.linearPitch != 0 ? 1 : 8);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += step;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= step;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SM8521));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 31;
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
        if (mute) {
            w(0x40, regPool[0x40] & ~(1 << ch));
        } else if (chan[ch].active) {
            w(0x40, regPool[0x40] | 0x80 | (1 << ch));
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
            updateWave(i);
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
        java.util.Arrays.fill(regPool, 0);
        for (int i = 0; i < 3; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent);
            chan[i].ws.init(null, 32, 15, false);
        }
        chipReset();
        lastOut = 0;
        w(0x40, 0x80);
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 2; i++) {
            if (chan[i].wave == wave) {
                chan[i].ws.changeWave1(wave);
                updateWave(i);
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x1000, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xfff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 10000000;
        checkCustomClock(flags);
        rate = chipClock / 2;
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
        for (int i = 0; i < 3; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 6;
    }
}
