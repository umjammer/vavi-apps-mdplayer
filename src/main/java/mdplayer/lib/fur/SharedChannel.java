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

import static mdplayer.lib.fur.DivEngine.NOTE_RAW_FLAG;


/**
 * Common channel state of the dispatches (port of SharedChannel in dispatch.h).
 */
public class SharedChannel {

    public int freq, baseFreq, baseNoteOverride, pitch, pitch2, arpOff;
    public int ins = -1, note, sampleNote = DivEngine.NOTE_NULL, sampleNoteDelta;
    public boolean active, insChanged = true, freqChanged, fixedArp, keyOn, keyOff, portaPause, inPorta, rawFreq;
    public int vol, outVol;
    public final DivMacroInt std = new DivMacroInt();
    public DivPitchTable pitchTable;

    public SharedChannel(int initVol, boolean linear) {
        baseFreq = linear ? 0x1e00 : 0;
        vol = initVol;
        outVol = initVol;
    }

    public void handleArp() {
        handleArp(0);
    }

    public void handleArp(int offset) {
        if (std.arp.had) {
            int v = std.arp.val;
            if (v < 0) {
                if ((v & 0x40000000) == 0) {
                    baseNoteOverride = (v | 0x40000000) + offset + 60;
                    fixedArp = true;
                } else {
                    arpOff = v;
                    fixedArp = false;
                }
            } else {
                if ((v & 0x40000000) != 0) {
                    baseNoteOverride = (v & ~0x40000000) + offset + 60;
                    fixedArp = true;
                } else {
                    arpOff = v;
                    fixedArp = false;
                }
            }
            freqChanged = true;
        }
    }

    public void macroInit(DivInstrument which) {
        std.init(which);
        pitch2 = 0;
        arpOff = 0;
        baseNoteOverride = 0;
        fixedArp = false;
    }

    public int calcBaseFreq(int note) {
        rawFreq = (note & NOTE_RAW_FLAG) != 0;
        if (rawFreq) {
            return note & ~NOTE_RAW_FLAG;
        }
        if (pitchTable == null) return 0;
        return pitchTable.getBase(note);
    }

    public int calcFreq() {
        return calcFreq(1);
    }

    public int calcFreq(int pitchMult) {
        if (rawFreq) return baseFreq + pitch2;
        if (pitchTable == null) return 0;
        if (!pitchTable.linearity) {
            return pitchTable.get(baseFreq, pitch * pitchMult, pitch2);
        }
        if (fixedArp) {
            return pitchTable.get(baseNoteOverride << 7, pitch, pitch2);
        }
        return pitchTable.get(baseFreq + (arpOff << 7), pitch, pitch2);
    }
}
