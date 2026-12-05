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

import mdplayer.lib.fur.DivInstrument.Macro;

import static mdplayer.lib.fur.DivInstrument.MACRO_OP_COUNT;
import static mdplayer.lib.fur.DivInstrument.MACRO_STD_COUNT;
import static mdplayer.lib.fur.DivInstrument.MACRO_VOL;


/**
 * The macro interpreter (port of macroInt.h/macroInt.cpp).
 */
public class DivMacroInt {

    /** DivMacroStruct, the state of one macro */
    public static class MacroStruct {
        public int pos, lastPos, delay;
        public int val;
        public boolean has, had, actualHad, finished, will, linger, began = true, masked, activeRelease, lfoDir;
        public int mode, type;
        public final int macroType;

        MacroStruct(int macroType) {
            this.macroType = macroType;
        }

        void init() {
            pos = lastPos = mode = type = delay = 0;
            has = had = actualHad = will = false;
            linger = false;
            began = true;
            lfoDir = false;
            val = 0;
        }

        void prepare(Macro source, DivEngine e) {
            has = had = actualHad = will = true;
            mode = source.mode;
            type = (source.open >> 1) & 3;
            activeRelease = (source.open & 8) != 0;
            linger = source.macroType == MACRO_VOL && e != null && e.song.compatFlags.volMacroLinger;
            lfoDir = false;

            int[] v = source.val;
            if (type == 1) {
                pos = v[0] << 8;
                if (v[0] > v[1]) pos |= 0xff;
            } else if (type == 2) {
                int bottom = v[0] << 8;
                int top = (v[1] << 8) | 0xff;
                int phase = v[13];
                switch (v[12] & 3) {
                    case 0 -> {
                        if ((phase & 512) != 0) {
                            pos = top + (((bottom - top) * (phase & 511)) >> 9);
                        } else {
                            pos = bottom + (((top - bottom) * phase) >> 9);
                        }
                        lfoDir = (phase & 512) != 0;
                    }
                    case 1 -> pos = bottom + (((top - bottom) * phase) >> 10);
                    case 2 -> pos = phase << 6;
                }
            }
        }

