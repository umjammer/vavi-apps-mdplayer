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

import java.util.Arrays;

import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivInstrument;
import mdplayer.lib.fur.SharedChannel;


/**
 * What the FM chips share (port of platform/fmsharedbase.h): the operator tables, and register
 * writes that are pended and written at the end of a tick when they changed.
 */
public abstract class PlatformFMBase extends DivDispatch {

    protected static final boolean[][] IS_OUTPUT = {
            {false, false, false, true},
            {false, false, false, true},
            {false, false, false, true},
            {false, false, false, true},
            {false, false, true, true},
            {false, true, true, true},
            {false, true, true, true},
            {true, true, true, true},
    };

    protected static final int[] DT_TABLE = {7, 6, 5, 0, 1, 2, 3, 4};

    protected static final int[] ORDERED_OPS = {0, 2, 1, 3};

    protected static final int HARD_RESET_CYCLES = 127;

    public static class FMChannel extends SharedChannel {
        public final DivInstrument.FM state = new DivInstrument.FM();
        public int freqH, freqL;
        public int portaPauseFreq;
        public int opMask = 15;
        public int konCycles;
        public boolean hardReset, opMaskChanged;

        public FMChannel(boolean linear) {
            super(0, linear);
        }
    }

    public static class FMChannelStereo extends FMChannel {
        public int pan = 3;

        public FMChannelStereo(boolean linear) {
            super(linear);
        }
    }

    protected boolean flushFirst;

    protected final int[] oldWrites = new int[512];
    protected final int[] pendingWrites = new int[512];

    /** KVS: whether the volume scales operator y of a channel */
    protected static boolean kvs(DivInstrument.FM state, int y) {
        int k = state.op[y].kvs;
        return (k == 2 && IS_OUTPUT[state.alg & 7][y]) || k == 1;
    }

    @Override
    protected void rWrite(int a, int v) {
        if (!skipRegisterWrites) {
            pendingWrites[a] = v;
        }
    }

    protected void immWrite(int a, int v) {
        if (!skipRegisterWrites && dumpWrites) {
            addWrite(a, a == 0xfffffffe ? v : v & 0xff);
        }
    }

    protected void urgentWrite(int a, int v) {
        if (!skipRegisterWrites && !flushFirst && dumpWrites) {
            addWrite(a, v & 0xff);
        }
    }

    /** writes the pended registers that changed */
    protected void flushPending(int count) {
        for (int i = 0; i < count; i++) {
            if (pendingWrites[i] != oldWrites[i]) {
                immWrite(i, pendingWrites[i] & 0xff);
                oldWrites[i] = pendingWrites[i];
            }
        }
    }

    protected void clearPending() {
        Arrays.fill(oldWrites, -1);
        Arrays.fill(pendingWrites, -1);
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        if (vel == 0) return 0;
        if (vel >= 1.0) return 127;
        return (int) Math.clamp(Math.round(128.0 - (56.0 - (Math.log(vel * 127.0) / Math.log(2)) * 8.0)), 0, 127);
    }

    @Override
    public float getGain(int ch, int vol) {
        if (vol == 0) return 0;
        return (float) (1.0 / Math.pow(10.0, (127 - vol) * 0.75 / 20.0));
    }

    @Override
    public boolean getLegacyAlwaysSetVolume() {
        return true;
    }
}
