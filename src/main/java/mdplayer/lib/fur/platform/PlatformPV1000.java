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
 * Casio PV-1000 (port of platform/pv1000.cpp, with its chip, cam900's NEC D65010G031 emulator as
 * furnace alters it: zlib license). It plays by {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformPV1000 extends DivDispatch {

    private static final int CHIP_DIVIDER = 1024;
    /** furnace's alteration: the squares have different volumes */
    private static final int[] D65_VOLUMES = {3840, 5120, 8192};

    static class Channel extends SharedChannel {
        Channel() {
            super(1, true);
        }
    }

    private final Channel[] chan = new Channel[3];
    private final boolean[] isMuted = new boolean[3];
    private final DivPitchTable pitchTable = new DivPitchTable();

    // the D65010G031
    private final int[] period = new int[3], counter = new int[3], out = new int[3];
    private int ctrl;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int d) {
        d &= 0xff;
        if (a == 3) {
            ctrl = d;
        } else if (a >= 0 && a < 3) {
            int per = ~d & 0x3f;
            if (per == 0 && period[a] != 0) out[a] ^= 1;
            period[a] = per;
        }
    }

    private int squareTick(int i, int cycle) {
        if (period[i] > 0) {
            counter[i] += cycle;
            while (counter[i] >= period[i]) {
                counter[i] -= period[i];
                out[i] ^= 1;
            }
            return out[i];
        }
        return 0;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            int o = 0;
            if ((ctrl & 2) != 0) {
                int s0 = squareTick(0, 1), s1 = squareTick(1, 1), s2 = squareTick(2, 1);
                if ((ctrl & 1) != 0) { // ring modulation
                    o += (s0 ^ s1) != 0 ? D65_VOLUMES[0] : -D65_VOLUMES[0];
                    o += (s1 ^ s2) != 0 ? D65_VOLUMES[1] : -D65_VOLUMES[1];
                    o += s2 != 0 ? D65_VOLUMES[2] : -D65_VOLUMES[2];
                } else {
                    o += s0 != 0 ? D65_VOLUMES[0] : -D65_VOLUMES[0];
                    o += s1 != 0 ? D65_VOLUMES[1] : -D65_VOLUMES[1];
                    o += s2 != 0 ? D65_VOLUMES[2] : -D65_VOLUMES[2];
                }
            }
            buf[0][h] = (short) o;
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 3; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = c.vol != 0 && c.std.vol.val != 0 ? 1 : 0;
                c.freqChanged = true;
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
                if (!c.rawFreq) {
                    c.freq = Math.clamp(0x3f - c.freq, 0, 62);
                }
                if (isMuted[i]) c.keyOn = false;
                if (c.keyOn) {
                    w(i, isMuted[i] || c.outVol <= 0 ? 0x3f : c.freq);
                    c.keyOn = false;
                } else if (c.freqChanged && c.active && !isMuted[i]) {
                    w(i, c.outVol <= 0 ? 0x3f : c.freq);
                }
                if (c.keyOff) {
                    w(i, 0x3f);
                    c.keyOff = false;
                }
                c.freqChanged = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_PV1000);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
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
                if (ch.vol != c.value) {
                    ch.vol = c.value;
                    if (!ch.std.vol.has) ch.outVol = c.value;
                    if (ch.active) ch.freqChanged = true;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case STD_NOISE_MODE: // ring modulation
                w(3, (c.value & 1) != 0 ? 3 : 2);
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_PV1000));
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
        if (mute) {
            chan[ch].keyOff = true;
        } else if (chan[ch].active) {
            chan[ch].keyOn = true;
            chan[ch].freqChanged = true;
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 3; i++) {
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
        for (int i = 0; i < 3; i++) {
            chan[i] = new Channel();
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
            period[i] = counter[i] = out[i] = 0;
        }
        ctrl = 0;
        w(0, 0x3f);
        w(1, 0x3f);
        w(2, 0x3f);
        w(3, 2);
    }

    @Override
    public int getOutputCount() {
        return 1;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 3; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x3f, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3f;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = (int) (COLOR_NTSC * 5.0);
        checkCustomClock(flags);
        rate = chipClock / 1024;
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
            chan[i] = new Channel();
        }
        setFlags(flags);
        reset();
        return 4;
    }

    @Override
    public boolean getDCOffRequired() {
        return true;
    }
}
