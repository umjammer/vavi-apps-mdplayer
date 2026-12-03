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

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;


/**
 * Compatibility flags (port of DivCompatFlags in song.h/song.cpp).
 * <p>
 * The CFLG block stores them as "name=value" lines, the field names here are those keys.
 * The unsigned char flags are ints.
 */
public class DivCompatFlags {

    public boolean limitSlides;
    public int linearPitch;
    public int pitchSlideSpeed;
    public int loopModality;
    public int delayBehavior;
    public int jumpTreatment;
    public boolean properNoiseLayout;
    public boolean waveDutyIsVol;
    public boolean resetMacroOnPorta;
    public boolean legacyVolumeSlides;
    public boolean compatibleArpeggio;
    public boolean noteOffResetsSlides;
    public boolean targetResetsSlides;
    public boolean arpNonPorta;
    public boolean algMacroBehavior;
    public boolean brokenShortcutSlides;
    public boolean ignoreDuplicateSlides;
    public boolean stopPortaOnNoteOff;
    public boolean continuousVibrato;
    public boolean brokenDACMode;
    public boolean oneTickCut;
    public boolean newInsTriggersInPorta;
    public boolean arp0Reset;
    public boolean brokenSpeedSel;
    public boolean noSlidesOnFirstTick;
    public boolean rowResetsArpPos;
    public boolean ignoreJumpAtEnd;
    public boolean buggyPortaAfterSlide;
    public boolean gbInsAffectsEnvelope;
    public boolean sharedExtStat;
    public boolean ignoreDACModeOutsideIntendedChannel;
    public boolean e1e2AlsoTakePriority;
    public boolean newSegaPCM;
    public boolean fbPortaPause;
    public boolean snDutyReset;
    public boolean pitchMacroIsLinear;
    public boolean oldOctaveBoundary;
    public boolean noOPN2Vol;
    public boolean newVolumeScaling;
    public boolean volMacroLinger;
    public boolean brokenOutVol;
    public boolean brokenOutVol2;
    public boolean e1e2StopOnSameNote;
    public boolean brokenPortaArp;
    public boolean snNoLowPeriods;
    public boolean disableSampleMacro;
    public boolean oldArpStrategy;
    public boolean brokenPortaLegato;
    public boolean brokenFMOff;
    public boolean preNoteNoEffect;
    public boolean oldDPCM;
    public boolean resetArpPhaseOnNewNote;
    public boolean ceilVolumeScaling;
    public boolean oldAlwaysSetVolume;
    public boolean oldSampleOffset;
    public boolean oldCenterRate;
    public boolean noVolSlideReset;
    public boolean arpSpeedGlobal;

    public DivCompatFlags() {
        setDefaults();
    }

    public void setDefaults() {
        try {
            for (Field f : DivCompatFlags.class.getFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() == boolean.class) f.setBoolean(this, false);
                else f.setInt(this, 0);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        linearPitch = 1;
        pitchSlideSpeed = 4;
        loopModality = 2;
        delayBehavior = 2;
        jumpTreatment = 0;
        properNoiseLayout = true;
        noteOffResetsSlides = true;
        targetResetsSlides = true;
        newInsTriggersInPorta = true;
        arp0Reset = true;
        gbInsAffectsEnvelope = true;
        sharedExtStat = true;
        newSegaPCM = true;
        pitchMacroIsLinear = true;
        newVolumeScaling = true;
        volMacroLinger = true;
    }

    /** reads a CFLG block */
    public boolean readData(SafeReader reader) {
        if (!reader.readMagic().equals("CFLG")) return false;
        reader.readI();

        DivConfig c = new DivConfig();
        c.loadFromMemory(reader.readString());
        try {
            for (Field f : DivCompatFlags.class.getFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                String key = f.getName();
                if (!c.has(key)) continue;
                if (f.getType() == boolean.class) f.setBoolean(this, c.getBool(key, false));
                else f.setInt(this, c.getInt(key, 0) & 0xff);
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return true;
    }
}
