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
import mdplayer.lib.ted.TedSound;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * Commodore Plus/4 TED (port of platform/ted.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformTED extends DivDispatch {

    private static final int CHIP_DIVIDER = 8;

    static class Channel extends SharedChannel {
        boolean noise, square = true;

        Channel(boolean linear) {
            super(8, linear);
        }
    }

    private final Channel[] chan = new Channel[2];
    private final boolean[] isMuted = new boolean[2];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final WriteQueue writes = new WriteQueue(64);
    private final TedSound ted = new TedSound();
    private int vol;
    private boolean updateCtrl, keyPriority;
    private final int[] chanOrder = new int[2];

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            while (!writes.isEmpty()) {
                ted.store(writes.addr(), writes.val());
                writes.pop();
            }
            buf[0][h] = ted.calculateSample();
        }
    }

    private void w(int a, int v) {
        qWrite(writes, a, v & 0xff);
    }

    @Override
    public void tick(boolean sysTick) {
        boolean resetPhase = false;
        for (int _i = 0; _i < 2; _i++) {
            int i = chanOrder[_i];
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinear(c.vol, Math.min(8, c.std.vol.val), 8);
                updateCtrl = true;
                vol = c.outVol;
            }
            if (c.std.duty.had) {
                c.noise = (c.std.duty.val & 2) != 0;
                c.square = (c.std.duty.val & 1) != 0;
                c.freqChanged = true;
                updateCtrl = true;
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
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                int f;
                if (c.rawFreq) {
                    f = c.freq;
                } else {
                    c.freq--;
                    if (i == 1 && c.noise && !c.square) c.freq >>= 4;
                    c.freq = Math.clamp(c.freq, 0, 1023);
                    f = 1022 - c.freq;
                }
                if (i == 1) {
                    w(0x0f, f & 0xff);
                    w(0x10, (f >> 8) & 0xff);
                } else {
                    w(0x0e, f & 0xff);
                    w(0x12, (f >> 8) & 0xff);
                }
                if (c.keyOn || c.keyOff) updateCtrl = true;
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (c.std.phaseReset.had && c.std.phaseReset.val == 1) {
                resetPhase = true;
                updateCtrl = true;
            }
        }
        if (resetPhase) w(0x11, 0x80);
        if (updateCtrl) {
            updateCtrl = false;
            w(0x11, (vol & 15)
                    | (chan[0].active && chan[0].square && !isMuted[0] ? 0x10 : 0)
                    | (chan[1].active && chan[1].square && !isMuted[1] ? 0x20 : 0)
                    | (chan[1].active && chan[1].noise && !isMuted[1] ? 0x40 : 0));
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_TED);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) ch.outVol = ch.vol;
                ch.insChanged = false;
                if (keyPriority && chanOrder[0] == c.chan) {
                    chanOrder[0] = chanOrder[1];
                    chanOrder[1] = c.chan;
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
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.ins = c.value;
                    ch.insChanged = true;
                }
                break;
            case VOLUME:
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) ch.outVol = c.value;
                    vol = ch.outVol;
                    updateCtrl = true;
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
                ch.noise = c.value != 0;
                ch.freqChanged = true;
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_TED));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 8;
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
        updateCtrl = true;
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 2; i++) chan[i].freqChanged = true;
        updateCtrl = true;
    }

    @Override
    public boolean isVolGlobal() {
        return true;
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
        for (int i = 0; i < 2; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        ted.init(1, 8);
        updateCtrl = true;
        vol = 15;
        chanOrder[0] = 0;
        chanOrder[1] = 1;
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
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 2; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x3fff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3ff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 2.0 / 5.0);
        } else {
            chipClock = (int) (COLOR_NTSC / 2.0);
        }
        checkCustomClock(flags);
        rate = chipClock / 8;
        keyPriority = flags.getBool("keyPriority", true);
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
        for (int i = 0; i < 2; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 2;
    }
}
