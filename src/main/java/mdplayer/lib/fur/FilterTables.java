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
 * furnace's interpolation tables (port of filter.cpp; portions from Schism Tracker's lutgen.c).
 */
public final class FilterTables {

    private FilterTables() {}

    private static float[] cubic, sinc8;

    /** 1024 positions × 4 taps */
    public static synchronized float[] cubic() {
        if (cubic == null) {
            float[] t = new float[4096];
            for (int i = 0; i < 1024; i++) {
                float x = (float) (i / 1024.0);
                t[i << 2] = (float) (-0.5 * Math.pow(x, 3) + 1.0 * Math.pow(x, 2) - 0.5 * x);
                t[1 + (i << 2)] = (float) (1.5 * Math.pow(x, 3) - 2.5 * Math.pow(x, 2) + 1.0);
                t[2 + (i << 2)] = (float) (-1.5 * Math.pow(x, 3) + 2.0 * Math.pow(x, 2) + 0.5 * x);
                t[3 + (i << 2)] = (float) (0.5 * Math.pow(x, 3) - 0.5 * Math.pow(x, 2));
            }
            cubic = t;
        }
        return cubic;
    }

    /** 8192 positions × 4 taps, an 8 point sinc */
    public static synchronized float[] sinc8() {
        if (sinc8 == null) {
            float[] t = new float[32768];
            t[0] = 1.0f;
            for (int i = 1; i < 32768; i++) {
                int mapped = ((i & 8191) << 2) | (i >> 13);
                double x = i * Math.PI / 8192.0;
                t[mapped] = (float) (Math.sin(x) / x);
            }
            for (int i = 0; i < 32768; i++) {
                int mapped = ((i & 8191) << 2) | (i >> 13);
                t[mapped] *= (float) Math.pow(Math.cos(Math.PI * i / 65536.0), 2.0);
            }
            sinc8 = t;
        }
        return sinc8;
    }
}
