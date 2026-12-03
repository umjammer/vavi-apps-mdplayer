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
 * Philips SAA1099 (port of platform/saa.cpp, register dump only).
 * <p>
 * the software envelope timers of channels 4 and 8 run in acquire() in furnace,
 * so they are not in a vgm export there either.
 */
public class PlatformSAA1099 extends DivDispatch {

    private static final int CHIP_DIVIDER = 2;

    private static final int[] VOL_REGS = {0, 1, 2, -1, 3, 4, 5, -1};
    private static final int[] FREQ_REGS = {8, 9, 10, -1, 11, 12, 13, -1};

    static class Channel extends SharedChannel {
        int freqH, freqL;
        int psgMode = 1, envMode;
        int pan = 255;

        Channel(boolean linear) {
            super(15, linear);
        }
    }

    private final Channel[] chan = new Channel[8];
    private final boolean[] isMuted = new boolean[8];
    private final DivPitchTable pitchTable = new DivPitchTable();
    private final DivPitchTable timerPitchTable = new DivPitchTable();
    private int timerRate;
    private boolean compat, envCombine, envControl3T;
    private final int[] saaEnv = new int[2];
    private final int[] saaNoise = new int[2];
    private final int[] saaEnvChan = new int[2];
    private final int coreQuality = 32;

    /** the 6 channel system, its channel 4-6 are chip channel 5-7 */
    public void setCompat(boolean isCompat) {
        compat = isCompat;
    }

    @Override
    protected void rWrite(int a, int v) {
        if (a >= 0) super.rWrite(a, v);
    }

    private int map(int ch) {
        return compat && ch >= 3 ? ch + 1 : ch;
    }

    private static int applyPan(int vol, int pan) {
        return ((vol * (pan >> 4)) / 15) | (((vol * (pan & 15)) / 15) << 4);
    }

    private static int bsr(int v) {
        return PlatformOPLL.bsr(v);
    }

    private void writeEnv(int i) {
        if (envCombine) {
            saaEnv[i / 4] = 0;
            for (int j = 0; j < 4; j++) {
                saaEnv[i / 4] |= chan[j + (i & 4)].envMode;
            }
        } else {
            saaEnv[i / 4] = chan[i].envMode;
            saaEnvChan[i / 4] = i;
        }
        saaEnv[i / 4] &= 0xff;
        rWrite(0x18 + (i / 4), saaEnv[i / 4]);
    }

