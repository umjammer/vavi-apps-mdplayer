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
import mdplayer.lib.fur.SharedChannel;
import mdplayer.lib.gb.GbApu;

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;
import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Game Boy (port of platform/gb.cpp, register dump only).
 */
public class PlatformGB extends DivDispatch {

    private static final int CHIP_DIVIDER = 16;

    private static final int MODEL_DMG_B = 0, MODEL_CGB_C = 1, MODEL_CGB_E = 2, MODEL_AGB_NATIVE = 3;

    static class Channel extends SharedChannel {
        int duty, sweep;
        boolean sweepChanged, released, softEnv, killIt, soundLenInfinite;
        boolean soManyHacksToMakeItDefleCompatible;
        int wave = -1;
        int lastKill;
        int envVol, envDir, envLen, soundLen;
        int hwSeqPos, hwSeqDelay;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private static final int[] CHAN_MUTE_MASK = {0xee, 0xdd, 0xbb, 0x77};

    private static final int[] GB_VOL_MAP = {
            0x00, 0x00, 0x00, 0x00,
            0x60, 0x60, 0x60, 0x60,
            0x40, 0x40, 0x40, 0x40,
            0x20, 0x20, 0x20, 0x20
    };

    private static final int[] GB_VOL_MAP_EX = {
            0x00, 0x00, 0x00, 0x00,
            0x60, 0x60, 0x60, 0x60,
            0x40, 0x40, 0x40, 0x40,
            0xa0, 0xa0, 0x20, 0x20
    };

    private static final int[] NOISE_TABLE = new int[256];

    static {
        NOISE_TABLE[0] = 0;
        int k = 1;
        for (int hi = 0xf; hi >= 0; hi--) {
            for (int lo = 7; lo >= 4; lo--) NOISE_TABLE[k++] = (hi << 4) | lo;
        }
        for (int lo = 3; lo >= 0; lo--) NOISE_TABLE[k++] = lo;
    }

    private final Channel[] chan = new Channel[4];
    private final boolean[] isMuted = new boolean[4];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivWaveSynth ws = new DivWaveSynth();
    private boolean antiClickEnabled, invertWave, enoughAlready, doubleWave, lastDoubleWave;
    private int lastPan;
    private int antiClickPeriodCount, antiClickWavePos;
    private int model = MODEL_DMG_B;
    private final int coreQuality = 16;

    /** the writes waiting for {@link #acquire}, furnace's FixedQueue of 256 */
    private final WriteQueue writes = new WriteQueue(256);
    /** furnace's GB core (SameBoy's APU) */
    private GbApu gb;

    private void immWrite(int a, int v) {
        writes.push(a, v & 0xff);
        addWrite(a, v & 0xff);
    }

    @Override
    protected void rWrite(int a, int v) {
        if (!skipRegisterWrites) writes.push(a, v & 0xff);
        super.rWrite(a, v);
    }

    @Override
    public boolean hasAcquire() {
        return true;
    }

    /** furnace plays GB on SameBoy's core, whose sound differs from the VGM players' GB (libvgm, mdsound) */
    @Override
    public boolean preferDirect() {
        return true;
    }

    @Override
    public void acquire(short[][] buf, int len) {
        for (int i = 0; i < len; i++) {
            if (!writes.isEmpty()) {
                gb.write(writes.addr(), writes.val());
                writes.pop();
            }
            gb.advanceCycles(coreQuality);
            buf[0][i] = gb.finalLeft;
            buf[1][i] = gb.finalRight;
        }
    }

    private int gbModel() {
        return switch (model) {
            case MODEL_CGB_C -> GbApu.MODEL_CGB_C;
            case MODEL_CGB_E -> GbApu.MODEL_CGB_E;
            case MODEL_AGB_NATIVE -> GbApu.MODEL_AGB_NATIVE;
            default -> GbApu.MODEL_DMG_B;
        };
    }

