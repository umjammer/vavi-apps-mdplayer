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

import static mdplayer.lib.fur.DivInstrument.*;


/**
 * The old "INST" instrument block (DivInstrument::readInsDataOld), used by files before version 127.
 * <p>
 * Macro fields are unsigned char in furnace, so values read as int are truncated with {@code & 0xff}.
 */
final class InstrumentOldReader {

    private InstrumentOldReader() {}

    private static boolean b(int v) {
        return v != 0;
    }

    private static int uc(int v) {
        return v & 0xff;
    }

    private static void readVals(SafeReader reader, Macro m) {
        for (int i = 0; i < m.len; i++) m.val[i] = reader.readI();
    }

    private static void readValsUC(SafeReader reader, Macro m) {
        for (int i = 0; i < m.len; i++) m.val[i] = reader.readUC();
    }

    static boolean read(DivInstrument ins, SafeReader reader, int version) {
        STD std = ins.std;
        FM fm = ins.fm;
        boolean volIsCutoff;
        reader.readI(); // length. ignored.

        reader.readS(); // format version. ignored.
        ins.type = reader.readUC();
        reader.readC();
        ins.name = reader.readString();

        // FM
        fm.alg = reader.readUC();
        fm.fb = reader.readUC();
        fm.fms = reader.readUC();
        fm.ams = reader.readUC();
        fm.ops = reader.readUC();
        if (version >= 60) {
            fm.opllPreset = reader.readUC();
        } else {
            reader.readC();
        }
        reader.readC();
        reader.readC();

        for (int j = 0; j < 4; j++) {
            FM.Operator op = fm.op[j];
            op.am = reader.readUC();
            op.ar = reader.readUC();
            op.dr = reader.readUC();
            op.mult = reader.readUC();
            op.rr = reader.readUC();
            op.sl = reader.readUC();
            op.tl = reader.readUC();
            op.dt2 = reader.readUC();
            op.rs = reader.readUC();
            op.dt = reader.readUC();
            op.d2r = reader.readUC();
            op.ssgEnv = reader.readUC();

            op.dam = reader.readUC();
            op.dvb = reader.readUC();
            op.egt = reader.readUC();
            op.ksl = reader.readUC();
            op.sus = reader.readUC();
            op.vib = reader.readUC();
            op.ws = reader.readUC();
            op.ksr = reader.readUC();

            if (version >= 114) {
                op.enable = b(reader.readC());
            } else {
                reader.readC();
            }

            if (version >= 115) {
                op.kvs = reader.readUC();
            } else {
                op.kvs = 2;
                reader.readC();
            }

            for (int k = 0; k < 10; k++) reader.readC();
        }

        // GB
        GB gb = ins.gb;
        gb.envVol = reader.readUC();
        gb.envDir = reader.readUC();
        gb.envLen = reader.readUC();
        gb.soundLen = reader.readUC();
        if (gb.soundLen >= 64) {
            gb.soundLen = 255;
            gb.soundLenInfinite = true;
        } else {
            gb.soundLenInfinite = false;
        }

        // C64
        C64 c64 = ins.c64;
        c64.triOn = b(reader.readC());
        c64.sawOn = b(reader.readC());
        c64.pulseOn = b(reader.readC());
        c64.noiseOn = b(reader.readC());
        c64.a = reader.readUC();
        c64.d = reader.readUC();
        c64.s = reader.readUC();
        c64.r = reader.readUC();
        c64.duty = reader.readUS();
        c64.ringMod = reader.readUC();
        c64.oscSync = reader.readUC();
        c64.toFilter = b(reader.readC());
        c64.initFilter = b(reader.readC());
        volIsCutoff = b(reader.readC());
        c64.res = reader.readUC();
        c64.lp = b(reader.readC());
        c64.bp = b(reader.readC());
        c64.hp = b(reader.readC());
        c64.ch3off = b(reader.readC());
        c64.cut = reader.readUS();
        c64.dutyIsAbs = b(reader.readC());
        c64.filterIsAbs = b(reader.readC());

        // Amiga
        Amiga amiga = ins.amiga;
        amiga.initSample = reader.readS();
        if (version >= 82) {
            amiga.useWave = b(reader.readC());
            amiga.waveLen = reader.readUC();
        } else {
            reader.readC();
            reader.readC();
        }
        for (int k = 0; k < 12; k++) reader.readC();

        // standard
        int first = version >= 17 ? 8 : 4;
        for (int i = 0; i < first; i++) std.macros[i].len = uc(reader.readI());
        for (int i = 0; i < first; i++) std.macros[i].loop = uc(reader.readI());
        std.arp().mode = reader.readUC();
        int oldVolHeight = reader.readC();
        int oldDutyHeight = reader.readC();
        reader.readC(); // oldWaveHeight
        for (int i = 0; i < 4; i++) readVals(reader, std.macros[i]);
        if (version < 31) {
            if (std.arp().mode == 0) for (int j = 0; j < std.arp().len; j++) std.arp().val[j] -= 12;
        }
        if (ins.type == INS_C64 && version < 87) {
            if (volIsCutoff && !c64.filterIsAbs) for (int j = 0; j < std.vol().len; j++) std.vol().val[j] -= 18;
            if (!c64.dutyIsAbs) for (int j = 0; j < std.duty().len; j++) std.duty().val[j] -= 12;
        }
        if (version < 193) {
            if (ins.type == INS_AY || ins.type == INS_AY8930) {
                for (int j = 0; j < std.wave().len; j++) std.wave().val[j]++;
            }
        }
        if (version >= 17) {
            for (int i = 4; i < 8; i++) readVals(reader, std.macros[i]);
        } else {
            if (ins.type == INS_STD) {
                if (oldVolHeight == 31) ins.type = INS_PCE;
                if (oldDutyHeight == 31) ins.type = INS_AY;
            }
        }

        // FM macros
        if (version >= 29) {
            for (int i = 8; i < 12; i++) std.macros[i].len = uc(reader.readI());
            for (int i = 8; i < 12; i++) std.macros[i].loop = uc(reader.readI());
            for (int i = 0; i < 12; i++) std.macros[i].open = reader.readUC();
            for (int i = 8; i < 12; i++) readVals(reader, std.macros[i]);

            for (int i = 0; i < 4; i++) {
                Macro[] op = std.opMacros[i];
                for (int j = 0; j < 12; j++) op[j].len = uc(reader.readI());
                for (int j = 0; j < 12; j++) op[j].loop = uc(reader.readI());
                for (int j = 0; j < 12; j++) op[j].open = reader.readUC();
            }
            // FM macro low 8 bits
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 12; j++) readValsUC(reader, std.opMacros[i][j]);
            }
        }

        // release points
        if (version >= 44) {
            for (int i = 0; i < 12; i++) std.macros[i].rel = uc(reader.readI());
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 12; j++) std.opMacros[i][j].rel = uc(reader.readI());
            }
        }

        // extended op macros
        if (version >= 61) {
            for (int i = 0; i < 4; i++) {
                Macro[] op = std.opMacros[i];
                for (int j = 12; j < 20; j++) op[j].len = uc(reader.readI());
                for (int j = 12; j < 20; j++) op[j].loop = uc(reader.readI());
                for (int j = 12; j < 20; j++) op[j].rel = uc(reader.readI());
                for (int j = 12; j < 20; j++) op[j].open = reader.readUC();
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 12; j < 20; j++) readValsUC(reader, std.opMacros[i][j]);
            }
        }

        // OPL drum data
        if (version >= 63) {
            fm.fixedDrums = b(reader.readC());
            reader.readC();
            fm.kickFreq = reader.readUS();
            fm.snareHatFreq = reader.readUS();
            fm.tomTopFreq = reader.readUS();
        }

        if (version < 63 && ins.type == INS_PCE) {
            std.duty().len = 0;
            std.duty().loop = 255;
            std.duty().rel = 255;
        }

        if (version < 70 && ins.type == INS_OPLL) {
            std.wave().len = 0;
            std.wave().loop = 255;
            std.wave().rel = 255;
        }

        // sample map
        if (version >= 67) {
            amiga.useNoteMap = b(reader.readC());
            if (amiga.useNoteMap) {
                for (int note = 60; note < 180; note++) amiga.noteFreq[note] = reader.readI();
                for (int note = 60; note < 180; note++) amiga.noteMap[note] = (short) reader.readS();
                if (version < 152) {
                    for (int note = 0; note < 180; note++) amiga.noteFreq[note] = note;
                }
            }
        }

        // N163
        if (version >= 73) {
            ins.n163.wave = reader.readI();
            ins.n163.wavePos = reader.readUC();
            ins.n163.waveLen = reader.readUC();
            ins.n163.waveMode = reader.readUC();
            reader.readC();
        }

        if (version >= 76) {
            for (int i = 12; i < 20; i++) std.macros[i].len = uc(reader.readI());
            for (int i = 12; i < 20; i++) std.macros[i].loop = uc(reader.readI());
            for (int i = 12; i < 20; i++) std.macros[i].rel = uc(reader.readI());
            for (int i = 12; i < 20; i++) std.macros[i].open = reader.readUC();
            for (int i = 12; i < 20; i++) readVals(reader, std.macros[i]);

            // FDS
            ins.fds.modSpeed = reader.readI();
            ins.fds.modDepth = reader.readI();
            ins.fds.initModTableWithFirstWave = b(reader.readC());
            reader.readC();
            reader.readC();
            reader.readC();
            reader.read(ins.fds.modTable, 0, 32);
        }

        // OPZ
        if (version >= 77) {
            int fms2 = reader.readUC();
            int ams2 = reader.readUC();
            if (fms2 > fm.fms) {
                fm.fms = fms2;
                fm.fmsLFO = true;
            }
            if (ams2 > fm.ams) {
                fm.ams = ams2;
                fm.amsLFO = true;
            }
        }

        // wave synth
        if (version >= 79) {
            WaveSynth ws = ins.ws;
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
        }

        // other macro modes (all but arp)
        if (version >= 84) {
            for (int i = 0; i < 20; i++) {
                if (i == MACRO_ARP) continue;
                std.macros[i].mode = reader.readUC();
            }
        }

        if (version >= 89) {
            c64.noTest = b(reader.readC());
        }

        // MultiPCM
        if (version >= 93) {
            MultiPCM m = ins.multipcm;
            m.ar = reader.readUC();
            m.d1r = reader.readUC();
            m.dl = reader.readUC();
            m.d2r = reader.readUC();
            m.rr = reader.readUC();
            m.rc = reader.readUC();
            m.lfo = reader.readUC();
            m.vib = reader.readUC();
            m.am = reader.readUC();
            for (int k = 0; k < 23; k++) reader.readC();
        }

        // Sound Unit
        if (version >= 104) {
            amiga.useSample = b(reader.readC());
            ins.su.switchRoles = b(reader.readC());
        }

        // GB hardware sequence
        if (version >= 105) {
            gb.hwSeqLen = reader.readUC();
            for (int i = 0; i < gb.hwSeqLen; i++) {
                gb.hwSeqCmd[i] = reader.readUC();
                gb.hwSeqData[i] = reader.readUS();
            }
        }

        if (version >= 106) {
            gb.softEnv = b(reader.readC());
            gb.alwaysInit = b(reader.readC());
        }

        // ES5506
        if (version >= 107) {
            ES5506 es = ins.es5506;
            es.filterMode = reader.readUC();
            es.k1 = reader.readUS();
            es.k2 = reader.readUS();
            es.ecount = reader.readUS();
            es.lVRamp = reader.readC();
            es.rVRamp = reader.readC();
            es.k1Ramp = reader.readC();
            es.k2Ramp = reader.readC();
            es.k1Slow = b(reader.readC());
            es.k2Slow = b(reader.readC());
        }

        // SNES
        if (version >= 109) {
            SNES snes = ins.snes;
            snes.useEnv = b(reader.readC());
            if (version < 118) {
                reader.readC();
                reader.readC();
            } else {
                snes.gainMode = reader.readUC();
                snes.gain = reader.readUC();
            }
            snes.a = reader.readUC();
            snes.d = reader.readUC();
            snes.s = reader.readUC();
            snes.sus = (snes.s & 8) != 0 ? 1 : 0;
            snes.s &= 7;
            snes.r = reader.readUC();
        }

        // macro speed/delay
        if (version >= 111) {
            for (int i = 0; i < 20; i++) std.macros[i].speed = reader.readUC();
            for (int i = 0; i < 20; i++) std.macros[i].delay = reader.readUC();
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 20; j++) std.opMacros[i][j].speed = reader.readUC();
                for (int j = 0; j < 20; j++) std.opMacros[i][j].delay = reader.readUC();
            }
        }

        // old arp macro format
        if (version < 112) {
            Macro arp = std.arp();
            if (arp.mode != 0) {
                arp.mode = 0;
                for (int i = 0; i < arp.len; i++) arp.val[i] ^= 0x40000000;
                if ((arp.loop >= arp.len || (arp.rel > arp.loop && arp.rel < arp.len)) && arp.len < 255) {
                    arp.val[arp.len++] = 0;
                }
            }
        }

        // <167 TL macro compat
        if (version < 167) {
            for (int i = 0; i < 4; i++) {
                Macro tl = std.op(i, MACRO_OP_TL);
                if ((tl.open & 6) != 0) {
                    for (int j = 0; j < 2; j++) tl.val[j] ^= 0x7f;
                } else {
                    for (int j = 0; j < tl.len; j++) tl.val[j] ^= 0x7f;
                }
            }
        }

        // <187 C64 cutoff macro compatibility
        if (ins.type == INS_C64 && volIsCutoff && version < 187) {
            std.alg().copyFrom(std.vol());
            std.alg().macroType = MACRO_ALG;
            std.vol().reset(MACRO_VOL, true);
            if (!c64.filterIsAbs) {
                for (int i = 0; i < std.alg().len; i++) std.alg().val[i] = -std.alg().val[i];
            }
        }
        if (ins.type == INS_C64 && version < 187) {
            ins.convertC64SpecialMacro();
        }
        if (version < 245) {
            ins.convertOldADSRLFO();
        }
        if (version < 250) {
            if (ins.type == INS_OPM || ins.type == INS_OPZ) {
                for (int i = 0; i < 4; i++) fm.op[i].ksr = 0;
            }
        }
        return true;
    }
}
