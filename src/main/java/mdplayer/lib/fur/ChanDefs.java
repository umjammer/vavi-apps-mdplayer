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

import java.util.EnumMap;
import java.util.Map;


/**
 * The channel definitions of the systems: name, short name and type (generated from the
 * DivChanDefFunc parts of sysDef.cpp registerSystems(), the lambda ones written out by hand).
 */
public final class ChanDefs {

    private ChanDefs() {}

    /** DivChanTypes */
    public enum Type { FM, PULSE, NOISE, WAVE, PCM, OP, TIMER }

    /** a channel's definition */
    public record Def(String name, String shortName, Type type) {}

    @FunctionalInterface
    private interface Func {
        Def get(int ch);
    }

    private static final Map<DivSystem, Func> defs = new EnumMap<>(DivSystem.class);

    private static Func list(Def... list) {
        return ch -> ch < list.length ? list[ch] : new Def("Channel %d".formatted(ch + 1), "%d".formatted(ch + 1), Type.PULSE);
    }

    private static Func simple(Type type) {
        return ch -> new Def("Channel %d".formatted(ch + 1), "CH%d".formatted(ch + 1), type);
    }

    private static Func stock(Type type) {
        return ch -> new Def("Channel %d".formatted(ch + 1), "%d".formatted(ch + 1), type);
    }

    private static Func fm(Type type) {
        return ch -> new Def("FM %d".formatted(ch + 1), "F%d".formatted(ch + 1), type);
    }

    private static Def d(String name, String shortName, Type type) {
        return new Def(name, shortName, type);
    }

    /** @return the definition of channel ch of a system, never null */
    public static Def get(DivSystem system, int ch) {
        Func f = defs.get(system);
        if (f == null) {
            DivSysDef sd = DivSysDef.get(system);
            return new Def("Channel %d".formatted(ch + 1), "%d".formatted(ch + 1), sd != null && sd.isFM ? Type.FM : Type.PULSE);
        }
        return f.get(ch);
    }

