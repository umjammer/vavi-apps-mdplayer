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

import mdplayer.lib.fur.DivCmd;
import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.SharedChannel;


/**
 * YM2612 with the extended channel 3 (port of platform/genesisext.cpp): YM2612_EXT, YM2612_CSM
 * ({@link #setCSMChannel} 6) and YM2612_DUALPCM_EXT ({@link #setSoftPCM}).
 * <p>
 * channels: FM 1-2, the four operators of FM 3, FM 4-6 (the DAC on 6), the second DAC or the CSM.
 *
 * @see OPNExt
 */
public class PlatformGenesisExt extends PlatformGenesis {

    private final OPNExt ext = new OPNExt(this, i -> chan[i], CHAN_OFFS[2], true, true, 1);

    public void setCSMChannel(int ch) {
        csmChan = ch;
    }

    @Override
    public int dispatch(DivCommand c) {
        if (c.chan < 2) {
            return super.dispatch(c);
        }
        if (c.chan > 5) {
            c.chan -= 3;
            return super.dispatch(c);
        }
        int ch = c.chan - extChanOffs;
        if (!extMode) {
            c.chan = 2;
            return super.dispatch(c);
        }
        if (c.cmd == DivCmd.SAMPLE_MODE) {
            // not ignored actually!
            if (!parent.song.compatFlags.ignoreDACModeOutsideIntendedChannel) {
                chan[5].dacMode = c.value != 0;
                rWrite(0x2b, c.value << 7);
            }
            return 1;
        }
        return ext.dispatch(c, ch);
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        if (ch < 2) {
            super.muteChannel(ch, mute);
            return;
        }
        if (ch > 5) {
            super.muteChannel(ch - 3, mute);
            return;
        }
        ext.isOpMuted[ch - 2] = mute;
        super.muteChannel(extChanOffs, ext.muted());
        ext.mute(ch - 2);
    }

    @Override
    public void tick(boolean sysTick) {
        ext.tickBefore();
        super.tick(sysTick);
        ext.tickAfter();
    }

    /** genesisext.cpp's own: every active channel keyed on again, and no DAC disable */
    @Override
    public void forceIns() {
        for (int i = 0; i < 6; i++) {
            Channel c = chan[i];
            for (int j = 0; j < 4; j++) {
                int baseAddr = CHAN_OFFS[i] | OP_OFFS[j];
                DivInstrument.FM.Operator op = c.state.op[j];
                if (i != 2 || !extMode) { // the extended channel's are OPNExt's
                    if (isMuted[i]) {
                        rWrite(baseAddr + ADDR_TL, 127);
                    } else if (kvs(c.state, j)) {
                        rWrite(baseAddr + ADDR_TL, 127 - volScaleLogBroken(127 - op.tl, c.outVol & 0x7f, 127));
                    } else {
                        rWrite(baseAddr + ADDR_TL, op.tl);
                    }
                }
                rWrite(baseAddr + ADDR_MULT_DT, (op.mult & 15) | (DT_TABLE[op.dt & 7] << 4));
                rWrite(baseAddr + ADDR_RS_AR, (op.ar & 31) | (op.rs << 6));
                rWrite(baseAddr + ADDR_AM_DR, (op.dr & 31) | (op.am << 7));
                rWrite(baseAddr + ADDR_DT2_D2R, op.d2r & 31);
                rWrite(baseAddr + ADDR_SL_RR, (op.rr & 15) | (op.sl << 4));
                rWrite(baseAddr + ADDR_SSG, op.ssgEnv & 15);
            }
            writeFbAlg(i);
            if (i == 2) {
                rWrite(CHAN_OFFS[i] + ADDR_LRAF, (ext.muted() ? 0 : (lastExtChPan << 6)) | (c.state.fms & 7) | ((c.state.ams & 3) << 4));
            } else {
                writeLRAF(i);
            }
            if (c.active) {
                c.keyOn = true;
                c.freqChanged = true;
            }
        }
        if (chan[5].dacMode) {
            chan[5].dacSample = -1;
            chan[6].dacSample = -1;
            rWrite(0x2b, 0x80);
        }
        immWrite(0x22, lfoValue);
        ext.forceIns();
    }

    @Override
    public SharedChannel getChanState(int ch) {
        if (ch >= 6) return chan[ch - 3];
        if (ch >= 2) return ext.opChan[ch - 2];
        return chan[ch];
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        if (ch >= 6) return chan[ch - 3].std;
        if (ch >= 2) return ext.opChan[ch - 2].std;
        return chan[ch].std;
    }

    @Override
    public int getPan(int ch) {
        if (ch == 4 + csmChan) return 0;
        if (ch >= 4 + extChanOffs) return super.getPan(ch - 3);
        if (ch >= extChanOffs) {
            return extMode ? ext.getPan() : super.getPan(extChanOffs);
        }
        return super.getPan(ch);
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        if (ch >= extChanOffs + 4) return super.mapVelocity(ch - 3, vel);
        if (ch >= extChanOffs) return super.mapVelocity(extChanOffs, vel);
        return super.mapVelocity(ch, vel);
    }

    @Override
    public void reset() {
        super.reset();
        ext.reset();
    }

    @Override
    public boolean keyOffAffectsArp(int ch) {
        return ch > 8;
    }

    @Override
    public boolean keyOffAffectsPorta(int ch) {
        return ch > 8;
    }

    @Override
    public void notifyInsChange(int ins) {
        super.notifyInsChange(ins);
        ext.notifyInsChange(ins);
    }

    @Override
    public void notifyInsDeletion(DivInstrument ins) {
        super.notifyInsDeletion(ins);
        ext.notifyInsDeletion(ins);
    }

    @Override
    public int getMaxFreq(int ch) {
        if (ch > 5) return super.getMaxFreq(ch - 3);
        return 0x3fff;
    }

    @Override
    public int getPortaFloor(int ch) {
        return ch > 8 ? 72 : 60;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        super.init(p, channels, sugRate, flags);
        for (int i = 0; i < 4; i++) {
            ext.isOpMuted[i] = false;
        }
        extSys = true;
        reset();
        return 13;
    }
}
