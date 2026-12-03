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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;


/**
 * A song (port of DivSong in song.h/song.cpp).
 */
public class DivSong {

    // defines.h
    public static final int MAX_CHIPS = 32;
    public static final int MAX_CHANS = 128;
    public static final int MAX_PATTERNS = 256;
    public static final int MAX_ROWS = 256;
    public static final int MAX_COLS = 32;
    public static final int MAX_EFFECTS = 8;
    public static final int PAT_NOTE_BUFFER = 27;
    public static final int PAT_RAW0 = 28;

    public static final int NOTE_RAW = 251;
    public static final int NOTE_NULL_PAT = 252;
    public static final int NOTE_OFF = 253;
    public static final int NOTE_REL = 254;
    public static final int MACRO_REL = 255;

    public int version;
    public int chans;
    public final DivSystem[] system = new DivSystem[MAX_CHIPS];
    public final int[] systemChans = new int[MAX_CHIPS];
    public int systemLen = 2;
    public final float[] systemVol = new float[MAX_CHIPS];
    public final float[] systemPan = new float[MAX_CHIPS];
    public final float[] systemPanFR = new float[MAX_CHIPS];
    public final DivConfig[] systemFlags = new DivConfig[MAX_CHIPS];
    public String name = "", author = "", systemName = "", category = "";
    public String nameJ = "", authorJ = "", categoryJ = "", systemNameJ = "";
    public String notes = "";
    public float masterVol = 1.0f;
    public float tuning = 440.0f;
    public boolean autoSystem = true;
    public boolean patchbayAuto = true;
    public final DivCompatFlags compatFlags = new DivCompatFlags();
    public final List<DivInstrument> ins = new ArrayList<>();
    public final List<DivWavetable> wave = new ArrayList<>();
    public final List<DivSample> sample = new ArrayList<>();
    public final List<DivSubSong> subsong = new ArrayList<>();
    public final List<Integer> patchbay = new ArrayList<>();
    public final List<DivGroovePattern> grooves = new ArrayList<>();

    // internal state
    public final DivInstrument nullIns = new DivInstrument();
    public final DivInstrument nullInsOPLL = new DivInstrument();
    public final DivInstrument nullInsOPL = new DivInstrument();
    public final DivInstrument nullInsOPLDrums = new DivInstrument();
    public final DivInstrument nullInsQSound = new DivInstrument();
    public final DivInstrument nullInsESFM = new DivInstrument();
    public final DivWavetable nullWave = new DivWavetable();
    public final DivSample nullSample = new DivSample();
    public final DivSystem[] sysOfChan = new DivSystem[MAX_CHANS];
    public final int[] dispatchOfChan = new int[MAX_CHANS];
    public final int[] dispatchChanOfChan = new int[MAX_CHANS];
    public final int[] dispatchFirstChan = new int[MAX_CHANS];

    public DivSong() {
        Arrays.fill(system, DivSystem.NULL);
        Arrays.fill(systemVol, 1.0f);
        Arrays.fill(sysOfChan, DivSystem.NULL);
        for (int i = 0; i < MAX_CHIPS; i++) systemFlags[i] = new DivConfig();
        subsong.add(new DivSubSong());
        system[0] = DivSystem.YM2612;
        system[1] = DivSystem.SMS;
        systemChans[0] = 6;
        systemChans[1] = 4;

        initNullInstruments();
        recalcChans();
    }

