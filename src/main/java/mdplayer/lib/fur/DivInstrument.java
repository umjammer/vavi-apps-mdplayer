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

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Arrays;

import static java.lang.System.getLogger;


/**
 * An instrument (port of instrument.h/instrument.cpp, the reading part).
 * <p>
 * Unsigned char fields of the C++ structs are ints holding 0..255.
 */
public class DivInstrument {

    private static final Logger logger = getLogger(DivInstrument.class.getName());

    // DivInstrumentType
    public static final int INS_STD = 0, INS_FM = 1, INS_GB = 2, INS_C64 = 3, INS_AMIGA = 4, INS_PCE = 5, INS_AY = 6,
            INS_AY8930 = 7, INS_TIA = 8, INS_SAA1099 = 9, INS_VIC = 10, INS_PET = 11, INS_VRC6 = 12, INS_OPLL = 13,
            INS_OPL = 14, INS_FDS = 15, INS_VBOY = 16, INS_N163 = 17, INS_SCC = 18, INS_OPZ = 19, INS_POKEY = 20,
            INS_BEEPER = 21, INS_SWAN = 22, INS_MIKEY = 23, INS_VERA = 24, INS_X1_010 = 25, INS_VRC6_SAW = 26,
            INS_ES5506 = 27, INS_MULTIPCM = 28, INS_SNES = 29, INS_SU = 30, INS_NAMCO = 31, INS_OPL_DRUMS = 32,
            INS_OPM = 33, INS_NES = 34, INS_MSM6258 = 35, INS_MSM6295 = 36, INS_ADPCMA = 37, INS_ADPCMB = 38,
            INS_SEGAPCM = 39, INS_QSOUND = 40, INS_YMZ280B = 41, INS_RF5C68 = 42, INS_MSM5232 = 43, INS_T6W28 = 44,
            INS_K007232 = 45, INS_GA20 = 46, INS_POKEMINI = 47, INS_SM8521 = 48, INS_PV1000 = 49, INS_K053260 = 50,
            INS_TED = 52, INS_C140 = 53, INS_C219 = 54, INS_ESFM = 55, INS_POWERNOISE = 56,
            INS_POWERNOISE_SLOPE = 57, INS_DAVE = 58, INS_NDS = 59, INS_GBA_DMA = 60, INS_GBA_MINMOD = 61,
            INS_BIFURCATOR = 62, INS_SID2 = 63, INS_SUPERVISION = 64, INS_UPD1771C = 65, INS_SID3 = 66,
            INS_KLATTSCH = 67, INS_MAX = 68, INS_NULL = 69;

    // DivMacroType
    public static final int MACRO_VOL = 0, MACRO_ARP = 1, MACRO_DUTY = 2, MACRO_WAVE = 3, MACRO_PITCH = 4,
            MACRO_EX1 = 5, MACRO_EX2 = 6, MACRO_EX3 = 7, MACRO_ALG = 8, MACRO_FB = 9, MACRO_FMS = 10, MACRO_AMS = 11,
            MACRO_PAN_LEFT = 12, MACRO_PAN_RIGHT = 13, MACRO_PHASE_RESET = 14, MACRO_EX4 = 15, MACRO_EX5 = 16,
            MACRO_EX6 = 17, MACRO_EX7 = 18, MACRO_EX8 = 19, MACRO_EX9 = 20, MACRO_EX10 = 21;
    public static final int MACRO_STD_COUNT = 22;

    // DivMacroTypeOp
    public static final int MACRO_OP_AM = 32, MACRO_OP_AR = 33, MACRO_OP_DR = 34, MACRO_OP_MULT = 35,
            MACRO_OP_RR = 36, MACRO_OP_SL = 37, MACRO_OP_TL = 38, MACRO_OP_DT2 = 39, MACRO_OP_RS = 40,
            MACRO_OP_DT = 41, MACRO_OP_D2R = 42, MACRO_OP_SSG = 43, MACRO_OP_DAM = 44, MACRO_OP_DVB = 45,
            MACRO_OP_EGT = 46, MACRO_OP_KSL = 47, MACRO_OP_SUS = 48, MACRO_OP_VIB = 49, MACRO_OP_WS = 50,
            MACRO_OP_KSR = 51;
    public static final int MACRO_OP_COUNT = 20;

    public static class Macro {
        public final int[] val = new int[256];
        public int mode;
        public int open;
        public int len, delay, speed = 1, loop = 255, rel = 255;
        public int macroType;

        public Macro(int type) {
            this(type, false);
        }

        public Macro(int type, boolean open) {
            this.macroType = type;
            this.open = open ? 1 : 0;
        }

        void copyFrom(Macro o) {
            System.arraycopy(o.val, 0, val, 0, 256);
            mode = o.mode;
            open = o.open;
            len = o.len;
            delay = o.delay;
            speed = o.speed;
            loop = o.loop;
            rel = o.rel;
            macroType = o.macroType;
        }

        void reset(int type, boolean open) {
            Arrays.fill(val, 0);
            mode = 0;
            this.open = open ? 1 : 0;
            len = 0;
            delay = 0;
            speed = 1;
            loop = 255;
            rel = 255;
            macroType = type;
        }

