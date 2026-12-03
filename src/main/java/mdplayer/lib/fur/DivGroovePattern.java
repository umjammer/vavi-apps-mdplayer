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
 * A groove pattern (speed sequence).
 */
public class DivGroovePattern {

    public final int[] val = new int[16];
    public int len = 1;

    public DivGroovePattern() {
        Arrays.fill(val, 6);
    }

    public DivGroovePattern(DivGroovePattern o) {
        System.arraycopy(o.val, 0, val, 0, 16);
        len = o.len;
    }

    public void checkBounds() {
        if (len < 1) len = 1;
        if (len > 16) len = 16;
    }

    public boolean readData(SafeReader reader) {
        if (!reader.readMagic().equals("GROV")) return false;
        reader.readI();
        len = reader.readUC();
        for (int i = 0; i < 16; i++) val[i] = reader.readUS();
        checkBounds();
        return true;
    }
}
