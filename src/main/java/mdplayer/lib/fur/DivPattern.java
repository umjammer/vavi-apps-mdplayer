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

import java.util.Arrays;


/**
 * A pattern (port of pattern.h).
 * <p>
 * {@code newData[row][col]}: col 0 note (0..179, 252 null, 253 off, 254 release, 255 macro release),
 * 1 instrument, 2 volume, 3+2x effect x, 4+2x effect value x. -1 is empty.
 */
public class DivPattern {

    public static final int COL_NOTE = 0;
    public static final int COL_INS = 1;
    public static final int COL_VOL = 2;

    public static int fx(int x) {
        return 3 + (x << 1);
    }

    public static int fxVal(int x) {
        return 4 + (x << 1);
    }

    public String name = "";
    public final short[][] newData = new short[DivSong.MAX_ROWS][DivSong.MAX_COLS];

    public DivPattern() {
        clear();
    }

    public void clear() {
        for (short[] r : newData) Arrays.fill(r, (short) -1);
    }

    public boolean isEmpty() {
        for (short[] r : newData) for (short v : r) if (v != -1) return false;
        return true;
    }
}