        /** a Furnace bug resulted in inverted ADSR/LFO macros not having full range */
        void convertOldADSRLFO() {
            if ((open & 2) != 0 || (open & 4) != 0) {
                if (val[0] >= val[1]) {
                    val[0] = val[1] + ((255 + (val[0] - val[1]) * 255) >> 8);
                }
            }
            int bottom = val[0];
            int top = val[1];
            int actualRange = Math.abs(top - bottom);
            int range = actualRange << 8;
            if ((open & 2) != 0) {
                val[2] = (val[2] * range) / 255;
                val[4] = (val[4] * range) / 255;
                val[7] = (val[7] * range) / 255;
                val[8] = (val[8] * range) / 255;
                val[5] = bottom + (((top - bottom) * val[5]) / 255);
            } else if ((open & 4) != 0) {
                if ((val[12] & 3) == 0) {
                    val[11] = (actualRange * val[11]) >> 1;
                } else if ((val[12] & 3) == 1) {
                    val[11] = (actualRange * val[11]) >> 2;
                } else if ((val[12] & 3) == 2) {
                    val[11] <<= 6;
                }
            }
        }
    }

    public static class FM {
        public int alg, fb = 4, fms, ams, ops = 2, opllPreset, block;
        public boolean fmsLFO, amsLFO, tremLFO;
        public boolean fixedDrums;
        public int kickFreq = 0x520, snareHatFreq = 0x550, tomTopFreq = 0x1c0;

        public static class Operator {
            public boolean enable = true;
            public int am, ar, dr, mult, rr, sl, tl, dt2, rs, dt, d2r, ssgEnv;
            public int dam, dvb, egt, ksl, sus, vib, ws, ksr;
            public int kvs = 2;

            public void copyFrom(Operator o) {
                enable = o.enable;
                am = o.am; ar = o.ar; dr = o.dr; mult = o.mult; rr = o.rr; sl = o.sl; tl = o.tl; dt2 = o.dt2;
                rs = o.rs; dt = o.dt; d2r = o.d2r; ssgEnv = o.ssgEnv;
                dam = o.dam; dvb = o.dvb; egt = o.egt; ksl = o.ksl; sus = o.sus; vib = o.vib; ws = o.ws; ksr = o.ksr;
                kvs = o.kvs;
            }
        }

        public final Operator[] op = {new Operator(), new Operator(), new Operator(), new Operator()};

        public FM() {
            set(op[0], 42, 31, 8, 15, 3, 5, 5);
            set(op[2], 18, 31, 10, 15, 4, 1, 0);
            set(op[1], 48, 31, 4, 11, 1, 1, 5);
            set(op[3], 2, 31, 9, 15, 9, 1, 0);
        }

        /** the state a channel keeps of its instrument, a copy */
        public void copyFrom(FM o) {
            alg = o.alg; fb = o.fb; fms = o.fms; ams = o.ams; ops = o.ops; opllPreset = o.opllPreset; block = o.block;
            fmsLFO = o.fmsLFO; amsLFO = o.amsLFO; tremLFO = o.tremLFO; fixedDrums = o.fixedDrums;
            kickFreq = o.kickFreq; snareHatFreq = o.snareHatFreq; tomTopFreq = o.tomTopFreq;
            for (int i = 0; i < 4; i++) op[i].copyFrom(o.op[i]);
        }

        private static void set(Operator o, int tl, int ar, int dr, int sl, int rr, int mult, int dt) {
            o.tl = tl;
            o.ar = ar;
            o.dr = dr;
            o.sl = sl;
            o.rr = rr;
            o.mult = mult;
            o.dt = dt;
        }
    }

    public static class STD {
        public final Macro[] macros = new Macro[MACRO_STD_COUNT];
        public final Macro[][] opMacros = new Macro[4][MACRO_OP_COUNT];

        STD() {
            for (int i = 0; i < MACRO_STD_COUNT; i++) macros[i] = new Macro(i, i == MACRO_VOL);
            for (int o = 0; o < 4; o++) {
                for (int j = 0; j < MACRO_OP_COUNT; j++) {
                    opMacros[o][j] = new Macro((MACRO_OP_AM + j) + (o << 5), j + MACRO_OP_AM == MACRO_OP_TL);
                }
            }
        }

        public Macro get(int type) {
            return type >= 0 && type < MACRO_STD_COUNT ? macros[type] : null;
        }

        public Macro op(int op, int typeOp) {
            int j = typeOp - MACRO_OP_AM;
            return j >= 0 && j < MACRO_OP_COUNT ? opMacros[op][j] : null;
        }

        public Macro vol() { return macros[MACRO_VOL]; }
        public Macro arp() { return macros[MACRO_ARP]; }
        public Macro duty() { return macros[MACRO_DUTY]; }
        public Macro wave() { return macros[MACRO_WAVE]; }
        public Macro pitch() { return macros[MACRO_PITCH]; }
        public Macro alg() { return macros[MACRO_ALG]; }
        public Macro ex3() { return macros[MACRO_EX3]; }
        public Macro ex4() { return macros[MACRO_EX4]; }
    }

    public static class GB {
        public int envVol = 15, envDir, envLen = 2, soundLen = 255, hwSeqLen;
        public boolean softEnv, alwaysInit, doubleWave, soundLenInfinite = true;
        public static final int HWCMD_ENVELOPE = 0, HWCMD_SWEEP = 1, HWCMD_WAIT = 2, HWCMD_WAIT_REL = 3,
                HWCMD_LOOP = 4, HWCMD_LOOP_REL = 5;
        public final int[] hwSeqCmd = new int[256];
        public final int[] hwSeqData = new int[256];
    }

    public static class C64 {
        public boolean triOn, sawOn = true, pulseOn, noiseOn;
        public int a, d = 8, s, r;
        public int duty = 2048;
        public int ringMod, oscSync;
        public boolean toFilter, initFilter, dutyIsAbs, filterIsAbs, noTest, resetDuty = true;
        public int res;
        public int cut;
        public boolean hp, lp, bp, ch3off;
    }

