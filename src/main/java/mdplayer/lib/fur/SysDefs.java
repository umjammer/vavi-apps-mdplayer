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

import static mdplayer.lib.fur.DivSysDef.*;


/**
 * The system definitions of furnace (generated from sysDef.cpp registerSystems(), do not edit by hand).
 * <p>
 * Channel definitions are not carried over, the player doesn't need them.
 */
@SuppressWarnings("all")
final class SysDefs {

    private SysDefs() {}

    private static EffectHandlerMap ayPostEffectHandlerMap;
    private static EffectHandlerMap ay8930PostEffectHandlerMap;
    private static EffectHandlerMap fmEffectHandlerMap;
    private static EffectHandlerMap fmExtChEffectHandlerMap;
    private static EffectHandlerMap fmOPN2EffectHandlerMap;
    private static EffectHandlerMap fmOPLDrumsEffectHandlerMap;
    private static EffectHandlerMap fmOPNPostEffectHandlerMap;
    private static EffectHandlerMap fmOPNTestPostEffectHandlerMap;
    private static EffectHandlerMap fmOPMPostEffectHandlerMap;
    private static EffectHandlerMap fmOPMTestPostEffectHandlerMap;
    private static EffectHandlerMap fmOPZPostEffectHandlerMap;
    private static EffectHandlerMap fmOPN2PostEffectHandlerMap;
    private static EffectHandlerMap fmOPNAPostEffectHandlerMap;
    private static EffectHandlerMap fmOPLLPostEffectHandlerMap;
    private static EffectHandlerMap fmOPLPostEffectHandlerMap;
    private static EffectHandlerMap fmOPL4PostEffectHandlerMap;
    private static EffectHandlerMap multiPCMPostEffectHandlerMap;
    private static EffectHandlerMap c64PostEffectHandlerMap;
    private static EffectHandlerMap waveOnlyEffectHandlerMap;
    private static EffectHandlerMap SCCPostEffectHandlerMap;
    private static EffectHandlerMap segaPCMPostEffectHandlerMap;
    private static EffectHandlerMap fmESFMPostEffectHandlerMap;
    private static EffectHandlerMap SID2PostEffectHandlerMap;
    private static EffectHandlerMap SID3PostEffectHandlerMap;
    private static EffectHandlerMap qSoundEffectHandlerMap;
    private static EffectHandlerMap es5506PreEffectHandlerMap;
    private static EffectHandlerMap es5506PostEffectHandlerMap;
    private static EffectHandlerMap suEffectHandlerMap;
    private static EffectHandlerMap namcoEffectHandlerMap;
    private static EffectHandlerMap namcoC30EffectHandlerMap;
    private static EffectHandlerMap lynxEffectHandlerMap;
    private static EffectHandler c64FineDutyHandler;
    private static EffectHandler c64FineCutoffHandler;
    private static EffectHandler SID2FineDutyHandler;
    private static EffectHandler SID2FineCutoffHandler;
    private static EffectHandler SID3FineDutyHandler;
    private static EffectHandler SID3FineCutoffHandler1;
    private static EffectHandler SID3FineCutoffHandler2;
    private static EffectHandler SID3FineCutoffHandler3;
    private static EffectHandler SID3FineCutoffHandler4;
    private static EffectHandler lynxLFSRHandler;
    private static EffectHandler qSoundEchoDelayHandler;
    private static EffectHandler es5506ECountHandler;
    private static EffectHandler es5506K1Handler;
    private static EffectHandler es5506K2Handler;
    private static EffectHandler suCutoffHandler;
    private static EffectHandler[] fmOPZFixFreqHandler;
    private static EffectHandler[] fmESFMFixFreqFNumHandler;

    static void register() {
        register0();
        register1();
        register2();
        register3();
        register4();
        register5();
        register6();
        register7();
        register8();
        register9();
        register10();
        register11();
    }

