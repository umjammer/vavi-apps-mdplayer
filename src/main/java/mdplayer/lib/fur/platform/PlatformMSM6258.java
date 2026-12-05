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

import static mdplayer.lib.fur.DivEngine.NOTE_NULL;


/**
 * OKI MSM6258 (port of platform/msm6258.cpp, register dump only).
 * <p>
 * the samples go out as a VGM DAC stream: 0xffff0000 starts one, 0xffff0001 sets its rate, 0xffff0002 stops it.
 */
public class PlatformMSM6258 extends DivDispatch {

    private static final int[] MSM_RATES = {4, 3, 2, 2};

    static class Channel extends SharedChannel {
        int pan = 3;

        Channel(boolean linear) {
            super(8, linear);
        }
    }

    private final Channel[] chan = new Channel[1];
    private final boolean[] isMuted = new boolean[1];
    private int rateSel, clockSel;
    private boolean updateSampleFreq, variableRate;
    private int sample = -1;

    private int calcVGMRate() {
        return chipClock / ((clockSel + 1) * 512 * MSM_RATES[rateSel & 3]);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 1; i++) {
            Channel c = chan[i];
            if (!parent.song.compatFlags.disableSampleMacro) {
                c.std.next();
                if (c.std.duty.had) {
                    if (rateSel != (c.std.duty.val & 3)) {
                        rateSel = c.std.duty.val & 3;
                        rWrite(12, rateSel);
                        updateSampleFreq = true;
                    }
                }
                if (c.std.panL.had) {
                    if (c.pan != (c.std.panL.val & 3)) {
                        c.pan = c.std.panL.val & 3;
                        rWrite(2, ~c.pan & 3);
                    }
                }
                if (c.std.ex1.had) {
                    if (clockSel != (c.std.ex1.val & 1)) {
                        clockSel = c.std.ex1.val & 1;
                        rWrite(8, clockSel);
                        updateSampleFreq = true;
                    }
                }
                if (c.std.phaseReset.had) {
                    if (c.std.phaseReset.val != 0 && c.active) {
                        c.keyOn = true;
                    }
                }
            }
            if (updateSampleFreq) {
                if (dumpWrites) addWrite(0xffff0001, calcVGMRate());
                updateSampleFreq = false;
            }
            if (c.keyOn || c.keyOff) {
                // turn off
                if (dumpWrites) addWrite(0xffff0002, 0);
                rWrite(0, 1);
                if (c.active && !c.keyOff) {
                    if (sample >= 0 && sample < parent.song.sample.size()) {
                        // turn on
                        rWrite(0, 2);
                        if (dumpWrites) addWrite(0xffff0000, sample);
                        if (dumpWrites) addWrite(0xffff0001, calcVGMRate());
                    } else {
                        sample = -1;
                    }
                } else {
                    sample = -1;
                }
                c.keyOn = false;
                c.keyOff = false;
            }
        }
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan >= 1) return 0;
        Channel ch = chan[c.chan];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_FM);
                if (skipRegisterWrites) break;
                ch.macroInit(ins);
                if (!ch.std.vol.will) {
                    ch.outVol = ch.vol;
                }
                if (c.value != NOTE_NULL) sample = ins.amiga.getSample(c.value);
                if (sample >= 0 && sample < parent.song.sample.size()) {
                    if (c.value != NOTE_NULL) {
                        ch.note = c.value;
                    }
                    ch.active = true;
                    ch.keyOn = true;
                }
                break;
            }
            case NOTE_OFF:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.macroInit(null);
                break;
            case NOTE_OFF_ENV:
                ch.keyOff = true;
                ch.keyOn = false;
                ch.active = false;
                ch.std.release();
                break;
            case ENV_RELEASE:
                ch.std.release();
                break;
            case VOLUME:
                ch.vol = c.value;
                if (!ch.std.vol.has) {
                    ch.outVol = c.value;
                }
                break;
            case GET_VOLUME:
                return ch.vol;
            case INSTRUMENT:
                if (ch.ins != c.value || c.value2 == 1) {
                    ch.insChanged = true;
                }
                ch.ins = c.value;
                break;
            case NOTE_PORTA:
                return 2;
            case SAMPLE_FREQ:
                rateSel = c.value & 3;
                rWrite(12, rateSel);
                updateSampleFreq = true;
                break;
            case SAMPLE_MODE:
                clockSel = c.value & 1;
                rWrite(8, clockSel);
                updateSampleFreq = true;
                break;
            case PANNING:
                if (c.value == 0 && c.value2 == 0) {
                    ch.pan = 3;
                } else {
                    ch.pan = (c.value2 > 0 ? 1 : 0) | ((c.value > 0 ? 1 : 0) << 1);
                }
                rWrite(2, ~ch.pan & 3);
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
                return 8;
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
        rWrite(12, rateSel);
        rWrite(8, clockSel);
        rWrite(2, ~chan[0].pan & 3);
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
    public void notifyInsDeletion(DivInstrument ins) {
        chan[0].std.notifyInsDeletion(ins);
    }

    @Override
    public void reset() {
        rateSel = 2;
        clockSel = 0;
        updateSampleFreq = true;
        if (dumpWrites) {
            rWrite(0, 1); // stop
            addWrite(0xffff0001, calcVGMRate());
        }
        chan[0] = new Channel(parent.song.compatFlags.linearPitch != 0);
        chan[0].std.setEngine(parent);
        chan[0].vol = 8;
        chan[0].outVol = 8;
        sample = -1;
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0;
    }

    @Override
    public void poke(int addr, int val) {
        rWrite(addr, val);
    }

    @Override
    public void setFlags(DivConfig flags) {
        chipClock = switch (flags.getInt("clockSel", 0)) {
            case 3 -> 8192000;
            case 2 -> 8000000;
            case 1 -> 4096000;
            default -> 4000000;
        };
        checkCustomClock(flags);
        rate = chipClock / 256;
        variableRate = flags.getBool("variableRate", false);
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
        return 1;
    }
}
