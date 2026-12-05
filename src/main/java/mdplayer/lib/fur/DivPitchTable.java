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
 * A pitch table (port of DivPitchTable in dispatch.h/pitchTable.cpp).
 */
public class DivPitchTable {

    final int[] pitch = new int[13];
    final int[] pitchDiff = new int[13];
    public int maxFreq = 0xffffffff;
    int shift;
    public boolean period, linearity = true;

    /** C round(): half away from zero */
    static int cround(double v) {
        return (int) (v < 0 ? -Math.floor(-v + 0.5) : Math.floor(v + 0.5));
    }

    public int get(int base, int pitch1, int pitch2) {
        int offset = base + pitch1 + pitch2;

        if (!linearity) {
            if (period) {
                return base - pitch1 - pitch2;
            }
            return offset;
        }

        int coarse = offset >> 7;
        if (coarse < 0) coarse = 0;
        int fine = offset & 127;
        int index = coarse % 12;
        int octave = period ? ((coarse / 12) - shift) : (shift - (coarse / 12));

        int root = pitch[index];
        int diff = pitchDiff[index];

        if (octave > 0) {
            if (octave > 31) {
                root = 0;
                diff = 0;
            } else {
                boolean carry = (root & (1 << (octave - 1))) != 0;
                root >>= octave;
                if (carry) root++;

                carry = (diff & (1 << (octave - 1))) != 0;
                diff >>= octave;
                if (carry) diff++;
            }
        } else if (octave < 0) {
            return maxFreq;
        }

        return root + ((diff * fine) >> 7);
    }

    public int getBase(int note) {
        if (!linearity) {
            int index = note % 12;
            int octave = period ? ((note / 12) - shift) : (shift - (note / 12));

            int root = pitch[index < 0 ? index + 12 : index];
            if (octave > 0) {
                if (octave > 31) return 0;
                boolean carry = (root & (1 << (octave - 1))) != 0;
                root >>= octave;
                if (carry) root++;
            }
            return root;
        }
        return note << 7;
    }

    public void init(float tuning, double clock, double divider, int maximum, boolean isPeriod, boolean isLinear) {
        period = isPeriod;
        linearity = isLinear;
        maxFreq = maximum;
        shift = period ? 0 : 14;

        if (period) {
            while (shift < 14) {
                int nbase = (shift - 4) * 12;
                double fbase = (tuning * 0.0625) * Math.pow(2.0, (float) (nbase + 3) / 12.0); // float over double, as furnace
                int bf = cround((clock / fbase) / divider);
                if (bf <= maximum) break;
                shift++;
            }
        } else {
            while (shift > 0) {
                int nbase = (shift - 5) * 12;
                double fbase = tuning * Math.pow(2.0, (float) (nbase + 3) / 12.0); // float over double, as furnace
                int bf = cround(fbase * (divider / clock));
                if (bf <= maximum) break;
                shift--;
            }
        }

        for (int i = 0; i <= 12; i++) {
            int nbase = i + (shift - 5) * 12;
            double fbase = (period ? (tuning * 0.0625) : tuning) * Math.pow(2.0, (float) (nbase + 3) / 12.0); // float over double, as furnace
            pitch[i] = period ? cround((clock / fbase) / divider) : cround(fbase * (divider / clock));
        }
        for (int i = 0; i < 12; i++) {
            pitchDiff[i] = pitch[i + 1] - pitch[i];
        }
    }
}