    public static class Amiga {
        public int initSample;
        public boolean useNoteMap, useSample, useWave;
        public int waveLen = 31;
        public final int[] noteFreq = new int[180];
        public final short[] noteMap = new short[180];
        public final byte[] dpcmFreq = new byte[180];
        public final byte[] dpcmDelta = new byte[180];

        Amiga() {
            for (int i = 0; i < 180; i++) {
                noteMap[i] = -1;
                noteFreq[i] = i;
                dpcmFreq[i] = 15;
                dpcmDelta[i] = -1;
            }
        }

        private static int clampNote(int note) {
            return Math.max(0, Math.min(179, note));
        }

        public int getSample(int note) {
            if (useNoteMap) {
                if ((note & DivEngine.NOTE_RAW_FLAG) != 0) return initSample;
                return noteMap[clampNote(note)];
            }
            return initSample;
        }

        public int getFreq(int note) {
            if (useNoteMap) {
                if ((note & DivEngine.NOTE_RAW_FLAG) != 0) return note;
                return noteFreq[clampNote(note)];
            }
            return note;
        }

        public int getDPCMFreq(int note) {
            if (useNoteMap) {
                if ((note & DivEngine.NOTE_RAW_FLAG) != 0) return (byte) note;
                return dpcmFreq[clampNote(note)];
            }
            return -1;
        }

        public int getDPCMDelta(int note) {
            if (useNoteMap) {
                if ((note & DivEngine.NOTE_RAW_FLAG) != 0) return -1;
                return dpcmDelta[clampNote(note)];
            }
            return -1;
        }
    }

    public static class N163 {
        public int wave = -1, wavePos, waveLen = 32;
        public int waveMode = 3;
        public boolean perChanPos;
        public final int[] wavePosCh = new int[8];
        public final int[] waveLenCh = new int[8];

        N163() {
            for (int i = 0; i < 8; i++) {
                wavePosCh[i] = (i & 3) << 5;
                waveLenCh[i] = 32;
            }
        }
    }

    public static class FDS {
        public final byte[] modTable = new byte[32];
        public int modSpeed, modDepth;
        public boolean initModTableWithFirstWave;
    }

    public static class MultiPCM {
        public int ar = 15, d1r = 15, dl, d2r, rr = 15, rc = 15;
        public int lfo, vib, am;
        public boolean damp, pseudoReverb, lfoReset, levelDirect = true;
    }

    // DivWaveSynthEffects
    public static final int WS_NONE = 0, WS_INVERT = 1, WS_ADD = 2, WS_SUBTRACT = 3, WS_AVERAGE = 4, WS_PHASE = 5,
            WS_CHORUS = 6, WS_SINGLE_MAX = 7, WS_NONE_DUAL = 128, WS_WIPE = 129, WS_FADE = 130, WS_PING_PONG = 131,
            WS_OVERLAY = 132, WS_NEGATIVE_OVERLAY = 133, WS_SLIDE = 134, WS_MIX = 135, WS_PHASE_MOD = 136,
            WS_DUAL_MAX = 137;

    public static class WaveSynth {
        public int wave1, wave2;
        public int rateDivider = 1;
        public int effect = WS_NONE;
        public boolean oneShot, enabled, global;
        public int speed, param1, param2, param3, param4;
    }

    public static class SoundUnit {
        public boolean switchRoles;
        public int hwSeqLen;
        public static final int HWCMD_VOL = 0, HWCMD_PITCH = 1, HWCMD_CUT = 2, HWCMD_WAIT = 3, HWCMD_WAIT_REL = 4,
                HWCMD_LOOP = 5, HWCMD_LOOP_REL = 6;
        public final int[] hwSeqCmd = new int[256];
        public final int[] hwSeqBound = new int[256];
        public final int[] hwSeqVal = new int[256];
        public final int[] hwSeqSpeed = new int[256];
    }

    public static class ES5506 {
        public int filterMode = 3; // LPK2_LPK1
        public int k1 = 0xffff, k2 = 0xffff;
        public int ecount;
        public int lVRamp, rVRamp, k1Ramp, k2Ramp;
        public boolean k1Slow, k2Slow;
    }

    public static class SNES {
        public static final int GAIN_MODE_DIRECT = 0, GAIN_MODE_DEC_LINEAR = 4, GAIN_MODE_DEC_LOG = 5,
                GAIN_MODE_INC_LINEAR = 6, GAIN_MODE_INC_INVLOG = 7;
        public boolean useEnv = true;
        public int sus;
        public int gainMode = GAIN_MODE_DIRECT;
        public int gain = 127;
        public int a = 15, d = 7, s = 7, r, d2;
    }

    public static class ESFM {
        public int noise;

        public static class Operator {
            public int delay, outLvl, modIn, left = 1, right = 1, fixed;
            public int ct, dt;

            public void copyFrom(Operator o) {
                delay = o.delay; outLvl = o.outLvl; modIn = o.modIn; left = o.left; right = o.right; fixed = o.fixed;
                ct = o.ct; dt = o.dt;
            }
        }

        public void copyFrom(ESFM o) {
            noise = o.noise;
            for (int i = 0; i < 4; i++) op[i].copyFrom(o.op[i]);
        }

        public final Operator[] op = {new Operator(), new Operator(), new Operator(), new Operator()};

        public ESFM() {
            op[0].modIn = 4;
            op[1].modIn = 7;
            op[2].modIn = 7;
            op[3].modIn = 7;
            op[3].outLvl = 7;
        }
    }

    public static class SID2 {
        public int volume = 15, mixMode, noiseMode;
    }

