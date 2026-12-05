/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur;

import java.util.function.IntFunction;


/**
 * Pitch tables for each sample (port of DivPitchTableManager).
 */
public class DivPitchTableManager {

    private DivEngine e;
    private final DivPitchTable defaultPitchTable = new DivPitchTable();
    private DivPitchTable[] samplePitchTable;

    public void init(DivEngine eng) {
        e = eng;
    }

    public DivPitchTable get(int sample) {
        if (e == null) return null;
        if (samplePitchTable == null) return defaultPitchTable;
        if (sample < 0 || sample >= samplePitchTable.length) return defaultPitchTable;
        return samplePitchTable[sample];
    }

    /**
     * recalculates the tables. channels keep pointing to the same objects except when
     * the sample count changed, then their pitch tables are re-bound with {@code rebind}.
     */
    public boolean update(SharedChannel[] chan, float tuning, double clock, double divider, int maximum,
                          boolean period, boolean linear, int sample) {
        if (e == null) return false;
        boolean hasSizeChanged = false;
        int n = e.song.sample.size();
        int oldLen = samplePitchTable == null ? 0 : samplePitchTable.length;
        if (oldLen != n) {
            DivPitchTable[] old = samplePitchTable;
            if (n < 1) {
                samplePitchTable = null;
            } else {
                samplePitchTable = new DivPitchTable[n];
                for (int i = 0; i < n; i++) samplePitchTable[i] = i < oldLen ? old[i] : new DivPitchTable();
            }
            if (old != null && chan != null) {
                for (SharedChannel c : chan) {
                    for (int i = 0; i < old.length; i++) {
                        if (c.pitchTable == old[i]) c.pitchTable = i < n ? samplePitchTable[i] : null;
                    }
                }
            }
            hasSizeChanged = true;
        }
        if (sample == -1) {
            defaultPitchTable.init(tuning, clock, divider, maximum, period, linear);
            for (int i = 0; samplePitchTable != null && i < samplePitchTable.length; i++) {
                initSample(i, tuning, clock, divider, maximum, period, linear);
            }
        } else if (sample >= 0 && samplePitchTable != null && sample < samplePitchTable.length) {
            initSample(sample, tuning, clock, divider, maximum, period, linear);
        }
        return hasSizeChanged;
    }

    private void initSample(int i, float tuning, double clock, double divider, int maximum, boolean period, boolean linear) {
        DivSample s = e.song.sample.get(i);
        double off = s.centerRate >= 1 ? (double) s.centerRate / e.getCenterRate() : 1.0;
        samplePitchTable[i].init(tuning, clock, divider * off, maximum, period, linear);
    }
}
