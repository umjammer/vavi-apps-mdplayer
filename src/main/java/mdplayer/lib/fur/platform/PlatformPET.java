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

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Commodore PET, its 6522's shift register (port of platform/pet.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPET extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;
    private static final int SAMP_DIVIDER = 4;

    static class Channel extends SharedChannel {
        boolean enable;
        int wave = 0b00001111;
        int sreg; // unsigned char
        int cnt;
        int out;

        Channel() {
            super(1, true);
        }
    }

    private Channel chan = new Channel();
    private final DivPitchTable pitchTable = new DivPitchTable();
    private boolean isMuted;
    private final int[] regPool = new int[16];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int addr, int val) {
        val &= 0xff;
        boolean hwSROutput = ((regPool[11] >> 2) & 7) == 4;
        switch (addr) {
            case 9:
                if ((regPool[9] == 0) ^ (val == 0)) chan.sreg = chan.wave & 0xff;
                break;
            case 10:
                chan.sreg = val;
                if (hwSROutput) chan.cnt = 2;
                break;
        }
        regPool[addr] = val;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        boolean hwSROutput = ((regPool[11] >> 2) & 7) == 4;
        Channel c = chan;
        if (c.enable) {
            int reload = regPool[8] * 2 + 4;
            if (!hwSROutput) reload += regPool[9] * 512;
            for (int h = 0; h < len; h++) {
                if (SAMP_DIVIDER > c.cnt) {
                    c.out = (c.sreg & 1) * 32767;
                    c.sreg = ((c.sreg >> 1) | ((c.sreg & 1) << 7)) & 0xff;
                    c.cnt += reload - SAMP_DIVIDER;
                } else {
                    c.cnt -= SAMP_DIVIDER;
                }
                buf[0][h] = (short) c.out;
            }
            if (!hwSROutput) regPool[12] = c.out != 0 ? 0xe0 : 0xc0;
        } else {
            c.out = 0;
            for (int h = 0; h < len; h++) buf[0][h] = 0;
        }
    }

    private void writeOutVol() {
        if (chan.active && !isMuted && chan.outVol > 0) {
            chan.enable = true;
            w(11, regPool[9] == 0 ? 16 : 0);
        } else {
            chan.enable = false;
            w(11, 0);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        Channel c = chan;
        c.std.next();
        if (c.std.vol.had) {
            c.outVol = c.std.vol.val & c.vol;
            writeOutVol();
        }
        if (newArpStrat()) {
            c.handleArp();
        } else if (c.std.arp.had && !c.rawFreq) {
            if (!c.inPorta) {
                c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
            }
            c.freqChanged = true;
        }
        if (c.std.wave.had) {
            if (c.wave != c.std.wave.val) {
                c.wave = c.std.wave.val;
                w(10, c.wave);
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
        if (c.freqChanged || c.keyOn || c.keyOff) {
            c.freq = c.calcFreq();
            if (!c.rawFreq) {
                c.freq -= 2;
                c.freq = Math.clamp(c.freq, 0, 65535);
            }
            w(8, c.freq & 0xff);
            w(9, c.freq >> 8);
            if (c.keyOn) {
                if (!c.std.vol.will) c.outVol = c.vol;
                c.keyOn = false;
            }
            c.keyOff = false;
            writeOutVol();
            c.freqChanged = false;
        }
    }

    @Override
    public int dispatch(DivCommand cmd) {
        Channel c = chan;
        switch (cmd.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_PET);
                if (cmd.value != NOTE_NULL) {
                    c.baseFreq = c.calcBaseFreq(cmd.value);
                    c.freqChanged = true;
                    c.note = cmd.value;
                }
                c.active = true;
                c.keyOn = true;
                c.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !c.std.vol.will) c.outVol = c.vol;
                break;
            }
            case NOTE_OFF:
                c.active = false;
                c.keyOff = true;
                c.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                c.std.release();
                break;
            case INSTRUMENT:
                if (c.ins != cmd.value || cmd.value2 == 1) c.ins = cmd.value;
                break;
            case VOLUME:
                if (c.vol != cmd.value) {
                    c.vol = cmd.value;
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                        writeOutVol();
                    }
                }
                break;
            case GET_VOLUME:
                return c.vol;
            case PITCH:
                c.pitch = cmd.value;
                c.freqChanged = true;
                break;
            case WAVE:
                c.wave = cmd.value;
                w(10, c.wave);
                break;
            case NOTE_PORTA: {
                int destFreq = c.calcBaseFreq(cmd.value2);
                boolean return2 = false;
                if (destFreq > c.baseFreq) {
                    c.baseFreq += cmd.value;
                    if (c.baseFreq >= destFreq) {
                        c.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    c.baseFreq -= cmd.value;
                    if (c.baseFreq <= destFreq) {
                        c.baseFreq = destFreq;
                        return2 = true;
                    }
                }
                c.freqChanged = true;
                if (return2) {
                    c.inPorta = false;
                    return 2;
                }
                break;
            }
            case LEGATO:
                c.baseFreq = c.calcBaseFreq(cmd.value + (hackyLegatoMess(c) ? c.std.arp.val : 0));
                c.freqChanged = true;
                c.note = cmd.value;
                break;
            case PRE_PORTA:
                if (c.active && cmd.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) c.macroInit(parent.getIns(c.ins, DivInstrument.INS_PET));
                }
                if (!c.inPorta && cmd.value != 0 && !parent.song.compatFlags.brokenPortaArp && c.std.arp.will && !newArpStrat())
                    c.baseFreq = c.calcBaseFreq(c.note);
                c.inPorta = cmd.value != 0;
                break;
            case GET_VOLMAX:
                return 1;
            case MACRO_OFF:
                c.std.mask(cmd.value, true);
                break;
            case MACRO_ON:
                c.std.mask(cmd.value, false);
                break;
            case MACRO_RESTART:
                c.std.restart(cmd.value);
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted = mute;
        writeOutVol();
    }

    @Override
    public void forceIns() {
        chan.insChanged = true;
        chan.freqChanged = true;
        writeOutVol();
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan;
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan.std;
    }

    @Override
    public void reset() {
        java.util.Arrays.fill(regPool, 0);
        chan = new Channel();
        chan.pitchTable = pitchTable;
        chan.std.setEngine(parent);
        w(10, chan.wave);
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        chan.std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x10001, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xff;
    }

    @Override
    public void poke(int addr, int val) {
        w(addr & 15, val);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        chipClock = 1000000;
        checkCustomClock(flags);
        rate = chipClock / SAMP_DIVIDER;
        isMuted = false;
        notifyPitchTable(-1);
        reset();
        return 1;
    }
}