    private int[] volMap() {
        return model == MODEL_AGB_NATIVE ? GB_VOL_MAP_EX : GB_VOL_MAP;
    }

    private void updateWave() {
        if (doubleWave) {
            rWrite(0x1a, 0x40);
            for (int i = 0; i < 16; i++) {
                int nibble1 = ws.output[((i << 1) + antiClickWavePos) & 63];
                int nibble2 = ws.output[((1 + (i << 1)) + antiClickWavePos) & 63];
                if (invertWave) {
                    nibble1 ^= 15;
                    nibble2 ^= 15;
                }
                rWrite(0x30 + i, (nibble1 << 4) | nibble2);
            }
            rWrite(0x1a, 0);
            for (int i = 0; i < 16; i++) {
                int nibble1 = ws.output[((32 + (i << 1)) + antiClickWavePos) & 63];
                int nibble2 = ws.output[((33 + (i << 1)) + antiClickWavePos) & 63];
                if (invertWave) {
                    nibble1 ^= 15;
                    nibble2 ^= 15;
                }
                rWrite(0x30 + i, (nibble1 << 4) | nibble2);
            }
            antiClickWavePos &= 63;
        } else {
            rWrite(0x1a, model == MODEL_AGB_NATIVE ? 0x40 : 0);
            for (int i = 0; i < 16; i++) {
                int nibble1 = ws.output[((i << 1) + antiClickWavePos) & 31];
                int nibble2 = ws.output[((1 + (i << 1)) + antiClickWavePos) & 31];
                if (invertWave) {
                    nibble1 ^= 15;
                    nibble2 ^= 15;
                }
                rWrite(0x30 + i, (nibble1 << 4) | nibble2);
            }
            antiClickWavePos &= 31;
        }
    }

    private int procMute() {
        return lastPan
                & (isMuted[0] ? CHAN_MUTE_MASK[0] : 0xff)
                & (isMuted[1] ? CHAN_MUTE_MASK[1] : 0xff)
                & (isMuted[2] ? CHAN_MUTE_MASK[2] : 0xff)
                & (isMuted[3] ? CHAN_MUTE_MASK[3] : 0xff);
    }

