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
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.DivMacroInt;
import mdplayer.lib.fur.SharedChannel;


/**
 * YM2610 and YM2610B with the extended channel 3 (port of platform/ym2610ext.cpp and ym2610bext.cpp): YM2610_FULL_EXT, YM2610_CSM, YM2610B_EXT and YM2610B_CSM. On the YM2610 the extended channel is the second, its first is not wired.
 * <p>
 * channels: the FM channels before the third, its four operators, the rest of the chip's channels
 * (with {@link #setCSM} the CSM channel first).
 *
 * @see OPNExt
 */
public class PlatformYM2610Ext extends PlatformYM2610 {

    private final OPNExt ext = new OPNExt(this, i -> chan[i], chanOffs[extChanOffs], true, false, 1);

    public PlatformYM2610Ext() {
        super();
    }

    /** @param b the YM2610B, with all six FM channels */
    public PlatformYM2610Ext(boolean b) {
        super(b);
    }
    @Override
    public int dispatch(DivCommand c) {
        if (c.chan < extChanOffs) {
            return super.dispatch(c);
        }
        if (c.chan > extChanOffs + 3) {
            c.chan -= 3;
            return super.dispatch(c);
        }
        int ch = c.chan - extChanOffs;
        if (!extMode) {
            c.chan = extChanOffs;
            return super.dispatch(c);
        }
        return ext.dispatch(c, ch);
    }

    @Override
    public void muteChannel(int ch, boolean mute) {
        if (ch < extChanOffs) {
            super.muteChannel(ch, mute);
            return;
        }
        if (ch > extChanOffs + 3) {
            super.muteChannel(ch - 3, mute);
            return;
        }
        ext.isOpMuted[ch - extChanOffs] = mute;
        super.muteChannel(extChanOffs, ext.muted());
        ext.mute(ch - extChanOffs);
    }

    @Override
    public void tick(boolean sysTick) {
        ext.tickBefore();
        super.tick(sysTick);
        ext.tickAfter();
    }

    @Override
    public void forceIns() {
        super.forceIns();
        ext.forceIns();
    }

    @Override
    public SharedChannel getChanState(int ch) {
        if (ch >= extChanOffs + 4) return super.getChanState(ch - 3);
        if (ch >= extChanOffs) return ext.opChan[ch - extChanOffs];
        return super.getChanState(ch);
    }

    @Override
    public DivMacroInt getChanMacroInt(int ch) {
        if (ch >= extChanOffs + 4) return super.getChanMacroInt(ch - 3);
        if (ch >= extChanOffs) return ext.opChan[ch - extChanOffs].std;
        return super.getChanMacroInt(ch);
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
        return ch > extChanOffs + 3 && super.keyOffAffectsArp(ch - 3);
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
        if (ch > extChanOffs + 3) return super.getMaxFreq(ch - 3);
        return 0x3fff;
    }

    @Override
    public int init(DivEngine p, int channels, int sugRate, DivConfig flags) {
        int n = super.init(p, channels, sugRate, flags);
        for (int i = 0; i < 4; i++) {
            ext.isOpMuted[i] = false;
        }
        extSys = true;
        reset();
        return n + 3;
    }
}
