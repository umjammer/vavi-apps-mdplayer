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
 * A wavetable (port of wavetable.h/cpp).
 */
public class DivWavetable {

    public int len = 32, min = 0, max = 31;
    public final int[] data = new int[256];

    public DivWavetable() {
        for (int i = 0; i < 256; i++) data[i] = i;
    }

    public boolean readWaveData(SafeReader reader, int version) {
        if (!reader.readMagic().equals("WAVE")) return false;
        reader.readI();
        reader.readString();
        len = reader.readI();
        min = reader.readI();
        max = reader.readI();
        if (len > 256 || len < 0) return false;
        if (min != 0) min = 0;
        if (max > 255) max = 255;
        for (int i = 0; i < len; i++) data[i] = reader.readI();
        return true;
    }
}