    @Override
    public void tick(boolean sysTick) {
        for (int i = 0; i < 8; i++) {
            Channel c = chan[i];
            c.std.next();
            if (c.std.vol.had) {
                c.outVol = volScaleLinearBroken(c.vol & 15, Math.min(15, c.std.vol.val), 15);
                if (c.outVol < 0) c.outVol = 0;
                rWrite(VOL_REGS[i], isMuted[i] ? 0 : applyPan(c.outVol & 15, c.pan));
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
                saaNoise[i / 4] = c.std.duty.val & 3;
                rWrite(0x16, saaNoise[0] | (saaNoise[1] << 4));
            }
            if (c.std.wave.had) {
                c.psgMode = c.std.wave.val & 3;
            }
            if (c.std.panL.had) {
                c.pan &= 0x0f;
                c.pan |= (c.std.panL.val & 15) << 4;
            }
            if (c.std.panR.had) {
                c.pan &= 0xf0;
                c.pan |= c.std.panR.val & 15;
            }
            if (c.std.panL.had || c.std.panR.had) {
                if (isMuted[i]) {
                    rWrite(VOL_REGS[i], 0);
                } else if (c.active) {
                    rWrite(VOL_REGS[i], applyPan((c.std.vol.had ? c.outVol : c.vol) & 15, c.pan));
                }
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
            if (c.std.ex1.had && (!envControl3T || (i & 3) >= 2)) {
                c.envMode = c.std.ex1.val & 0xff;
                writeEnv(i);
            }
            if (c.freqChanged || c.keyOn || c.keyOff) {
                c.freq = c.calcFreq();
                if (c.rawFreq) {
                    c.freqH = (c.freq >> 8) & 15;
                    c.freqL = c.freq & 0xff;
                } else {
                    if (c.freq > 65535) c.freq = 65535;
                    c.freqH = 0;
                    if (c.freq > 511) {
                        c.freqH = bsr(c.freq) - 9;
                    }
                    c.freqL = (0xff - (c.freq >> c.freqH)) & 0xff;
                    c.freqH = (7 - c.freqH) & 0xff;
                }
                if ((i & 3) == 3) {
                    if (c.freq > 65535) c.freq = 65535;
                } else {
                    if (c.freq > 4095) c.freq = 4095;
                }
                if (c.keyOff) {
                    rWrite(VOL_REGS[i], 0);
                }
                rWrite(FREQ_REGS[i], c.freqL);
                switch (i) {
                    case 0, 1 -> rWrite(0x10, chan[0].freqH | (chan[1].freqH << 4));
                    case 2, 4 -> rWrite(0x11, chan[2].freqH | (chan[4].freqH << 4));
                    case 5, 6 -> rWrite(0x12, chan[5].freqH | (chan[6].freqH << 4));
                    default -> {}
                }
                c.keyOn = false;
                c.keyOff = false;
                c.freqChanged = false;
            }
        }

        rWrite(0x14, (chan[0].psgMode & 1)
                | ((chan[1].psgMode & 1) << 1)
                | ((chan[2].psgMode & 1) << 2)
                | ((chan[4].psgMode & 1) << 3)
                | ((chan[5].psgMode & 1) << 4)
                | ((chan[6].psgMode & 1) << 5));

        rWrite(0x15, ((chan[0].psgMode & 2) >> 1)
                | (chan[1].psgMode & 2)
                | ((chan[2].psgMode & 2) << 1)
                | ((chan[4].psgMode & 2) << 2)
                | ((chan[5].psgMode & 2) << 3)
                | ((chan[6].psgMode & 2) << 4));
    }

    @Override
    public int dispatch(DivCommand c) {
        int chn = map(c.chan);
        Channel ch = chan[chn];
        switch (c.cmd) {
            case NOTE_ON: {
                DivInstrument ins = parent.getIns(ch.ins, DivInstrument.INS_SAA1099);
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
                rWrite(VOL_REGS[chn], isMuted[chn] ? 0 : applyPan(ch.vol & 15, ch.pan));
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
                if (isMuted[chn]) {
                    rWrite(VOL_REGS[chn], 0);
                } else if (ch.active) {
                    rWrite(VOL_REGS[chn], applyPan(ch.vol & 15, ch.pan));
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
            case PITCH:
                ch.pitch = c.value;
                ch.freqChanged = true;
                break;
            case NOTE_PORTA: {
                int destFreq = ch.calcBaseFreq(c.value2);
                int mul = parent.song.compatFlags.linearPitch != 0 ? 1 : (8 - ch.freqH);
                boolean return2 = false;
                if (destFreq > ch.baseFreq) {
                    ch.baseFreq += c.value * mul;
                    if (ch.baseFreq >= destFreq) {
                        ch.baseFreq = destFreq;
                        return2 = true;
                    }
                } else {
                    ch.baseFreq -= c.value * mul;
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
            case PANNING:
                ch.pan = (c.value & 0xf0) | ((c.value2 & 0xff) >> 4);
                if (isMuted[chn]) {
                    rWrite(VOL_REGS[chn], 0);
                } else if (ch.active) {
                    rWrite(VOL_REGS[chn], applyPan(ch.vol & 15, ch.pan));
                }
                break;
            case LEGATO:
                ch.baseFreq = ch.calcBaseFreq(c.value);
                ch.freqChanged = true;
                break;
            case STD_NOISE_MODE:
                ch.psgMode = (c.value & 1) | ((c.value & 16) >> 3);
                break;
            case STD_NOISE_FREQ:
                saaNoise[chn / 4] = c.value & 3;
                rWrite(0x16, saaNoise[0] | (saaNoise[1] << 4));
                break;
            case SAA_ENVELOPE:
                if (envControl3T && (chn & 3) < 2) break;
                ch.envMode = c.value & 0xff;
                writeEnv(chn);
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
                    if (parent.song.compatFlags.resetMacroOnPorta) ch.macroInit(parent.getIns(ch.ins, DivInstrument.INS_SAA1099));
                }
                if (!ch.inPorta && c.value != 0 && !parent.song.compatFlags.brokenPortaArp && ch.std.arp.will && !newArpStrat())
                    ch.baseFreq = ch.calcBaseFreq(ch.note);
                ch.inPorta = c.value != 0;
                break;
            default:
                break;
        }
        return 1;
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        ch = map(ch);
        isMuted[ch] = mute;
        if (isMuted[ch]) {
            rWrite(VOL_REGS[ch], 0);
        } else if (chan[ch].active) {
            rWrite(VOL_REGS[ch], applyPan(chan[ch].outVol & 15, chan[ch].pan));
        }
    }

    @Override
    public void forceIns() {
        for (int i = 0; i < 8; i++) {
            chan[i].insChanged = true;
            chan[i].freqChanged = true;
        }
        rWrite(0x18, saaEnv[0]);
        rWrite(0x19, saaEnv[1]);
        rWrite(0x16, saaNoise[0] | (saaNoise[1] << 4));
    }

    @Override
    public SharedChannel getChanState(int ch) {
        return chan[map(ch)];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        return chan[map(ch)].std;
    }

    @Override
    public int getPan(int ch) {
        Channel c = chan[map(ch)];
        return ((c.pan & 0xf0) << 4) | (c.pan & 15);
    }

    @Override
    public void reset() {
        for (int i = 0; i < 8; i++) {
            chan[i] = new Channel(parent.song.compatFlags.linearPitch != 0);
            chan[i].pitchTable = (i & 3) == 3 ? timerPitchTable : pitchTable;
            chan[i].std.setEngine(parent);
            chan[i].vol = 0x0f;
        }
        if (dumpWrites) {
            rWrite(0x1c, 0x02);
            rWrite(0x14, 0);
            rWrite(0x15, 0);
            for (int i = 0; i < 6; i++) {
                rWrite(i, 0);
            }
        }

        saaEnv[0] = 0;
        saaEnv[1] = 0;
        saaNoise[0] = 0;
        saaNoise[1] = 0;
        saaEnvChan[0] = -1;
        saaEnvChan[1] = -1;

        for (int r = 8; r <= 13; r++) rWrite(r, 255);
        rWrite(16, 0x77);
        rWrite(17, 0x77);
        rWrite(18, 0x77);
        rWrite(0x1c, 2);
        rWrite(0x1c, 1);
    }

    @Override
    public int getOutputCount() {
        return 2;
    }

    @Override
    public int getPortaFloor(int ch) {
        return 72;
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
        for (int i = 0; i < 8; i++) {
            chan[i].std.notifyInsDeletion(ins);
        }
    }

    @Override
    public void notifyPitchTable(int sample) {
        boolean linear = parent.song.compatFlags.linearPitch != 0;
        pitchTable.init(parent.song.tuning, chipClock, CHIP_DIVIDER, 0xffff, true, linear);
        timerPitchTable.init(parent.song.tuning, timerRate, 0x8000, 0xffff, false, linear);
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x7ff;
    }

    @Override
    public void setFlags(DivConfig flags) {
        int clockSel = flags.getInt("clockSel", 0);
        if (clockSel == 2) {
            chipClock = (int) (COLOR_PAL * 8.0 / 5.0);
        } else if (clockSel == 1) {
            chipClock = (int) (COLOR_NTSC * 2.0);
        } else {
            chipClock = 8000000;
        }
        checkCustomClock(flags);
        rate = chipClock / coreQuality;
        timerRate = flags.getInt("timerRate", 15625);
        envCombine = flags.getBool("envCombine", true);
        envControl3T = flags.getBool("envControl3T", true);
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
        for (int i = 0; i < 8; i++) {
            isMuted[i] = false;
            chan[i] = new Channel(true);
        }
        setFlags(flags);
        reset();
        return compat ? 6 : 8;
    }
}
