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
 * Pokémon Mini (port of platform/pokemini.cpp: the timer is the dispatch's own). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPokeMini extends DivDispatch {

    private static final int PCSPKR_DIVIDER = 16;
    private static final int CHIP_DIVIDER = 1;
    private static final int[] VOL_TABLE = {0, 16384, 16384, 32767};
    private static final int[] SCALE_TABLE = {1, 7, 31, 63, 127, 255, 1023, 4095};

    static class Channel extends SharedChannel {
        int duty = 128;

        Channel(boolean linear) {
            super(2, linear);
        }
    }

    private final Channel[] chan = new Channel[1];
    private final boolean[] isMuted = new boolean[1];
    private boolean on;
    private int pos;
    private int timerScale, vol;
    private int preset, pivot;
    private int elapsedMain;
    private final DivPitchTable pitchTable = new DivPitchTable();

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int addr, int val) {
        addr &= 0xff;
        val &= 0xff;
        switch (addr) {
            case 0x48, 0x49 -> {
                on = (val & 4) != 0;
                if ((val & 2) != 0) pos = 0;
            }
            case 0x4a -> preset = (preset & 0xff00) | val;
            case 0x4b -> preset = (preset & 0xff) | (val << 8);
            case 0x4c -> pivot = (pivot & 0xff00) | val;
            case 0x4d -> pivot = (pivot & 0xff) | (val << 8);
            case 0x71 -> vol = val & 3;
        }
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < len; i++) {
            for (int j = 0; j < PCSPKR_DIVIDER; j++) {
                elapsedMain = (elapsedMain + 1) & 0xffff;
                if (on) {
                    if ((elapsedMain & SCALE_TABLE[timerScale & 7]) == 0) {
                        pos--;
                        if (pos < 0) pos = preset;
                    }
                }
            }
            buf[0][i] = (short) (on && pos >= pivot && !isMuted[0] ? VOL_TABLE[vol & 3] : 0);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        Channel c = chan[0];
        c.std.next();
        if (c.std.vol.had) {
            c.outVol = volScaleLinear(c.vol, c.std.vol.val, 2);
            w(0x71, c.outVol == 2 ? 3 : c.outVol);
        }
        if (newArpStrat()) {
            c.handleArp();
        } else if (c.std.arp.had && !c.rawFreq) {
            if (!c.inPorta) {
                c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
            }
            c.freqChanged = true;
        }
        if (c.std.duty.had) {
            c.duty = c.std.duty.val & 0xff;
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
        if (c.freqChanged || c.keyOn || c.keyOff) {
            c.freq = c.calcFreq();
            if (!c.rawFreq) {
                c.freq = Math.clamp(c.freq - 1, 0, 65535);
            }
            if (c.keyOn) w(0x48, 4);
            if (c.keyOff) w(0x48, 0);
            w(0x4a, c.freq & 0xff);
            w(0x4b, c.freq >> 8);
            int pvt = (c.duty * c.freq) >> 8;
            w(0x4c, pvt & 0xff);
            w(0x4d, pvt >> 8);
            c.keyOn = false;
            c.keyOff = false;
            c.freqChanged = false;
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON:
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                w(0x71, ch.outVol == 2 ? 3 : ch.outVol);
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_POKEMINI));
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                break;
            case NOTE_OFF:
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
                    if (!ch.std.vol.has) ch.outVol = c.value;
                    if (ch.active) w(0x71, ch.outVol == 2 ? 3 : ch.outVol);
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_POKEMINI));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 2;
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
        chan[0].insChanged = true;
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
        chan[0] = new Channel(parent.song.compatFlags.linearPitch != 0);
        chan[0].pitchTable = pitchTable;
        chan[0].std.setEngine(parent);
        on = false;
        preset = pivot = pos = 0;
        timerScale = vol = 0;
        elapsedMain = 0;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 4000000;
        checkCustomClock(flags);
        rate = chipClock / PCSPKR_DIVIDER;
        notifyPitchTable(-1);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        chan[0].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xffff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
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
        isMuted[0] = false;
        chan[0] = new Channel(true);
        setFlags(flags);
        reset();
        return 5;
    }
}
