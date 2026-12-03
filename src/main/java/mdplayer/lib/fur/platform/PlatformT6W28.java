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
 * Toshiba T6W28, the NeoGeo Pocket PSG (port of platform/t6w28.cpp, register dump only).
 */
public class PlatformT6W28 extends DivDispatch {

    static class Channel extends SharedChannel {
        int panL = 15, panR = 15, duty = 7;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable tonePitchTable = new DivPitchTable();
    private final DivPitchTable noisePitchTable = new DivPitchTable();
    private boolean easyNoise;

    private void writeOutVol(int ch) {
        Channel c = chan[ch];
        if (c.active) {
            int left = 15 - Math.clamp(c.outVol + c.panL - 15, 0, 15);
            int right = 15 - Math.clamp(c.outVol + c.panR - 15, 0, 15);
            rWrite(0, 0x90 | (ch << 5) | (isMuted[ch] ? 15 : left));
            rWrite(1, 0x90 | (ch << 5) | (isMuted[ch] ? 15 : right));
        } else {
            rWrite(0, 0x9f | (ch << 5));
            rWrite(1, 0x9f | (ch << 5));
        }
    }

    private int snCalcFreq(int ch) {
        Channel c = chan[ch];
        if (c.rawFreq) return c.calcFreq();
        if (parent.song.compatFlags.linearPitch != 0 && easyNoise && c.baseFreq + c.pitch + c.pitch2 > (167 << 7)) {
            int ret = (((13 << 7) + 0x40) - (c.baseFreq + c.pitch + c.pitch2 - (167 << 7))) >> 7;
            if (ret < 0) ret = 0;
            return ret;
        }
        return c.calcFreq();
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLogBroken(c.vol & 15, Math.min(15, c.std.vol.val), 15);
            }
            if (newArpStrat()) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (!c.inPorta) {
                    c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val));
                }
                c.freqChanged = true;
            }
            if (i == 3 && c.std.duty.had) {
                int duty = (c.std.duty.val == 1 ? 4 : 0) | 3;
                if (c.duty != duty) {
                    c.duty = duty;
                    rWrite(1, 0xe0 + c.duty);
                }
            }
            if (c.std.panL.had) {
                c.panL = c.std.panL.val & 15;
            }
            if (c.std.panR.had) {
                c.panR = c.std.panR.val & 15;
            }
            if (c.std.vol.had || c.std.panL.had || c.std.panR.had) {
                writeOutVol(i);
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
            if (c.std.phaseReset.had) {
                if (c.std.phaseReset.val == 1) {
                    rWrite(1, 0xe0 + c.duty);
                }
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = snCalcFreq(i);
                if (!c.rawFreq) {
                    if (c.freq < 0) c.freq = 0;
                    if (c.freq > 1023) c.freq = 1023;
                }
                if (i == 3) {
                    rWrite(1, 0x80 | (2 << 5) | (c.freq & 15));
                    rWrite(1, c.freq >> 4);
                } else {
                    rWrite(0, 0x80 | i << 5 | (c.freq & 15));
                    rWrite(0, c.freq >> 4);
                }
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_PCE);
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
                    writeOutVol(c.chan);
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.macroInit(null);
                writeOutVol(c.chan);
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
                        writeOutVol(c.chan);
                    }
                }
                break;
            case GET_VOLUME:
                return ch.std.vol.has ? ch.vol : ch.outVol;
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
                if (c.chan != 3) break;
                ch.duty = ((c.value & 15) == 1 ? 4 : 0) | 3;
                rWrite(1, 0xe0 + ch.duty);
                break;
            case PANNING:
                ch.panL = (c.value & 0xff) >> 4;
                ch.panR = (c.value2 & 0xff) >> 4;
                writeOutVol(c.chan);
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_T6W28));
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
        writeOutVol(ch);
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
        }
        rWrite(1, 0xe0 + chan[3].duty);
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
    public int getPan(int ch) {
        return (chan[ch].panL << 8) | chan[ch].panR;
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        return (int) Math.round(15.0 * Math.pow(vel, 0.33));
    }

    @Override
    public void reset() {
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = i == 3 ? noisePitchTable : tonePitchTable;
            chan[i].std.setEngine(parent);
        }
        if (dumpWrites) {
            for (int i = 0; i < 4; i++) {
                rWrite(1, 0x90 | (i << 5) | 15);
                rWrite(0, 0x90 | (i << 5) | 15);
            }
        }
        rWrite(1, 0xe7);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        tonePitchTable.init(parent.song.tuning, chipClock, 16, 0x3ff, true, linear);
        noisePitchTable.init(parent.song.tuning, chipClock, 15, 0x3ff, true, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3ff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = 3072000;
        checkCustomClock(flags);
        rate = chipClock;
        easyNoise = !flags.getBool("noEasyNoise", false);
        notifyPitchTable(-1);
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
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
