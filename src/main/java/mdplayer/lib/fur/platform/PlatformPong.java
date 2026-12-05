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
 * Pong (port of platform/pong.cpp): one square of two pitches, flipped every 16 or 32 steps of 1 MHz / 64,
 * restarted on every tick. It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPong extends DivDispatch {

    private static final int CHIP_DIVIDER = 1024;

    static class Channel extends SharedChannel {
        Channel(boolean linear) {
            super(1, linear);
        }
    }

    private final Channel[] chan = new Channel[1];
    private final boolean[] isMuted = new boolean[1];
    private final DivPitchTable pitchTable = new DivPitchTable();

    private boolean on, flip;
    private int pos;
    /** bool in furnace: the lower (1) or higher (0) of the two pitches */
    private boolean freq;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < len; i++) {
            if (on) {
                if (--pos <= 0) {
                    pos = (freq ? 2 : 1) << 4;
                    flip = !flip;
                }
                buf[0][i] = (short) (flip && !isMuted[0] ? 32767 : 0);
            } else {
                buf[0][i] = 0;
                flip = false;
            }
        }
    }

    @Override
    public void tick(boolean sysTick) {
        Channel c = chan[0];
        c.std.next();
        if (c.std.vol.had) {
            c.outVol = c.vol != 0 && c.std.vol.val != 0 ? 1 : 0;
            on = c.outVol != 0;
        }
        if (newArpStrat()) {
            c.handleArp();
        } else if (c.std.arp.had && !c.rawFreq) {
            if (!c.inPorta) {
                c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
            }
            c.freqChanged = true;
        }
        if (sysTick) {
            flip = false;
            pos = 0;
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
                c.freq--;
                c.freq = Math.clamp(c.freq, 0, 1);
            }
            if (c.keyOn) on = true;
            if (c.keyOff) on = false;
            freq = c.freq != 0;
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
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_BEEPER));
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
                    if (ch.active) on = ch.vol != 0;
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_BEEPER));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GET_VOLMAX:
                return 1;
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
        freq = false;
        pos = 0;
        flip = false;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        chan[0].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 1;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 1000000;
        checkCustomClock(flags);
        rate = chipClock / 64;
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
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
