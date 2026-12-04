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
import mdplayer.lib.fur.DivWavetable;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Namco 163 (port of platform/n163.cpp, register dump only).
 * <p>
 * a register is a byte of the chip's 128 byte ram (0x00..0x7f). furnace writes nibbles of it under a
 * mask and dumps only the value, which loses the other nibble; this port keeps the ram itself, as the
 * dispatch is its only writer, and dumps whole bytes.
 */
public class PlatformN163 extends DivDispatch {

    private static final int CHIP_FREQBASE = 15 * 524288;

    static class Channel extends SharedChannel {
        int wave = -1, wavePos, waveLen, curWavePos, curWaveLen, resVol;
        int waveMode;
        boolean volumeChanged, waveChanged, waveUpdated, wavePosLatch;
        final DivWaveSynth ws = new DivWaveSynth();

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int chanMax, initChanMax, loadWave = -1, loadPos;
    private boolean posLatch, lenCompensate;
    /** the chip's ram, as the dispatch has written it */
    private final int[] ram = new int[128];

    private void rWriteMask(int a, int v, int m) {
        a &= 0x7f;
        ram[a] = (ram[a] & ~m) | (v & m);
        rWrite(a, ram[a] & 0xff);
    }

    private void chWrite(int c, int a, int v) {
        if (c <= chanMax) {
            rWriteMask(0x78 - (c << 3) + (a & 7), v, 0xff);
        }
    }

    private void chWriteMask(int c, int a, int v, int m) {
        if (c <= chanMax) {
            rWriteMask(0x78 - (c << 3) + (a & 7), v, m);
        }
    }

    private void updateWave(int ch, int wave, int pos, int len) {
        len &= 0xfc; // 4 nibble boundary
        if (wave < 0) {
            // load from wave synth
            if (ch >= 0) {
                for (int i = 0; i < len; i++) {
                    int addr = (pos + i) & 0xff; // address (nibble each)
                    if (addr >= ((0x78 - (chanMax << 3)) << 1)) { // avoid conflict with channel register area
                        break;
                    }
                    int mask = (addr & 1) != 0 ? 0xf0 : 0x0f;
                    int data = chan[ch].ws.output[i];
                    rWriteMask(addr >> 1, (addr & 1) != 0 ? (data << 4) : (data & 0xf), mask);
                }
            }
        } else {
            // load from custom
            DivWavetable wt = parent.getWave(wave);
            for (int i = 0; i < wt.len; i++) {
                int addr = (pos + i) & 0xff;
                if (addr >= ((0x78 - (chanMax << 3)) << 1)) {
                    break;
                }
                int mask = (addr & 1) != 0 ? 0xf0 : 0x0f;
                if (wt.max < 1 || wt.len < 1) {
                    rWriteMask(addr >> 1, 0, mask);
                } else {
                    int data = Math.clamp(wt.data[i] * 15 / wt.max, 0, 15);
                    rWriteMask(addr >> 1, (addr & 1) != 0 ? (data << 4) : (data & 0xf), mask);
                }
            }
        }
    }