        void doMacro(Macro source, boolean released, boolean tick) {
            if (!tick) {
                had = false;
                return;
            }
            if (masked) {
                had = false;
                has = false;
                return;
            }
            if (released && type == 1 && lastPos < 3) delay = 0;
            if (released && type == 0 && pos < source.rel && source.rel < source.len && activeRelease) {
                delay = 0;
                pos = source.rel;
            }
            if (delay > 0) {
                delay--;
                if (!linger) had = false;
                return;
            }
            if (began && source.delay > 0) {
                delay = source.delay;
            } else {
                delay = source.speed - 1;
            }
            began = false;
            finished = false;
            if (actualHad != has) {
                finished = true;
            }
            actualHad = has;
            had = actualHad;

            if (!has) return;

            int[] v = source.val;
            if (type == 0) { // sequence
                lastPos = pos;
                val = v[pos++];
                if (pos > source.rel && !released) {
                    if (source.loop < source.len && source.loop < source.rel) {
                        pos = source.loop;
                    } else {
                        pos--;
                    }
                }
                if (pos >= source.len) {
                    if (source.loop < source.len && (source.loop >= source.rel || source.rel >= source.len)) {
                        pos = source.loop;
                    } else if (linger) {
                        pos--;
                    } else {
                        has = false;
                    }
                }
            }
            if (type == 1) { // ADSR
                if (released && lastPos < 3) lastPos = 3;
                int ar = v[2], ht = v[3], dr = v[4], st = v[6], sr = v[7], rr = v[8];
                if (v[0] > v[1]) {
                    int topInv = v[1] << 8;
                    int bottomInv = (v[0] << 8) | 0xff;
                    int susInv = v[5] << 8;
                    switch (lastPos) {
                        case 0 -> {
                            pos -= ar;
                            if (pos <= topInv) {
                                pos = topInv;
                                lastPos = 1;
                                delay = ht;
                            }
                        }
                        case 1 -> {
                            pos += dr;
                            if (pos >= susInv) {
                                pos = susInv;
                                lastPos = 2;
                                delay = st;
                            }
                        }
                        case 2 -> {
                            pos += sr;
                            if (pos >= bottomInv) {
                                pos = bottomInv;
                                lastPos = 4;
                            }
                        }
                        case 3 -> {
                            pos += rr;
                            if (pos >= bottomInv) {
                                pos = bottomInv;
                                lastPos = 4;
                            }
                        }
                        case 4 -> {
                            pos = bottomInv;
                            if (!linger) has = false;
                        }
                    }
                } else {
                    int bottom = v[0] << 8;
                    int top = (v[1] << 8) | 0xff;
                    int sus = (v[5] << 8) | 0xff;
                    switch (lastPos) {
                        case 0 -> {
                            pos += ar;
                            if (pos >= top) {
                                pos = top;
                                lastPos = 1;
                                delay = ht;
                            }
                        }
                        case 1 -> {
                            pos -= dr;
                            if (pos <= sus) {
                                pos = sus;
                                lastPos = 2;
                                delay = st;
                            }
                        }
                        case 2 -> {
                            pos -= sr;
                            if (pos <= bottom) {
                                pos = bottom;
                                lastPos = 4;
                            }
                        }
                        case 3 -> {
                            pos -= rr;
                            if (pos <= bottom) {
                                pos = bottom;
                                lastPos = 4;
                            }
                        }
                        case 4 -> {
                            pos = bottom;
                            if (!linger) has = false;
                        }
                    }
                }
                val = pos >> 8;
            }
            if (type == 2) { // LFO
                int speed = v[11];
                if (v[0] > v[1]) {
                    int topInv = v[1] << 8;
                    int bottomInv = (v[0] << 8) | 0xff;
                    switch (v[12] & 3) {
                        case 0 -> {
                            if (lfoDir) {
                                pos += speed;
                                if (pos > bottomInv) {
                                    lfoDir = false;
                                    pos -= speed * 2;
                                }
                            } else {
                                pos -= speed;
                                if (pos < topInv) {
                                    lfoDir = true;
                                    pos += speed * 2;
                                }
                            }
                            val = pos >> 8;
                        }
                        case 1 -> {
                            pos -= speed;
                            if (pos < topInv) pos += bottomInv - topInv;
                            val = pos >> 8;
                        }
                        case 2 -> {
                            pos += speed;
                            pos &= 65535;
                            val = (pos & 32768) != 0 ? v[1] : v[0];
                        }
                    }
                } else {
                    int bottom = v[0] << 8;
                    int top = (v[1] << 8) | 0xff;
                    switch (v[12] & 3) {
                        case 0 -> {
                            if (lfoDir) {
                                pos -= speed;
                                if (pos < bottom) {
                                    lfoDir = false;
                                    pos += speed * 2;
                                }
                            } else {
                                pos += speed;
                                if (pos > top) {
                                    lfoDir = true;
                                    pos -= speed * 2;
                                }
                            }
                            val = pos >> 8;
                        }
                        case 1 -> {
                            pos += speed;
                            if (pos > top) pos -= top - bottom;
                            val = pos >> 8;
                        }
                        case 2 -> {
                            pos += speed;
                            pos &= 65535;
                            val = (pos & 32768) != 0 ? v[1] : v[0];
                        }
                    }
                }
            }
        }
    }

    /** per operator macro states */
    public static class IntOp {
        public final MacroStruct[] m = new MacroStruct[MACRO_OP_COUNT];
        public final MacroStruct am, ar, dr, mult, rr, sl, tl, dt2, rs, dt, d2r, ssg, dam, dvb, egt, ksl, sus, vib, ws, ksr;

        IntOp(int o) {
            for (int j = 0; j < MACRO_OP_COUNT; j++) m[j] = new MacroStruct(DivInstrument.MACRO_OP_AM + j + (o << 5));
            am = m[0]; ar = m[1]; dr = m[2]; mult = m[3]; rr = m[4]; sl = m[5]; tl = m[6]; dt2 = m[7];
            rs = m[8]; dt = m[9]; d2r = m[10]; ssg = m[11]; dam = m[12]; dvb = m[13]; egt = m[14]; ksl = m[15];
            sus = m[16]; vib = m[17]; ws = m[18]; ksr = m[19];
        }
    }

    private DivEngine e;
    private DivInstrument ins;
    private final MacroStruct[] macroList = new MacroStruct[128];
    private final Macro[] macroSource = new Macro[128];
    private int macroListLen;
    private int subTick = 1;
    private boolean released;

    public final MacroStruct[] std = new MacroStruct[MACRO_STD_COUNT];
    public final MacroStruct vol, arp, duty, wave, pitch, ex1, ex2, ex3, alg, fb, fms, ams, panL, panR, phaseReset,
            ex4, ex5, ex6, ex7, ex8, ex9, ex10;
    public final IntOp[] op = {new IntOp(0), new IntOp(1), new IntOp(2), new IntOp(3)};
    public boolean hasRelease;

