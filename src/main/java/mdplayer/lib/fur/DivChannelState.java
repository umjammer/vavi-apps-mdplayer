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
 * The playback state of a song channel (port of DivChannelState in engine.h).
 * <p>
 * The unsigned char fields of the original are ints kept in 0..255 by the engine.
 */
public class DivChannelState {

    public int note = -1, oldNote = -1, lastIns = -1, pitch, portaSpeed = -1, portaNote;
    public int volume = 0x7f00, volSpeed, volSpeedTarget = -1, cut = -1, volCut = -1, legatoDelay = -1, legatoTarget, rowDelay, volMax;
    public int delayOrder, delayRow, retrigSpeed, retrigTick;
    public int vibratoDepth, vibratoRate, vibratoPos, vibratoPosGiant, vibratoShape, vibratoFine = 15;
    public int tremoloDepth, tremoloRate, tremoloPos;
    public int panDepth, panRate, panPos, panSpeed;
    public int sampleOff;
    public int arp, arpStage = 255, arpTicks = 1, arpSpeed = 1, panL = 255, panR = 255, panRL, panRR, lastVibrato, lastPorta, cutType;
    public boolean doNote, legato, portaStop, keyOn, keyOff, stopOnOff, releasing;
    public boolean arpYield, delayLocked, inPorta, scheduledSlideReset, shorthandPorta, wasShorthandPorta, noteOnInhibit, resetArp, sampleOffSet;
    public boolean wentThroughNote, goneThroughNote;
}