    private void initNullInstruments() {
        DivInstrument.FM f;

        nullInsOPLL.type = DivInstrument.INS_OPLL;
        f = nullInsOPLL.fm;
        f.opllPreset = 0;
        f.alg = 0;
        f.fb = 7;
        f.fms = 1;
        f.ams = 0;
        op(f.op[0], 15, 5, 3, 3, 40, 0, 5, 0, 1, 0, 8);
        op(f.op[1], 15, 1, 11, 6, 0, 0, 1, 0, 0, 0, 8);
        nullInsOPLL.name = "This is a bug! Report!";

        nullInsOPL.type = DivInstrument.INS_OPL;
        f = nullInsOPL.fm;
        f.alg = 0;
        f.fb = 7;
        f.op[0].dr = 2;
        f.op[0].rr = 7;
        f.op[0].tl = 22;
        f.op[0].ksl = 1;
        f.op[0].mult = 3;
        f.op[1].tl = 0;
        f.op[1].dr = 3;
        f.op[1].rr = 12;
        f.op[1].mult = 1;
        nullInsOPL.name = "This is a bug! Report!";
        f.kickFreq = (1 << 10) | 576;
        f.snareHatFreq = (1 << 10) | 672;
        f.tomTopFreq = 896;

        // nullInsOPLDrums = nullInsOPL
        nullInsOPLDrums.type = DivInstrument.INS_OPL_DRUMS;
        f = nullInsOPLDrums.fm;
        f.alg = 0;
        f.fb = 7;
        f.kickFreq = (1 << 10) | 576;
        f.snareHatFreq = (1 << 10) | 672;
        f.tomTopFreq = 896;
        f.fixedDrums = true;
        for (int i = 0; i < 4; i++) {
            DivInstrument.FM.Operator o = f.op[i];
            DivInstrument.FM.Operator s = nullInsOPL.fm.op[i];
            o.ar = s.ar; o.dr = s.dr; o.sl = s.sl; o.rr = s.rr; o.mult = s.mult; o.dt = s.dt;
            o.am = 0; o.vib = 0; o.ksr = 0; o.sus = 0; o.ws = 0; o.ksl = 0; o.tl = 0;
        }
        opAdsr(f.op[0], 13, 8, 4, 8, 1);
        opAdsr(f.op[1], 15, 8, 5, 9, 5);
        opAdsr(f.op[2], 10, 10, 5, 5, 1);
        f.op[2].ksr = 1;
        opAdsr(f.op[3], 12, 8, 10, 7, 2);

        nullInsQSound.std.get(DivInstrument.MACRO_PAN_LEFT).mode = 1;

        DivInstrument.ESFM e = nullInsESFM.esfm;
        f = nullInsESFM.fm;
        e.noise = 0;
        esfmOp(e.op[0], 0, 4, 2);
        esfmOp(e.op[1], 0, 7, -3);
        esfmOp(e.op[2], 0, 7, 2);
        esfmOp(e.op[3], 7, 7, -3);
        fmOp(f.op[0], 42, 15, 3, 15, 3, 5);
        fmOp(f.op[1], 18, 15, 3, 15, 4, 1);
        fmOp(f.op[2], 48, 15, 2, 11, 1, 1);
        f.op[2].sus = 1;
        fmOp(f.op[3], 0, 15, 3, 15, 9, 1);
    }

    private static void op(DivInstrument.FM.Operator o, int ar, int dr, int sl, int rr, int tl, int ksl, int mult,
                           int am, int vib, int ksr, int ssgEnv) {
        o.ar = ar; o.dr = dr; o.sl = sl; o.rr = rr; o.tl = tl; o.ksl = ksl; o.mult = mult;
        o.am = am; o.vib = vib; o.ksr = ksr; o.ssgEnv = ssgEnv;
    }

    private static void opAdsr(DivInstrument.FM.Operator o, int ar, int dr, int sl, int rr, int mult) {
        o.ar = ar; o.dr = dr; o.sl = sl; o.rr = rr; o.mult = mult;
    }

    private static void fmOp(DivInstrument.FM.Operator o, int tl, int ar, int dr, int sl, int rr, int mult) {
        o.tl = tl; o.ar = ar; o.dr = dr; o.sl = sl; o.rr = rr; o.mult = mult;
    }

    private static void esfmOp(DivInstrument.ESFM.Operator o, int outLvl, int modIn, int dt) {
        o.outLvl = outLvl; o.modIn = modIn; o.dt = dt;
    }

    public void initDefaultSystemChans() {
        for (int i = 0; i < systemLen; i++) {
            DivSysDef d = DivSysDef.get(system[i]);
            systemChans[i] = d == null ? 0 : d.channels;
        }
    }

    public void recalcChans() {
        chans = 0;
        int chanIndex = 0;
        for (int i = 0; i < systemLen; i++) {
            DivSysDef sysDef = DivSysDef.get(system[i]);
            int chanCount = systemChans[i];
            int firstChan = chans;
            chans += chanCount;
            for (int j = 0; j < chanCount && chanIndex < MAX_CHANS; j++) {
                sysOfChan[chanIndex] = system[i];
                dispatchOfChan[chanIndex] = i;
                if (sysDef == null) {
                    dispatchChanOfChan[chanIndex] = -1;
                } else if (j < sysDef.maxChans) {
                    dispatchChanOfChan[chanIndex] = j;
                } else {
                    dispatchChanOfChan[chanIndex] = -1;
                }
                dispatchFirstChan[chanIndex] = firstChan;
                chanIndex++;
            }
        }
    }

    public static int splitNoteToNote(int note, int octave) {
        if (note == 100) {
            return NOTE_OFF;
        } else if (note == 101) {
            return NOTE_REL;
        } else if (note == 102) {
            return MACRO_REL;
        } else if (note == 0 && octave != 0) {
            return NOTE_NULL_PAT;
        } else if (note == 0) {
            return -1;
        } else {
            int seek = (note + (byte) octave * 12) + 60;
            if (seek < 0 || seek >= 180) {
                return NOTE_NULL_PAT;
            } else {
                return seek;
            }
        }
    }
}
