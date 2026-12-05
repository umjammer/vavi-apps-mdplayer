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
import mdplayer.lib.fur.DivSample;
import mdplayer.lib.fur.SharedChannel;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * ZX Spectrum beeper, the 6 channel engine (port of platform/zxbeeper.cpp). It plays by
 * {@link mdplayer.lib.fur.DirectRenderer}.
 */
public class PlatformZXBeeper extends DivDispatch {

    private static final int CHIP_FREQBASE = 8192 * 6;

    static class Channel extends SharedChannel {
        int sPosition; // unsigned short
        int duty = 64; // unsigned char

        Channel(boolean linear) {
            super(1, linear);
        }
    }

    private final Channel[] chan = new Channel[6];
    private final boolean[] isMuted = new boolean[6];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private int curChan, sOffTimer, curSample = -1, curSamplePeriod, curSamplePos;
    private boolean sampleOut;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int h = 0; h < len; h++) {
            if (curSample >= 0 && curSample < parent.song.sample.size()) {
                if (--curSamplePeriod < 0) {
                    DivSample s = parent.getSample(curSample);
                    byte[] d8 = s.data8();
                    if (s.samples > 0 && d8 != null) {
                        sampleOut = curSamplePos < d8.length && d8[curSamplePos] > 0;
                        curSamplePos++;
                        if (curSamplePos >= s.samples) curSample = -1;
                        if (curSamplePos > 2047) curSample = -1;
                        curSamplePeriod = 15;
                    } else {
                        curSample = -1;
                    }
                }
                buf[0][h] = (short) (sampleOut ? 16384 : 0);
                continue;
            }
            Channel c = chan[curChan];
            int oldPos = c.sPosition;
            boolean o = false;
            if (sOffTimer != 0) {
                sOffTimer--;
                o = true;
            }
            c.sPosition = (c.sPosition + c.freq) & 0xffff;
            if (oldPos > c.sPosition) {
                if (!isMuted[curChan] && c.outVol != 0) sOffTimer += c.duty;
            }
            if (++curChan >= 6) curChan = 0;
            buf[0][h] = (short) (o ? 16384 : 0);
        }
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = (c.vol & 1) * Math.min(1, c.std.vol.val);
            }
            if (c.std.duty.had) {
                c.duty = c.std.duty.val & 0xff;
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
                    c.pitch2 = Math.clamp(c.pitch2, -65535, 65535);
                } else {
                    c.pitch2 = c.std.pitch.val;
                }
                c.freqChanged = true;
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (c.active) {
                    c.freq = c.calcFreq(2);
                    if (!c.rawFreq) c.freq = Math.clamp(c.freq, 0, 65535);
                }
                if (c.keyOff) c.freq = 0;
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_BEEPER);
                if (c.value != NOTE_NULL) {
                    ch.baseFreq = ch.calcBaseFreq(c.value);
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.macroInit(ins);
                ch.insChanged = false;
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
                ch.duty = c.value & 0xff;
                break;
            case SAMPLE_MODE:
                if (isMuted[c.chan]) break;
                curSample = c.value;
                curSamplePos = 0;
                curSamplePeriod = 0;
                break;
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
        for (int i = 0; i < 6; i++) {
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
        for (int i = 0; i < 6; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        curChan = 0;
        sOffTimer = 0;
        curSample = -1;
        curSamplePos = 0;
        curSamplePeriod = 0;
        sampleOut = false;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 6; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_FREQBASE, 0xffff, false, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
        } else {
            chipClock = (int) COLOR_NTSC;
        }
        checkCustomClock(flags);
        rate = chipClock / 4;
        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        for (int i = 0; i < 6; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 6;
    }
}