    private static void register0() {
      ayPostEffectHandlerMap=map(
        e(0x20, new EffectHandler(DivCmd.STD_NOISE_MODE, "20xx: Set channel mode (bit 0: square; bit 1: noise; bit 2: envelope)")),
        e(0x21, new EffectHandler(DivCmd.STD_NOISE_FREQ, "21xx: Set noise frequency (0 to 1F)")),
        e(0x22, new EffectHandler(DivCmd.AY_ENVELOPE_SET, "22xy: Set envelope mode (x: shape, y: enable for this channel)")),
        e(0x23, new EffectHandler(DivCmd.AY_ENVELOPE_LOW, "23xx: Set envelope period low byte")),
        e(0x24, new EffectHandler(DivCmd.AY_ENVELOPE_HIGH, "24xx: Set envelope period high byte")),
        e(0x25, new EffectHandler(DivCmd.AY_ENVELOPE_SLIDE, "25xx: Envelope slide up", negEffectVal)),
        e(0x26, new EffectHandler(DivCmd.AY_ENVELOPE_SLIDE, "26xx: Envelope slide down")),
        e(0x29, new EffectHandler(DivCmd.AY_AUTO_ENVELOPE, "29xy: Set auto-envelope (x: numerator; y: denominator)")),
        e(0x2c, new EffectHandler(DivCmd.AY_AUTO_PWM, "2Cxx: Set timer period offset (bit 7: sign)")),
        e(0x2e, new EffectHandler(DivCmd.AY_IO_WRITE, "2Exx: Write to I/O port A", constVal(0), effectVal)),
        e(0x2f, new EffectHandler(DivCmd.AY_IO_WRITE, "2Fxx: Write to I/O port B", constVal(1), effectVal)));
      ay8930PostEffectHandlerMap=map(
        e(0x20, new EffectHandler(DivCmd.STD_NOISE_MODE, "20xx: Set channel mode (bit 0: square; bit 1: noise; bit 2: envelope)")),
        e(0x21, new EffectHandler(DivCmd.STD_NOISE_FREQ, "21xx: Set noise frequency (0 to FF)")),
        e(0x22, new EffectHandler(DivCmd.AY_ENVELOPE_SET, "22xy: Set envelope mode (x: shape, y: enable for this channel)")),
        e(0x23, new EffectHandler(DivCmd.AY_ENVELOPE_LOW, "23xx: Set envelope period low byte")),
        e(0x24, new EffectHandler(DivCmd.AY_ENVELOPE_HIGH, "24xx: Set envelope period high byte")),
        e(0x25, new EffectHandler(DivCmd.AY_ENVELOPE_SLIDE, "25xx: Envelope slide up", negEffectVal)),
        e(0x26, new EffectHandler(DivCmd.AY_ENVELOPE_SLIDE, "26xx: Envelope slide down")),
        e(0x29, new EffectHandler(DivCmd.AY_AUTO_ENVELOPE, "29xy: Set auto-envelope (x: numerator; y: denominator)")),
        e(0x2e, new EffectHandler(DivCmd.AY_IO_WRITE, "2Exx: Write to I/O port A", constVal(0), effectVal)),
        e(0x2f, new EffectHandler(DivCmd.AY_IO_WRITE, "2Fxx: Write to I/O port B", constVal(1), effectVal)),
        e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle (0 to 8)",
          (c_, val) -> 0x10+(val&15))),
        e(0x27, new EffectHandler(DivCmd.AY_NOISE_MASK_AND, "27xx: Set noise AND mask")),
        e(0x28, new EffectHandler(DivCmd.AY_NOISE_MASK_OR, "28xx: Set noise OR mask")),
        e(0x2c, new EffectHandler(DivCmd.AY_AUTO_PWM, "2Cxy: Automatic noise frequency (x: mode (0: disable, 1: freq, 2: freq + OR mask); y: offset)")),
        e(0x2d, new EffectHandler(DivCmd.AY_IO_WRITE, "2Dxx: NOT TO BE EMPLOYED BY THE COMPOSER", constVal(255), effectVal)));
      fmEffectHandlerMap=map(
        e(0x30, new EffectHandler(DivCmd.FM_HARD_RESET, "30xx: Toggle hard envelope reset on new notes")));
      fmExtChEffectHandlerMap=new EffectHandlerMap(fmEffectHandlerMap);
      fmExtChEffectHandlerMap.insert(
        e(0x18, new EffectHandler(DivCmd.FM_EXTCH, "18xx: Toggle extended channel 3 mode")));
      fmOPN2EffectHandlerMap=new EffectHandlerMap(fmEffectHandlerMap);
      fmOPN2EffectHandlerMap.insert(
        e(0xdf, new EffectHandler(DivCmd.SAMPLE_DIR, "DFxx: Set sample playback direction (0: normal; 1: reverse)")));
      fmOPLDrumsEffectHandlerMap=new EffectHandlerMap(fmEffectHandlerMap);
      fmOPLDrumsEffectHandlerMap.insert(
        e(0x18, new EffectHandler(DivCmd.FM_EXTCH, "18xx: Toggle drums mode (1: enabled; 0: disabled)")));
      fmOPNPostEffectHandlerMap=map(
        e(0x11, new EffectHandler(DivCmd.FM_FB, "11xx: Set feedback (0 to 7)")),
        e(0x12, new EffectHandler(DivCmd.FM_TL, "12xx: Set level of operator 1 (0 highest, 7F lowest)", constVal(0), effectVal)),
        e(0x13, new EffectHandler(DivCmd.FM_TL, "13xx: Set level of operator 2 (0 highest, 7F lowest)", constVal(1), effectVal)),
        e(0x14, new EffectHandler(DivCmd.FM_TL, "14xx: Set level of operator 3 (0 highest, 7F lowest)", constVal(2), effectVal)),
        e(0x15, new EffectHandler(DivCmd.FM_TL, "15xx: Set level of operator 4 (0 highest, 7F lowest)", constVal(3), effectVal)),
        e(0x16, new EffectHandler(DivCmd.FM_MULT, "16xy: Set operator multiplier (x: operator from 1 to 4; y: multiplier)", effectOpValNoZero(4), effectValAnd(15))),
        e(0x19, new EffectHandler(DivCmd.FM_AR, "19xx: Set attack of all operators (0 to 1F)", constVal(-1), effectValAnd(31))),
        e(0x1a, new EffectHandler(DivCmd.FM_AR, "1Axx: Set attack of operator 1 (0 to 1F)", constVal(0), effectValAnd(31))),
        e(0x1b, new EffectHandler(DivCmd.FM_AR, "1Bxx: Set attack of operator 2 (0 to 1F)", constVal(1), effectValAnd(31))),
        e(0x1c, new EffectHandler(DivCmd.FM_AR, "1Cxx: Set attack of operator 3 (0 to 1F)", constVal(2), effectValAnd(31))),
        e(0x1d, new EffectHandler(DivCmd.FM_AR, "1Dxx: Set attack of operator 4 (0 to 1F)", constVal(3), effectValAnd(31))),
        e(0x50, new EffectHandler(DivCmd.FM_AM, "50xy: Set AM (x: operator from 1 to 4 (0 for all ops); y: AM)", effectOpVal(4), effectValAnd(1))),
        e(0x51, new EffectHandler(DivCmd.FM_SL, "51xy: Set sustain level (x: operator from 1 to 4 (0 for all ops); y: sustain)", effectOpVal(4), effectValAnd(15))),
        e(0x52, new EffectHandler(DivCmd.FM_RR, "52xy: Set release (x: operator from 1 to 4 (0 for all ops); y: release)", effectOpVal(4), effectValAnd(15))),
        e(0x53, new EffectHandler(DivCmd.FM_DT, "53xy: Set detune (x: operator from 1 to 4 (0 for all ops); y: detune where 3 is center)", effectOpVal(4), effectValAnd(7))),
        e(0x54, new EffectHandler(DivCmd.FM_RS, "54xy: Set envelope scale (x: operator from 1 to 4 (0 for all ops); y: scale from 0 to 3)", effectOpVal(4), effectValAnd(3))),
        e(0x56, new EffectHandler(DivCmd.FM_DR, "56xx: Set decay of all operators (0 to 1F)", constVal(-1), effectValAnd(31))),
        e(0x57, new EffectHandler(DivCmd.FM_DR, "57xx: Set decay of operator 1 (0 to 1F)", constVal(0), effectValAnd(31))),
        e(0x58, new EffectHandler(DivCmd.FM_DR, "58xx: Set decay of operator 2 (0 to 1F)", constVal(1), effectValAnd(31))),
        e(0x59, new EffectHandler(DivCmd.FM_DR, "59xx: Set decay of operator 3 (0 to 1F)", constVal(2), effectValAnd(31))),
        e(0x5a, new EffectHandler(DivCmd.FM_DR, "5Axx: Set decay of operator 4 (0 to 1F)", constVal(3), effectValAnd(31))),
        e(0x5b, new EffectHandler(DivCmd.FM_D2R, "5Bxx: Set decay 2 of all operators (0 to 1F)", constVal(-1), effectValAnd(31))),
        e(0x5c, new EffectHandler(DivCmd.FM_D2R, "5Cxx: Set decay 2 of operator 1 (0 to 1F)", constVal(0), effectValAnd(31))),
        e(0x5d, new EffectHandler(DivCmd.FM_D2R, "5Dxx: Set decay 2 of operator 2 (0 to 1F)", constVal(1), effectValAnd(31))),
        e(0x5e, new EffectHandler(DivCmd.FM_D2R, "5Exx: Set decay 2 of operator 3 (0 to 1F)", constVal(2), effectValAnd(31))),
        e(0x5f, new EffectHandler(DivCmd.FM_D2R, "5Fxx: Set decay 2 of operator 4 (0 to 1F)", constVal(3), effectValAnd(31))),
        e(0x60, new EffectHandler(DivCmd.FM_OPMASK, "60xx: Set operator mask (bits 0-3)")),
        e(0x61, new EffectHandler(DivCmd.FM_ALG, "61xx: Set algorithm (0 to 7)")),
        e(0x62, new EffectHandler(DivCmd.FM_FMS, "62xx: Set LFO FM depth (0 to 7)")),
        e(0x63, new EffectHandler(DivCmd.FM_AMS, "63xx: Set LFO AM depth (0 to 3)")));
      fmOPNTestPostEffectHandlerMap=new EffectHandlerMap(fmOPNPostEffectHandlerMap);
      fmOPNTestPostEffectHandlerMap.insert(
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $21 (dangerous)", constVal(0x21), effectVal)));
      fmOPMPostEffectHandlerMap=new EffectHandlerMap(fmOPNPostEffectHandlerMap);
      fmOPMPostEffectHandlerMap.insert(
        e(0x10, new EffectHandler(DivCmd.STD_NOISE_FREQ, "10xx: Set noise frequency (xx: value; 0 disables noise)")),
        e(0x17, new EffectHandler(DivCmd.FM_LFO, "17xx: Set LFO speed")),
        e(0x18, new EffectHandler(DivCmd.FM_LFO_WAVE, "18xx: Set LFO waveform (0 saw, 1 square, 2 triangle, 3 noise)")),
        e(0x1e, new EffectHandler(DivCmd.FM_AM_DEPTH, "1Exx: Set AM depth (0 to 7F)", effectValAnd(127))),
        e(0x1f, new EffectHandler(DivCmd.FM_PM_DEPTH, "1Fxx: Set PM depth (0 to 7F)", effectValAnd(127))),
        e(0x55, new EffectHandler(DivCmd.FM_DT2, "55xy: Set detune 2 (x: operator from 1 to 4 (0 for all ops); y: detune from 0 to 3)", effectOpVal(4), effectValAnd(3))),
        e(0x60, new EffectHandler(DivCmd.FM_OPMASK, "60xx: Set operator mask (bits 0-3)")),
        e(0x66, new EffectHandler(DivCmd.ES5506_ENVELOPE_LVRAMP, "66xx: Set TL ramp time (OPP/OPZ only!)")));
      fmOPMTestPostEffectHandlerMap=new EffectHandlerMap(fmOPNPostEffectHandlerMap);
      fmOPMTestPostEffectHandlerMap.insert(
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $01/OPM $09/OPP (dangerous)", constVal(0), effectVal)));
      fmOPZPostEffectHandlerMap=new EffectHandlerMap(fmOPMPostEffectHandlerMap);
      fmOPZPostEffectHandlerMap.insert(
        e(0x24, new EffectHandler(DivCmd.FM_LFO2, "24xx: Set LFO 2 speed")),
        e(0x25, new EffectHandler(DivCmd.FM_LFO2_WAVE, "25xx: Set LFO 2 waveform (0 saw, 1 square, 2 triangle, 3 noise)")),
        e(0x26, new EffectHandler(DivCmd.FM_AM2_DEPTH, "26xx: Set AM 2 depth (0 to 7F)", effectValAnd(127))),
        e(0x27, new EffectHandler(DivCmd.FM_PM2_DEPTH, "27xx: Set PM 2 depth (0 to 7F)", effectValAnd(127))),
        e(0x28, new EffectHandler(DivCmd.FM_REV, "28xy: Set reverb (x: operator from 1 to 4 (0 for all ops); y: reverb from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x2a, new EffectHandler(DivCmd.FM_WS, "2Axy: Set waveform (x: operator from 1 to 4 (0 for all ops); y: waveform from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x2b, new EffectHandler(DivCmd.FM_EG_SHIFT, "2Bxy: Set envelope generator shift (x: operator from 1 to 4 (0 for all ops); y: shift from 0 to 3)", effectOpVal(4), effectValAnd(3))),
        e(0x2c, new EffectHandler(DivCmd.FM_FINE, "2Cxy: Set fine multiplier (x: operator from 1 to 4 (0 for all ops); y: fine)", effectOpVal(4), effectValAnd(15))),
        e(0x2d, new EffectHandler(DivCmd.FM_LFO3, "2Dxx: Set LFO 3 (bit 7: shape; bit 0-6: speed)")),
        e(0x2e, new EffectHandler(DivCmd.FM_LFO4, "2Exx: Set LFO 4 (bit 7: shape; bit 0-6: speed)")),
        e(0x60, new EffectHandler(DivCmd.FM_OPMASK, "60xx: Set operator mask (bits 0-3)")),
        e(0x66, new EffectHandler(DivCmd.ES5506_ENVELOPE_LVRAMP, "66xx: Set TL ramp time")),
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $09 (dangerous)", constVal(0x09), effectVal)));
      fmOPZFixFreqHandler=new EffectHandler[] {new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency of operator 1 (x: octave from 0 to 7; y: frequency)", constVal(0), effectValLong(11)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency of operator 2 (x: octave from 8 to F; y: frequency)", constVal(1), effectValLong(11)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "4xyy: Set fixed frequency of operator 3 (x: octave from 0 to 7; y: frequency)", constVal(2), effectValLong(11)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "4xyy: Set fixed frequency of operator 4 (x: octave from 8 to F; y: frequency)", constVal(3), effectValLong(11))};
      for (int i=0; i<32; i++) {
        fmOPZPostEffectHandlerMap.emplace(0x30+i,fmOPZFixFreqHandler[i/8]);
      }
      fmOPNPostEffectHandlerMap.insert(
        e(0x10, new EffectHandler(DivCmd.FM_LFO, "10xy: Setup LFO (x: enable; y: speed)")),
        e(0x55, new EffectHandler(DivCmd.FM_SSG, "55xy: Set SSG envelope (x: operator from 1 to 4 (0 for all ops); y: 0-7 on, 8 off)", effectOpVal(4), effectValAnd(15))));
      fmOPN2PostEffectHandlerMap=new EffectHandlerMap(fmOPNPostEffectHandlerMap);
      fmOPNPostEffectHandlerMap.insertFrom(ayPostEffectHandlerMap);
      fmOPN2PostEffectHandlerMap.insert(
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $21 (dangerous)", constVal(0x21), effectVal)),
        e(0x6d, new EffectHandler(DivCmd.TEST_REG, "6Dxx: Set test register $2C (dangerous)", constVal(0x2c), effectVal)));
      fmOPNAPostEffectHandlerMap=new EffectHandlerMap(fmOPNPostEffectHandlerMap);
      fmOPNAPostEffectHandlerMap.insert(
        e(0x1f, new EffectHandler(DivCmd.ADPCMA_GLOBAL_VOLUME, "1Fxx: Set ADPCM-A global volume (0 to 3F)")),
        e(0x6d, new EffectHandler(DivCmd.TEST_REG, "6Dxx: Set test register $12 (dangerous)", constVal(0x12), effectVal)));
      fmOPLLPostEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set patch (0 to F)")),
        e(0x11, new EffectHandler(DivCmd.FM_FB, "11xx: Set feedback (0 to 7)")),
        e(0x12, new EffectHandler(DivCmd.FM_TL, "12xx: Set level of operator 1 (0 highest, 3F lowest)", constVal(0), effectVal)),
        e(0x13, new EffectHandler(DivCmd.FM_TL, "13xx: Set level of operator 2 (0 highest, F lowest)", constVal(1), effectVal)),
        e(0x16, new EffectHandler(DivCmd.FM_MULT, "16xy: Set operator multiplier (x: operator from 1 to 2; y: multiplier)", effectOpValNoZero(2), effectValAnd(15))),
        e(0x19, new EffectHandler(DivCmd.FM_AR, "19xx: Set attack of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x1a, new EffectHandler(DivCmd.FM_AR, "1Axx: Set attack of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x1b, new EffectHandler(DivCmd.FM_AR, "1Bxx: Set attack of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x50, new EffectHandler(DivCmd.FM_AM, "50xy: Set AM (x: operator from 1 to 2 (0 for all ops); y: AM)", effectOpVal(2), effectValAnd(1))),
        e(0x51, new EffectHandler(DivCmd.FM_SL, "51xy: Set sustain level (x: operator from 1 to 2 (0 for all ops); y: sustain)", effectOpVal(2), effectValAnd(15))),
        e(0x52, new EffectHandler(DivCmd.FM_RR, "52xy: Set release (x: operator from 1 to 2 (0 for all ops); y: release)", effectOpVal(2), effectValAnd(15))),
        e(0x53, new EffectHandler(DivCmd.FM_VIB, "53xy: Set vibrato (x: operator from 1 to 2 (0 for all ops); y: enabled)", effectOpVal(2), effectValAnd(1))),
        e(0x54, new EffectHandler(DivCmd.FM_RS, "54xy: Set envelope scale (x: operator from 1 to 2 (0 for all ops); y: scale from 0 to 3)", effectOpVal(2), effectValAnd(3))),
        e(0x55, new EffectHandler(DivCmd.FM_SUS, "55xy: Set envelope sustain (x: operator from 1 to 2 (0 for all ops); y: enabled)", effectOpVal(2), effectValAnd(1))),
        e(0x56, new EffectHandler(DivCmd.FM_DR, "56xx: Set decay of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x57, new EffectHandler(DivCmd.FM_DR, "57xx: Set decay of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x58, new EffectHandler(DivCmd.FM_DR, "58xx: Set decay of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x5b, new EffectHandler(DivCmd.FM_KSR, "5Bxy: Set whether key will scale envelope (x: operator from 1 to 2 (0 for all ops); y: enabled)", effectOpVal(2), effectValAnd(1))),
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $01 (dangerous)", constVal(0x01), effectVal)));
      fmOPLPostEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.FM_LFO, "10xx: Set global AM depth (0: 1dB, 1: 4.8dB)", effectValAnd(1))),
        e(0x11, new EffectHandler(DivCmd.FM_FB, "11xx: Set feedback (0 to 7)")),
        e(0x12, new EffectHandler(DivCmd.FM_TL, "12xx: Set level of operator 1 (0 highest, 3F lowest)", constVal(0), effectVal)),
        e(0x13, new EffectHandler(DivCmd.FM_TL, "13xx: Set level of operator 2 (0 highest, 3F lowest)", constVal(1), effectVal)),
        e(0x14, new EffectHandler(DivCmd.FM_TL, "14xx: Set level of operator 3 (0 highest, 3F lowest)", constVal(2), effectVal)),
        e(0x15, new EffectHandler(DivCmd.FM_TL, "15xx: Set level of operator 4 (0 highest, 3F lowest)", constVal(3), effectVal)),
        e(0x16, new EffectHandler(DivCmd.FM_MULT, "16xy: Set operator multiplier (x: operator from 1 to 4; y: multiplier)", effectOpValNoZero(4), effectValAnd(15))),
        e(0x17, new EffectHandler(DivCmd.FM_LFO, "17xx: Set global vibrato depth (0: normal, 1: double)", (c_, val) -> (val&1)+2)),
        e(0x19, new EffectHandler(DivCmd.FM_AR, "19xx: Set attack of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x1a, new EffectHandler(DivCmd.FM_AR, "1Axx: Set attack of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x1b, new EffectHandler(DivCmd.FM_AR, "1Bxx: Set attack of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x1c, new EffectHandler(DivCmd.FM_AR, "1Cxx: Set attack of operator 3 (0 to F)", constVal(2), effectValAnd(15))),
        e(0x1d, new EffectHandler(DivCmd.FM_AR, "1Dxx: Set attack of operator 4 (0 to F)", constVal(3), effectValAnd(15))),
        e(0x2a, new EffectHandler(DivCmd.FM_WS, "2Axy: Set waveform (x: operator from 1 to 4 (0 for all ops); y: waveform from 0 to 3 in OPL2 and 0 to 7 in OPL3)", effectOpVal(4), effectValAnd(7))),
        e(0x50, new EffectHandler(DivCmd.FM_AM, "50xy: Set AM (x: operator from 1 to 4 (0 for all ops); y: AM)", effectOpVal(4), effectValAnd(1))),
        e(0x51, new EffectHandler(DivCmd.FM_SL, "51xy: Set sustain level (x: operator from 1 to 4 (0 for all ops); y: sustain)", effectOpVal(4), effectValAnd(15))),
        e(0x52, new EffectHandler(DivCmd.FM_RR, "52xy: Set release (x: operator from 1 to 4 (0 for all ops); y: release)", effectOpVal(4), effectValAnd(15))),
        e(0x53, new EffectHandler(DivCmd.FM_VIB, "53xy: Set vibrato (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x54, new EffectHandler(DivCmd.FM_RS, "54xy: Set envelope scale (x: operator from 1 to 4 (0 for all ops); y: scale from 0 to 3)", effectOpVal(4), effectValAnd(3))),
        e(0x55, new EffectHandler(DivCmd.FM_SUS, "55xy: Set envelope sustain (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x56, new EffectHandler(DivCmd.FM_DR, "56xx: Set decay of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x57, new EffectHandler(DivCmd.FM_DR, "57xx: Set decay of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x58, new EffectHandler(DivCmd.FM_DR, "58xx: Set decay of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x59, new EffectHandler(DivCmd.FM_DR, "59xx: Set decay of operator 3 (0 to F)", constVal(2), effectValAnd(15))),
        e(0x5a, new EffectHandler(DivCmd.FM_DR, "5Axx: Set decay of operator 4 (0 to F)", constVal(3), effectValAnd(15))),
        e(0x5b, new EffectHandler(DivCmd.FM_KSR, "5Bxy: Set whether key will scale envelope (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $01 (dangerous)", constVal(0x01), effectVal)));
      fmOPL4PostEffectHandlerMap=new EffectHandlerMap(fmOPLPostEffectHandlerMap);
      fmOPL4PostEffectHandlerMap.insert(
        e(0x1e, new EffectHandler(DivCmd.MULTIPCM_MIX_FM, "1Exy: FM global level (x: left, y: right; 0 to 7)", effectVal)),
        e(0x1f, new EffectHandler(DivCmd.MULTIPCM_MIX_PCM, "1Fxy: PCM global level (x: left, y: right; 0 to 7)", effectVal)),
        e(0x20, new EffectHandler(DivCmd.MULTIPCM_LFO, "20xx: PCM LFO Rate (0 to 7)", effectValAnd(7))),
        e(0x21, new EffectHandler(DivCmd.MULTIPCM_VIB, "21xx: PCM LFO PM Depth (0 to 7)", effectValAnd(7))),
        e(0x22, new EffectHandler(DivCmd.MULTIPCM_AM, "22xx: PCM LFO AM Depth (0 to 7)", effectValAnd(7))),
        e(0x23, new EffectHandler(DivCmd.MULTIPCM_AR, "23xx: PCM Attack Rate (0 to 15)", effectValAnd(15))),
        e(0x24, new EffectHandler(DivCmd.MULTIPCM_D1R, "24xx: PCM Decay 1 Rate (0 to 15)", effectValAnd(15))),
        e(0x25, new EffectHandler(DivCmd.MULTIPCM_DL, "25xx: PCM Decay Level (0 to 15)", effectValAnd(15))),
        e(0x26, new EffectHandler(DivCmd.MULTIPCM_D2R, "26xx: PCM Decay 2 Rate (0 to 15)", effectValAnd(15))),
        e(0x27, new EffectHandler(DivCmd.MULTIPCM_RR, "27xx: PCM Release Rate (0 to 15)", effectValAnd(15))),
        e(0x28, new EffectHandler(DivCmd.MULTIPCM_RC, "28xx: PCM Rate Correction (0 to 15)", effectValAnd(15))),
        e(0x2c, new EffectHandler(DivCmd.MULTIPCM_DAMP, "2Cxx: PCM Damp", effectValAnd(1))),
        e(0x2d, new EffectHandler(DivCmd.MULTIPCM_PSEUDO_REVERB, "2Dxx: PCM Pseudo Reverb", effectValAnd(1))),
        e(0x2e, new EffectHandler(DivCmd.MULTIPCM_LFO_RESET, "2Exx: PCM LFO Reset", effectValAnd(1))),
        e(0x2f, new EffectHandler(DivCmd.MULTIPCM_LEVEL_DIRECT, "2Fxx: PCM Level Direct", effectValAnd(1))),
        e(0x6D, new EffectHandler(DivCmd.TEST_REG, "6Dxx: Set test register $00 (dangerous)", constVal(0x00), effectVal)));
      multiPCMPostEffectHandlerMap=map(
        e(0x20, new EffectHandler(DivCmd.MULTIPCM_LFO, "20xx: PCM LFO Rate (0 to 7)", effectValAnd(7))),
        e(0x21, new EffectHandler(DivCmd.MULTIPCM_VIB, "21xx: PCM LFO PM Depth (0 to 7)", effectValAnd(7))),
        e(0x22, new EffectHandler(DivCmd.MULTIPCM_AM, "22xx: PCM LFO AM Depth (0 to 7)", effectValAnd(7))));
      c64PostEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform (bit 0: triangle; bit 1: saw; bit 2: pulse; bit 3: noise)")),
        e(0x11, new EffectHandler(DivCmd.C64_CUTOFF, "11xx: Set coarse cutoff (not recommended; use 4xxx instead)")),
        e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set coarse pulse width (not recommended; use 3xxx instead)")),
        e(0x13, new EffectHandler(DivCmd.C64_RESONANCE, "13xx: Set resonance (0 to F)")),
        e(0x14, new EffectHandler(DivCmd.C64_FILTER_MODE, "14xx: Set filter mode (bit 0: low pass; bit 1: band pass; bit 2: high pass)")),
        e(0x15, new EffectHandler(DivCmd.C64_RESET_TIME, "15xx: Set envelope reset time")),
        e(0x1a, new EffectHandler(DivCmd.C64_RESET_MASK, "1Axx: Disable envelope reset for this channel (1 disables; 0 enables)")),
        e(0x1b, new EffectHandler(DivCmd.C64_FILTER_RESET, "1Bxy: Reset cutoff (x: on new note; y: now)")),
        e(0x1c, new EffectHandler(DivCmd.C64_DUTY_RESET, "1Cxy: Reset pulse width (x: on new note; y: now)")),
        e(0x1e, new EffectHandler(DivCmd.C64_EXTENDED, "1Exy: Change other parameters (LEGACY)")),
        e(0x20, new EffectHandler(DivCmd.C64_AD, "20xy: Set attack/decay (x: attack; y: decay)")),
        e(0x21, new EffectHandler(DivCmd.C64_SR, "21xy: Set sustain/release (x: sustain; y: release)")),
        e(0x22, new EffectHandler(DivCmd.C64_PW_SLIDE, "22xx: Pulse width slide up", effectVal, constVal(1))),
        e(0x23, new EffectHandler(DivCmd.C64_PW_SLIDE, "23xx: Pulse width slide down", effectVal, constVal(-1))),
        e(0x24, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "24xx: Filter cutoff slide up", effectVal, constVal(1))),
        e(0x25, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "25xx: Filter cutoff slide down", effectVal, constVal(-1))));
      c64FineDutyHandler=new EffectHandler(DivCmd.C64_FINE_DUTY, "3xxx: Set pulse width (0 to FFF)", effectValLong(12));
      c64FineCutoffHandler=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "4xxx: Set cutoff (0 to 7FF)", effectValLong(11));
      for (int i=0; i<16; i++) c64PostEffectHandlerMap.emplace(0x30+i,c64FineDutyHandler);
      for (int i=0; i<8; i++) c64PostEffectHandlerMap.emplace(0x40+i,c64FineCutoffHandler);
      waveOnlyEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")));
      SCCPostEffectHandlerMap=new EffectHandlerMap(waveOnlyEffectHandlerMap);
      SCCPostEffectHandlerMap.insert(
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: SCC(+) deformation/test register", constVal(0), effectVal)));
      segaPCMPostEffectHandlerMap=map(
        e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set PCM frequency")));
      fmESFMPostEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.FM_AM_DEPTH, "10xy: Set AM depth (x: operator from 1 to 4 (0 for all ops); y: depth (0: 1dB, 1: 4.8dB))", effectOpVal(4), effectValAnd(1))),
        e(0x12, new EffectHandler(DivCmd.FM_TL, "12xx: Set level of operator 1 (0 highest, 3F lowest)", constVal(0), effectVal)),
        e(0x13, new EffectHandler(DivCmd.FM_TL, "13xx: Set level of operator 2 (0 highest, 3F lowest)", constVal(1), effectVal)),
        e(0x14, new EffectHandler(DivCmd.FM_TL, "14xx: Set level of operator 3 (0 highest, 3F lowest)", constVal(2), effectVal)),
        e(0x15, new EffectHandler(DivCmd.FM_TL, "15xx: Set level of operator 4 (0 highest, 3F lowest)", constVal(3), effectVal)),
        e(0x16, new EffectHandler(DivCmd.FM_MULT, "16xy: Set operator multiplier (x: operator from 1 to 4; y: multiplier)", effectOpValNoZero(4), effectValAnd(15))),
        e(0x17, new EffectHandler(DivCmd.FM_PM_DEPTH, "17xy: Set vibrato depth (x: operator from 1 to 4 (0 for all ops); y: depth (0: normal, 1: double))", effectOpVal(4), effectValAnd(1))),
        e(0x19, new EffectHandler(DivCmd.FM_AR, "19xx: Set attack of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x1a, new EffectHandler(DivCmd.FM_AR, "1Axx: Set attack of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x1b, new EffectHandler(DivCmd.FM_AR, "1Bxx: Set attack of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x1c, new EffectHandler(DivCmd.FM_AR, "1Cxx: Set attack of operator 3 (0 to F)", constVal(2), effectValAnd(15))),
        e(0x1d, new EffectHandler(DivCmd.FM_AR, "1Dxx: Set attack of operator 4 (0 to F)", constVal(3), effectValAnd(15))),
        e(0x20, new EffectHandler(DivCmd.ESFM_OP_PANNING, "20xy: Set panning of operator 1 (x: left; y: right)", constVal(0), effectVal)),
        e(0x21, new EffectHandler(DivCmd.ESFM_OP_PANNING, "21xy: Set panning of operator 2 (x: left; y: right)", constVal(1), effectVal)),
        e(0x22, new EffectHandler(DivCmd.ESFM_OP_PANNING, "22xy: Set panning of operator 3 (x: left; y: right)", constVal(2), effectVal)),
        e(0x23, new EffectHandler(DivCmd.ESFM_OP_PANNING, "23xy: Set panning of operator 4 (x: left; y: right)", constVal(3), effectVal)),
        e(0x24, new EffectHandler(DivCmd.ESFM_OUTLVL, "24xy: Set output level register (x: operator from 1 to 4 (0 for all ops); y: level from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x25, new EffectHandler(DivCmd.ESFM_MODIN, "25xy: Set modulation input level (x: operator from 1 to 4 (0 for all ops); y: level from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x26, new EffectHandler(DivCmd.ESFM_ENV_DELAY, "26xy: Set envelope delay (x: operator from 1 to 4 (0 for all ops); y: delay from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x27, new EffectHandler(DivCmd.STD_NOISE_MODE, "27xx: Set noise mode for operator 4 (x: mode from 0 to 3)", effectValAnd(3))),
        e(0x2a, new EffectHandler(DivCmd.FM_WS, "2Axy: Set waveform (x: operator from 1 to 4 (0 for all ops); y: waveform from 0 to 7)", effectOpVal(4), effectValAnd(7))),
        e(0x2f, new EffectHandler(DivCmd.FM_FIXFREQ, "2Fxy: Set fixed frequency block (x: operator from 1 to 4; y: octave from 0 to 7)", effectOpValNoZero(4), effectValAnd(7))),
        e(0x40, new EffectHandler(DivCmd.FM_DT, "40xx: Set detune of operator 1 (80: center)", constVal(0), effectVal)),
        e(0x41, new EffectHandler(DivCmd.FM_DT, "41xx: Set detune of operator 2 (80: center)", constVal(1), effectVal)),
        e(0x42, new EffectHandler(DivCmd.FM_DT, "42xx: Set detune of operator 3 (80: center)", constVal(2), effectVal)),
        e(0x43, new EffectHandler(DivCmd.FM_DT, "43xx: Set detune of operator 4 (80: center)", constVal(3), effectVal)),
        e(0x50, new EffectHandler(DivCmd.FM_AM, "50xy: Set AM (x: operator from 1 to 4 (0 for all ops); y: AM)", effectOpVal(4), effectValAnd(1))),
        e(0x51, new EffectHandler(DivCmd.FM_SL, "51xy: Set sustain level (x: operator from 1 to 4 (0 for all ops); y: sustain)", effectOpVal(4), effectValAnd(15))),
        e(0x52, new EffectHandler(DivCmd.FM_RR, "52xy: Set release (x: operator from 1 to 4 (0 for all ops); y: release)", effectOpVal(4), effectValAnd(15))),
        e(0x53, new EffectHandler(DivCmd.FM_VIB, "53xy: Set vibrato (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x54, new EffectHandler(DivCmd.FM_RS, "54xy: Set envelope scale (x: operator from 1 to 4 (0 for all ops); y: scale from 0 to 3)", effectOpVal(4), effectValAnd(3))),
        e(0x55, new EffectHandler(DivCmd.FM_SUS, "55xy: Set envelope sustain (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x56, new EffectHandler(DivCmd.FM_DR, "56xx: Set decay of all operators (0 to F)", constVal(-1), effectValAnd(15))),
        e(0x57, new EffectHandler(DivCmd.FM_DR, "57xx: Set decay of operator 1 (0 to F)", constVal(0), effectValAnd(15))),
        e(0x58, new EffectHandler(DivCmd.FM_DR, "58xx: Set decay of operator 2 (0 to F)", constVal(1), effectValAnd(15))),
        e(0x59, new EffectHandler(DivCmd.FM_DR, "59xx: Set decay of operator 3 (0 to F)", constVal(2), effectValAnd(15))),
        e(0x5a, new EffectHandler(DivCmd.FM_DR, "5Axx: Set decay of operator 4 (0 to F)", constVal(3), effectValAnd(15))),
        e(0x5b, new EffectHandler(DivCmd.FM_KSR, "5Bxy: Set whether key will scale envelope (x: operator from 1 to 4 (0 for all ops); y: enabled)", effectOpVal(4), effectValAnd(1))),
        e(0x6c, new EffectHandler(DivCmd.TEST_REG, "6Cxx: Set test register $501 (dangerous)", constVal(0x501), effectVal)));
      fmESFMFixFreqFNumHandler=new EffectHandler[] {new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency F-num of operator 1 (x: high 2 bits from 0 to 3; y: low 8 bits of F-num)", constVal(4), effectValLong(10)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency F-num of operator 2 (x: high 2 bits from 4 to 7; y: low 8 bits of F-num)", constVal(5), effectValLong(10)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency F-num of operator 3 (x: high 2 bits from 8 to B; y: low 8 bits of F-num)", constVal(6), effectValLong(10)),
        new EffectHandler(DivCmd.FM_FIXFREQ, "3xyy: Set fixed frequency F-num of operator 4 (x: high 2 bits from C to F; y: low 8 bits of F-num)", constVal(7), effectValLong(10))};
      for (int i=0; i<16; i++) {
        fmESFMPostEffectHandlerMap.emplace(0x30+i,fmESFMFixFreqFNumHandler[i/4]);
      }
      SID2PostEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform (bit 0: triangle; bit 1: saw; bit 2: pulse; bit 3: noise)")),
        e(0x11, new EffectHandler(DivCmd.C64_RESONANCE, "11xx: Set resonance (0 to FF)")),
        e(0x12, new EffectHandler(DivCmd.C64_FILTER_MODE, "12xx: Set filter mode (bit 0: low pass; bit 1: band pass; bit 2: high pass)")),
        e(0x13, new EffectHandler(DivCmd.C64_RESET_MASK, "13xx: Disable envelope reset for this channel (1 disables; 0 enables)")),
        e(0x14, new EffectHandler(DivCmd.C64_FILTER_RESET, "14xy: Reset cutoff (x: on new note; y: now)")),
        e(0x15, new EffectHandler(DivCmd.C64_DUTY_RESET, "15xy: Reset pulse width (x: on new note; y: now)")),
        e(0x16, new EffectHandler(DivCmd.C64_EXTENDED, "16xy: Change other parameters")),
        e(0x17, new EffectHandler(DivCmd.C64_PW_SLIDE, "17xx: Pulse width slide up", effectVal, constVal(1))),
        e(0x18, new EffectHandler(DivCmd.C64_PW_SLIDE, "18xx: Pulse width slide down", effectVal, constVal(-1))),
        e(0x19, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "19xx: Filter cutoff slide up", effectVal, constVal(1))),
        e(0x1A, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "1Axx: Filter cutoff slide down", effectVal, constVal(-1))));
      SID2FineDutyHandler=new EffectHandler(DivCmd.C64_FINE_DUTY, "3xxx: Set pulse width (0 to FFF)", effectValLong(12));
      SID2FineCutoffHandler=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "4xxx: Set cutoff (0 to FFF)", effectValLong(11));
      for (int i=0; i<16; i++) SID2PostEffectHandlerMap.emplace(0x30+i,SID2FineDutyHandler);
      for (int i=0; i<16; i++) SID2PostEffectHandlerMap.emplace(0x40+i,SID2FineCutoffHandler);
      SID3PostEffectHandlerMap=map(
        e(0x60, new EffectHandler(DivCmd.WAVE, "60xx: Set waveform (bit 0: triangle; bit 1: saw; bit 2: pulse; bit 3: noise; bit 4: special wave)")),
        e(0x61, new EffectHandler(DivCmd.SID3_SPECIAL_WAVE, "61xx: Set special wave (00-39)")),
        e(0x62, new EffectHandler(DivCmd.C64_EXTENDED, "62xx: Modulation control (bit 0: ring mod; bit 1: osc. sync; bit 2: phase mod)")),
        e(0x63, new EffectHandler(DivCmd.C64_DUTY_RESET, "63xy: Reset pulse width (x: on new note; y: now)")),
        e(0x64, new EffectHandler(DivCmd.SID3_RING_MOD_SRC, "64xx: Set ring modulation source channel (0-7)")),
        e(0x65, new EffectHandler(DivCmd.SID3_HARD_SYNC_SRC, "65xx: Set hard sync source channel (0-6)")),
        e(0x66, new EffectHandler(DivCmd.SID3_PHASE_MOD_SRC, "66xx: Set phase modulation source channel (0-6)")),
        e(0x67, new EffectHandler(DivCmd.FM_AR, "67xx: Set attack")),
        e(0x68, new EffectHandler(DivCmd.FM_DR, "68xx: Set decay")),
        e(0x69, new EffectHandler(DivCmd.FM_SL, "69xx: Set sustain level")),
        e(0x6A, new EffectHandler(DivCmd.FM_D2R, "6Axx: Set sustain rate")),
        e(0x6B, new EffectHandler(DivCmd.FM_RR, "6Bxx: Set release")),
        e(0x6C, new EffectHandler(DivCmd.SID3_WAVE_MIX, "6Cxx: Set wave mix mode (0-4)")),
        e(0x6D, new EffectHandler(DivCmd.SID3_LFSR_FEEDBACK_BITS, "6Dxx: Set noise LFSR feedback bits (low byte)", effectVal, constVal(0))),
        e(0x6E, new EffectHandler(DivCmd.SID3_LFSR_FEEDBACK_BITS, "6Exx: Set noise LFSR feedback bits (medium byte)", effectVal, constVal(1))),
        e(0x6F, new EffectHandler(DivCmd.SID3_LFSR_FEEDBACK_BITS, "6Fxx: Set noise LFSR feedback bits (higher byte)", effectVal, constVal(2))),
        e(0x70, new EffectHandler(DivCmd.SID3_LFSR_FEEDBACK_BITS, "70xx: Set noise LFSR feedback bits (highest bits, 0-3F)", effectVal, constVal(3))),
        e(0x71, new EffectHandler(DivCmd.C64_RESONANCE, "71xx: Set filter 1 resonance", effectVal, constVal(0))),
        e(0x72, new EffectHandler(DivCmd.C64_RESONANCE, "72xx: Set filter 2 resonance", effectVal, constVal(1))),
        e(0x73, new EffectHandler(DivCmd.C64_RESONANCE, "73xx: Set filter 3 resonance", effectVal, constVal(2))),
        e(0x74, new EffectHandler(DivCmd.C64_RESONANCE, "74xx: Set filter 4 resonance", effectVal, constVal(3))),
        e(0x75, new EffectHandler(DivCmd.SID3_1_BIT_NOISE, "75xx: Set noise mode (0: usual noise, 1: 1-bit noise (PCM mode on wave channel))")),
        e(0x76, new EffectHandler(DivCmd.SID3_FILTER_OUTPUT_VOLUME, "76xx: Set filter 1 output volume", effectVal, constVal(0))),
        e(0x77, new EffectHandler(DivCmd.SID3_FILTER_OUTPUT_VOLUME, "77xx: Set filter 2 output volume", effectVal, constVal(1))),
        e(0x78, new EffectHandler(DivCmd.SID3_FILTER_OUTPUT_VOLUME, "78xx: Set filter 3 output volume", effectVal, constVal(2))),
        e(0x79, new EffectHandler(DivCmd.SID3_FILTER_OUTPUT_VOLUME, "79xx: Set filter 4 output volume", effectVal, constVal(3))),
        e(0x7A, new EffectHandler(DivCmd.SID3_FILTER_DISTORTION, "7Axx: Set filter 1 distortion", effectVal, constVal(0))),
        e(0x7B, new EffectHandler(DivCmd.SID3_FILTER_DISTORTION, "7Bxx: Set filter 2 distortion", effectVal, constVal(1))),
        e(0x7C, new EffectHandler(DivCmd.SID3_FILTER_DISTORTION, "7Cxx: Set filter 3 distortion", effectVal, constVal(2))),
        e(0x7D, new EffectHandler(DivCmd.SID3_FILTER_DISTORTION, "7Dxx: Set filter 4 distortion", effectVal, constVal(3))),
        e(0x7E, new EffectHandler(DivCmd.FM_FB, "7Exx: Set feedback")),
        e(0x7F, new EffectHandler(DivCmd.SID3_CHANNEL_INVERSION, "7Fxx: Set channel signal inversion (bit 0: right channel, bit 1: left channel)")),
        e(0xA0, new EffectHandler(DivCmd.C64_FILTER_MODE, "A0xy: Set filter mode (x: filter (0-3); y: bit 0: low pass; bit 1: band pass; bit 2: high pass)")),
        e(0xA1, new EffectHandler(DivCmd.SID3_FILTER_CONNECTION, "A1xy: Set filter connection (x: filter (0-3); y: bit 0: connect to channel input; bit 1: connect to channel output)")),
        e(0xA2, new EffectHandler(DivCmd.SID3_FILTER_MATRIX, "A2xy: Set filter connection matrix (x: filter (0-3); y: bits 0-3: add filter 1-4 output to filter's input)")),
        e(0xA3, new EffectHandler(DivCmd.SID3_FILTER_ENABLE, "A3xy: Enable filter (x: filter (0-3); y: enable)")),
        e(0xA4, new EffectHandler(DivCmd.C64_PW_SLIDE, "A4xx: Pulse width slide up", effectVal, constVal(1))),
        e(0xA5, new EffectHandler(DivCmd.C64_PW_SLIDE, "A5xx: Pulse width slide down", effectVal, constVal(-1))),
        e(0xA6, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "A6xx: Filter 1 cutoff slide up", effectVal, constVal(1))),
        e(0xA7, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "A7xx: Filter 1 cutoff slide down", effectVal, constVal(-1))),
        e(0xA8, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "A8xx: Filter 2 cutoff slide up", effectVal, constVal(2))),
        e(0xA9, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "A9xx: Filter 2 cutoff slide down", effectVal, constVal(-2))),
        e(0xAA, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "AAxx: Filter 3 cutoff slide up", effectVal, constVal(3))),
        e(0xAB, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "ABxx: Filter 3 cutoff slide down", effectVal, constVal(-3))),
        e(0xAC, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "ACxx: Filter 4 cutoff slide up", effectVal, constVal(4))),
        e(0xAD, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "ADxx: Filter 4 cutoff slide down", effectVal, constVal(-4))),
        e(0xAE, new EffectHandler(DivCmd.SID3_PHASE_RESET, "AExx: Phase reset on tick xx")),
        e(0xAF, new EffectHandler(DivCmd.SID3_NOISE_PHASE_RESET, "AFxx: Noise phase reset on tick xx")),
        e(0xB0, new EffectHandler(DivCmd.SID3_ENVELOPE_RESET, "B0xx: Envelope reset on tick xx")),
        e(0xB1, new EffectHandler(DivCmd.SID3_CUTOFF_SCALING, "B1xy: Cutoff scaling control (x: filter (0-3); y: bit 0: enable scaling; bit 1: invert scaling)")),
        e(0xB2, new EffectHandler(DivCmd.SID3_RESONANCE_SCALING, "B2xy: Resonance scaling control (x: filter (0-3); y: bit 0: enable scaling; bit 1: invert scaling)")));
      SID3FineDutyHandler=new EffectHandler(DivCmd.C64_FINE_DUTY, "5xxx: Set pulse width (0 to FFF)", effectValLong(12));
      SID3FineCutoffHandler1=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "1xxx: Set cutoff of filter 1 (0 to FFF)", effectValLong(12), constVal(0));
      SID3FineCutoffHandler2=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "2xxx: Set cutoff of filter 2 (0 to FFF)", effectValLong(12), constVal(1));
      SID3FineCutoffHandler3=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "3xxx: Set cutoff of filter 3 (0 to FFF)", effectValLong(12), constVal(2));
      SID3FineCutoffHandler4=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "4xxx: Set cutoff of filter 4 (0 to FFF)", effectValLong(12), constVal(3));
      for (int i=0; i<16; i++) SID3PostEffectHandlerMap.emplace(0x50+i,SID3FineDutyHandler);
      for (int i=0; i<16; i++) SID3PostEffectHandlerMap.emplace(0x10+i,SID3FineCutoffHandler1);
      for (int i=0; i<16; i++) SID3PostEffectHandlerMap.emplace(0x20+i,SID3FineCutoffHandler2);
      for (int i=0; i<16; i++) SID3PostEffectHandlerMap.emplace(0x30+i,SID3FineCutoffHandler3);
      for (int i=0; i<16; i++) SID3PostEffectHandlerMap.emplace(0x40+i,SID3FineCutoffHandler4);
      def(DivSystem.YMU759,
        "Yamaha YMU759 (MA-2)", null, 0x01, 0x01, 17, 17, 17,
        true, false, 0, false, (1<<DivSample.DEPTH_YMZ_ADPCM)|(1<<DivSample.DEPTH_ADPCM_B), 0, 0,
        "a chip which found its way inside mobile phones in the 2000's.\nas proprietary as it is, it passed away after losing to MP3 in the mobile hardware battle.",
        null
      );
      def(DivSystem.GENESIS,
        "Sega Genesis/Mega Drive", "セガメガドライブ", 0x02, 0x02, 10, 10, 10,
        true, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.GENESIS_EXT,
        "Sega Genesis Extended Channel 3", null, 0x42, 0x42, 13, 13, 13,
        true, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.SMS,
        "TI SN76489", null, 0x03, 0x03, 4, 4, 4,
        false, true, 0x150, false, 0, 0, 0,
        "a square/noise sound chip found on the Sega Master System, ColecoVision, Tandy, TI's own 99/4A and a few other places.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.STD_NOISE_MODE, "20xy: Set noise mode (x: preset freq/ch3 freq; y: thin pulse/noise)")))
      );
      def(DivSystem.SMS_OPLL,
        "Sega Master System + FM Expansion", null, 0x43, 0x43, 13, 13, 13,
        true, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.GB,
        "Game Boy", null, 0x04, 0x04, 4, 4, 4,
        false, true, 0x161, false, 0, 32, 16,
        "the most popular portable game console of the era.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set noise length (0: long; 1: short)")),
          e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle (0 to 3)")),
          e(0x13, new EffectHandler(DivCmd.GB_SWEEP_TIME, "13xy: Setup sweep (x: time; y: shift)")),
          e(0x14, new EffectHandler(DivCmd.GB_SWEEP_DIR, "14xx: Set sweep direction (0: up; 1: down)")))
      );
      def(DivSystem.PCE,
        "PC Engine/TurboGrafx-16", null, 0x05, 0x05, 6, 6, 6,
        false, true, 0x161, false, 1<<DivSample.DEPTH_8BIT, 32, 32,
        "an '80s game console with a wavetable sound chip, popular in Japan.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Toggle noise mode")),
          e(0x12, new EffectHandler(DivCmd.PCE_LFO_MODE, "12xx: Setup LFO (0: disabled; 1: 1x depth; 2: 16x depth; 3: 256x depth)")),
          e(0x13, new EffectHandler(DivCmd.PCE_LFO_SPEED, "13xx: Set LFO speed")))
      );
      def(DivSystem.NES,
        "NES (Ricoh 2A03)", null, 0x06, 0x06, 5, 5, 5,
        false, true, 0x161, false, (1<<DivSample.DEPTH_1BIT_DPCM)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "also known as Famicom in Japan, it's the most well-known game console of the '80s.",
        null,
        map(e(0x11, new EffectHandler(DivCmd.NES_DMC, "11xx: Write to delta modulation counter (0 to 7F)")),
          e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle/noise mode (pulse: 0 to 3; noise: 0 or 1)")),
          e(0x13, new EffectHandler(DivCmd.NES_SWEEP, "13xy: Sweep up (x: time; y: shift)",constVal(0),effectVal)),
          e(0x14, new EffectHandler(DivCmd.NES_SWEEP, "14xy: Sweep down (x: time; y: shift)",constVal(1),effectVal)),
          e(0x15, new EffectHandler(DivCmd.NES_ENV_MODE, "15xx: Set envelope mode (0: envelope, 1: length, 2: looping, 3: constant)")),
          e(0x16, new EffectHandler(DivCmd.NES_LENGTH, "16xx: Set length counter (refer to manual for a list of values)")),
          e(0x17, new EffectHandler(DivCmd.NES_COUNT_MODE, "17xx: Set frame counter mode (0: 4-step, 1: 5-step)")),
          e(0x18, new EffectHandler(DivCmd.SAMPLE_MODE, "18xx: Select PCM/DPCM mode (0: PCM; 1: DPCM)")),
          e(0x19, new EffectHandler(DivCmd.NES_LINEAR_LENGTH, "19xx: Set triangle linear counter (0 to 7F; 80 and higher halt)")),
          e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set DPCM frequency (0 to F)")))
      );
      def(DivSystem.NES_VRC7,
        "NES + Konami VRC7", null, 0x46, 0x46, 11, 11, 11,
        true, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
    }

    private static void register1() {
      def(DivSystem.NES_FDS,
        "Famicom Disk System", null, 0, 0x86, 6, 6, 6,
        false, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.C64_6581,
        "Commodore 64 (SID 6581)", null, 0x47, 0x47, 3, 3, 3,
        false, true, 0, false, 0, 0, 0,
        "this computer is powered by the SID chip, which had synthesizer features like a filter and ADSR.",
        null,
        map(),
        c64PostEffectHandlerMap
      );
      def(DivSystem.C64_8580,
        "Commodore 64 (SID 8580)", null, 0x07, 0x07, 3, 3, 3,
        false, true, 0, false, 0, 0, 0,
        "this computer is powered by the SID chip, which had synthesizer features like a filter and ADSR.\nthis is the newer revision of the chip.",
        null,
        map(),
        c64PostEffectHandlerMap
      );
      def(DivSystem.ARCADE,
        "DefleCade", null, 0x08, 0x08, 13, 13, 13,
        true, false, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.YM2610_CRAP,
        "Neo Geo CD", null, 0x09, 0x09, 13, 13, 13,
        true, true, 0x151, true, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.YM2610_CRAP_EXT,
        "Neo Geo CD Extended Channel 2", null, 0x49, 0x49, 16, 16, 16,
        true, true, 0x151, true, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.MSX2,
        "MSX + SCC", null, 0, 0x0a, 8, 8, 8,
        false, true, 0, true, 0, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.AY8910,
        "AY-3-8910", null, 0x80, 0, 3, 3, 3,
        false, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is everywhere! ZX Spectrum, MSX, Amstrad CPC, Intellivision, Vectrex...\nthe discovery of envelope bass helped it beat the SN76489 with ease.",
        null,
        map(),
        ayPostEffectHandlerMap
      );
      def(DivSystem.AMIGA,
        "Amiga", null, 0x81, 0, 4, 4, 4,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 256,
        "a computer from the '80s with full sampling capabilities, giving it a sound ahead of its time.",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.AMIGA_FILTER, "10xx: Toggle filter (0 disables; 1 enables)")),
          e(0x11, new EffectHandler(DivCmd.AMIGA_AM, "11xx: Toggle AM with next channel")),
          e(0x12, new EffectHandler(DivCmd.AMIGA_PM, "12xx: Toggle period modulation with next channel")),
          e(0x13, new EffectHandler(DivCmd.WAVE, "13xx: Set waveform")))
      );
      def(DivSystem.YM2151,
        "Yamaha YM2151 (OPM)", null, 0x82, 0, 8, 8, 8,
        true, false, 0x150, false, 0, 0, 0,
        "this was Yamaha's first integrated FM chip.\nit was used in several synthesizers, computers and arcade boards.",
        null,
        fmEffectHandlerMap,
        fmOPMPostEffectHandlerMap,
        fmOPMTestPostEffectHandlerMap
      );
    }

    private static void register2() {
      def(DivSystem.YM2612,
        "Yamaha YM2612 (OPN2)", null, 0x83, 0, 6, 6, 6,
        true, false, 0x150, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is mostly known for being in the Sega Genesis (but it also was on the FM Towns computer).",
        null,
        fmOPN2EffectHandlerMap,
        fmOPN2PostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.TIA,
        "Atari TIA", null, 0x84, 0, 2, 2, 2,
        false, true, 0, false, 0, 0, 0,
        "it's a challenge to make music on this chip which barely has musical capabilities...",
        null,
        map(),
        waveOnlyEffectHandlerMap
      );
      def(DivSystem.SAA1099,
        "Philips SAA1099 (no software timers)", null, 0x97, 0, 6, 6, 6,
        false, true, 0x171, false, 0, 0, 0,
        "supposedly an upgrade from the AY-3-8910, this was present on the Creative Music System (Game Blaster) and SAM Coupé.",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.STD_NOISE_MODE, "10xy: Set channel mode (x: noise; y: tone)")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_FREQ, "11xx: Set noise frequency")),
          e(0x12, new EffectHandler(DivCmd.SAA_ENVELOPE, "12xx: Setup envelope (refer to docs for more information)")))
      );
      def(DivSystem.SAA1099_NEW,
        "Philips SAA1099", null, 0xe9, 0, 8, 8, 8,
        false, true, 0x171, false, 0, 0, 0,
        "supposedly an upgrade from the AY-3-8910, this was present on the Creative Music System (Game Blaster) and SAM Coupé.",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.STD_NOISE_MODE, "10xy: Set channel mode (x: noise; y: tone)")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_FREQ, "11xx: Set noise frequency")),
          e(0x12, new EffectHandler(DivCmd.SAA_ENVELOPE, "12xx: Setup envelope (refer to docs for more information)")))
      );
      def(DivSystem.AY8930,
        "Microchip AY8930", null, 0x9a, 0, 3, 3, 3,
        false, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "an improved version of the AY-3-8910 with a bigger frequency range, duty cycles, configurable noise and per-channel envelopes!",
        null,
        map(),
        ay8930PostEffectHandlerMap
      );
      def(DivSystem.VIC20,
        "Commodore VIC-20", null, 0x85, 0, 4, 4, 4,
        false, true, 0, false, 0, 0, 0,
        "Commodore's successor to the PET.\nits square wave channels are more than just square...",
        null,
        waveOnlyEffectHandlerMap
      );
      def(DivSystem.PET,
        "Commodore PET", null, 0x86, 0, 1, 1, 1,
        false, true, 0, false, 0, 0, 0,
        "one channel of 1-bit wavetable which is better (and worse) than the PC Speaker.",
        null,
        waveOnlyEffectHandlerMap
      );
      def(DivSystem.SNES,
        "SNES", null, 0x87, 0, 8, 8, 8,
        false, true, 0, false, 1<<DivSample.DEPTH_BRR, 0, 16,
        "FM? nah... samples! Nintendo's answer to Sega.",
        null,
        map(e(0x18, new EffectHandler(DivCmd.SNES_ECHO_ENABLE, "18xx: Enable echo buffer")),
          e(0x19, new EffectHandler(DivCmd.SNES_ECHO_DELAY, "19xx: Set echo delay (0 to F)")),
          e(0x1a, new EffectHandler(DivCmd.SNES_ECHO_VOL_LEFT, "1Axx: Set left echo volume")),
          e(0x1b, new EffectHandler(DivCmd.SNES_ECHO_VOL_RIGHT, "1Bxx: Set right echo volume")),
          e(0x1c, new EffectHandler(DivCmd.SNES_ECHO_FEEDBACK, "1Cxx: Set echo feedback")),
          e(0x1e, new EffectHandler(DivCmd.SNES_GLOBAL_VOL_LEFT, "1Exx: Set dry output volume (left)")),
          e(0x1f, new EffectHandler(DivCmd.SNES_GLOBAL_VOL_RIGHT, "1Fxx: Set dry output volume (right)")),
          e(0x30, new EffectHandler(DivCmd.SNES_ECHO_FIR, "30xx: Set echo filter coefficient 0",constVal(0),effectVal)),
          e(0x31, new EffectHandler(DivCmd.SNES_ECHO_FIR, "31xx: Set echo filter coefficient 1",constVal(1),effectVal)),
          e(0x32, new EffectHandler(DivCmd.SNES_ECHO_FIR, "32xx: Set echo filter coefficient 2",constVal(2),effectVal)),
          e(0x33, new EffectHandler(DivCmd.SNES_ECHO_FIR, "33xx: Set echo filter coefficient 3",constVal(3),effectVal)),
          e(0x34, new EffectHandler(DivCmd.SNES_ECHO_FIR, "34xx: Set echo filter coefficient 4",constVal(4),effectVal)),
          e(0x35, new EffectHandler(DivCmd.SNES_ECHO_FIR, "35xx: Set echo filter coefficient 5",constVal(5),effectVal)),
          e(0x36, new EffectHandler(DivCmd.SNES_ECHO_FIR, "36xx: Set echo filter coefficient 6",constVal(6),effectVal)),
          e(0x37, new EffectHandler(DivCmd.SNES_ECHO_FIR, "37xx: Set echo filter coefficient 7",constVal(7),effectVal))),
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Toggle noise mode")),
          e(0x12, new EffectHandler(DivCmd.SNES_ECHO, "12xx: Toggle echo on this channel")),
          e(0x13, new EffectHandler(DivCmd.SNES_PITCH_MOD, "13xx: Toggle pitch modulation")),
          e(0x14, new EffectHandler(DivCmd.SNES_INVERT, "14xy: Toggle invert (x: left; y: right)")),
          e(0x15, new EffectHandler(DivCmd.SNES_GAIN_MODE, "15xx: Set envelope mode (0: ADSR, 1: gain/direct, 2: dec, 3: exp, 4: inc, 5: bent)")),
          e(0x16, new EffectHandler(DivCmd.SNES_GAIN, "16xx: Set gain (00 to 7F if direct; 00 to 1F otherwise)")),
          e(0x1d, new EffectHandler(DivCmd.STD_NOISE_FREQ, "1Dxx: Set noise frequency (00 to 1F)")),
          e(0x20, new EffectHandler(DivCmd.FM_AR, "20xx: Set attack (0 to F)")),
          e(0x21, new EffectHandler(DivCmd.FM_DR, "21xx: Set decay (0 to 7)")),
          e(0x22, new EffectHandler(DivCmd.FM_SL, "22xx: Set sustain (0 to 7)")),
          e(0x23, new EffectHandler(DivCmd.FM_RR, "23xx: Set release (00 to 1F)")))
      );
      def(DivSystem.VRC6,
        "Konami VRC6", null, 0x88, 0, 3, 3, 3,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "an expansion chip for the Famicom, featuring a quirky sawtooth channel.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle (pulse: 0 to 7)")))
      );
      def(DivSystem.OPLL,
        "Yamaha YM2413 (OPLL)", null, 0x89, 0, 9, 9, 9,
        true, false, 0x150, false, 0, 0, 0,
        "cost-reduced version of the OPL with 16 patches and only one of them is user-configurable.",
        null,
        fmEffectHandlerMap,
        fmOPLLPostEffectHandlerMap
      );
    }

    private static void register3() {
      def(DivSystem.FDS,
        "Famicom Disk System (chip)", null, 0x8a, 0, 1, 1, 1,
        false, true, 0x161, false, 0, 64, 64,
        "a disk drive for the Famicom which also contains one wavetable channel.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform"))),
        map(e(0x11, new EffectHandler(DivCmd.FDS_MOD_DEPTH, "11xx: Set modulation depth")),
          e(0x12, new EffectHandler(DivCmd.FDS_MOD_HIGH, "12xy: Set modulation speed high byte (x: enable; y: value)")),
          e(0x13, new EffectHandler(DivCmd.FDS_MOD_LOW, "13xx: Set modulation speed low byte")),
          e(0x14, new EffectHandler(DivCmd.FDS_MOD_POS, "14xx: Set modulator position")),
          e(0x15, new EffectHandler(DivCmd.FDS_MOD_WAVE, "15xx: Set modulator table to waveform")),
          e(0x16, new EffectHandler(DivCmd.FDS_MOD_AUTO, "16xy: Automatic modulation speed (x: numerator; y: denominator)")))
      );
      def(DivSystem.MMC5,
        "MMC5", null, 0x8b, 0, 3, 3, 3,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "an expansion chip for the Famicom, featuring a little-known PCM channel.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle/noise mode (pulse: 0 to 3; noise: 0 or 1)")))
      );
      def(DivSystem.N163,
        "Namco 163", null, 0x8c, 0, 8, 1, 8,
        false, true, 0, false, 0, 0, 16,
        "an expansion chip for the Famicom, with full wavetable.",
        null,
        map(e(0x18, new EffectHandler(DivCmd.N163_CHANNEL_LIMIT, "18xx: Change channel limits (0 to 7, x + 1)")),
          e(0x20, new EffectHandler(DivCmd.N163_GLOBAL_WAVE_LOAD, "20xx: Load a waveform into memory")),
          e(0x21, new EffectHandler(DivCmd.N163_GLOBAL_WAVE_LOADPOS, "21xx: Set position for wave load"))),
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Select waveform")),
          e(0x11, new EffectHandler(DivCmd.N163_WAVE_POSITION, "11xx: Set waveform playback position in RAM",effectVal,constVal(1))),
          e(0x12, new EffectHandler(DivCmd.N163_WAVE_LENGTH, "12xx: Set waveform playback length in RAM (04 to FC in steps of 4)",effectVal,constVal(1))),
          e(0x15, new EffectHandler(DivCmd.N163_WAVE_POSITION, "15xx: Set waveform load position",effectVal,constVal(2))),
          e(0x16, new EffectHandler(DivCmd.N163_WAVE_LENGTH, "16xx: Set waveform load length (04 to FC in steps of 4)",effectVal,constVal(2))),
          e(0x1a, new EffectHandler(DivCmd.N163_WAVE_POSITION, "1Axx: Set waveform playback and load position in RAM",effectVal,constVal(3))),
          e(0x1b, new EffectHandler(DivCmd.N163_WAVE_LENGTH, "1Bxx: Set waveform playback and load length in RAM (04 to FC in steps of 4)",effectVal,constVal(3))))
      );
      def(DivSystem.YM2203,
        "Yamaha YM2203 (OPN)", null, 0x8d, 0, 6, 6, 6,
        true, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "cost-reduced version of the OPM with a different register layout and no stereo...\n...but it has a built-in AY-3-8910! (actually an YM2149)",
        null,
        fmEffectHandlerMap,
        fmOPNPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2203_EXT,
        "Yamaha YM2203 (OPN) Extended Channel 3", null, 0xb6, 0, 9, 9, 9,
        true, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "cost-reduced version of the OPM with a different register layout and no stereo...\n...but it has a built-in AY-3-8910! (actually an YM2149)\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.",
        null,
        fmOPNPostEffectHandlerMap,
        fmExtChEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2203_CSM,
        "Yamaha YM2203 (OPN) CSM", null, 0xc3, 0, 10, 10, 10,
        true, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "cost-reduced version of the OPM with a different register layout and no stereo...\n...but it has a built-in AY-3-8910! (actually an YM2149)\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.\nthis one includes CSM mode control for special effects on Channel 3.",
        null,
        fmOPNPostEffectHandlerMap,
        fmExtChEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2608,
        "Yamaha YM2608 (OPNA)", null, 0x8e, 0, 16, 16, 16,
        true, true, 0x151, false, (1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "OPN but twice the FM channels, stereo makes a come-back and has rhythm and ADPCM channels.",
        null,
        fmEffectHandlerMap,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2608_EXT,
        "Yamaha YM2608 (OPNA) Extended Channel 3", null, 0xb7, 0, 19, 19, 19,
        true, true, 0x151, false, (1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "OPN but twice the FM channels, stereo makes a come-back and has rhythm and ADPCM channels.\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmExtChEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2608_CSM,
        "Yamaha YM2608 (OPNA) CSM", null, 0xc4, 0, 20, 20, 20,
        true, true, 0x151, false, (1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "OPN but twice the FM channels, stereo makes a come-back and has rhythm and ADPCM channels.\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.\nthis one includes CSM mode control for special effects on Channel 3.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmExtChEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.OPL,
        "Yamaha YM3526 (OPL)", null, 0x8f, 0, 9, 9, 9,
        true, false, 0x151, false, 0, 0, 0,
        "OPN, but what if you only had two operators, no stereo, no detune and a lower ADSR parameter range?",
        null,
        fmEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
    }

    private static void register4() {
      def(DivSystem.OPL2,
        "Yamaha YM3812 (OPL2)", null, 0x90, 0, 9, 9, 9,
        true, false, 0x151, false, 0, 0, 0,
        "OPL, but what if you had more waveforms to choose than the normal sine?",
        null,
        fmEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.OPL3,
        "Yamaha YMF262 (OPL3)", null, 0x91, 0, 18, 18, 18,
        true, false, 0x151, false, 0, 0, 0,
        "OPL2, but what if you had twice the channels, 4-op mode, stereo and even more waveforms?",
        null,
        fmEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.MULTIPCM,
        "MultiPCM", null, 0x92, 0, 28, 28, 28,
        false, true, 0x161, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_12BIT), 0, 0,
        "how many channels of PCM do you want?\nMultiPCM: yes",
        null,
        map(),
        multiPCMPostEffectHandlerMap
      );
      def(DivSystem.PCSPKR,
        "PC Speaker", null, 0x93, 0, 1, 1, 1,
        false, true, 0, false, 0, 0, 0,
        "good luck! you get one square and no volume control.",
        null
      );
      def(DivSystem.PONG,
        "Pong", null, 0xfc, 0, 1, 1, 1,
        false, true, 0, false, 0, 0, 0,
        "please don't use this chip. it was added as a joke.",
        null
      );
      def(DivSystem.POKEY,
        "POKEY", null, 0x94, 0, 4, 4, 4,
        false, true, 0x161, false, 0, 0, 0,
        "TIA, but better and more flexible.\nused in the Atari 8-bit family of computers (400/800/XL/XE).",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform (0 to 7)")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set AUDCTL")),
          e(0x12, new EffectHandler(DivCmd.STD_NOISE_FREQ, "12xx: Toggle two-tone mode")))
      );
      def(DivSystem.RF5C68,
        "Ricoh RF5C68", null, 0x95, 0, 8, 8, 8,
        false, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this is like SNES' sound chip but without interpolation and the rest of nice bits.",
        null
      );
      def(DivSystem.SWAN,
        "WonderSwan", null, 0x96, 0, 4, 4, 4,
        false, true, 0x171, false, 1<<DivSample.DEPTH_8BIT, 32, 16,
        "developed by the makers of the Game Boy and the Virtual Boy...",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Setup noise mode (0: disabled; 1-8: enabled/tap)")),
          e(0x12, new EffectHandler(DivCmd.WS_SWEEP_TIME, "12xx: Setup sweep period (0: disabled; 1-20: enabled/period)")),
          e(0x13, new EffectHandler(DivCmd.WS_SWEEP_AMOUNT, "13xx: Set sweep amount"))),
        map(e(0x20, new EffectHandler(DivCmd.WS_GLOBAL_SPEAKER_VOLUME, "20xx: Set internal speaker loudness (0-1: 100%, 2-3: 200%, 4-7: 400%, 8: 800%)")))
      );
      def(DivSystem.OPZ,
        "Yamaha YM2414 (OPZ)", null, 0x98, 0, 8, 8, 8,
        true, false, 0x150, false, 0, 0, 0,
        "like OPM, but with more waveforms, fixed frequency mode and totally... undocumented.\nused in the Yamaha TX81Z and some other synthesizers.",
        null,
        map(e(0x2f, new EffectHandler(DivCmd.FM_HARD_RESET, "2Fxx: Toggle hard envelope reset on new notes"))),
        fmOPZPostEffectHandlerMap
      );
      def(DivSystem.POKEMINI,
        "Pokémon Mini", null, 0x99, 0, 1, 1, 1,
        false, true, 0, false, 0, 0, 0,
        "this one is like PC Speaker but has duty cycles.",
        null
      );
    }

    private static void register5() {
      def(DivSystem.SEGAPCM,
        "SegaPCM", null, 0x9b, 0, 16, 8, 16,
        false, true, 0x151, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "used in some Sega arcade boards (like OutRun), and usually paired with a YM2151.",
        null,
        map(),
        segaPCMPostEffectHandlerMap
      );
      def(DivSystem.VBOY,
        "Virtual Boy", null, 0x9c, 0, 6, 6, 6,
        false, true, 0x171, false, 1<<DivSample.DEPTH_8BIT, 32, 64,
        "a console which failed to sell well due to its headache-inducing features.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set noise length (0 to 7)")),
          e(0x12, new EffectHandler(DivCmd.STD_NOISE_FREQ, "12xy: Setup envelope (x: enabled/loop (1: enable, 3: enable+loop); y: speed/direction (0-7: down, 8-F: up))")),
          e(0x13, new EffectHandler(DivCmd.GB_SWEEP_TIME, "13xy: Setup sweep (x: speed; y: shift; channel 5 only)")),
          e(0x14, new EffectHandler(DivCmd.FDS_MOD_DEPTH, "14xy: Setup modulation (x: enabled/loop (1: enable, 3: enable+loop); y: speed; channel 5 only)")),
          e(0x15, new EffectHandler(DivCmd.FDS_MOD_WAVE, "15xx: Set modulation waveform (x: wavetable; channel 5 only)")))
      );
      def(DivSystem.VRC7,
        "Konami VRC7", null, 0x9d, 0, 6, 6, 6,
        true, false, 0x151, false, 0, 0, 0,
        "like OPLL, but even more cost reductions applied. three FM channels went missing, and drums mode did as well...",
        null,
        fmEffectHandlerMap,
        fmOPLLPostEffectHandlerMap
      );
      def(DivSystem.YM2610B,
        "Yamaha YM2610B (OPNB2)", null, 0x9e, 0, 16, 16, 16,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "so Taito asked Yamaha if they could get the two missing FM channels back, and Yamaha gladly provided them with this chip.",
        null,
        fmEffectHandlerMap,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.SFX_BEEPER,
        "ZX Spectrum Beeper", null, 0x9f, 0, 6, 6, 6,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "the ZX Spectrum only had a basic beeper capable of...\n...a bunch of thin pulses and tons of other interesting stuff!\nFurnace provides a thin pulse system.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set pulse width")),
          e(0x17, new EffectHandler(DivCmd.SAMPLE_MODE, "17xx: Trigger overlay drum")))
      );
      def(DivSystem.YM2612_EXT,
        "Yamaha YM2612 (OPN2) Extended Channel 3", null, 0xa0, 0, 9, 9, 9,
        true, false, 0x150, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is mostly known for being in the Sega Genesis (but it also was on the FM Towns computer).\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.",
        null,
        fmOPN2EffectHandlerMap,
        fmOPN2PostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.YM2612_CSM,
        "Yamaha YM2612 (OPN2) CSM", null, 0xc1, 0, 10, 10, 10,
        true, false, 0x150, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is mostly known for being in the Sega Genesis (but it also was on the FM Towns computer).\nthis one includes CSM mode control for special effects on Channel 3.",
        null,
        fmOPN2EffectHandlerMap,
        fmOPN2PostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.SCC,
        "Konami SCC", null, 0xa1, 0, 5, 5, 5,
        false, true, 0x161, false, 0, 32, 256,
        "a wavetable chip made by Konami for use with the MSX.\nthe last channel shares its wavetable with the previous one though.",
        null,
        waveOnlyEffectHandlerMap,
        SCCPostEffectHandlerMap
      );
      def(DivSystem.OPL_DRUMS,
        "Yamaha YM3526 (OPL) with drums", null, 0xa2, 0, 11, 11, 11,
        true, false, 0x151, false, 0, 0, 0,
        "the OPL chip but with drums mode enabled.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.OPL2_DRUMS,
        "Yamaha YM3812 (OPL2) with drums", null, 0xa3, 0, 11, 11, 11,
        true, false, 0x151, false, 0, 0, 0,
        "the OPL2 chip but with drums mode enabled.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
    }

    private static void register6() {
      def(DivSystem.OPL3_DRUMS,
        "Yamaha YMF262 (OPL3) with drums", null, 0xa4, 0, 20, 20, 20,
        true, false, 0x151, false, 0, 0, 0,
        "the OPL3 chip but with drums mode enabled.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.YM2610_FULL,
        "Yamaha YM2610 (OPNB)", null, 0xa5, 0, 14, 14, 14,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "this chip was used in SNK's Neo Geo arcade board and video game console.\nit's like OPNA but the rhythm channels are ADPCM channels and two FM channels went missing.",
        null,
        fmEffectHandlerMap,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap
      );
      def(DivSystem.YM2610_FULL_EXT,
        "Yamaha YM2610 (OPNB) Extended Channel 2", null, 0xa6, 0, 17, 17, 17,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "this chip was used in SNK's Neo Geo arcade board and video game console.\nit's like OPNA but the rhythm channels are ADPCM channels and two FM channels went missing.\nthis one is in Extended Channel mode, which turns the second FM channel into four operators with independent notes/frequencies.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.YM2610_CSM,
        "Yamaha YM2610 (OPNB) CSM", null, 0xc2, 0, 18, 18, 18,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "this chip was used in SNK's Neo Geo arcade board and video game console.\nit's like OPNA but the rhythm channels are ADPCM channels and two FM channels went missing.\nthis one includes CSM mode control for special effects on Channel 2.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.OPLL_DRUMS,
        "Yamaha YM2413 (OPLL) with drums", null, 0xa7, 0, 11, 11, 11,
        true, false, 0x150, false, 0, 0, 0,
        "the OPLL chip but with drums mode turned on.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPLLPostEffectHandlerMap
      );
      lynxEffectHandlerMap=new EffectHandlerMap();
      lynxLFSRHandler=new EffectHandler(DivCmd.LYNX_LFSR_LOAD, "3xxx: Load LFSR (0 to FFF)", effectValLong(12));
      for (int i=0; i<16; i++) {
        lynxEffectHandlerMap.emplace(0x30+i, lynxLFSRHandler);
      }
      def(DivSystem.LYNX,
        "Atari Lynx", null, 0xa8, 0, 4, 4, 4,
        false, true, 0x172, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "a portable console made by Atari. it has all of Atari's trademark waveforms.",
        null,
        map(),
        lynxEffectHandlerMap
      );
      qSoundEffectHandlerMap=map(
          e(0x10, new EffectHandler(DivCmd.QSOUND_ECHO_FEEDBACK, "10xx: Set echo feedback level (00 to FF)")),
          e(0x11, new EffectHandler(DivCmd.QSOUND_ECHO_LEVEL, "11xx: Set channel echo level (00 to FF)")),
          e(0x12, new EffectHandler(DivCmd.QSOUND_SURROUND, "12xx: Toggle QSound algorithm (0: disabled; 1: enabled)")));
      qSoundEchoDelayHandler=new EffectHandler(DivCmd.QSOUND_ECHO_DELAY, "3xxx: Set echo delay buffer length (000 to AA5)", effectValLong(12));
      for (int i=0; i<16; i++) {
        qSoundEffectHandlerMap.emplace(0x30+i, qSoundEchoDelayHandler);
      }
      def(DivSystem.QSOUND,
        "Capcom QSound", null, 0xe0, 0, 19, 19, 19,
        false, true, 0x161, false, (1<<DivSample.DEPTH_QSOUND_ADPCM)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "used in some of Capcom's arcade boards. surround-like sampled sound with echo.",
        null,
        qSoundEffectHandlerMap
      );
      def(DivSystem.VERA,
        "VERA", null, 0xac, 0, 17, 17, 17,
        false, true, 0, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_16BIT), 0, 0,
        "the chip used in a computer design created by The 8-Bit Guy.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.WAVE, "20xx: Set waveform")),
          e(0x22, new EffectHandler(DivCmd.STD_NOISE_MODE, "22xx: Set duty cycle (0 to 3F)")))
      );
      def(DivSystem.YM2610B_EXT,
        "Yamaha YM2610B (OPNB2) Extended Channel 3", null, 0xde, 0, 19, 19, 19,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "so Taito asked Yamaha if they could get the two missing FM channels back, and Yamaha gladly provided them with this chip.\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.YM2610B_CSM,
        "Yamaha YM2610B (OPNB2) CSM", null, 0xc5, 0, 20, 20, 20,
        true, false, 0x151, false, (1<<DivSample.DEPTH_ADPCM_A)|(1<<DivSample.DEPTH_ADPCM_B)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "so Taito asked Yamaha if they could get the two missing FM channels back, and Yamaha gladly provided them with this chip.\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.\nthis one includes CSM mode control for special effects on Channel 3.",
        null,
        fmOPNAPostEffectHandlerMap,
        fmOPNTestPostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
    }

    private static void register7() {
      def(DivSystem.SEGAPCM_COMPAT,
        "SegaPCM (compatible 5-channel mode)", null, 0xa9, 0, 5, 5, 5,
        false, true, 0x151, true, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "<COMPOUND SYSTEM!>",
        null
      );
      def(DivSystem.X1_010,
        "Seta/Allumer X1-010", null, 0xb0, 0, 16, 16, 16,
        false, true, 0x171, false, 1<<DivSample.DEPTH_8BIT, 128, 256,
        "a sound chip used in several Seta/Allumer-manufactured arcade boards with too many channels of wavetable sound, which also are capable of sampled sound.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.X1_010_ENVELOPE_SHAPE, "11xx: Set envelope shape")),
          e(0x12, new EffectHandler(DivCmd.X1_010_SAMPLE_BANK_SLOT, "12xx: Set sample bank slot (0 to 7)"))),
        map(e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set PCM frequency (1 to FF)")),
          e(0x22, new EffectHandler(DivCmd.X1_010_ENVELOPE_MODE, "22xx: Set envelope mode (bit 0: enable; bit 1: one-shot; bit 2: split shape to L/R; bit 3/5: H.invert right/left; bit 4/6: V.invert right/left)")),
          e(0x23, new EffectHandler(DivCmd.X1_010_ENVELOPE_PERIOD, "23xx: Set envelope period")),
          e(0x25, new EffectHandler(DivCmd.X1_010_ENVELOPE_SLIDE, "25xx: Envelope slide up")),
          e(0x26, new EffectHandler(DivCmd.X1_010_ENVELOPE_SLIDE, "26xx: Envelope slide down", negEffectVal)),
          e(0x29, new EffectHandler(DivCmd.X1_010_AUTO_ENVELOPE, "29xy: Set auto-envelope (x: numerator; y: denominator)")))
      );
      def(DivSystem.BUBSYS_WSG,
        "Konami Bubble System WSG", null, 0xad, 0, 2, 2, 2,
        false, true, 0, false, 0, 32, 16,
        "this is the wavetable part of the Bubble System, which also had two AY-3-8910s.",
        null,
        map(),
        waveOnlyEffectHandlerMap
      );
      def(DivSystem.OPL4,
        "Yamaha YMF278B (OPL4)", null, 0xae, 0, 42, 42, 42,
        true, true, 0x151, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_12BIT)|(1<<DivSample.DEPTH_16BIT), 0, 0,
        "like OPL3, but this time it also has a 24-channel version of MultiPCM.",
        null,
        fmEffectHandlerMap,
        fmOPL4PostEffectHandlerMap
      );
      def(DivSystem.OPL4_DRUMS,
        "Yamaha YMF278B (OPL4) with drums", null, 0xaf, 0, 44, 44, 44,
        true, true, 0x151, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_12BIT)|(1<<DivSample.DEPTH_16BIT), 0, 0,
        "the OPL4 but with drums mode turned on.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPL4PostEffectHandlerMap
      );
      es5506PreEffectHandlerMap=map(
          e(0x11, new EffectHandler(DivCmd.ES5506_FILTER_MODE, "11xx: Set filter mode (00 to 03)",effectValAnd(3))),
          e(0x14, new EffectHandler(DivCmd.ES5506_FILTER_K1, "14xx: Set filter coefficient K1 low byte (00 to FF)",effectValShift(0),constVal(0x00ff))),
          e(0x15, new EffectHandler(DivCmd.ES5506_FILTER_K1, "15xx: Set filter coefficient K1 high byte (00 to FF)",effectValShift(8),constVal(0xff00))),
          e(0x16, new EffectHandler(DivCmd.ES5506_FILTER_K2, "16xx: Set filter coefficient K2 low byte (00 to FF)",effectValShift(0),constVal(0x00ff))),
          e(0x17, new EffectHandler(DivCmd.ES5506_FILTER_K2, "17xx: Set filter coefficient K2 high byte (00 to FF)",effectValShift(8),constVal(0xff00))),
          e(0x18, new EffectHandler(DivCmd.ES5506_FILTER_K1_SLIDE, "18xx: Set filter coefficient K1 slide up (00 to FF)",effectVal,constVal(0))),
          e(0x19, new EffectHandler(DivCmd.ES5506_FILTER_K1_SLIDE, "19xx: Set filter coefficient K1 slide down (00 to FF)",effectVal,constVal(1))),
          e(0x1a, new EffectHandler(DivCmd.ES5506_FILTER_K2_SLIDE, "1Axx: Set filter coefficient K2 slide up (00 to FF)",effectVal,constVal(0))),
          e(0x1b, new EffectHandler(DivCmd.ES5506_FILTER_K2_SLIDE, "1Bxx: Set filter coefficient K2 slide down (00 to FF)",effectVal,constVal(1))),
          e(0x22, new EffectHandler(DivCmd.ES5506_ENVELOPE_LVRAMP, "22xx: Set envelope left volume ramp (signed) (00 to FF)",effectVal)),
          e(0x23, new EffectHandler(DivCmd.ES5506_ENVELOPE_RVRAMP, "23xx: Set envelope right volume ramp (signed) (00 to FF)",effectVal)),
          e(0x24, new EffectHandler(DivCmd.ES5506_ENVELOPE_K1RAMP, "24xx: Set envelope filter coefficient k1 ramp (signed) (00 to FF)",effectVal,constVal(0))),
          e(0x25, new EffectHandler(DivCmd.ES5506_ENVELOPE_K1RAMP, "25xx: Set envelope filter coefficient k1 ramp (signed, slower) (00 to FF)",effectVal,constVal(1))),
          e(0x26, new EffectHandler(DivCmd.ES5506_ENVELOPE_K2RAMP, "26xx: Set envelope filter coefficient k2 ramp (signed) (00 to FF)",effectVal,constVal(0))),
          e(0x27, new EffectHandler(DivCmd.ES5506_ENVELOPE_K2RAMP, "27xx: Set envelope filter coefficient k2 ramp (signed, slower) (00 to FF)",effectVal,constVal(1))),
          e(0xdf, new EffectHandler(DivCmd.SAMPLE_DIR, "DFxx: Set sample playback direction (0: normal; 1: reverse)")));
      es5506PostEffectHandlerMap=map(
          e(0x12, new EffectHandler(DivCmd.ES5506_PAUSE, "120x: Set pause (bit 0)",effectValAnd(1))));
      es5506ECountHandler=new EffectHandler(DivCmd.ES5506_ENVELOPE_COUNT, "2xxx: Set envelope count (000 to 1FF)", effectValLong(9));
      es5506K1Handler=new EffectHandler(DivCmd.ES5506_FILTER_K1, "3xxx: Set filter coefficient K1 (000 to FFF)", effectValLongShift(12,4),constVal(0xfff0));
      es5506K2Handler=new EffectHandler(DivCmd.ES5506_FILTER_K2, "4xxx: Set filter coefficient K2 (000 to FFF)", effectValLongShift(12,4),constVal(0xfff0));
      for (int i=0; i<2; i++) es5506PreEffectHandlerMap.emplace(0x20+i,es5506ECountHandler);
      for (int i=0; i<16; i++) es5506PreEffectHandlerMap.emplace(0x30+i, es5506K1Handler);
      for (int i=0; i<16; i++) es5506PreEffectHandlerMap.emplace(0x40+i, es5506K2Handler);
      def(DivSystem.ES5506,
        "Ensoniq ES5506", null, 0xb1, 0, 32, 5, 32,
        false, true, 0, false, (1<<DivSample.DEPTH_16BIT), 0, 0,
        "a sample chip made by Ensoniq, which is the basis for the GF1 chip found in Gravis' Ultrasound cards.",
        null,
        es5506PreEffectHandlerMap,
        es5506PostEffectHandlerMap
      );
      def(DivSystem.Y8950,
        "Yamaha Y8950", null, 0xb2, 0, 10, 10, 10,
        true, false, 0x151, false, 1<<DivSample.DEPTH_ADPCM_B, 0, 0,
        "like OPL but with an ADPCM channel.",
        null,
        fmEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.Y8950_DRUMS,
        "Yamaha Y8950 with drums", null, 0xb3, 0, 12, 12, 12,
        true, false, 0x151, false, 1<<DivSample.DEPTH_ADPCM_B, 0, 0,
        "the Y8950 chip, in drums mode.",
        null,
        fmOPLDrumsEffectHandlerMap,
        fmOPLPostEffectHandlerMap
      );
      def(DivSystem.SCC_PLUS,
        "Konami SCC+", null, 0xb4, 0, 5, 5, 5,
        false, true, 0x161, false, 0, 32, 256,
        "this is a variant of Konami's SCC chip with the last channel's wavetable being independent.",
        null,
        waveOnlyEffectHandlerMap,
        SCCPostEffectHandlerMap
      );
      suEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform (0 to 7)")),
        e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set pulse width (0 to 7F)")),
        e(0x13, new EffectHandler(DivCmd.C64_RESONANCE, "13xx: Set resonance (0 to FF)")),
        e(0x14, new EffectHandler(DivCmd.C64_FILTER_MODE, "14xx: Set filter mode (bit 0: ring mod; bit 1: low pass; bit 2: high pass; bit 3: band pass)")),
        e(0x15, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_LOW, "15xx: Set frequency sweep period low byte", constVal(0), effectVal)),
        e(0x16, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_HIGH, "16xx: Set frequency sweep period high byte", constVal(0), effectVal)),
        e(0x17, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_LOW, "17xx: Set volume sweep period low byte", constVal(1), effectVal)),
        e(0x18, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_HIGH, "18xx: Set volume sweep period high byte", constVal(1), effectVal)),
        e(0x19, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_LOW, "19xx: Set cutoff sweep period low byte", constVal(2), effectVal)),
        e(0x1a, new EffectHandler(DivCmd.SU_SWEEP_PERIOD_HIGH, "1Axx: Set cutoff sweep period high byte", constVal(2), effectVal)),
        e(0x1b, new EffectHandler(DivCmd.SU_SWEEP_BOUND, "1Bxx: Set frequency sweep boundary", constVal(0), effectVal)),
        e(0x1c, new EffectHandler(DivCmd.SU_SWEEP_BOUND, "1Cxx: Set volume sweep boundary", constVal(1), effectVal)),
        e(0x1d, new EffectHandler(DivCmd.SU_SWEEP_BOUND, "1Dxx: Set cutoff sweep boundary", constVal(2), effectVal)),
        e(0x1e, new EffectHandler(DivCmd.SU_SYNC_PERIOD_LOW, "1Exx: Set phase reset period low byte")),
        e(0x1f, new EffectHandler(DivCmd.SU_SYNC_PERIOD_HIGH, "1Fxx: Set phase reset period high byte")),
        e(0x20, new EffectHandler(DivCmd.SU_SWEEP_ENABLE, "20xx: Toggle frequency sweep (bit 0-6: speed; bit 7: direction is up)", constVal(0), effectVal)),
        e(0x21, new EffectHandler(DivCmd.SU_SWEEP_ENABLE, "21xx: Toggle volume sweep (bit 0-4: speed; bit 5: direction is up; bit 6: loop; bit 7: alternate)", constVal(1), effectVal)),
        e(0x22, new EffectHandler(DivCmd.SU_SWEEP_ENABLE, "22xx: Toggle cutoff sweep (bit 0-6: speed; bit 7: direction is up)", constVal(2), effectVal)),
        e(0x23, new EffectHandler(DivCmd.C64_PW_SLIDE, "23xx: Pulse width slide up", effectVal, constVal(1))),
        e(0x24, new EffectHandler(DivCmd.C64_PW_SLIDE, "24xx: Pulse width slide down", effectVal, constVal(-1))),
        e(0x25, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "25xx: Filter cutoff slide up", effectVal, constVal(1))),
        e(0x26, new EffectHandler(DivCmd.C64_CUTOFF_SLIDE, "26xx: Filter cutoff slide down", effectVal, constVal(-1))));
      suCutoffHandler=new EffectHandler(DivCmd.C64_FINE_CUTOFF, "4xxx: Set cutoff (0 to FFF)", effectValLong(12));
      for (int i=0; i<16; i++) {
        suEffectHandlerMap.emplace(0x40+i, suCutoffHandler);
      }
      def(DivSystem.SOUND_UNIT,
        "tildearrow Sound Unit", null, 0xb5, 0, 8, 8, 8,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "tildearrow's fantasy sound chip. put SID, AY and VERA in a blender, and you get this!",
        null,
        map(),
        suEffectHandlerMap
      );
    }

    private static void register8() {
      def(DivSystem.MSM6295,
        "OKI MSM6295", null, 0xaa, 0, 4, 4, 4,
        false, true, 0x161, false, 1<<DivSample.DEPTH_VOX, 0, 0,
        "an ADPCM sound chip manufactured by OKI and used in many arcade boards.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set chip output rate (0: clock/132; 1: clock/165)")))
      );
      def(DivSystem.MSM6258,
        "OKI MSM6258", null, 0xab, 0, 1, 1, 1,
        false, true, 0x150, false, 1<<DivSample.DEPTH_VOX, 0, 0,
        "an ADPCM sound chip manufactured by OKI and used in the Sharp X68000.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set frequency divider (0-2)")),
          e(0x21, new EffectHandler(DivCmd.SAMPLE_MODE, "21xx: Select clock rate (0: full; 1: half)")))
      );
      def(DivSystem.YMZ280B,
        "Yamaha YMZ280B (PCMD8)", null, 0xb8, 0, 8, 8, 8,
        false, true, 0x151, false, 1<<DivSample.DEPTH_YMZ_ADPCM, 0, 0,
        "used in some arcade boards. Can play back either 4-bit ADPCM, 8-bit PCM or 16-bit PCM.",
        null
      );
      namcoEffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")));
      namcoC30EffectHandlerMap=map(
        e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
        e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Toggle noise mode")));
      def(DivSystem.NAMCO,
        "Namco WSG", null, 0xb9, 0, 3, 3, 3,
        false, true, 0, false, 0, 32, 16,
        "a wavetable sound chip used in Pac-Man, among other early Namco arcade games.",
        null,
        namcoEffectHandlerMap
      );
      def(DivSystem.NAMCO_15XX,
        "Namco C15 WSG", null, 0xba, 0, 8, 8, 8,
        false, true, 0, false, 0, 32, 16,
        "successor of the original Namco WSG chip, used in later Namco arcade games.",
        null,
        namcoEffectHandlerMap
      );
      def(DivSystem.NAMCO_CUS30,
        "Namco C30 WSG", null, 0xbb, 0, 8, 8, 8,
        false, true, 0, false, 0, 32, 16,
        "like Namco C15 but with stereo sound.",
        null,
        namcoC30EffectHandlerMap
      );
      def(DivSystem.MSM5232,
        "OKI MSM5232", null, 0xbc, 0, 8, 8, 8,
        false, true, 0, false, 0, 0, 0,
        "a square wave additive synthesis chip made by OKI. used in some arcade machines and instruments.",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xy: Set group control (x: sustain; y: part toggle bitmask)")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set noise mode")),
          e(0x12, new EffectHandler(DivCmd.FM_AR, "12xx: Set group attack (0 to 5)")),
          e(0x13, new EffectHandler(DivCmd.FM_DR, "13xx: Set group decay (0 to 11)")))
      );
      def(DivSystem.YM2612_DUALPCM,
        "Yamaha YM2612 (OPN2) with DualPCM", null, 0xbe, 0, 7, 7, 7,
        true, false, 0x150, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is mostly known for being in the Sega Genesis (but it also was on the FM Towns computer).\nthis system uses software mixing to provide two sample channels.",
        null,
        fmOPN2EffectHandlerMap,
        fmOPN2PostEffectHandlerMap
      );
      def(DivSystem.YM2612_DUALPCM_EXT,
        "Yamaha YM2612 (OPN2) Extended Channel 3 with DualPCM and CSM", null, 0xbd, 0, 11, 11, 11,
        true, false, 0x150, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip is mostly known for being in the Sega Genesis (but it also was on the FM Towns computer).\nthis system uses software mixing to provide two sample channels.\nthis one is in Extended Channel mode, which turns the third FM channel into four operators with independent notes/frequencies.\nthis one includes CSM mode control for special effects on Channel 3.",
        null,
        fmOPN2EffectHandlerMap,
        fmOPN2PostEffectHandlerMap,
        fmExtChEffectHandlerMap
      );
      def(DivSystem.T6W28,
        "T6W28", null, 0xbf, 0, 4, 4, 4,
        false, true, 0x160, false, 0, 0, 0,
        "an SN76489 derivative used in Neo Geo Pocket, has independent stereo volume and noise channel frequency.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.STD_NOISE_MODE, "20xx: Set noise length (0: short, 1: long)")))
      );
    }

    private static void register9() {
      def(DivSystem.PCM_DAC,
        "Generic PCM DAC", null, 0xc0, 0, 1, 1, 128,
        false, true, 0, false, 1<<DivSample.DEPTH_16BIT, 0, 256,
        "as generic sample playback as it gets.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")))
      );
      def(DivSystem.K007232,
        "Konami K007232", null, 0xc6, 0, 2, 2, 2,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this PCM chip was widely used at Konami arcade boards in 1986-1990.",
        null
      );
      def(DivSystem.GA20,
        "Irem GA20", null, 0xc7, 0, 4, 4, 4,
        false, true, 0x171, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "yet another PCM chip from Irem. like Amiga, but less pitch resolution and no sample loop.",
        null
      );
      def(DivSystem.SUPERVISION,
        "Watara Supervision", null, 0xe3, 0, 4, 4, 4,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "a handheld that was trying to compete with the Game Boy, but it never succeded.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle/noise mode (pulse: 0 to 3; noise: 0 or 1)")))
      );
      def(DivSystem.UPD1771C,
        "NEC μPD1771C-017", null, 0xe5, 0, 4, 4, 4,
        false, true, 0, false, 0, 0, 0,
        "a microcontroller which has been used as a sound generator in the Super Cassette Vision.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.STD_NOISE_MODE, "10xx: Set duty/waveform (bit 0-3: waveform; bit 4: mode)")),
          e(0x12, new EffectHandler(DivCmd.N163_WAVE_POSITION, "12xx: Set waveform position (0-31)")))
      );
      def(DivSystem.SM8521,
        "Sharp SM8521", null, 0xc8, 0, 3, 3, 3,
        false, true, 0, false, 0, 32, 16,
        "a SoC with wavetable sound hardware.\n\nWARNING: NOISE EMULATION IS CURRENTLY INACCURATE DUE TO LACK OF DOCUMENTATION.",
        null,
        waveOnlyEffectHandlerMap
      );
      def(DivSystem.PV1000,
        "Casio PV-1000", null, 0xcb, 0, 3, 3, 3,
        false, true, 0, false, 0, 0, 0,
        "a game console with 3 channels of square wave. it's what happens after fusing TIA and VIC together.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.STD_NOISE_MODE, "10xx: Set ring modulation (0: disable, 1: enable)")))
      );
      def(DivSystem.SFX_BEEPER_QUADTONE,
        "ZX Spectrum Beeper (QuadTone Engine)", null, 0xca, 0, 5, 5, 5,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "another ZX Spectrum beeper system with full PWM pulses and 3-level volume per channel. it also has a pitchable overlay sample channel.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set pulse width")))
      );
      def(DivSystem.K053260,
        "Konami K053260", null, 0xcc, 0, 4, 4, 4,
        false, true, 0x161, false, (1<<DivSample.DEPTH_ADPCM_K)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "this PCM chip was widely used at Konami arcade boards in 1990-1992.",
        null,
        map(e(0xdf, new EffectHandler(DivCmd.SAMPLE_DIR, "DFxx: Set sample playback direction (0: normal; 1: reverse)")))
      );
      def(DivSystem.TED,
        "MOS Technology TED", null, 0xcd, 0, 2, 2, 2,
        false, true, 0, false, 0, 0, 0,
        "two square waves (one may be turned into noise). used in the Commodore Plus/4, 16 and 116.",
        null
      );
    }

    private static void register10() {
      def(DivSystem.C140,
        "Namco C140", null, 0xce, 0, 24, 24, 24,
        false, true, 0x161, false, (1<<DivSample.DEPTH_MULAW)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "Namco's first PCM chip from 1987. it's pretty good for being so.",
        null,
        map()
      );
      def(DivSystem.C219,
        "Namco C219", null, 0xcf, 0, 16, 16, 16,
        false, true, 0x161, false, (1<<DivSample.DEPTH_C219)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "Namco's PCM chip used in their NA-1/2 hardware.\nvery similar to C140, but has noise generator.",
        null,
        map(),
        map(e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set noise mode")),
          e(0x12, new EffectHandler(DivCmd.SNES_INVERT, "12xy: Set invert mode (x: surround; y: invert)")))
      );
      def(DivSystem.ESFM,
        "ESS ES1xxx series (ESFM)", null, 0xd1, 0, 18, 18, 18,
        true, false, 0, false, 0, 0, 0,
        "a unique FM synth featured in PC sound cards.\nbased on the OPL3 design, but with lots of its features extended.",
        null,
        map(e(0x2e, new EffectHandler(DivCmd.FM_HARD_RESET, "2Exx: Toggle hard envelope reset on new notes"))),
        fmESFMPostEffectHandlerMap
      );
      def(DivSystem.POWERNOISE,
        "PowerNoise", null, 0xd4, 0, 4, 4, 4,
        false, false, 0, false, 0, 0, 0,
        "a fantasy sound chip designed by jvsTSX and The Beesh-Spweesh!\nused in the Hexheld fantasy console.",
        null,
        map(e(0x20, new EffectHandler(DivCmd.POWERNOISE_COUNTER_LOAD, "20xx: Load low byte of noise channel LFSR (00 to FF) or slope channel accumulator (00 to 7F)", constVal(0), effectVal)),
          e(0x21, new EffectHandler(DivCmd.POWERNOISE_COUNTER_LOAD, "21xx: Load high byte of noise channel LFSR (00 to FF)", constVal(1), effectVal)),
          e(0x22, new EffectHandler(DivCmd.POWERNOISE_IO_WRITE, "22xx: Write to I/O port A", constVal(0), effectVal)),
          e(0x23, new EffectHandler(DivCmd.POWERNOISE_IO_WRITE, "23xx: Write to I/O port B", constVal(1), effectVal))),
        map()
      );
      def(DivSystem.DAVE,
        "Dave", null, 0xd5, 0, 6, 6, 6,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 0,
        "this chip was featured in the Enterprise 128 computer. it is similar to POKEY, but with stereo output.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform (0 to 4; 0 to 3 on noise)")),
          e(0x11, new EffectHandler(DivCmd.STD_NOISE_MODE, "11xx: Set noise frequency source (0: fixed; 1-3: channels 1 to 3)")),
          e(0x12, new EffectHandler(DivCmd.DAVE_HIGH_PASS, "12xx: Toggle high-pass with next channel")),
          e(0x13, new EffectHandler(DivCmd.DAVE_RING_MOD, "13xx: Toggle ring modulation with channel+2")),
          e(0x14, new EffectHandler(DivCmd.DAVE_SWAP_COUNTERS, "14xx: Toggle swap counters (noise only)")),
          e(0x15, new EffectHandler(DivCmd.DAVE_LOW_PASS, "15xx: Toggle low pass (noise only)")),
          e(0x16, new EffectHandler(DivCmd.DAVE_CLOCK_DIV, "16xx: Set clock divider (0: /2; 1: /3)")))
      );
      def(DivSystem.GBA_DMA,
        "Game Boy Advance DMA Sound", null, 0xd7, 0, 2, 2, 2,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 256,
        "additional PCM FIFO channels in Game Boy Advance driven directly by its DMA hardware.",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")))
      );
      def(DivSystem.GBA_MINMOD,
        "Game Boy Advance MinMod", null, 0xd8, 0, 16, 1, 16,
        false, true, 0, false, 1<<DivSample.DEPTH_8BIT, 0, 256,
        "additional PCM FIFO channels in Game Boy Advance driven by software mixing to provide up to sixteen sample channels",
        null,
        map(),
        map(e(0x10, new EffectHandler(DivCmd.WAVE, "10xx: Set waveform")),
          e(0x11, new EffectHandler(DivCmd.MINMOD_ECHO, "11xy: Set echo channel (x: left/right source; y: delay (0 disables))")),
          e(0x12, new EffectHandler(DivCmd.SNES_INVERT, "12xy: Toggle invert (x: left; y: right)")))
      );
      def(DivSystem.NDS,
        "Nintendo DS", null, 0xd6, 0, 16, 16, 16,
        false, true, 0, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_IMA_ADPCM)|(1<<DivSample.DEPTH_16BIT), 32, 32,
        "a handheld video game console with two screens. it uses a stylus.",
        null,
        map(e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle (pulse: 0 to 7)")),
          e(0x1f, new EffectHandler(DivCmd.ADPCMA_GLOBAL_VOLUME, "1Fxx: Set global volume (0 to 7F)")))
      );
      def(DivSystem._5E01,
        "5E01", null, 0xf1, 0, 5, 5, 5,
        false, true, 0x161, false, (1<<DivSample.DEPTH_1BIT_DPCM)|(1<<DivSample.DEPTH_8BIT), 0, 0,
        "a fantasy sound chip created by Euly. it is based on Ricoh 2A03, adding a couple features such as 32 noise pitches, an extra duty cycle, and three waveforms (besides triangle).",
        null,
        map(e(0x11, new EffectHandler(DivCmd.NES_DMC, "11xx: Write to delta modulation counter (0 to 7F)")),
          e(0x12, new EffectHandler(DivCmd.STD_NOISE_MODE, "12xx: Set duty cycle/noise mode/waveform (pulse/wave: 0 to 3; noise: 0 or 1)")),
          e(0x13, new EffectHandler(DivCmd.NES_SWEEP, "13xy: Sweep up (x: time; y: shift)",constVal(0),effectVal)),
          e(0x14, new EffectHandler(DivCmd.NES_SWEEP, "14xy: Sweep down (x: time; y: shift)",constVal(1),effectVal)),
          e(0x15, new EffectHandler(DivCmd.NES_ENV_MODE, "15xx: Set envelope mode (0: envelope, 1: length, 2: looping, 3: constant)")),
          e(0x16, new EffectHandler(DivCmd.NES_LENGTH, "16xx: Set length counter (refer to manual for a list of values)")),
          e(0x17, new EffectHandler(DivCmd.NES_COUNT_MODE, "17xx: Set frame counter mode (0: 4-step, 1: 5-step)")),
          e(0x18, new EffectHandler(DivCmd.SAMPLE_MODE, "18xx: Select PCM/DPCM mode (0: PCM; 1: DPCM)")),
          e(0x19, new EffectHandler(DivCmd.NES_LINEAR_LENGTH, "19xx: Set triangle linear counter (0 to 7F; 80 and higher halt)")),
          e(0x20, new EffectHandler(DivCmd.SAMPLE_FREQ, "20xx: Set DPCM frequency (0 to F)")))
      );
      def(DivSystem.BIFURCATOR,
        "Bifurcator", null, 0xd9, 0, 4, 4, 4,
        false, true, 0, false, 0, 0, 0,
        "a fantasy sound chip using logistic map iterations to generate sound.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.BIFURCATOR_STATE_LOAD, "10xx: Load low byte of channel sample state", constVal(0), effectVal)),
          e(0x11, new EffectHandler(DivCmd.BIFURCATOR_STATE_LOAD, "11xx: Load high byte of channel sample state", constVal(1), effectVal)),
          e(0x12, new EffectHandler(DivCmd.BIFURCATOR_PARAMETER, "12xx: Set low byte of channel parameter", constVal(0), effectVal)),
          e(0x13, new EffectHandler(DivCmd.BIFURCATOR_PARAMETER, "13xx: Set high byte of channel parameter", constVal(1), effectVal)))
      );
    }

    private static void register11() {
      def(DivSystem.SID2,
        "SID2", null, 0xf0, 0, 3, 3, 3,
        false, true, 0, false, 0, 0, 0,
        "a fantasy sound chip created by LTVA. it is similar to the SID chip, but with many of its problems fixed.",
        null,
        map(),
        SID2PostEffectHandlerMap
      );
      def(DivSystem.SID3,
        "SID3", null, 0xf5, 0, 7, 7, 7,
        false, true, 0, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_16BIT), 256, 256,
        "a fantasy sound chip created by LTVA. it is a big rework of SID chip with probably too many features added on top.",
        null,
        map(),
        SID3PostEffectHandlerMap
      );
      def(DivSystem.C64_PCM,
        "Commodore 64 (SID 6581) with software PCM", null, 0xe2, 0, 4, 4, 4,
        false, true, 0, false, (1<<DivSample.DEPTH_8BIT)|(1<<DivSample.DEPTH_16BIT), 0, 0,
        "the 6581 had a quirk which allowed playback of 4-bit samples by writing PCM data to the volume register.",
        null,
        map(),
        c64PostEffectHandlerMap
      );
      def(DivSystem.NAMCO_POLEPOS,
        "Namco Pole Position WSG", null, 0xe4, 0, 8, 8, 8,
        false, true, 0, false, 0, 32, 16,
        "a wavetable sound generator used in Pole Position, with 8 voices and quadraphonic sound.",
        null,
        namcoEffectHandlerMap
      );
      def(DivSystem.KLATTSCH,
        "klattsch", null, 0xe7, 0, 1, 1, 16,
        false, true, 0, false, 0, 0, 0,
        "Klatt-style parallel-formant speech synthesizer.",
        null,
        map(e(0x10, new EffectHandler(DivCmd.KLATTSCH_PHONEME, "10xx: Set phoneme (ARPABET index; type names directly in the pattern)")),
          e(0x11, new EffectHandler(DivCmd.KLATTSCH_TRANSITION, "11xx: Set spectral transition time (ticks)")),
          e(0x12, new EffectHandler(DivCmd.KLATTSCH_FORMANT, "12xx: Set F1 frequency (xx*10 Hz)", constVal(0), effectVal)),
          e(0x13, new EffectHandler(DivCmd.KLATTSCH_FORMANT, "13xx: Set F2 frequency (xx*16 Hz)", constVal(1), effectVal)),
          e(0x14, new EffectHandler(DivCmd.KLATTSCH_FORMANT, "14xx: Set F3 frequency (xx*16 Hz)", constVal(2), effectVal)),
          e(0x15, new EffectHandler(DivCmd.KLATTSCH_AMP, "15xx: Set F1 amplitude (00-FF)", constVal(0), effectVal)),
          e(0x16, new EffectHandler(DivCmd.KLATTSCH_AMP, "16xx: Set F2 amplitude (00-FF)", constVal(1), effectVal)),
          e(0x17, new EffectHandler(DivCmd.KLATTSCH_AMP, "17xx: Set F3 amplitude (00-FF)", constVal(2), effectVal)),
          e(0x18, new EffectHandler(DivCmd.KLATTSCH_VOICING, "18xx: Set voicing (00-FE; FF: instrument default)")),
          e(0x19, new EffectHandler(DivCmd.KLATTSCH_ASPIRATION, "19xx: Set aspiration (00-FE; FF: instrument default)")),
          e(0x1A, new EffectHandler(DivCmd.KLATTSCH_TILT, "1Axx: Set spectral tilt (signed; 00-7F: positive, 80-FE: negative; FF: instrument default)")),
          e(0x1B, new EffectHandler(DivCmd.KLATTSCH_EFFORT, "1Bxx: Set glottal effort (00-FE; FF: instrument default)")),
          e(0x1C, new EffectHandler(DivCmd.KLATTSCH_VIBRATO, "1Cxy: Vibrato (x: rate in Hz; y: depth, 4 Hz steps)")),
          e(0x1D, new EffectHandler(DivCmd.KLATTSCH_TREMOLO, "1Dxy: Tremolo (x: rate in Hz; y: depth)")),
          e(0x1E, new EffectHandler(DivCmd.KLATTSCH_GAIN, "1Exx: Set gain (01-FF: xx/16; 00: instrument default)")),
          e(0x1F, new EffectHandler(DivCmd.KLATTSCH_BW_SCALE, "1Fxx: Formant bandwidth scale (01-FF: xx/64; 00: instrument default)")),
          e(0x20, new EffectHandler(DivCmd.KLATTSCH_FORMANT_SHIFT, "20xx: Formant shift (01-FF: xx/64; 00: instrument default)")))
      );
      def(DivSystem.DUMMY,
        "Dummy System", null, 0xfd, 0, 8, 1, 128,
        false, true, 0, false, 0, 0, 0,
        "this is a system designed for testing purposes.",
        null
      );
    }
}