    private void updateWaveCh(int ch) {
        if (ch <= chanMax) {
            updateWave(ch, -1, chan[ch].wavePos, chan[ch].waveLen);
            if (chan[ch].active && !isMuted[ch]) {
                chan[ch].volumeChanged = true;
            }
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i <= chanMax; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = Math.clamp((Math.min(15, c.std.vol.val) * (c.vol & 15)) / 15, 0, 15);
                if (c.resVol != c.outVol) {
                    c.resVol = c.outVol;
                    if (!isMuted[i]) {
                        c.volumeChanged = true;
                    }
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
            if (c.std.duty.had && !c.wavePosLatch) {
                if (c.curWavePos != c.std.duty.val) {
                    c.curWavePos = c.std.duty.val;
                    c.waveChanged = true;
                }
            }
            if (c.std.wave.had) {
                if (c.wave != c.std.wave.val || c.ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    c.ws.changeWave1(c.wave);
                    if (c.waveMode != 0) {
                        c.waveUpdated = true;
                    }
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
            if (c.std.ex1.had && !c.wavePosLatch) {
                if (c.curWaveLen != (c.std.ex1.val & 0xfc)) {
                    c.curWaveLen = c.std.ex1.val & 0xfc;
                    c.freqChanged = true;
                }
            }
            if (c.volumeChanged) {
                if (c.active && !isMuted[i]) {
                    chWriteMask(i, 0x7, c.resVol & 0xf, 0xf);
                } else {
                    chWriteMask(i, 0x7, 0, 0xf);
                }
                c.volumeChanged = false;
            }
            if (c.waveChanged) {
                chWrite(i, 0x6, c.curWavePos);
                if (c.active) {
                    c.freqChanged = true;
                }
                c.waveChanged = false;
            }
            if (c.active) {
                if (c.ws.tick()) {
                    c.waveUpdated = true;
                }
            }
            if (c.waveUpdated) {
                updateWaveCh(i);
                if (c.active) {
                    if (!c.keyOff) c.keyOn = true;
                }
                c.waveUpdated = false;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (lenCompensate) {
                        c.freq = (int) (((long) c.freq * c.curWaveLen * (chanMax + 1)) / 256);
                    } else {
                        c.freq *= chanMax + 1;
                        c.freq >>= 3;
                    }
                    c.freq = Math.clamp(c.freq, 0, 0x3ffff);
                }
                if (c.keyOff && !isMuted[i]) {
                    chWriteMask(i, 0x7, 0, 0xf);
                }
                chWrite(i, 0x0, c.freq & 0xff);
                chWrite(i, 0x2, (c.freq >> 8) & 0xff);
                chWrite(i, 0x4, ((256 - c.curWaveLen) & 0xfc) | ((c.freq >> 16) & 3));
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_N163);
                if (ch.insChanged) {
                    if (ins.n163.wave >= 0) {
                        ch.wave = ins.n163.wave;
                    }
                    if (!ch.wavePosLatch) {
                        ch.wavePos = ins.n163.perChanPos ? ins.n163.wavePosCh[c.chan & 7] : ins.n163.wavePos;
                        ch.waveMode = ins.n163.waveMode;
                        ch.curWavePos = ch.wavePos;
                    }
                    // wave lengths are not latched.
                    ch.waveLen = ins.n163.perChanPos ? ins.n163.waveLenCh[c.chan & 7] : ins.n163.waveLen;
                    ch.curWaveLen = ch.waveLen;
                    ch.ws.init(null, ch.waveLen, 15, true);
                    if (ch.wave < 0) {
                        ch.wave = 0;
                    }
                    ch.ws.changeWave1(ch.wave);
                    ch.waveChanged = true;
                    if (ch.waveMode != 0) {
                        ch.waveUpdated = true;
                    }
                }
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.resVol = ch.vol;
                if (!isMuted[c.chan]) {
                    ch.volumeChanged = true;
                }
                ch.macroInit(ins);
                ch.ws.init(ins, ch.waveLen, 15, ch.insChanged);
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.keyOn = false;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                    ch.ins = c.value;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) {
                        ch.outVol = c.value;
                        ch.resVol = ch.outVol;
                    } else {
                        ch.resVol = ch.vol;
                    }
                    if (!isMuted[c.chan]) {
                        ch.volumeChanged = true;
                    }
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                double destFreqD = Math.min(ch.calcBaseFreq(c.value2), 2000000000.0);
                int destFreq = (int) destFreqD;
                boolean return2 = false;
                int speed = parent.song.compatFlags.linearPitch != 0 ? 1 : 16;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value * speed;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value * speed;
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
            case WAVE:
                ch.wave = c.value;
                ch.ws.changeWave1(ch.wave);
                if (ch.waveMode != 0) {
                    ch.waveUpdated = true;
                }
                ch.keyOn = true;
                break;
            case N163_WAVE_POSITION:
                if ((c.value2 & 1) != 0) {
                    ch.curWavePos = c.value;
                    ch.waveChanged = true;
                }
                if ((c.value2 & 2) != 0) {
                    ch.wavePos = c.value;
                    if (ch.waveMode != 0) {
                        ch.waveUpdated = true;
                    }
                }
                // wave position latching
                if (posLatch) {
                    ch.wavePosLatch = true;
                    if (c.value >= 0xfe) {
                        ch.wavePosLatch = false;
                        DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_N163);
                        ch.wavePos = ins.n163.perChanPos ? ins.n163.wavePosCh[c.chan & 7] : ins.n163.wavePos;
                        ch.waveMode = ins.n163.waveMode;
                        ch.curWavePos = ch.wavePos;
                    }
                }
                break;
            case N163_WAVE_LENGTH:
                if ((c.value2 & 1) != 0) {
                    ch.curWaveLen = c.value & 0xfc;
                    ch.freqChanged = true;
                }
                if ((c.value2 & 2) != 0) {
                    ch.waveLen = c.value & 0xfc;
                    if (ch.waveMode != 0) {
                        ch.waveUpdated = true;
                    }
                }
                break;
            case N163_GLOBAL_WAVE_LOAD:
                loadWave = c.value;
                if (loadWave >= 0 && loadWave < parent.song.wave.size()) {
                    updateWave(-1, loadWave, loadPos, -1);
                }
                break;
            case N163_GLOBAL_WAVE_LOADPOS:
                loadPos = c.value;
                break;
            case N163_CHANNEL_LIMIT:
                if (chanMax != (c.value & 0x7)) {
                    chanMax = c.value & 0x7;
                    rWriteMask(0x7f, chanMax << 4, 0x70);
                    forceIns();
                }
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) {
                        ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_N163));
                        ch.keyOn = true;
                    }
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
        chan[ch].volumeChanged = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i <= chanMax; i++) {
            chan[i].insChanged = true;
            if (chan[i].active) {
                chan[i].keyOn = true;
                chan[i].freqChanged = true;
                chan[i].volumeChanged = true;
                chan[i].waveChanged = true;
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        for (int i = 0; i < 8; i++) {
            if (chan[i].wave == wave && chan[i].waveMode != 0) {
                chan[i].ws.changeWave1(wave);
                chan[i].waveUpdated = true;
            }
        }
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 8; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0x7ffffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3ffff;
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
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].ws.setEngine(parent, 0);
            chan[i].ws.init(null, 32, 15, false);
        }
        java.util.Arrays.fill(ram, 0);
        chanMax = initChanMax;
        loadWave = -1;
        loadPos = 0;
        rWriteMask(0x7f, initChanMax << 4, 0xff);
    }

    @Override
    public void poke(int addr, int val) {
        rWriteMask(addr, val, 0xff);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 1 -> (int) (COLOR_PAL * 3.0 / 8.0); // PAL
            case 2 -> (int) (COLOR_PAL * 2.0 / 5.0); // Dendy
            default -> (int) (COLOR_NTSC / 2.0); // NTSC
        };
        checkCustomClock(flags);
        initChanMax = chanMax = flags.getInt("channels", 7) & 7;
        posLatch = flags.getBool("posLatch", true);
        rate = chipClock / 15;
        lenCompensate = flags.getBool("lenCompensate", false);
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 8;
    }
}