    @Override
    public void tick(boolean sysTick) {
        if (antiClickEnabled && sysTick && chan[2].freq > 0) {
            antiClickPeriodCount += (int) ((chipClock >> 1) / Math.max(parent.divider, 1.0f));
            antiClickWavePos += antiClickPeriodCount / chan[2].freq;
            antiClickPeriodCount %= chan[2].freq;
        }

        for (int i = 0; i < 4; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.softEnv) {
                if (c.std.vol.had) {
                    c.outVol = volScaleLinear(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                    if (c.outVol < 0) c.outVol = 0;

                    if (i == 2) {
                        rWrite(16 + i * 5 + 2, volMap()[c.outVol]);
                        c.soundLenInfinite = true;
                    } else {
                        c.envLen = 0;
                        c.envDir = 1;
                        c.envVol = c.outVol;
                        c.soundLenInfinite = true;

                        if (!c.keyOn) c.killIt = true;
                    }
                }
            }
            if (newArpStrat() && i != 3) {
                c.handleArp();
            } else if (c.std.arp.had && !c.rawFreq) {
                if (i == 3) {
                    c.baseFreq = parent.calcArp(c.note, c.std.arp.val, 24);
                    if (c.baseFreq > 255) c.baseFreq = 255;
                    if (c.baseFreq < 0) c.baseFreq = 0;
                } else {
                    if (!c.inPorta) {
                        c.baseFreq = c.calcBaseFreq(parent.calcArp(c.note, c.std.arp.val, 24));
                    }
                }
                c.freqChanged = true;
            }
            if (c.std.duty.had) {
                c.duty = c.std.duty.val & 0xff;
                if (i == 3) {
                    c.freqChanged = true;
                } else if (i != 2) {
                    rWrite(16 + i * 5 + 1, ((c.duty & 3) << 6) | (63 - (c.soundLen & 63)));
                } else {
                    rWrite(16 + i * 5 + 1, c.soundLen ^ 0xff);
                    if (!c.softEnv) {
                        if (parent.song.compatFlags.waveDutyIsVol) {
                            rWrite(16 + i * 5 + 2, volMap()[(c.std.duty.val & 3) << 2]);
                        }
                    }
                }
            }
            if (i == 2 && c.std.wave.had) {
                if (c.wave != c.std.wave.val || ws.activeChanged()) {
                    c.wave = c.std.wave.val;
                    ws.changeWave1(c.wave);
                    if (!c.keyOff) c.keyOn = true;
                }
            }
            if (c.std.panL.had) {
                lastPan &= ~(0x11 << i);
                lastPan |= ((c.std.panL.val & 1) << i) | ((c.std.panL.val & 2) << (i + 3));
                lastPan &= 0xff;
                rWrite(0x25, procMute());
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
                    c.keyOn = true;
                    if (i == 2) {
                        antiClickWavePos = 0;
                        antiClickPeriodCount = 0;
                    }
                }
            }
            if (i == 2) {
                if (c.active) {
                    if (ws.tick()) {
                        updateWave();
                        if (!c.keyOff) c.keyOn = true;
                    }
                }
            }
            if (c.active) {
                if (--c.hwSeqDelay <= 0) {
                    c.hwSeqDelay = 0;
                    DivInstrument ins = parent.getIns(c.ins, DivInstrument.INS_GB);
                    int hwSeqCount = 0;
                    while (c.hwSeqPos < ins.gb.hwSeqLen && hwSeqCount < 4) {
                        boolean leave = false;
                        int data = ins.gb.hwSeqData[c.hwSeqPos] & 0xffff;
                        switch (ins.gb.hwSeqCmd[c.hwSeqPos]) {
                            case DivInstrument.GB.HWCMD_ENVELOPE:
                                if (!c.softEnv) {
                                    c.envLen = data & 7;
                                    c.envDir = (data & 8) != 0 ? 1 : 0;
                                    c.envVol = (data >> 4) & 15;
                                    c.soundLen = (data >> 8) & 0xff;
                                    if ((data >> 8) >= 64) {
                                        c.soundLen = 255;
                                        c.soundLenInfinite = true;
                                    } else {
                                        c.soundLenInfinite = false;
                                    }
                                    c.keyOn = true;
                                }
                                break;
                            case DivInstrument.GB.HWCMD_SWEEP:
                                c.sweep = data & 0xff;
                                c.sweepChanged = true;
                                break;
                            case DivInstrument.GB.HWCMD_WAIT:
                                c.hwSeqDelay = (data + 1) * parent.tickMult;
                                leave = true;
                                break;
                            case DivInstrument.GB.HWCMD_WAIT_REL:
                                if (!c.released) {
                                    c.hwSeqPos--;
                                    leave = true;
                                }
                                break;
                            case DivInstrument.GB.HWCMD_LOOP:
                                c.hwSeqPos = data - 1;
                                break;
                            case DivInstrument.GB.HWCMD_LOOP_REL:
                                if (!c.released) {
                                    c.hwSeqPos = data - 1;
                                }
                                break;
                            default:
                                break;
                        }

                        c.hwSeqPos = (c.hwSeqPos + 1) & 0xffff;
                        if (leave) break;
                        hwSeqCount++;
                    }
                }
            }

            if (c.sweepChanged) {
                c.sweepChanged = false;
                if (i == 0) {
                    rWrite(16 + i * 5, c.sweep);
                }
            }

            if (c.freqChanged || c.keyOn || c.keyOff) {
                if (i == 3) {
                    if (c.rawFreq) {
                        c.freq = (c.baseFreq + c.pitch2) & 0xf7;
                    } else {
                        int ntPos = c.baseFreq + c.pitch2 - 60;
                        if (ntPos < 0) ntPos = 0;
                        if (ntPos > 255) ntPos = 255;
                        c.freq = NOISE_TABLE[ntPos];
                    }
                } else {
                    c.freq = c.calcFreq();
                    if (!c.rawFreq) {
                        if (c.freq > 2047) c.freq = 2047;
                        if (c.freq < 1) c.freq = 1;
                    }
                }
                if (c.keyOn) {
                    if (i == 2) {
                        rWrite(16 + i * 5, 0x00);
                        rWrite(16 + i * 5, doubleWave ? 0xa0 : 0x80);
                        rWrite(16 + i * 5 + 1, c.soundLen ^ 0xff);
                        rWrite(16 + i * 5 + 2, volMap()[c.outVol & 15]);
                    } else {
                        rWrite(16 + i * 5 + 1, ((c.duty & 3) << 6) | (63 - (c.soundLen & 63)));
                        rWrite(16 + i * 5 + 2, (c.envVol << 4) | (c.envLen & 7) | ((c.envDir & 1) << 3));
                        c.lastKill = c.envVol;
                    }
                }
                if (c.keyOff) {
                    rWrite(16 + i * 5 + 2, i == 2 ? 0 : 8);
                }
                if (i == 3) {
                    rWrite(16 + i * 5 + 3, (c.freq & 0xff) | (c.duty != 0 ? 8 : 0));
                    rWrite(16 + i * 5 + 4, ((c.keyOn || c.keyOff) ? 0x80 : 0x00) | (c.soundLenInfinite ? 0 : 64));
                } else {
                    rWrite(16 + i * 5 + 3, (2048 - c.freq) & 0xff);
                    rWrite(16 + i * 5 + 4, (((2048 - c.freq) >> 8) & 7) | ((c.keyOn || (c.keyOff && i != 2)) ? 0x80 : 0x00) | (c.soundLenInfinite ? 0 : 64));
                }
                if (enoughAlready) {
                    if (i == 2) {
                        rWrite(16 + i * 5 + 1, c.soundLen ^ 0xff);
                    } else {
                        rWrite(16 + i * 5 + 1, ((c.duty & 3) << 6) | (63 - (c.soundLen & 63)));
                    }
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
            if (c.killIt) {
                if (i != 2) {
                    int killDelta = c.lastKill - c.outVol + 1;
                    if (killDelta < 0) killDelta += 16;
                    c.lastKill = c.outVol;

                    if (killDelta != 1) {
                        rWrite(16 + i * 5 + 2, (c.envVol << 4) | 8);
                        for (int j = 0; j < killDelta; j++) {
                            rWrite(16 + i * 5 + 2, 0x09);
                            rWrite(16 + i * 5 + 2, 0x11);
                            rWrite(16 + i * 5 + 2, 0x08);
                        }
                    }
                }
                c.killIt = false;
            }

            c.soManyHacksToMakeItDefleCompatible = false;
        }
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        isMuted[ch] = mute;
        rWrite(0x25, procMute());
    }

    @Override
    public int dispatch(DivCommand c) {
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_GB);
                if (c.value != NOTE_NULL) {
                    if (c.chan == 3) {
                        if ((c.value & NOTE_RAW_FLAG) != 0) {
                            ch.baseFreq = c.value & 0xff;
                            ch.rawFreq = true;
                        } else {
                            ch.baseFreq = c.value;
                            ch.rawFreq = false;
                        }
                    } else {
                        ch.baseFreq = ch.calcBaseFreq(c.value);
                    }
                    ch.freqChanged = true;
                    ch.note = c.value;
                }
                ch.active = true;
                ch.keyOn = true;
                ch.hwSeqPos = 0;
                ch.hwSeqDelay = 0;
                ch.released = false;
                ch.softEnv = ins.gb.softEnv;
                ch.macroInit(ins);
                if (c.chan == 2) {
                    doubleWave = model == MODEL_AGB_NATIVE && ins.gb.doubleWave;
                    if (ch.wave < 0) {
                        ch.wave = 0;
                        ws.changeWave1(ch.wave);
                    }
                    ws.init(ins, doubleWave ? 64 : 32, 15, ch.insChanged);
                    if (doubleWave != lastDoubleWave) {
                        ws.changeWave1(ch.wave);
                        lastDoubleWave = doubleWave;
                    }
                }
                if ((ch.insChanged || ins.gb.alwaysInit) && !ch.softEnv) {
                    if (!ch.soManyHacksToMakeItDefleCompatible && c.chan != 2) {
                        ch.envVol = ins.gb.envVol;
                    }
                    ch.envLen = ins.gb.envLen;
                    ch.envDir = ins.gb.envDir;
                    ch.soundLen = ins.gb.soundLen;
                    ch.soundLenInfinite = ins.gb.soundLenInfinite;
                    if (!ch.soManyHacksToMakeItDefleCompatible && c.chan != 2) {
                        ch.outVol = ch.envVol;
                    }
                } else if (ch.softEnv && c.chan != 2) {
                    if (!parent.song.compatFlags.brokenOutVol && !ch.std.vol.will) {
                        ch.outVol = ch.vol;
                        ch.envVol = ch.outVol;
                    }
                    ch.envLen = 0;
                    ch.envDir = 1;
                    ch.soundLenInfinite = true;
                }
                if (c.chan == 2 && ch.softEnv) {
                    ch.soundLenInfinite = true;
                }
                ch.insChanged = false;
                break;
            }
            case NOTE_OFF:
                ch.active = false;
                ch.keyOff = true;
                ch.hwSeqPos = 0;
                ch.hwSeqDelay = 0;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV, ENV_RELEASE:
                ch.std.release();
                ch.released = true;
                break;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.ins = c.value;
                    ch.insChanged = true;
                    if (c.chan != 2) {
                        DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_GB);
                        if (!ins.gb.softEnv) {
                            ch.envVol = ins.gb.envVol;
                            ch.envLen = ins.gb.envLen;
                            ch.envDir = ins.gb.envDir;
                            ch.soundLen = ins.gb.soundLen;
                            ch.soundLenInfinite = ins.gb.soundLenInfinite;
                            ch.outVol = ch.envVol;
                            if (parent.song.compatFlags.gbInsAffectsEnvelope) {
                                rWrite(16 + c.chan * 5 + 2, (ch.envVol << 4) | (ch.envLen & 7) | ((ch.envDir & 1) << 3));
                            }
                        }
                    }
                }
                break;
            case VOLUME:
                ch.vol = c.value;
                ch.outVol = c.value;
                if (c.chan == 2) {
                    rWrite(16 + c.chan * 5 + 2, volMap()[ch.outVol & 15]);
                }
                if (!ch.softEnv) {
                    ch.envVol = ch.vol;
                    ch.soManyHacksToMakeItDefleCompatible = true;
                } else if (c.chan != 2) {
                    if (ch.std.vol.will && !ch.std.vol.finished) {
                        ch.outVol = volScaleLinear(ch.vol & 15, Math.min(15, ch.std.vol.val), 15);
                    }
                    ch.envVol = ch.outVol;

                    if (!ch.keyOn && ch.active) ch.killIt = true;
                    ch.freqChanged = true;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case WAVE:
                if (c.chan != 2) break;
                ch.wave = c.value;
                ws.changeWave1(ch.wave);
                if (ch.active) {
                    ch.keyOn = true;
                }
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
                if (c.chan != 2) {
                    ch.freqChanged = true;
                    rWrite(16 + c.chan * 5 + 1, ((ch.duty & 3) << 6) | (63 - (parent.getIns(ch.ins, DivInstrument.INS_GB).gb.soundLen & 63)));
                }
                break;
            case PANNING: {
                lastPan &= ~(0x11 << c.chan);
                int pan = 0;
                if (c.value > 0) pan |= 0x10;
                if (c.value2 > 0) pan |= 0x01;
                if (pan == 0) pan = 0x11;
                lastPan |= pan << c.chan;
                lastPan &= 0xff;
                rWrite(0x25, procMute());
                break;
            }
            case LEGATO:
                if (c.chan == 3) break;
                ch.baseFreq = ch.calcBaseFreq(c.value + (hackyLegatoMess(ch) ? ch.std.arp.val : 0));
                ch.freqChanged = true;
                ch.note = c.value;
                break;
            case PRE_PORTA:
                if (ch.active && c.value2 != 0) {
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_GB));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            case GB_SWEEP_DIR:
                if (c.chan > 0) break;
                ch.sweep &= 0xf7;
                if ((c.value & 1) != 0) {
                    ch.sweep |= 8;
                }
                ch.sweepChanged = true;
                break;
            case GB_SWEEP_TIME:
                if (c.chan > 0) break;
                ch.sweep &= 8;
                ch.sweep |= c.value & 0x77;
                ch.sweepChanged = true;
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
    public void forceIns() {
        for (int i = 0; i < 4; i++) {
            chan[i].insChanged = true;
        }
        immWrite(0x25, procMute());
        updateWave();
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
        int p = lastPan & (0x11 << ch);
        return ((p & 0xf0) != 0 ? 0x100 : 0) | ((p & 0x0f) != 0 ? 1 : 0);
    }

    private void softReset() {
        immWrite(0x12, 0);
        immWrite(0x14, 0x80);
        immWrite(0x17, 0);
        immWrite(0x19, 0x80);
        immWrite(0x1c, 0);
        immWrite(0x1e, 0x80);
        immWrite(0x21, 0);
        immWrite(0x23, 0x80);
    }

    @Override
    public void reset() {
        for (int i = 0; i < 4; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = pitchTable;
            chan[i].std.setEngine(parent);
        }
        ws.setEngine(parent);
        ws.init(null, 32, 15, false);
        if (dumpWrites) {
            softReset();
        }
        gb = new GbApu(gbModel(), rate);
        immWrite(0x10, 0);
        immWrite(0x26, 0x8f);
        lastPan = 0xff;
        immWrite(0x25, procMute());
        immWrite(0x24, 0xff);

        antiClickPeriodCount = 0;
        antiClickWavePos = 0;
        doubleWave = false;
        lastDoubleWave = false;
    }

    @Override
    public int getPortaFloor(int ch) {
        return 84;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public void notifyInsChange(int ins) {
        for (int i = 0; i < 4; i++) {
            if (chan[i].ins == ins) {
                chan[i].insChanged = true;
            }
        }
    }

    @Override
    public void notifyWaveChange(int wave) {
        if (chan[2].wave == wave) {
            ws.changeWave1(wave);
            updateWave();
            if (!chan[2].keyOff && chan[2].active) chan[2].keyOn = true;
        }
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        for (int i = 0; i < 4; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0x7ff, true, parent.song.compatFlags.linearPitch != 0);
    }

    @Override
    public int getMaxFreq(int ch) {
        return ch == 3 ? 0xff : 0x7ff;
    }

    @Override
    public void poke(int addr, int val) {
        immWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        antiClickEnabled = !flags.getBool("noAntiClick", false);
        switch (flags.getInt("chipType", 0)) {
            case 0 -> model = MODEL_DMG_B;
            case 1 -> model = MODEL_CGB_C;
            case 2 -> model = MODEL_CGB_E;
            case 3 -> model = MODEL_AGB_NATIVE;
            default -> {}
        }
        invertWave = flags.getBool("invertWave", true);
        enoughAlready = flags.getBool("enoughAlready", false);

        chipClock = 4194304;
        checkCustomClock(flags);
        rate = chipClock / coreQuality;

        notifyPitchTable(-1);
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        parent = p;
        dumpWrites = false;
        skipRegisterWrites = false;
        model = MODEL_DMG_B;
        for (int i = 0; i < 4; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return 4;
    }

    @Override
    public boolean getDCOffRequired() {
        return model == MODEL_AGB_NATIVE;
    }
}