    public static class SID3 {
        public boolean triOn, sawOn = true, pulseOn, noiseOn;
        public int a, d = 64, s, r, sr;
        public int duty = 32768;
        public int ringMod, oscSync;
        public boolean phaseMod;
        public int phaseModSource, ringModSource, syncSource;
        public boolean specialWaveOn, oneBitNoise, separateNoisePitch;
        public int specialWave;
        public boolean doWavetable, dutyIsAbs = true, resetDuty;
        public int phaseInv, feedback, mixMode;

        public static class Filter {
            public int cutoff, resonance, outputVolume, distortionLevel, mode;
            public boolean enabled, init;
            public int filterMatrix;
            public boolean absoluteCutoff, bindCutoffToNote;
            public int bindCutoffToNoteStrength, bindCutoffToNoteCenter;
            public boolean bindCutoffToNoteDir, bindCutoffOnNote, bindResonanceToNote;
            public int bindResonanceToNoteStrength, bindResonanceToNoteCenter;
            public boolean bindResonanceToNoteDir, bindResonanceOnNote;
        }

        public final Filter[] filt = {new Filter(), new Filter(), new Filter(), new Filter()};

        SID3() {
            filt[0].mode = 16 | 32;
            filt[0].outputVolume = 0xff;
        }
    }

    public static class Klattsch {
        public int transition = 2, voicing = 0xff, aspiration, tilt, effort = 0x80, vibrato = 0x50, tremolo = 0x50,
                gain = 0x38, bandwidth, formantShift;
    }

    public int type = INS_FM;
    public String name = "";
    public final FM fm = new FM();
    public final STD std = new STD();
    public final GB gb = new GB();
    public final C64 c64 = new C64();
    public final Amiga amiga = new Amiga();
    public int x1_010BankSlot;
    public final N163 n163 = new N163();
    public final FDS fds = new FDS();
    public final MultiPCM multipcm = new MultiPCM();
    public final WaveSynth ws = new WaveSynth();
    public final SoundUnit su = new SoundUnit();
    public final ES5506 es5506 = new ES5506();
    public final SNES snes = new SNES();
    public final ESFM esfm = new ESFM();
    public int powernoiseOctave;
    public final SID2 sid2 = new SID2();
    public final SID3 sid3 = new SID3();
    public final Klattsch klattsch = new Klattsch();

    // ---- reading

    /** reads INST, INS2 or FINS */
    public boolean readInsData(SafeReader reader, int version, DivSong song) {
        String magic = reader.readMagic();
        return switch (magic) {
            case "INST" -> InstrumentOldReader.read(this, reader, version);
            case "INS2", "IN2B" -> readInsDataNew(reader, version, false, song);
            case "FINS", "FINB" -> readInsDataNew(reader, version, true, song);
            default -> {
                logger.log(Level.ERROR, "invalid instrument header! " + magic);
                yield false;
            }
        };
    }

    private int featBegin(SafeReader reader) {
        int featLen = reader.readUS();
        return reader.tell() + featLen;
    }

    private static void featEnd(SafeReader reader, int endOfFeat) {
        if (reader.tell() < endOfFeat) reader.seek(endOfFeat);
    }

    private static boolean b(int v) {
        return v != 0;
    }

