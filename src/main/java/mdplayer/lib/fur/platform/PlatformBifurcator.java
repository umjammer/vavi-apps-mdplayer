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
 * Bifurcator, furnace's own logistic map synth (port of platform/bifurcator.cpp). The chip is the
 * dispatch's register pool, so it plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformBifurcator extends DivDispatch {

    private static final int CHIP_FREQBASE = 65536;

    static class Channel extends SharedChannel {
        int param = 47360, curx = 1;
        int audSub;
        boolean volChangedL, volChangedR;
        int chPanL = 255, chPanR = 255;
        int chVolL, chVolR;

        Channel(boolean linear) {
            super(255, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    /** unsigned chars */
    private final int[] regPool = new int[8 * 4];
    private final DivPitchTable pitchTable = new DivPitchTable();

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        if (!skipRegisterWrites) {
            regPool[a] = v & 0xff;
            if (dumpWrites) addWrite(a, v & 0xff);
        }
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.curx = regPool[i * 8] | (regPool[i * 8 + 1] << 8);
            c.param = regPool[i * 8 + 2] | (regPool[i * 8 + 3] << 8);
            c.freq = regPool[i * 8 + 4] | (regPool[i * 8 + 5] << 8);
            c.chVolL = regPool[i * 8 + 6];
            c.chVolR = regPool[i * 8 + 7];
        }
        for (int h = 0; h < len; h++) {
            int l = 0, r = 0;
            for (int i = 0; i < 4; i++) {
                Channel c = chan[i];
                c.audSub += c.freq;
                if (c.audSub >= 65536) {
                    long newx = (long) c.curx * (c.param + 65536) / 32768;
                    newx *= 65536 - c.curx;
                    c.curx = (int) (newx / 65536);
                    c.audSub &= 65535;
                }
                int out = c.curx - 32768;
                l += (out * c.chVolL / 256) / 4;
                r += (out * c.chVolR / 256) / 4;
            }
            buf[0][h] = (short) l;
            buf[1][h] = (short) r;
        }
        for (int i = 0; i < 4; i++) {
            regPool[i * 8] = chan[i].curx & 0xff;
            regPool[i * 8 + 1] = (chan[i].curx >> 8) & 0xff;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = (c.vol * Math.min(c.std.vol.val, 255)) / 255;
                c.volChangedL = true;
                c.volChangedR = true;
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
                w(i * 8 + 2, c.std.duty.val & 0xff);
                w(i * 8 + 3, c.std.duty.val >> 8);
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
                c.chPanL = (255 * (c.std.panL.val & 255)) / 255;
                c.volChangedL = true;
            }
            if (c.std.panR.had) {
                c.chPanR = (255 * (c.std.panR.val & 255)) / 255;
                c.volChangedR = true;
            }
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1 && c.active) {
                    w(i * 8, 1);
                    w(i * 8 + 1, 0);
                }
            }
            if (c.std.ex1.had) {
                w(i * 8, c.std.ex1.val & 0xff);
                w(i * 8 + 1, c.std.ex1.val >> 8);
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (!c.rawFreq) {
                    if (c.freq > 65535) c.freq = 65535;
                }
                w(i * 8 + 4, c.freq & 0xff);
                w(i * 8 + 5, c.freq >> 8);
                if (c.keyOn) {
                    if (!c.std.vol.had) {
                        c.outVol = c.vol;
                    }
                    c.volChangedL = true;
                    c.volChangedR = true;
                    c.keyOn = false;
                }
                if (c.keyOff) {
                    c.volChangedL = true;
                    c.volChangedR = true;
                    c.keyOff = false;
                }
                c.freqChanged = false;
            }
            if (c.volChangedL) {
                w(i * 8 + 6, isMuted[i] || !c.active ? 0 : c.outVol * c.chPanL / 255);
                c.volChangedL = false;
            }
            if (c.volChangedR) {
                w(i * 8 + 7, isMuted[i] || !c.active ? 0 : c.outVol * c.chPanR / 255);
                c.volChangedR = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_BIFURCATOR);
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
                if (ch.ins != c.value || c.value2 == 1) ch.ins = c.value;
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) ch.outVol = c.value;
                ch.volChangedL = true;
                ch.volChangedR = true;
                break;
            case GET_VOLUME:
                if (ch.std.vol.has) return ch.vol;
                return ch.outVol;
            case PANNING:
                ch.chPanL = c.value;
                ch.chPanR = c.value2;
                ch.volChangedL = true;
                ch.volChangedR = true;
                break;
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
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val - 12 : 0));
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
            case BIFURCATOR_STATE_LOAD:
                w(c.chan * 8 + c.value, c.value2);
                break;
            case BIFURCATOR_PARAMETER:
                w(c.chan * 8 + 2 + c.value, c.value2);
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
        chan[ch].volChangedL = true;
        chan[ch].volChangedR = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].volChangedL = true;
            chan[i].volChangedR = true;
            chan[i].active = false;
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
        java.util.Arrays.fill(regPool, 0);
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            w(i * 8, chan[i].curx & 0xff);
            w(i * 8 + 1, chan[i].curx >> 8);
            w(i * 8 + 2, chan[i].param & 0xff);
            w(i * 8 + 3, chan[i].param >> 8);
        }
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].ins == ins) chan[i].insChanged = true;
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x1fff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 1000000;
        checkCustomClock(flags);
        rate = chipClock / 16;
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
}