    static {
        defs.put(DivSystem.SMS, list(
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.GB, list(
                d("Pulse 1", "S1", Type.PULSE),
                d("Pulse 2", "S2", Type.PULSE),
                d("Wavetable", "WA", Type.WAVE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.PCE, simple(Type.WAVE));
        defs.put(DivSystem.NES, list(
                d("Pulse 1", "S1", Type.PULSE),
                d("Pulse 2", "S2", Type.PULSE),
                d("Triangle", "TR", Type.WAVE),
                d("Noise", "NO", Type.NOISE),
                d("DPCM", "DMC", Type.PCM)));
        defs.put(DivSystem.C64_6581, simple(Type.NOISE));
        defs.put(DivSystem.C64_8580, simple(Type.NOISE));
        defs.put(DivSystem.AY8910, list(
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE)));
        defs.put(DivSystem.AMIGA, simple(Type.PCM));
        defs.put(DivSystem.YM2151, fm(Type.FM));
        defs.put(DivSystem.YM2612, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM)));
        defs.put(DivSystem.TIA, simple(Type.WAVE));
        defs.put(DivSystem.SAA1099, list(
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("PSG 4", "S4", Type.PULSE),
                d("PSG 5", "S5", Type.PULSE),
                d("PSG 6", "S6", Type.PULSE)));
        defs.put(DivSystem.SAA1099_NEW, list(
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("Timer 1", "T1", Type.TIMER),
                d("PSG 4", "S4", Type.PULSE),
                d("PSG 5", "S5", Type.PULSE),
                d("PSG 6", "S6", Type.PULSE),
                d("Timer 2", "T2", Type.TIMER)));
        defs.put(DivSystem.AY8930, list(
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE)));
        defs.put(DivSystem.VIC20, list(
                d("Low", "LO", Type.PULSE),
                d("Mid", "MID", Type.PULSE),
                d("High", "HI", Type.PULSE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.PET, list(
                d("Wave", "PET", Type.PULSE)));
        defs.put(DivSystem.SNES, simple(Type.PCM));
        defs.put(DivSystem.VRC6, list(
                d("VRC6 1", "V1", Type.PULSE),
                d("VRC6 2", "V2", Type.PULSE),
                d("VRC6 Saw", "VS", Type.WAVE)));
        defs.put(DivSystem.OPLL, fm(Type.FM));
        defs.put(DivSystem.FDS, list(
                d("FDS", "FDS", Type.WAVE)));
        defs.put(DivSystem.MMC5, list(
                d("Pulse 1", "S1", Type.PULSE),
                d("Pulse 2", "S2", Type.PULSE),
                d("PCM", "PCM", Type.PCM)));
        defs.put(DivSystem.N163, simple(Type.WAVE));
        defs.put(DivSystem.YM2203, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE)));
        defs.put(DivSystem.YM2203_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE)));
        defs.put(DivSystem.YM2203_CSM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("CSM Timer", "CSM", Type.TIMER),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE)));
        defs.put(DivSystem.YM2608, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Kick", "BD", Type.NOISE),
                d("Snare", "SD", Type.NOISE),
                d("Top", "TP", Type.NOISE),
                d("HiHat", "HH", Type.NOISE),
                d("Tom", "TM", Type.NOISE),
                d("Rim", "RM", Type.NOISE),
                d("ADPCM", "P", Type.PCM)));
        defs.put(DivSystem.YM2608_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Kick", "BD", Type.NOISE),
                d("Snare", "SD", Type.NOISE),
                d("Top", "TP", Type.NOISE),
                d("HiHat", "HH", Type.NOISE),
                d("Tom", "TM", Type.NOISE),
                d("Rim", "RM", Type.NOISE),
                d("ADPCM", "P", Type.PCM)));
        defs.put(DivSystem.YM2608_CSM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("CSM Timer", "CSM", Type.TIMER),
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Kick", "BD", Type.NOISE),
                d("Snare", "SD", Type.NOISE),
                d("Top", "TP", Type.NOISE),
                d("HiHat", "HH", Type.NOISE),
                d("Tom", "TM", Type.NOISE),
                d("Rim", "RM", Type.NOISE),
                d("ADPCM", "P", Type.PCM)));
        defs.put(DivSystem.OPL, fm(Type.FM));
        defs.put(DivSystem.OPL2, fm(Type.FM));
        defs.put(DivSystem.MULTIPCM, stock(Type.PCM));
        defs.put(DivSystem.PCSPKR, list(
                d("Square", "SQ", Type.PULSE)));
        defs.put(DivSystem.PONG, list(
                d("Square", "SQ", Type.PULSE)));
        defs.put(DivSystem.POKEY, simple(Type.WAVE));
        defs.put(DivSystem.RF5C68, simple(Type.PCM));
        defs.put(DivSystem.SWAN, list(
                d("Wave", "CH1", Type.WAVE),
                d("Wave/PCM", "CH2", Type.PCM),
                d("Wave/Sweep", "CH3", Type.WAVE),
                d("Wave/Noise", "CH4", Type.NOISE)));
        defs.put(DivSystem.OPZ, fm(Type.FM));
        defs.put(DivSystem.POKEMINI, list(
                d("Pulse", "P", Type.PULSE)));
        defs.put(DivSystem.SEGAPCM, stock(Type.PCM));
        defs.put(DivSystem.VRC7, fm(Type.FM));
        defs.put(DivSystem.YM2610B, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.SFX_BEEPER, simple(Type.WAVE));
        defs.put(DivSystem.YM2612_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM)));
        defs.put(DivSystem.YM2612_CSM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("CSM Timer", "CSM", Type.TIMER)));
        defs.put(DivSystem.SCC, simple(Type.WAVE));
        defs.put(DivSystem.YM2610_FULL, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.YM2610_FULL_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2 OP1", "O1", Type.OP),
                d("FM 2 OP2", "O2", Type.OP),
                d("FM 2 OP3", "O3", Type.OP),
                d("FM 2 OP4", "O4", Type.OP),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.YM2610_CSM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2 OP1", "O1", Type.OP),
                d("FM 2 OP2", "O2", Type.OP),
                d("FM 2 OP3", "O3", Type.OP),
                d("FM 2 OP4", "O4", Type.OP),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("CSM Timer", "CSM", Type.TIMER),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.LYNX, simple(Type.WAVE));
        defs.put(DivSystem.YM2610B_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.YM2610B_CSM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6", "F6", Type.FM),
                d("CSM Timer", "CSM", Type.TIMER),
                d("PSG 1", "S1", Type.PULSE),
                d("PSG 2", "S2", Type.PULSE),
                d("PSG 3", "S3", Type.PULSE),
                d("ADPCM-A 1", "P1", Type.PCM),
                d("ADPCM-A 2", "P2", Type.PCM),
                d("ADPCM-A 3", "P3", Type.PCM),
                d("ADPCM-A 4", "P4", Type.PCM),
                d("ADPCM-A 5", "P5", Type.PCM),
                d("ADPCM-A 6", "P6", Type.PCM),
                d("ADPCM-B", "B", Type.PCM)));
        defs.put(DivSystem.X1_010, stock(Type.WAVE));
        defs.put(DivSystem.BUBSYS_WSG, simple(Type.WAVE));
        defs.put(DivSystem.ES5506, stock(Type.PCM));
        defs.put(DivSystem.SCC_PLUS, simple(Type.WAVE));
        defs.put(DivSystem.SOUND_UNIT, simple(Type.NOISE));
        defs.put(DivSystem.MSM6295, simple(Type.PCM));
        defs.put(DivSystem.MSM6258, list(
                ));
        defs.put(DivSystem.NAMCO, simple(Type.WAVE));
        defs.put(DivSystem.NAMCO_15XX, simple(Type.WAVE));
        defs.put(DivSystem.NAMCO_CUS30, simple(Type.WAVE));
        defs.put(DivSystem.MSM5232, simple(Type.PULSE));
        defs.put(DivSystem.YM2612_DUALPCM, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3", "F3", Type.FM),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6/PCM 1", "P1", Type.PCM),
                d("PCM 2", "P2", Type.PCM)));
        defs.put(DivSystem.YM2612_DUALPCM_EXT, list(
                d("FM 1", "F1", Type.FM),
                d("FM 2", "F2", Type.FM),
                d("FM 3 OP1", "O1", Type.OP),
                d("FM 3 OP2", "O2", Type.OP),
                d("FM 3 OP3", "O3", Type.OP),
                d("FM 3 OP4", "O4", Type.OP),
                d("FM 4", "F4", Type.FM),
                d("FM 5", "F5", Type.FM),
                d("FM 6/PCM 1", "P1", Type.PCM),
                d("PCM 2", "P2", Type.PCM),
                d("CSM Timer", "CSM", Type.TIMER)));
        defs.put(DivSystem.T6W28, list(
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.PCM_DAC, stock(Type.PCM));
        defs.put(DivSystem.K007232, simple(Type.PCM));
        defs.put(DivSystem.GA20, simple(Type.PCM));
        defs.put(DivSystem.SUPERVISION, list(
                d("Pulse 1", "S1", Type.PULSE),
                d("Pulse 2", "S2", Type.PULSE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.UPD1771C, list(
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE),
                d("Noise", "NO", Type.NOISE)));
        defs.put(DivSystem.SM8521, list(
                d("Channel 1", "CH1", Type.WAVE),
                d("Channel 2", "CH2", Type.WAVE),
                d("Noise", "NS", Type.NOISE)));
        defs.put(DivSystem.PV1000, list(
                d("Square 1", "S1", Type.PULSE),
                d("Square 2", "S2", Type.PULSE),
                d("Square 3", "S3", Type.PULSE)));
        defs.put(DivSystem.SFX_BEEPER_QUADTONE, list(
                d("Channel 1", "CH1", Type.PULSE),
                d("Channel 2", "CH2", Type.PULSE),
                d("Channel 3", "CH3", Type.PULSE),
                d("Channel 4", "CH4", Type.PULSE)));
        defs.put(DivSystem.K053260, simple(Type.PCM));
        defs.put(DivSystem.TED, simple(Type.PULSE));
        defs.put(DivSystem.C140, stock(Type.PCM));
        defs.put(DivSystem.C219, stock(Type.PCM));
        defs.put(DivSystem.POWERNOISE, list(
                d("Noise 1", "N1", Type.NOISE),
                d("Noise 2", "N2", Type.NOISE),
                d("Noise 3", "N3", Type.NOISE),
                d("Slope", "SL", Type.WAVE)));
        defs.put(DivSystem.DAVE, list(
                d("Channel 1", "CH1", Type.WAVE),
                d("Channel 2", "CH2", Type.WAVE),
                d("Channel 3", "CH3", Type.WAVE),
                d("Noise", "NO", Type.NOISE),
                d("DAC Left", "L", Type.PCM),
                d("DAC Right", "R", Type.PCM)));
        defs.put(DivSystem.GBA_DMA, list(
                d("PCM 1", "P1", Type.PCM),
                d("PCM 2", "P2", Type.PCM)));
        defs.put(DivSystem.GBA_MINMOD, stock(Type.PCM));
        defs.put(DivSystem.NDS, list(
                d("Channel 1", "1", Type.PCM),
                d("Channel 2", "2", Type.PCM),
                d("Channel 3", "3", Type.PCM),
                d("Channel 4", "4", Type.PCM),
                d("Channel 5", "5", Type.PCM),
                d("Channel 6", "6", Type.PCM),
                d("Channel 7", "7", Type.PCM),
                d("Channel 8", "8", Type.PCM),
                d("Channel 9", "9", Type.PULSE),
                d("Channel 10", "10", Type.PULSE),
                d("Channel 11", "11", Type.PULSE),
                d("Channel 12", "12", Type.PULSE),
                d("Channel 13", "13", Type.PULSE),
                d("Channel 14", "14", Type.PULSE),
                d("Channel 15", "15", Type.NOISE),
                d("Channel 16", "16", Type.NOISE)));
        defs.put(DivSystem._5E01, list(
                d("Pulse 1", "S1", Type.PULSE),
                d("Pulse 2", "S2", Type.PULSE),
                d("Wave", "WA", Type.WAVE),
                d("Noise", "NO", Type.NOISE),
                d("DPCM", "DMC", Type.PCM)));
        defs.put(DivSystem.BIFURCATOR, simple(Type.NOISE));
        defs.put(DivSystem.SID2, simple(Type.NOISE));
        defs.put(DivSystem.NAMCO_POLEPOS, simple(Type.WAVE));
        defs.put(DivSystem.KLATTSCH, simple(Type.NOISE));
        defs.put(DivSystem.DUMMY, stock(Type.NOISE));
        // the lambda ones
        defs.put(DivSystem.OPL3, ch -> d("FM %d".formatted(ch + 1), "F%d".formatted(ch + 1), Type.FM));
        defs.put(DivSystem.ESFM, fm(Type.FM));
        defs.put(DivSystem.VBOY, ch -> ch == 5 ? d("Noise", "NO", Type.NOISE) : d("Channel %d".formatted(ch + 1), "CH%d".formatted(ch + 1), Type.WAVE));
        defs.put(DivSystem.OPL_DRUMS, ch -> opDrums(ch, 6));
        defs.put(DivSystem.OPL2_DRUMS, ch -> opDrums(ch, 6));
        defs.put(DivSystem.OPLL_DRUMS, ch -> opDrums(ch, 6));
        defs.put(DivSystem.OPL3_DRUMS, ch -> opDrums(ch, 15));
        defs.put(DivSystem.Y8950, ch -> ch == 9 ? d("ADPCM", "P", Type.PCM) : d("FM %d".formatted(ch + 1), "F%d".formatted(ch + 1), Type.FM));
        defs.put(DivSystem.Y8950_DRUMS, ch -> ch == 11 ? d("ADPCM", "P", Type.PCM) : opDrums(ch, 6));
        defs.put(DivSystem.QSOUND, ch -> ch < 16 ? d("PCM %d".formatted(ch + 1), "%d".formatted(ch + 1), Type.PCM) : d("ADPCM %d".formatted(ch - 15), "A%d".formatted(ch - 15), Type.PCM));
        defs.put(DivSystem.VERA, ch -> ch < 16 ? d("Channel %d".formatted(ch + 1), "%d".formatted(ch + 1), Type.PULSE) : d("PCM", "P", Type.PCM));
        defs.put(DivSystem.OPL4, ch -> ch < 18 ? d("FM %d".formatted(ch + 1), "F%d".formatted(ch + 1), Type.FM) : d("PCM %d".formatted(ch - 17), "P%d".formatted(ch - 17), Type.PCM));
        defs.put(DivSystem.OPL4_DRUMS, ch -> ch < 20 ? opDrums(ch, 15) : d("PCM %d".formatted(ch - 19), "P%d".formatted(ch - 19), Type.PCM));
        defs.put(DivSystem.YMZ280B, stock(Type.PCM));
        defs.put(DivSystem.YMU759, ch -> ch == 16 ? d("PCM", "PCM", Type.PCM) : d("Channel %d".formatted(ch + 1), "%d".formatted(ch + 1), Type.FM));
        defs.put(DivSystem.SID3, ch -> ch == 6 ? d("Wave", "WA", Type.WAVE) : d("Channel %d".formatted(ch + 1), "CH%d".formatted(ch + 1), Type.NOISE));
        defs.put(DivSystem.C64_PCM, ch -> ch == 3 ? d("PCM", "P", Type.PCM) : d("Channel %d".formatted(ch + 1), "CH%d".formatted(ch + 1), Type.NOISE));
    }

    private static final String[] DRUMS = {"Kick", "Snare", "Tom", "Top", "HiHat"};
    private static final String[] DRUMS_SHORT = {"BD", "SD", "TM", "TP", "HH"};

    /** FM channels, then five drums from {@code first} */
    private static Def opDrums(int ch, int first) {
        if (ch >= first && ch < first + 5) return d(DRUMS[ch - first], DRUMS_SHORT[ch - first], Type.NOISE);
        return d("FM %d".formatted(ch + 1), "F%d".formatted(ch + 1), Type.FM);
    }
}