    boolean readInsDataNew(SafeReader reader, int version, boolean fui, DivSong song) {
        boolean[] volIsCutoff = {false};

        int dataLen = reader.size() - 4;
        if (!fui) {
            dataLen = reader.readI();
        }
        dataLen += reader.tell();

        reader.readS(); // format version. ignored.
        type = reader.readUS();

        while (reader.tell() < dataLen) {
            String feat = reader.readMagic(2);
            switch (feat) {
                case "EN" -> {
                    return finishNew(version, volIsCutoff[0]);
                }
                case "NA" -> { int e = featBegin(reader); name = reader.readString(); featEnd(reader, e); }
                case "FM" -> readFeatureFM(reader, version);
                case "MA" -> readFeatureMA(reader, version);
                case "64" -> readFeature64(reader, volIsCutoff, version);
                case "GB" -> readFeatureGB(reader, version);
                case "SM" -> readFeatureSM(reader, version);
                case "O1" -> readFeatureOx(reader, 0, version);
                case "O2" -> readFeatureOx(reader, 1, version);
                case "O3" -> readFeatureOx(reader, 2, version);
                case "O4" -> readFeatureOx(reader, 3, version);
                case "LD" -> {
                    int e = featBegin(reader);
                    fm.fixedDrums = b(reader.readC());
                    fm.kickFreq = reader.readUS();
                    fm.snareHatFreq = reader.readUS();
                    fm.tomTopFreq = reader.readUS();
                    featEnd(reader, e);
                }
                case "SN" -> readFeatureSN(reader, version);
                case "N1" -> readFeatureN1(reader, version);
                case "FD" -> {
                    int e = featBegin(reader);
                    fds.modSpeed = reader.readI();
                    fds.modDepth = reader.readI();
                    fds.initModTableWithFirstWave = b(reader.readC());
                    reader.read(fds.modTable, 0, 32);
                    featEnd(reader, e);
                }
                case "WS" -> {
                    int e = featBegin(reader);
                    ws.wave1 = reader.readI();
                    ws.wave2 = reader.readI();
                    ws.rateDivider = reader.readUC();
                    ws.effect = reader.readUC();
                    ws.enabled = b(reader.readC());
                    ws.global = b(reader.readC());
                    ws.speed = reader.readUC();
                    ws.param1 = reader.readUC();
                    ws.param2 = reader.readUC();
                    ws.param3 = reader.readUC();
                    ws.param4 = reader.readUC();
                    featEnd(reader, e);
                }
                case "SL", "WL", "LS", "LW" -> {
                    if (fui && song != null) {
                        readFeatureList(reader, song, version, feat);
                    } else {
                        int skip = reader.readUS();
                        reader.seek(reader.tell() + skip);
                    }
                }
                case "MP" -> {
                    int e = featBegin(reader);
                    multipcm.ar = reader.readUC();
                    multipcm.d1r = reader.readUC();
                    multipcm.dl = reader.readUC();
                    multipcm.d2r = reader.readUC();
                    multipcm.rr = reader.readUC();
                    multipcm.rc = reader.readUC();
                    multipcm.lfo = reader.readUC();
                    multipcm.vib = reader.readUC();
                    multipcm.am = reader.readUC();
                    if (version >= 221) {
                        int next = reader.readUC();
                        multipcm.damp = b(next & 1);
                        multipcm.pseudoReverb = b(next & 2);
                        multipcm.lfoReset = b(next & 4);
                        multipcm.levelDirect = b(next & 8);
                    }
                    featEnd(reader, e);
                }
                case "SU" -> {
                    int e = featBegin(reader);
                    su.switchRoles = b(reader.readC());
                    if (version >= 185) {
                        su.hwSeqLen = reader.readUC();
                        for (int i = 0; i < su.hwSeqLen; i++) {
                            su.hwSeqCmd[i] = reader.readUC();
                            su.hwSeqBound[i] = reader.readUC();
                            su.hwSeqVal[i] = reader.readUC();
                            su.hwSeqSpeed[i] = reader.readUS();
                        }
                    }
                    featEnd(reader, e);
                }
                case "ES" -> {
                    int e = featBegin(reader);
                    es5506.filterMode = reader.readUC();
                    es5506.k1 = reader.readUS();
                    es5506.k2 = reader.readUS();
                    es5506.ecount = reader.readUS();
                    es5506.lVRamp = reader.readC();
                    es5506.rVRamp = reader.readC();
                    es5506.k1Ramp = reader.readC();
                    es5506.k2Ramp = reader.readC();
                    es5506.k1Slow = b(reader.readC());
                    es5506.k2Slow = b(reader.readC());
                    featEnd(reader, e);
                }
                case "X1" -> { int e = featBegin(reader); x1_010BankSlot = reader.readI(); featEnd(reader, e); }
                case "NE" -> {
                    int e = featBegin(reader);
                    amiga.useNoteMap = b(reader.readC());
                    if (amiga.useNoteMap) {
                        int noteLow = version >= 246 ? 0 : 60;
                        for (int note = noteLow; note < 180; note++) {
                            amiga.dpcmFreq[note] = (byte) reader.readC();
                            amiga.dpcmDelta[note] = (byte) reader.readC();
                        }
                    }
                    featEnd(reader, e);
                }
                case "EF" -> readFeatureEF(reader);
                case "PN" -> { int e = featBegin(reader); powernoiseOctave = reader.readUC(); featEnd(reader, e); }
                case "S2" -> {
                    int e = featBegin(reader);
                    int next = reader.readUC();
                    sid2.volume = next & 0xf;
                    sid2.mixMode = (next >> 4) & 3;
                    sid2.noiseMode = next >> 6;
                    featEnd(reader, e);
                }
                case "S3" -> readFeatureS3(reader);
                case "KT" -> {
                    int e = featBegin(reader);
                    int[] v = new int[10];
                    for (int i = 0; i < 10 && reader.tell() < e; i++) v[i] = reader.readUC();
                    klattsch.transition = v[0];
                    klattsch.voicing = v[1];
                    klattsch.aspiration = v[2];
                    klattsch.tilt = v[3];
                    klattsch.effort = v[4];
                    klattsch.vibrato = v[5];
                    klattsch.tremolo = v[6];
                    klattsch.gain = v[7];
                    klattsch.bandwidth = v[8];
                    klattsch.formantShift = v[9];
                    featEnd(reader, e);
                }
                default -> {
                    logger.log(Level.WARNING, "unknown feature code " + feat);
                    int skip = reader.readUS();
                    reader.seek(reader.tell() + skip);
                }
            }
        }
        return finishNew(version, volIsCutoff[0]);
    }

    private boolean finishNew(int version, boolean volIsCutoff) {
        // <187 C64 cutoff macro compatibility
        if (type == INS_C64 && volIsCutoff && version < 187) {
            std.alg().copyFrom(std.vol());
            std.alg().macroType = MACRO_ALG;
            std.vol().reset(MACRO_VOL, true);
            if (!c64.filterIsAbs) {
                for (int i = 0; i < std.alg().len; i++) std.alg().val[i] = -std.alg().val[i];
            }
        }
        // <187 special/test/gate merge
        if (type == INS_C64 && version < 187) {
            convertC64SpecialMacro();
        }
        // <245 old ADSR/LFO macro behavior
        if (version < 245) {
            convertOldADSRLFO();
        }
        // <250 disable OPP TL ramp if it was silently enabled
        if (version < 250) {
            if (type == INS_OPM || type == INS_OPZ) {
                for (int i = 0; i < 4; i++) fm.op[i].ksr = 0;
            }
        }
        return true;
    }