    public DivMacroInt() {
        for (int i = 0; i < MACRO_STD_COUNT; i++) std[i] = new MacroStruct(i);
        vol = std[0]; arp = std[1]; duty = std[2]; wave = std[3]; pitch = std[4]; ex1 = std[5]; ex2 = std[6];
        ex3 = std[7]; alg = std[8]; fb = std[9]; fms = std[10]; ams = std[11]; panL = std[12]; panR = std[13];
        phaseReset = std[14]; ex4 = std[15]; ex5 = std[16]; ex6 = std[17]; ex7 = std[18]; ex8 = std[19];
        ex9 = std[20]; ex10 = std[21];
    }

    public void next() {
        if (ins == null) return;
        subTick--;
        for (int i = 0; i < macroListLen; i++) {
            if (macroList[i] != null && macroSource[i] != null) {
                macroList[i].doMacro(macroSource[i], released, subTick == 0);
            }
        }
        if (subTick <= 0) {
            subTick = e == null ? 1 : e.tickMult;
        }
    }

    /** the operator order of mask/restart ids: 0x20 op0, 0x40 op2, 0x60 op1, 0x80 op3 */
    private static final int[] ID_OP = {0, 2, 1, 3};

    private MacroStruct byId(int id) {
        if (id < MACRO_STD_COUNT) return std[id];
        if (id >= 0x20 && id < 0xa0 && (id & 0x1f) < MACRO_OP_COUNT) return op[ID_OP[(id >> 5) - 1]].m[id & 0x1f];
        return null;
    }

    private Macro sourceById(int id) {
        if (id < MACRO_STD_COUNT) return ins.std.macros[id];
        if (id >= 0x20 && id < 0xa0 && (id & 0x1f) < MACRO_OP_COUNT) return ins.std.opMacros[ID_OP[(id >> 5) - 1]][id & 0x1f];
        return null;
    }

    public void mask(int id, boolean enabled) {
        MacroStruct x = byId(id & 0xff);
        if (x == null) return;
        x.masked = enabled;
        if (!x.masked) x.has = x.actualHad;
    }

    public void release() {
        released = true;
    }

    public void restart(int id) {
        if (e == null || ins == null) return;
        MacroStruct macroState = byId(id & 0xff);
        Macro macro = macroState == null ? null : sourceById(id & 0xff);
        if (macroState == null || macro == null) return;
        if (macro.len <= 0) return;
        if (macroState.masked) return;
        macroState.init();
        macroState.prepare(macro, e);
    }

    public void setEngine(DivEngine eng) {
        e = eng;
    }

    private void add(MacroStruct m, Macro s) {
        if (!m.masked) {
            macroList[macroListLen] = m;
            macroSource[macroListLen++] = s;
        }
    }

    public void init(DivInstrument which) {
        ins = which;
        for (int i = 0; i < macroListLen; i++) {
            if (macroList[i] != null) macroList[i].init();
        }
        macroListLen = 0;
        subTick = 1;

        hasRelease = false;
        released = false;

        if (ins == null) return;

        for (int i = 0; i < MACRO_STD_COUNT; i++) {
            if (ins.std.macros[i].len > 0) add(std[i], ins.std.macros[i]);
        }
        for (int o = 0; o < 4; o++) {
            for (int j = 0; j < MACRO_OP_COUNT; j++) {
                if (ins.std.opMacros[o][j].len > 0) add(op[o].m[j], ins.std.opMacros[o][j]);
            }
        }

        for (int i = 0; i < macroListLen; i++) {
            Macro s = macroSource[i];
            if (s != null) {
                macroList[i].prepare(s, e);
                if ((s.open & 6) == 2) {
                    if (s.val[8] > 0) hasRelease = true;
                } else if (s.rel < s.len) {
                    hasRelease = true;
                }
            }
        }
    }

    public void notifyInsDeletion(DivInstrument which) {
        if (ins == which) init(null);
    }

    public MacroStruct structByType(int type) {
        type &= 0xff;
        if (type >= 0x20) {
            int o = ((type >> 5) - 1) & 3;
            int j = type & 0x1f;
            return j < MACRO_OP_COUNT ? op[o].m[j] : null;
        }
        return type < MACRO_STD_COUNT ? std[type] : null;
    }
}
