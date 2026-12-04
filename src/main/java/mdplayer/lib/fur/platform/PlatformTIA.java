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
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.tia.TiaAudio;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Atari TIA (port of platform/tia.cpp). It plays by {@link mdplayer.lib.fur.DirectRenderer}: there
 * is no VGM form.
 */
public class PlatformTIA extends DivDispatch {

    static class Channel extends SharedChannel {
        int shape = 4;
        int curFreq, tuneCtr, tuneFreq;
        int tuneAcc;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[2];
    private final boolean[] isMuted = new boolean[2];
    private boolean softwarePitch, oldPitch;
    private int mixingType;
    private final TiaAudio tia = new TiaAudio();
    private int tuneCounter;

    @Override
    public boolean hasAcquire() {
        return true;
    }

    private void w(int a, int v) {
        if (!skipRegisterWrites) {
            tia.write(a, v & 0xff);
            if (dumpWrites) addWrite(a, v & 0xff);
        }
    }

    @Override
    public void acquire(short[][] buf, int len) {
        short cur0 = mixingType == 1 ? (short) ((tia.currentSample[0] + tia.currentSample[1]) >> 1) : tia.currentSample[0];
        short cur1 = tia.currentSample[1];
        int h0 = 0; // the samples up to here are written
        for (int h = 0; h < len; h++) {
            int advance = len - h;
            if (tia.counter < advance) advance = tia.counter;
            if (softwarePitch) {
                if (tuneCounter >= 228) {
                    if (456 - tuneCounter < advance) advance = 456 - tuneCounter;
                } else {
                    if (228 - tuneCounter < advance) advance = 228 - tuneCounter;
                }
            }
            if (advance < 1) advance = 1;
            if (softwarePitch) {
                int i = -1;
                tuneCounter += advance;
                if (tuneCounter == 228) i = 0;
                if (tuneCounter >= 456) {
                    i = 1;
                    tuneCounter = 0;
                }
                if (i >= 0) {
                    Channel c = chan[i];
                    if (c.tuneCtr++ >= c.curFreq) {
                        int freq = c.freq;
                        c.tuneAcc += c.tuneFreq;
                        if (c.tuneAcc >= 256) {
                            freq++;
                            c.tuneAcc -= 256;
                        }
                        c.curFreq = freq & 0xff;
                        c.tuneCtr = 0;
                        w(0x17 + i, freq);
                    }
                    c.tuneCtr &= 0xff;
                }
            }
            tia.tick(advance);
            h += advance - 1;
            // the value changes at h (blip_add_delta at h)
            for (; h0 < h && h0 < len; h0++) {
                buf[0][h0] = cur0;
                if (mixingType == 2) buf[1][h0] = cur1;
            }
            if (mixingType == 2) {
                cur0 = tia.currentSample[0];
                cur1 = tia.currentSample[1];
            } else if (mixingType == 1) {
                cur0 = (short) ((tia.currentSample[0] + tia.currentSample[1]) >> 1);
            } else {
                cur0 = tia.currentSample[0];
            }
        }
        for (; h0 < len; h0++) {
            buf[0][h0] = cur0;
            if (mixingType == 2) buf[1][h0] = cur1;
        }
    }

    private int dealWithFreq(int shape, int base, int pitch) {
        int bp = base + pitch;
        double mult = 0.25 * (parent.song.tuning * 0.0625) * Math.pow(2.0, (768 + bp) / (256.0 * 12.0));
        if (mult < 0.5) mult = 0.5;
        int ret = switch (shape) {
            case 1 -> (int) Math.ceil(31400 / (30.6 * mult)) - 1;
            case 2 -> (int) Math.ceil(31400 / (480 * mult)) - 1;
            case 3 -> (int) Math.ceil(31400 / (60 * mult)) - 1;
            case 4, 5 -> (int) Math.ceil(31400 / (4.05 * mult)) - 1;
            case 6, 7, 8, 9, 10 -> (int) Math.ceil(31400 / (63 * mult)) - 1;
            case 12, 13 -> (int) Math.round(31400 / (4.0 * 3 * mult)) - 1;
            case 14, 15 -> (int) Math.ceil(31400 / (3 * 63 * mult)) - 1;
            default -> 0;
        };
        return Math.clamp(ret, 0, 31);
    }