    private void readFeatureFM(SafeReader reader, int version) {
        int e = featBegin(reader);

        int opCount = reader.readUC();
        fm.op[0].enable = b(opCount & 16);
        fm.op[1].enable = b(opCount & 32);
        fm.op[2].enable = b(opCount & 64);
        fm.op[3].enable = b(opCount & 128);
        opCount &= 15;

        int next = reader.readUC();
        fm.alg = (next >> 4) & 7;
        fm.fb = next & 7;

        next = reader.readUC();
        int fms2 = (next >> 5) & 7;
        fm.ams = (next >> 3) & 3;
        fm.fms = next & 7;

        next = reader.readUC();
        int ams2 = (next >> 6) & 3;
        fm.ops = (next & 32) != 0 ? 4 : 2;
        fm.opllPreset = next & 31;

        if (version >= 251) {
            fm.tremLFO = b(fms2 & 1);
            fm.fmsLFO = b(ams2 & 2);
            fm.amsLFO = b(ams2 & 1);
        } else {
            if (fms2 > fm.fms) {
                fm.fms = fms2;
                fm.fmsLFO = true;
            }
            if (ams2 > fm.ams) {
                fm.ams = ams2;
                fm.amsLFO = true;
            }
        }

        if (version >= 224) {
            next = reader.readUC();
            fm.block = next & 15;
        }

        for (int i = 0; i < opCount; i++) {
            FM.Operator op = fm.op[i];

            next = reader.readUC();
            op.ksr = (next & 128) != 0 ? 1 : 0;
            op.dt = (next >> 4) & 7;
            op.mult = next & 15;

            next = reader.readUC();
            op.sus = (next & 128) != 0 ? 1 : 0;
            op.tl = next & 127;

            next = reader.readUC();
            op.rs = (next >> 6) & 3;
            op.vib = (next & 32) != 0 ? 1 : 0;
            op.ar = next & 31;

            next = reader.readUC();
            op.am = (next & 128) != 0 ? 1 : 0;
            op.ksl = (next >> 5) & 3;
            op.dr = next & 31;

            next = reader.readUC();
            op.egt = (next & 128) != 0 ? 1 : 0;
            op.kvs = (next >> 5) & 3;
            op.d2r = next & 31;

            next = reader.readUC();
            op.sl = (next >> 4) & 15;
            op.rr = next & 15;

            next = reader.readUC();
            op.dvb = (next >> 4) & 15;
            op.ssgEnv = next & 15;

            next = reader.readUC();
            op.dam = (next >> 5) & 7;
            op.dt2 = (next >> 3) & 3;
            op.ws = next & 7;
        }

        featEnd(reader, e);
    }

    /** reads the macro list of feature "MA" (op &lt; 0) or "O1".."O4" */
    private void readMacros(SafeReader reader, int op, int version, int endOfFeat) {
        int macroHeaderLen = reader.readUS();
        if (macroHeaderLen == 0) {
            logger.log(Level.WARNING, "invalid macro header length!");
            return;
        }

        Macro target = op < 0 ? std.vol() : std.opMacros[op][0];

        while (reader.tell() < endOfFeat) {
            int endOfMacroHeader = reader.tell() + macroHeaderLen;
            int macroCode = reader.readUC();
            if (macroCode == 255) break;

            if (op < 0) {
                if (macroCode < MACRO_STD_COUNT) target = std.macros[macroCode];
                else logger.log(Level.WARNING, "invalid macro code " + macroCode);
            } else {
                if (macroCode < MACRO_OP_COUNT) target = std.opMacros[op][macroCode];
            }

            target.len = reader.readUC();
            target.loop = reader.readUC();
            target.rel = reader.readUC();
            target.mode = reader.readUC();

            int wordSize = reader.readUC();
            target.open = wordSize & (op < 0 ? 15 : 7);
            wordSize >>= 6;

            target.delay = reader.readUC();
            target.speed = reader.readUC();

            reader.seek(endOfMacroHeader);

            for (int i = 0; i < target.len; i++) {
                target.val[i] = switch (wordSize) {
                    case 0 -> reader.readUC();
                    case 1 -> reader.readC();
                    case 2 -> reader.readS();
                    default -> reader.readI();
                };
            }

            // <167 TL macro compat
            if (op >= 0 && macroCode == 6 && version < 167) {
                if ((target.open & 6) != 0) {
                    for (int j = 0; j < 2; j++) target.val[j] ^= 0x7f;
                } else {
                    for (int j = 0; j < target.len; j++) target.val[j] ^= 0x7f;
                }
            }
        }
    }

    private void readFeatureMA(SafeReader reader, int version) {
        int e = featBegin(reader);
        readMacros(reader, -1, version, e);
        if (version < 193) {
            if (type == INS_AY || type == INS_AY8930) {
                for (int j = 0; j < std.wave().len; j++) std.wave().val[j]++;
            }
        }
        featEnd(reader, e);
    }

    private void readFeatureOx(SafeReader reader, int op, int version) {
        int e = featBegin(reader);
        readMacros(reader, op, version, e);
        featEnd(reader, e);
    }

    private void readFeature64(SafeReader reader, boolean[] volIsCutoff, int version) {
        int e = featBegin(reader);

        int next = reader.readUC();
        c64.dutyIsAbs = b(next & 128);
        c64.initFilter = b(next & 64);
        volIsCutoff[0] = b(next & 32);
        c64.toFilter = b(next & 16);
        c64.noiseOn = b(next & 8);
        c64.pulseOn = b(next & 4);
        c64.sawOn = b(next & 2);
        c64.triOn = b(next & 1);

        next = reader.readUC();
        c64.oscSync = (next & 128) != 0 ? 1 : 0;
        c64.ringMod = (next & 64) != 0 ? 1 : 0;
        c64.noTest = b(next & 32);
        c64.filterIsAbs = b(next & 16);
        c64.ch3off = b(next & 8);
        c64.bp = b(next & 4);
        c64.hp = b(next & 2);
        c64.lp = b(next & 1);

        next = reader.readUC();
        c64.a = (next >> 4) & 15;
        c64.d = next & 15;

        next = reader.readUC();
        c64.s = (next >> 4) & 15;
        c64.r = next & 15;

        c64.duty = reader.readS() & 4095;

        int cr = reader.readUS();
        c64.cut = cr & 4095;
        c64.res = cr >> 12;

        if (version >= 199) {
            next = reader.readUC();
            c64.res |= (next & 15) << 4;
            if (version >= 222) {
                c64.resetDuty = b(next & 0x10);
            }
        }

        featEnd(reader, e);
    }

