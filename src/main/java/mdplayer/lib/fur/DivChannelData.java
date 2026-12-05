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


/**
 * The patterns of one channel (port of DivChannelData).
 */
public class DivChannelData {

    private static final DivPattern emptyPat = new DivPattern();

    public int effectCols = 1;
    public final DivPattern[] data = new DivPattern[DivSong.MAX_PATTERNS];

    public DivPattern getPattern(int index, boolean create) {
        if (data[index] == null) {
            if (create) {
                data[index] = new DivPattern();
            } else {
                return emptyPat;
            }
        }
        return data[index];
    }
}