    private int dealWithFreqNew(int shape, int bp) {
        double mult = (parent.song.tuning * 0.0625) * Math.pow(2.0, (768 + bp) / (256.0 * 12.0));
        double clock = chipClock / 28.5;
        switch (shape) {
            case 1 -> mult *= 30;
            case 2 -> mult *= 465;
            case 3 -> mult *= 58.125;
            case 4, 5 -> mult *= 4;
            case 6, 7, 9, 10 -> mult *= 62;
            case 8 -> mult *= 63.875;
            case 12, 13 -> mult *= 12;
            case 14, 15 -> mult *= 186;
        }
        if (mult < 1) mult = 1;
        if (clock < mult) return 0;
        double ret = Math.floor(clock / mult);
        int fract = (int) (((clock / mult) - ret) * 256);
        return (int) (ret * 256 + fract - 256);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 2; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinearBroken(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                if (c.outVol < 0) c.outVol = 0;
                w(0x19 + i, isMuted[i] ? 0 : c.outVol & 15);
            }
            c.handleArp();
            if (c.std.wave.had) {
                c.shape = c.std.wave.val & 15;
                w(0x15 + i, c.shape);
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
                if (c.rawFreq) {
                    if (softwarePitch) {
                        c.freq = ((c.baseFreq + c.pitch2) >> 8) & 31;
                        c.tuneFreq = (c.baseFreq + c.pitch2) & 255;
                    } else {
                        c.freq = (c.baseFreq + c.pitch2) & 31;
                    }
                } else if (c.fixedArp) {
                    c.freq = (c.baseNoteOverride - 60) & 31;
                    c.tuneFreq = 0;
                } else if (oldPitch) {
                    int bf = c.baseFreq - 0x3c00;
                    bf += c.arpOff << 8;
                    c.freq = dealWithFreq(c.shape, bf, c.pitch + c.pitch2);
                    if (c.shape == 4 || c.shape == 5) {
                        if (bf < 39 * 256) {
                            w(0x15 + i, 6);
                            c.freq = dealWithFreq(6, bf, c.pitch + c.pitch2);
                        } else if (bf < 59 * 256) {
                            w(0x15 + i, 12);
                            c.freq = dealWithFreq(12, bf, c.pitch + c.pitch2);
                        } else {
                            w(0x15 + i, c.shape);
                        }
                    }
                    if (c.freq > 31) c.freq = 31;
                    c.tuneFreq = 0;
                } else {
                    int bf = c.baseFreq + (c.arpOff << 8) - 0x3c00;
                    int shape = c.shape;
                    if (shape == 4 || shape == 5) {
                        if (bf < 40 * 256) {
                            shape = 6;
                            w(0x15 + i, 6);
                        } else if (bf < 59 * 256) {
                            shape = 12;
                            w(0x15 + i, 12);
                        } else {
                            w(0x15 + i, 4);
                        }
                    }
                    bf += c.pitch + c.pitch2;
                    int freq = dealWithFreqNew(shape, bf);
                    if (freq >= 31 * 256) freq = 31 * 256;
                    c.freq = freq >> 8;
                    c.tuneFreq = freq & 255;
                }
                c.tuneFreq &= 0xff; // an unsigned char in furnace
                if (c.keyOff) {
                    w(0x19 + i, 0);
                }
                if (!softwarePitch) {
                    if (c.tuneFreq >= 128) c.freq++;
                    w(0x17 + i, c.freq);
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
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_TIA);
                if (c.value != NOTE_NULL) {
                    if ((c.value & NOTE_RAW_FLAG) != 0) {
                        ch.baseFreq = c.value & ~NOTE_RAW_FLAG;
                        ch.rawFreq = true;
                    } else {
                        ch.baseFreq = c.value << 8;
                        ch.rawFreq = false;
                    }
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                w(0x15 + c.chan, ch.shape);
                ch.macroInit(ins);
                if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (ch.insChanged) {
                    if (!ch.std.wave.will) {
                        ch.shape = 4;
                        w(0x15 + c.chan, ch.shape);
                    }
                    ch.insChanged = false;
                }
                w(0x19 + c.chan, isMuted[c.chan] ? 0 : ch.vol & 15);
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.active = false;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                w(0x19 + c.chan, isMuted[c.chan] || !ch.active ? 0 : ch.outVol & 15);
                break;
            case GET_VOLUME:
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = (c.value2 & NOTE_RAW_FLAG) != 0 ? c.value2 & ~NOTE_RAW_FLAG : c.value2 << 8;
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
                if ((c.value & NOTE_RAW_FLAG) != 0) {
                    ch.baseFreq = c.value & ~NOTE_RAW_FLAG;
                    ch.rawFreq = true;
                } else {
                    ch.baseFreq = c.value << 8;
                    ch.rawFreq = false;
                }
                ch.freqChanged = true;
                break;
            case WAVE:
                ch.shape = c.value & 15;
                w(0x15 + c.chan, ch.shape);
                ch.freqChanged = true;
                break;
            case MACRO_OFF:
                ch.std.mask(c.value, true);
                break;
            case MACRO_ON:
                ch.std.mask(c.value, false);
                break;
            case MACRO_RESTART:
                ch.std.restart(c.value);
                break;
            case GET_VOLMAX:
                return 15;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_TIA));
                }
                ch.inPorta = c.value != 0;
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
            w(0x19 + ch, 0);
        } else if (chan[ch].active) {
            w(0x19 + ch, chan[ch].outVol & 15);
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 2; i++) {
            chan[i].insChanged = true;
            if (chan[i].active) {
                chan[i].freqChanged = true;
                if (!isMuted[i]) w(0x19 + i, chan[i].outVol & 15);
            }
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
        tuneCounter = 0;
        tia.reset(mixingType != 0);
        for (int i = 0; i < 2; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x0f;
        }
    }

    @Override
    public float getPostAmp() {
        return 0.5f;
    }

    @Override
    public int getOutputCount() {
        return mixingType == 2 ? 2 : 1;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return true;
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return false;
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 2; i++) chan[i].std.notifyInsDeletion(ins);
    }

    @Override
    public int getMaxFreq(int ch) {
        return softwarePitch ? 0x1fff : 0x1f;
    }

    @Override
    public void poke(int addr, int val) {
        w(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        if (flags.getInt("clockSel", 0) != 0) {
            chipClock = (int) (COLOR_PAL * 4.0 / 5.0);
        } else {
            chipClock = (int) COLOR_NTSC;
        }
        checkCustomClock(flags);
        rate = chipClock;
        mixingType = flags.getInt("mixingType", 0) & 3;
        softwarePitch = flags.getBool("softwarePitch", false);
        oldPitch = flags.getBool("oldPitch", false);
        tia.reset(mixingType != 0);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        mixingType = 0;
        for (int i = 0; i < 2; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 2;
    }
}