    private void readFeatureGB(SafeReader reader, int version) {
        int e = featBegin(reader);

        int next = reader.readUC();
        gb.envLen = (next >> 5) & 7;
        gb.envDir = (next & 16) != 0 ? 1 : 0;
        gb.envVol = next & 15;

        gb.soundLen = reader.readUC();

        next = reader.readUC();
        if (version >= 259) {
            gb.soundLenInfinite = b(next & 8);
        } else {
            if (gb.soundLen >= 64) {
                gb.soundLen = 255;
                gb.soundLenInfinite = true;
            } else {
                gb.soundLenInfinite = false;
            }
        }
        if (version >= 196) gb.doubleWave = b(next & 4);
        gb.alwaysInit = b(next & 2);
        gb.softEnv = b(next & 1);

        gb.hwSeqLen = reader.readUC();
        for (int i = 0; i < gb.hwSeqLen; i++) {
            gb.hwSeqCmd[i] = reader.readUC();
            gb.hwSeqData[i] = reader.readUS();
        }

        featEnd(reader, e);
    }

    private void readFeatureSM(SafeReader reader, int version) {
        int e = featBegin(reader);

        amiga.initSample = reader.readS();

        int next = reader.readUC();
        amiga.useWave = b(next & 4);
        amiga.useSample = b(next & 2);
        amiga.useNoteMap = b(next & 1);

        amiga.waveLen = reader.readUC();

        if (amiga.useNoteMap) {
            int noteLow = version >= 246 ? 0 : 60;
            for (int note = noteLow; note < 180; note++) {
                amiga.noteFreq[note] = reader.readS();
                if (version < 246) amiga.noteFreq[note] += 60;
                amiga.noteMap[note] = (short) reader.readS();
            }
            if (version < 152) {
                for (int note = 0; note < 180; note++) amiga.noteFreq[note] = note;
            }
        }

        featEnd(reader, e);
    }

    private void readFeatureSN(SafeReader reader, int version) {
        int e = featBegin(reader);

        int next = reader.readUC();
        snes.d = (next >> 4) & 7;
        snes.a = next & 15;

        next = reader.readUC();
        snes.s = (next >> 5) & 7;
        snes.r = next & 31;

        next = reader.readUC();
        snes.useEnv = b(next & 16);
        snes.sus = (next & 8) != 0 ? 1 : 0;
        snes.gainMode = next & 7;
        if (snes.gainMode == 1 || snes.gainMode == 2 || snes.gainMode == 3) snes.gainMode = SNES.GAIN_MODE_DIRECT;

        snes.gain = reader.readUC();

        if (version >= 131) {
            next = reader.readUC();
            snes.sus = (next >> 5) & 3;
            snes.d2 = next & 31;
        }

        featEnd(reader, e);
    }

    private void readFeatureN1(SafeReader reader, int version) {
        int e = featBegin(reader);

        n163.wave = reader.readI();
        n163.wavePos = reader.readUC();
        n163.waveLen = reader.readUC();
        n163.waveMode = reader.readUC();

        if (version >= 164) {
            n163.perChanPos = b(reader.readC());
            if (n163.perChanPos) {
                for (int i = 0; i < 8; i++) n163.wavePosCh[i] = reader.readUC();
                for (int i = 0; i < 8; i++) n163.waveLenCh[i] = reader.readUC();
            }
        }

        featEnd(reader, e);
    }

    private void readFeatureEF(SafeReader reader) {
        int e = featBegin(reader);

        int next = reader.readUC();
        esfm.noise = next & 3;

        for (int i = 0; i < 4; i++) {
            ESFM.Operator op = esfm.op[i];

            next = reader.readUC();
            op.delay = (next >> 5) & 7;
            op.outLvl = (next >> 2) & 7;
            op.right = (next >> 1) & 1;
            op.left = next & 1;

            next = reader.readUC();
            op.modIn = next & 7;
            op.fixed = (next >> 3) & 1;

            op.ct = reader.readC();
            op.dt = reader.readC();
        }

        featEnd(reader, e);
    }

    private void readFeatureS3(SafeReader reader) {
        int e = featBegin(reader);

        int next = reader.readUC();
        sid3.dutyIsAbs = b(next & 0x80);
        sid3.noiseOn = b(next & 8);
        sid3.pulseOn = b(next & 4);
        sid3.sawOn = b(next & 2);
        sid3.triOn = b(next & 1);

        sid3.a = reader.readUC();
        sid3.d = reader.readUC();
        sid3.s = reader.readUC();
        sid3.sr = reader.readUC();
        sid3.r = reader.readUC();

        sid3.mixMode = reader.readUC();

        sid3.duty = reader.readUS();

        next = reader.readUC();
        sid3.phaseMod = b(next & 0x80);
        sid3.specialWaveOn = b(next & 0x40);
        sid3.oneBitNoise = b(next & 0x20);
        sid3.separateNoisePitch = b(next & 0x10);
        sid3.doWavetable = b(next & 8);
        sid3.resetDuty = b(next & 4);
        sid3.oscSync = (next & 2) != 0 ? 1 : 0;
        sid3.ringMod = next & 1;

        sid3.phaseModSource = reader.readUC();
        sid3.ringModSource = reader.readUC();
        sid3.syncSource = reader.readUC();
        sid3.specialWave = reader.readUC();
        sid3.phaseInv = reader.readUC();
        sid3.feedback = reader.readUC();

        int numFilters = reader.readUC();
        for (int i = 0; i < numFilters; i++) {
            if (i >= 4) break;
            SID3.Filter f = sid3.filt[i];

            next = reader.readUC();
            f.enabled = b(next & 0x80);
            f.init = b(next & 0x40);
            f.absoluteCutoff = b(next & 0x20);
            f.bindCutoffToNote = b(next & 0x10);
            f.bindCutoffToNoteDir = b(next & 8);
            f.bindCutoffOnNote = b(next & 4);
            f.bindResonanceToNote = b(next & 2);
            f.bindResonanceToNoteDir = b(next & 1);

            next = reader.readUC();
            f.bindResonanceOnNote = b(next & 0x80);

            f.cutoff = reader.readUS();

            f.resonance = reader.readUC();
            f.outputVolume = reader.readUC();
            f.distortionLevel = reader.readUC();
            f.mode = reader.readUC();
            f.filterMatrix = reader.readUC();

            f.bindCutoffToNoteStrength = reader.readUC();
            f.bindCutoffToNoteCenter = reader.readUC();
            f.bindResonanceToNoteStrength = reader.readUC();
            f.bindResonanceToNoteCenter = reader.readUC();
        }

        featEnd(reader, e);
    }

    /** SL/WL (old, byte counts) and LS/LW (new, short counts) of a .fui file */
    private void readFeatureList(SafeReader reader, DivSong song, int version, String feat) {
        int e = featBegin(reader);
        boolean isSample = feat.equals("SL") || feat.equals("LS");
        boolean wide = feat.equals("LS") || feat.equals("LW");

        int count = wide ? reader.readUS() : reader.readUC();
        if (count > 32768) {
            logger.log(Level.WARNING, "invalid list count!");
            featEnd(reader, e);
            return;
        }
        int[] index = new int[count];
        int[] ptr = new int[count];
        int[] remap = new int[65536];
        for (int i = 0; i < count; i++) index[i] = wide ? reader.readUS() : reader.readUC();
        for (int i = 0; i < count; i++) ptr[i] = reader.readI();

        int lastSeek = reader.tell();

        for (int i = 0; i < count; i++) {
            reader.seek(ptr[i]);
            if (isSample) {
                if (song.sample.size() >= 32768) break;
                DivSample sample = new DivSample();
                int n = song.sample.size();
                if (sample.readSampleData(reader, version)) {
                    song.sample.add(sample);
                    remap[index[i]] = n;
                } else {
                    remap[index[i]] = 0;
                }
            } else {
                if (song.wave.size() >= 32768) break;
                DivWavetable wave = new DivWavetable();
                int n = song.wave.size();
                if (wave.readWaveData(reader, version)) {
                    song.wave.add(wave);
                    remap[index[i]] = n;
                } else {
                    remap[index[i]] = 0;
                }
            }
        }

        reader.seek(lastSeek);

        if (isSample) {
            if (amiga.initSample >= 0) amiga.initSample = remap[amiga.initSample & 0xffff];
            if (amiga.useNoteMap) {
                for (int i = 0; i < 180; i++) {
                    if (amiga.noteMap[i] >= 0) amiga.noteMap[i] = (short) remap[amiga.noteMap[i]];
                }
            }
        } else {
            if (ws.enabled) {
                if (ws.wave1 >= 0 && ws.wave1 < 32768) ws.wave1 = remap[ws.wave1];
                if ((ws.effect & 0x80) != 0) {
                    if (ws.wave2 >= 0 && ws.wave2 < 32768) ws.wave2 = remap[ws.wave2];
                }
            }
            if (n163.wave >= 0 && n163.wave < 32768) n163.wave = remap[n163.wave];
            Macro w = std.wave();
            for (int i = 0; i < w.len; i++) {
                if (w.val[i] >= 0 && w.val[i] < 32768) w.val[i] = remap[w.val[i]];
            }
        }

        featEnd(reader, e);
    }

    void convertC64SpecialMacro() {
        Macro ex3 = std.ex3();
        Macro ex4 = std.ex4();
        int maxLen = Math.max(ex3.len, ex4.len);

        if ((ex4.open & 6) != 0) return;

        for (int i = 0; i < ex4.len; i++) {
            ex4.val[i] = (ex4.val[i] & 1) != 0 ? 9 : 1;
        }

        if (ex3.len > 0 && (ex3.open & 6) == 0) {
            if (ex4.len > 0 && ex4.len < maxLen) {
                for (int i = ex4.len; i < maxLen; i++) ex4.val[i] = ex3.val[ex4.len - 1];
            } else {
                for (int i = 0; i < maxLen; i++) ex4.val[i] = 1;
            }
            for (int i = 0; i < maxLen; i++) {
                if (i >= ex3.len) {
                    ex4.val[i] |= (ex3.val[ex3.len - 1] & 3) << 1;
                } else {
                    ex4.val[i] |= (ex3.val[i] & 3) << 1;
                }
            }
        }
        ex4.len = maxLen;

        ex3.reset(MACRO_EX3, false);
    }

    void convertOldADSRLFO() {
        for (Macro m : std.macros) m.convertOldADSRLFO();
        for (int op = 0; op < 4; op++) {
            for (Macro m : std.opMacros[op]) m.convertOldADSRLFO();
        }
    }
}
