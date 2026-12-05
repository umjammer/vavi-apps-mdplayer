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

import java.util.Arrays;
import java.util.Random;

import static mdplayer.lib.fur.DivSong.MACRO_REL;
import static mdplayer.lib.fur.DivSong.NOTE_OFF;
import static mdplayer.lib.fur.DivSong.NOTE_RAW;
import static mdplayer.lib.fur.DivSong.NOTE_REL;
import static mdplayer.lib.fur.DivSong.PAT_RAW0;
import static mdplayer.lib.fur.DivPattern.COL_INS;
import static mdplayer.lib.fur.DivPattern.COL_NOTE;
import static mdplayer.lib.fur.DivPattern.COL_VOL;
import static mdplayer.lib.fur.DivPattern.fx;
import static mdplayer.lib.fur.DivPattern.fxVal;


/**
 * The playback engine (port of the playback parts of engine.cpp and playback.cpp).
 * <p>
 * The GUI, MIDI, file player, command stream, export and live note input parts are left out.
 * The host drives it: call {@link #nextTick()} and then render {@link #cycles} samples of
 * every chip, at {@link #rate}.
 */
public class DivEngine {

    public static final int NOTE_NULL = 0x7fffffff;
    public static final int NOTE_RAW_FLAG = 0x80000000;

    /** creates the dispatch of a system, null for unsupported ones */
    @FunctionalInterface
    public interface DispatchFactory {
        DivDispatch create(DivSystem system, int index);
    }

    public DivSong song = new DivSong();
    public int tickMult = 1;

    public final DivChannelState[] chan = new DivChannelState[DivSong.MAX_CHANS];
    public DivDispatch[] dispatches = new DivDispatch[0];

    final int[] vibTable = new int[64];
    final int[] tremTable = new int[128];

    public int rate = 44100;

    // playback state
    public DivSubSong curSubSong;
    public int curSubSongIndex;
    DivChannelData[] curPat;
    int[][] curOrders;
    public int curRow, curOrder, prevRow, prevOrder;
    int ticks, subticks = 0, curSpeed, nextSpeed, prevSpeed;
    public int changeOrd = -1, changePos;
    int remainingLoops = -1, totalLoops;
    public double divider = 60;
    /** samples until the next tick, valid after {@link #nextTick()} */
    public int cycles;
    double clockDrift;
    public long totalTicksR;
    DivGroovePattern speeds = new DivGroovePattern();
    int virtualTempoN = 150, virtualTempoD = 150, tempoAccum;

    public int getVirtualTempoN() {
        return virtualTempoN;
    }

    public int getVirtualTempoD() {
        return virtualTempoD;
    }
    final byte[] walked = new byte[8192];
    boolean endOfSong, shallStop, shallStopSched, playing, firstTick, skipping, repeatPattern;
    int extValue;
    boolean extValuePresent;
    public final boolean[] keyHit = new boolean[DivSong.MAX_CHANS];
    /** the main loop count, incremented each time the song loops */
    public int loopCount;

    private final Random random = new Random(0);

    public DivEngine() {
        for (int i = 0; i < chan.length; i++) chan[i] = new DivChannelState();
        for (int i = 0; i < 64; i++) {
            vibTable[i] = (int) (127 * Math.sin(((double) i / 64.0) * (2 * Math.PI)));
        }
        for (int i = 0; i < 128; i++) {
            tremTable[i] = (int) (255 * 0.5 * (1.0 - Math.cos(((double) i / 128.0) * (2 * Math.PI))));
        }
    }

    // ---- song setup

    /**
     * binds a loaded song and creates its dispatches.
     * @param factory creates each system's dispatch
     */
    public void load(DivSong song, int rate, DispatchFactory factory) {
        this.song = song;
        this.rate = rate;
        changeSong(0);
        dispatches = new DivDispatch[song.systemLen];
        for (int i = 0; i < song.systemLen; i++) {
            DivDispatch d = factory.create(song.system[i], i);
            if (d == null) d = new DummyDispatch();
            d.init(this, song.systemChans[i], rate, song.systemFlags[i]);
            dispatches[i] = d;
        }
        song.recalcChans();
        renderSamples(-1);
    }

    public void quit() {
        for (DivDispatch d : dispatches) d.quit();
    }

    public void changeSong(int songIndex) {
        if (songIndex < 0 || songIndex >= song.subsong.size()) return;
        curSubSong = song.subsong.get(songIndex);
        curPat = curSubSong.pat;
        curOrders = curSubSong.orders;
        curSubSongIndex = songIndex;
        curOrder = 0;
        curRow = 0;
        prevOrder = 0;
        prevRow = 0;
    }

    public int getSampleFormatMask() {
        int formatMask = 1 << 16;
        for (int i = 0; i < song.systemLen; i++) {
            DivSysDef s = DivSysDef.get(song.system[i]);
            if (s == null) continue;
            formatMask |= s.sampleFormatMask;
        }
        return formatMask;
    }

    public void renderSamples(int whichSample) {
        int formatMask = getSampleFormatMask();
        if (whichSample == -1) {
            for (DivSample s : song.sample) s.render(formatMask);
        } else if (whichSample >= 0 && whichSample < song.sample.size()) {
            song.sample.get(whichSample).render(formatMask);
        }
        for (int i = 0; i < dispatches.length; i++) {
            dispatches[i].renderSamples(i);
        }
        for (DivDispatch d : dispatches) {
            d.notifyPitchTable(whichSample);
        }
    }

    public DivInstrument getIns(int index, int fallbackType) {
        if (index < 0 || index >= song.ins.size()) {
            return switch (fallbackType) {
                case DivInstrument.INS_OPLL -> song.nullInsOPLL;
                case DivInstrument.INS_OPL -> song.nullInsOPL;
                case DivInstrument.INS_OPL_DRUMS -> song.nullInsOPLDrums;
                case DivInstrument.INS_ESFM -> song.nullInsESFM;
                default -> song.nullIns;
            };
        }
        return song.ins.get(index);
    }

    public DivInstrument getIns(int index) {
        return getIns(index, DivInstrument.INS_FM);
    }

    public DivWavetable getWave(int index) {
        if (index < 0 || index >= song.wave.size()) {
            if (!song.wave.isEmpty()) return song.wave.get(0);
            return song.nullWave;
        }
        return song.wave.get(index);
    }

    public DivSample getSample(int index) {
        if (index < 0 || index >= song.sample.size()) return song.nullSample;
        return song.sample.get(index);
    }

    public double getCenterRate() {
        return song.compatFlags.oldCenterRate ? 8363.0 : 8372.0;
    }

    public DivChannelState getChanState(int ch) {
        return chan[ch];
    }

    public DivDispatch getDispatch(int index) {
        return dispatches[index];
    }

    public SharedChannel getDispatchChanState(int ch) {
        if (ch < 0 || ch >= song.chans || song.dispatchChanOfChan[ch] < 0) return null;
        return dispatches[song.dispatchOfChan[ch]].getChanState(song.dispatchChanOfChan[ch]);
    }

    public int getMaxVolumeChan(int ch) {
        return chan[ch].volMax >> 8;
    }

    public int getMaxFreqChan(int ch) {
        if (ch < 0 || ch >= song.chans) return 0;
        if (song.dispatchChanOfChan[ch] < 0) return 0;
        return dispatches[song.dispatchOfChan[ch]].getMaxFreq(song.dispatchChanOfChan[ch]);
    }

    // ---- frequency math

    public double calcBaseFreq(double clock, double divider, int note, boolean period) {
        if (song.compatFlags.linearPitch != 0) {
            return note << 7;
        }
        double base = (period ? (song.tuning * 0.0625) : song.tuning) * Math.pow(2.0, (float) (note - 60 + 3) / 12.0);
        return period ? (clock / base) / divider : base * (divider / clock);
    }

    private int convertFnumBlock(int bf, int bits, int note, double clock, double divider) {
        double tuning = song.tuning;
        if (tuning < 400.0) tuning = 400.0;
        if (tuning > 500.0) tuning = 500.0;
        int boundaryBottom = (int) (tuning * Math.pow(2.0, 0.25) * (divider / clock));
        int boundaryTop = (int) (2.0 * tuning * Math.pow(2.0, 0.25) * (divider / clock));
        while (boundaryTop > ((1 << bits) - 1)) {
            boundaryTop >>= 1;
            boundaryBottom >>= 1;
        }
        int block = (note - 60) / 12;
        if (block < 0) block = 0;
        if (block > 7) block = 7;
        bf >>= block;
        if (bf < 0) bf = 0;
        while (bf > 0 && bf < boundaryBottom && block > 0) {
            bf <<= 1;
            block--;
        }
        if (bf > boundaryTop) {
            while (block < 7 && bf > boundaryTop) {
                bf >>= 1;
                block++;
            }
            if (bf > ((1 << bits) - 1)) {
                bf = (1 << bits) - 1;
            }
        }
        return bf | (block << bits);
    }

    private static int convertFnumFixedBlock(int bf, int bits, int block) {
        bf >>= block;
        if (bf < 0) bf = 0;
        if (bf > ((1 << bits) - 1)) {
            bf = (1 << bits) - 1;
        }
        return bf | (block << bits);
    }

    public int calcBaseFreqFNumBlock(double clock, double divider, int note, int bits, int fixedBlock) {
        if (song.compatFlags.linearPitch != 0) {
            return note << 7;
        }
        int bf = (int) calcBaseFreq(clock, divider, note, false);
        if (fixedBlock > 0) {
            return convertFnumFixedBlock(bf, bits, fixedBlock - 1);
        } else {
            return convertFnumBlock(bf, bits, note, clock, divider);
        }
    }

    public int calcFreq(int base, int pitch, int arp, boolean arpFixed, boolean period, int octave, int pitch2,
                        double clock, double divider, int blockBits, int fixedBlock) {
        if (song.compatFlags.linearPitch != 0) {
            int nbase = base + pitch + pitch2;
            if (!song.compatFlags.oldArpStrategy) {
                if (arpFixed) {
                    nbase = (arp << 7) + pitch + pitch2;
                } else {
                    nbase += arp << 7;
                }
            }
            double fbase = (period ? (song.tuning * 0.0625) : song.tuning) * Math.pow(2.0, (float) (nbase + 384 - 7680) / (128.0 * 12.0));
            int bf = period ? (int) DivPitchTable.cround((clock / fbase) / divider) : DivPitchTable.cround(fbase * (divider / clock));
            if (blockBits > 0) {
                if (fixedBlock > 0) {
                    return convertFnumFixedBlock(bf, blockBits, fixedBlock - 1);
                } else {
                    return convertFnumBlock(bf, blockBits, nbase >> 7, clock, divider);
                }
            } else {
                return bf;
            }
        }
        return period ? base - pitch - pitch2 : base + ((pitch * octave) >> 1) + pitch2;
    }

    public int calcFreq(int base, int pitch, int arp, boolean arpFixed, boolean period, int octave, int pitch2, double clock, double divider) {
        return calcFreq(base, pitch, arp, arpFixed, period, octave, pitch2, clock, divider, 0, 0);
    }

    public int calcFreq(int base, int pitch, int arp, boolean arpFixed, boolean period) {
        return calcFreq(base, pitch, arp, arpFixed, period, 0, 0, 1.0, 1.0, 0, 0);
    }

    public int calcArp(int note, int arp, int offset) {
        if (arp < 0) {
            if ((arp & 0x40000000) == 0) return (arp | 0x40000000) + offset + 60;
        } else {
            if ((arp & 0x40000000) != 0) return (arp & ~0x40000000) + offset + 60;
        }
        return note + arp;
    }

    public int calcArp(int note, int arp) {
        return calcArp(note, arp, 0);
    }

    public static int convertPanSplitToLinear(int val, int bits, int range) {
        int panL = val >>> bits;
        int panR = val & ((1 << bits) - 1);
        int diff = panR - panL;
        float pan = 0.5f;
        if (diff != 0) {
            pan = (1.0f + ((float) diff / (float) Math.max(panL, panR))) * 0.5f;
        }
        return (int) (pan * range);
    }

    public static int convertPanSplitToLinearLR(int left, int right, int range) {
        return convertPanSplitToLinear(((left & 0xff) << 8) | (right & 0xff), 8, range);
    }

    public static int convertPanLinearToSplit(int val, int bits, int range) {
        if (val < 0) val = 0;
        if (val > range) val = range;
        int maxV = (1 << bits) - 1;
        int panL = ((range - val) * maxV * 2) / range;
        int panR = (val * maxV * 2) / range;
        if (panL > maxV) panL = maxV;
        if (panR > maxV) panR = maxV;
        return (panL << bits) | panR;
    }

    // ---- playback

    /** starts playing the current sub song from the top */
    public boolean play() {
        curOrder = prevOrder;
        shallStop = false;
        loopCount = 0;
        playSub(false, 0);
        Arrays.fill(keyHit, false);
        return playing;
    }

    public void stop() {
        playing = false;
        extValuePresent = false;
        remainingLoops = -1;
        for (int i = 0; i < song.chans; i++) {
            dispatchCmd(new DivCommand(DivCmd.NOTE_OFF, i));
        }
        for (DivDispatch d : dispatches) d.notifyPlaybackStop();
    }

    public boolean isPlaying() {
        return playing;
    }

    void reset() {
        for (int i = 0; i < DivSong.MAX_CHANS; i++) {
            chan[i] = new DivChannelState();
            if (i < song.chans && song.dispatchChanOfChan[i] >= 0) {
                chan[i].volMax = (dispatches[song.dispatchOfChan[i]].dispatch(new DivCommand(DivCmd.GET_VOLMAX, song.dispatchChanOfChan[i])) << 8) | 0xff;
            }
            chan[i].volume = chan[i].volMax;
            if (song.compatFlags.linearPitch == 0) chan[i].vibratoFine = 4;
            chan[i].arpSpeed = Math.max(1, curSubSong.arpLen);
        }
        extValue = 0;
        extValuePresent = false;
        speeds = new DivGroovePattern(curSubSong.speeds);
        virtualTempoN = curSubSong.virtualTempoN;
        virtualTempoD = curSubSong.virtualTempoD;
        firstTick = false;
        shallStop = false;
        shallStopSched = false;
        nextSpeed = speeds.val[0];
        divider = curSubSong.hz;
        for (DivDispatch d : dispatches) {
            d.reset();
        }
    }

    void playSub(boolean preserveDrift, int goalRow) {
        for (DivDispatch d : dispatches) d.setSkipRegisterWrites(false);
        reset();
        if (preserveDrift && curOrder == 0) {
            return;
        }
        boolean oldRepeatPattern = repeatPattern;
        repeatPattern = false;
        int goal = curOrder;
        curOrder = 0;
        curRow = 0;
        prevOrder = 0;
        prevRow = 0;
        double prevDrift = clockDrift;
        clockDrift = 0;
        cycles = 0;
        if (!preserveDrift) {
            ticks = 1;
            subticks = 0;
            tempoAccum = 0;
            totalTicksR = 0;
            totalLoops = 0;
        }
        endOfSong = false;
        curSpeed = 0;
        playing = true;
        skipping = true;
        Arrays.fill(walked, (byte) 0);
        for (DivDispatch d : dispatches) d.setSkipRegisterWrites(true);
        while (playing && curOrder < goal) {
            if (nextTick(preserveDrift, true)) {
                skipping = false;
                for (DivDispatch d : dispatches) d.setSkipRegisterWrites(false);
                if (goal > 0 || goalRow > 0) {
                    for (DivDispatch d : dispatches) d.forceIns();
                }
                return;
            }
        }
        int oldOrder = curOrder;
        while (playing && (curRow < goalRow || ticks > 1)) {
            if (nextTick(preserveDrift, true)) {
                skipping = false;
                for (DivDispatch d : dispatches) d.setSkipRegisterWrites(false);
                if (goal > 0 || goalRow > 0) {
                    for (DivDispatch d : dispatches) d.forceIns();
                }
                return;
            }
            if (oldOrder != curOrder) break;
            if (ticks - ((tempoAccum + virtualTempoN) / Math.max(1, virtualTempoD)) < 1 && curRow >= goalRow) break;
        }
        for (DivDispatch d : dispatches) d.setSkipRegisterWrites(false);
        if (goal > 0 || goalRow > 0) {
            for (DivDispatch d : dispatches) d.forceIns();
        }
        for (int i = 0; i < song.chans; i++) {
            chan[i].cut = -1;
            chan[i].cutType = 0;
        }
        repeatPattern = oldRepeatPattern;
        if (preserveDrift) {
            clockDrift = prevDrift;
        } else {
            clockDrift = 0;
            cycles = 0;
        }
        if (!preserveDrift) {
            ticks = 1;
            subticks = 1;
            prevOrder = curOrder;
            prevRow = curRow;
            prevSpeed = nextSpeed;
            tempoAccum = 0;
        }
        skipping = false;
    }

    void nextOrder() {
        curRow = 0;
        if (repeatPattern) return;
        if (++curOrder >= curSubSong.ordersLen) {
            endOfSong = true;
            Arrays.fill(walked, (byte) 0);
            curOrder = 0;
        }
    }

    public int dispatchCmd(DivCommand c) {
        if (song.dispatchChanOfChan[c.dis] < 0) {
            return 0;
        }
        c.chan = song.dispatchChanOfChan[c.dis];
        return dispatches[song.dispatchOfChan[c.dis]].dispatch(c);
    }

    private int perSystemEffectSub(DivSysDef.EffectHandlerMap handlers, int ch, int effect, int effectVal, boolean onDoNotHandle) {
        DivSysDef.EffectHandler handler = handlers.get(effect);
        if (handler == null) return -1;
        int val, val2;
        try {
            val = handler.val != null ? handler.val.apply(effect, effectVal) : effectVal;
            val2 = handler.val2 != null ? handler.val2.apply(effect, effectVal) : 0;
        } catch (DivSysDef.DoNotHandleEffect e) {
            return onDoNotHandle ? 1 : 0;
        }
        return dispatchCmd(new DivCommand(handler.dispatchCmd, ch, val, val2)) != 0 ? 1 : 0;
    }

    boolean perSystemEffect(int ch, int effect, int effectVal) {
        DivSysDef sysDef = DivSysDef.get(song.sysOfChan[ch]);
        if (sysDef == null) return false;
        return perSystemEffectSub(sysDef.effectHandlers, ch, effect & 0xff, effectVal, false) > 0;
    }

    boolean perSystemPostEffect(int ch, int effect, int effectVal) {
        DivSysDef sysDef = DivSysDef.get(song.sysOfChan[ch]);
        if (sysDef == null) return false;
        return perSystemEffectSub(sysDef.postEffectHandlers, ch, effect & 0xff, effectVal, true) > 0;
    }

    boolean perSystemPreEffect(int ch, int effect, int effectVal) {
        DivSysDef sysDef = DivSysDef.get(song.sysOfChan[ch]);
        if (sysDef == null) return false;
        return perSystemEffectSub(sysDef.preEffectHandlers, ch, effect & 0xff, effectVal, false) > 0;
    }

    private DivPattern patternOf(int i, int order) {
        return curPat[i].getPattern(curOrders[i][order], false);
    }

    private int pitchWithVibrato(DivChannelState c) {
        return c.pitch + (((c.vibratoDepth * vibTable[c.vibratoPos] * c.vibratoFine) >> 4) / 15);
    }

    private void hintPorta(int i) {
        dispatchCmd(new DivCommand(DivCmd.HINT_PORTA, i, chan[i].portaNote, Math.max(chan[i].portaSpeed, 0)));
    }

    private boolean keyOffAffectsPorta(int i) {
        return song.dispatchChanOfChan[i] >= 0 && dispatches[song.dispatchOfChan[i]].keyOffAffectsPorta(song.dispatchChanOfChan[i]);
    }

    private int portaFloor(int i) {
        return (song.compatFlags.limitSlides && song.dispatchChanOfChan[i] >= 0) ? dispatches[song.dispatchOfChan[i]].getPortaFloor(song.dispatchChanOfChan[i]) : 0;
    }

    void processRowPre(int i) {
        DivPattern pat = patternOf(i, curOrder);
        for (int j = 0; j < curPat[i].effectCols; j++) {
            int effect = pat.newData[curRow][fx(j)];
            int effectVal = pat.newData[curRow][fxVal(j)];
            if (effectVal == -1) effectVal = 0;
            effectVal &= 255;
            perSystemPreEffect(i, effect, effectVal);
        }
    }

    void processRow(int i, boolean afterDelay) {
        DivChannelState c = chan[i];
        int whatOrder = afterDelay ? c.delayOrder : curOrder;
        int whatRow = afterDelay ? c.delayRow : curRow;
        DivPattern pat = patternOf(i, whatOrder);
        short[] row = pat.newData[whatRow];

        if (!afterDelay) {
            boolean returnAfterPre = false;
            for (int j = 0; j < curPat[i].effectCols; j++) {
                int effect = row[fx(j)];
                int effectVal = row[fxVal(j)];
                if (effectVal == -1) effectVal = 0;
                effectVal &= 255;

                switch (effect) {
                    case 0x09:
                        if (song.grooves.isEmpty()) {
                            if (effectVal > 0) speeds.val[0] = effectVal;
                        } else {
                            if (effectVal < song.grooves.size()) {
                                speeds = new DivGroovePattern(song.grooves.get(effectVal));
                                curSpeed = 0;
                            }
                        }
                        break;
                    case 0x0f:
                        if (speeds.len == 2 && song.grooves.isEmpty()) {
                            if (effectVal > 0) speeds.val[1] = effectVal;
                        } else {
                            if (effectVal > 0) speeds.val[0] = effectVal;
                        }
                        break;
                    case 0xfd:
                        if (effectVal > 0) virtualTempoN = effectVal;
                        break;
                    case 0xfe:
                        if (effectVal > 0) virtualTempoD = effectVal;
                        break;
                    case 0x0b:
                        if (changeOrd == -1 || song.compatFlags.jumpTreatment == 0) {
                            changeOrd = effectVal;
                            if (song.compatFlags.jumpTreatment == 1 || song.compatFlags.jumpTreatment == 2) {
                                changePos = 0;
                            }
                        }
                        break;
                    case 0x0d:
                        if (song.compatFlags.jumpTreatment == 2) {
                            if ((curOrder < (curSubSong.ordersLen - 1) || !song.compatFlags.ignoreJumpAtEnd)) {
                                changeOrd = -2;
                                changePos = effectVal;
                            }
                        } else if (song.compatFlags.jumpTreatment == 1) {
                            if (changeOrd < 0 && (curOrder < (curSubSong.ordersLen - 1) || !song.compatFlags.ignoreJumpAtEnd)) {
                                changeOrd = -2;
                                changePos = effectVal;
                            }
                        } else {
                            if (curOrder < (curSubSong.ordersLen - 1) || !song.compatFlags.ignoreJumpAtEnd) {
                                if (changeOrd < 0) {
                                    changeOrd = -2;
                                }
                                changePos = effectVal;
                            }
                        }
                        break;
                    case 0xed:
                        if (effectVal != 0) {
                            boolean comparison = (song.compatFlags.delayBehavior == 1) ? (effectVal <= nextSpeed) : (effectVal < nextSpeed);
                            if (song.compatFlags.delayBehavior == 2) comparison = true;
                            if (comparison) {
                                c.rowDelay = effectVal;
                                c.delayOrder = whatOrder;
                                c.delayRow = whatRow;
                                if (effectVal != nextSpeed) {
                                    c.delayLocked = false;
                                }
                                returnAfterPre = true;
                            } else {
                                c.delayLocked = false;
                            }
                        }
                        break;
                }
            }
            if (returnAfterPre) return;
        }

        if (c.delayLocked) return;

        // instrument
        boolean insChanged = false;
        if (row[COL_INS] != -1) {
            if (c.lastIns != row[COL_INS]) {
                dispatchCmd(new DivCommand(DivCmd.INSTRUMENT, i, row[COL_INS]));
                c.lastIns = row[COL_INS];
                insChanged = true;
                if (song.compatFlags.legacyVolumeSlides && c.volume == c.volMax + 1) {
                    c.volume = c.volMax;
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                }
            }
        }

        // note
        int note = row[COL_NOTE];
        if (note == NOTE_OFF) {
            c.keyOn = false;
            c.keyOff = true;
            if (c.inPorta && song.compatFlags.noteOffResetsSlides) {
                if (c.stopOnOff) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    hintPorta(i);
                    c.stopOnOff = false;
                }
                if (keyOffAffectsPorta(i)) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    hintPorta(i);
                }
                c.scheduledSlideReset = true;
            }
            dispatchCmd(new DivCommand(DivCmd.NOTE_OFF, i));
        } else if (note == NOTE_REL) {
            c.keyOn = false;
            c.keyOff = true;
            if (c.inPorta && song.compatFlags.noteOffResetsSlides) {
                if (c.stopOnOff) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    hintPorta(i);
                    c.stopOnOff = false;
                }
                if (keyOffAffectsPorta(i)) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    hintPorta(i);
                }
                c.scheduledSlideReset = true;
            }
            dispatchCmd(new DivCommand(DivCmd.NOTE_OFF_ENV, i));
            c.releasing = true;
        } else if (note == MACRO_REL) {
            dispatchCmd(new DivCommand(DivCmd.ENV_RELEASE, i));
            c.releasing = true;
        } else if (note == NOTE_RAW) {
            if ((c.note & NOTE_RAW_FLAG) == 0) {
                if (c.portaSpeed > 0) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    dispatchCmd(new DivCommand(DivCmd.HINT_PORTA, i, 0, 0));
                    c.inPorta = false;
                    dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                }
            }
            if (c.arp != 0) {
                c.arp = 0;
                dispatchCmd(new DivCommand(DivCmd.HINT_ARPEGGIO, i, c.arp));
            }
            c.oldNote = c.note;
            c.note = ((row[PAT_RAW0] & 0xff) | ((row[PAT_RAW0 + 1] & 0xff) << 8) | ((row[PAT_RAW0 + 2] & 0xff) << 16)
                    | ((row[PAT_RAW0 + 3] & 0xff) << 24) | NOTE_RAW_FLAG) & (NOTE_RAW_FLAG | getMaxFreqChan(i));
            c.doNote = true;
        } else if (note != -1) {
            if ((c.note & NOTE_RAW_FLAG) != 0) {
                if (c.portaSpeed > 0) {
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    dispatchCmd(new DivCommand(DivCmd.HINT_PORTA, i, 0, 0));
                    c.inPorta = false;
                    dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                }
            }
            c.oldNote = c.note;
            c.note = note;
            if (!c.keyOn) {
                if (song.dispatchChanOfChan[i] >= 0 && dispatches[song.dispatchOfChan[i]].keyOffAffectsArp(song.dispatchChanOfChan[i])) {
                    c.arp = 0;
                    dispatchCmd(new DivCommand(DivCmd.HINT_ARPEGGIO, i, c.arp));
                }
            }
            c.doNote = true;
            if (c.arp != 0 && song.compatFlags.compatibleArpeggio) {
                c.arpYield = true;
            }
        }

        // volume
        int volPortaTarget = -1;
        boolean noApplyVolume = false;
        for (int j = 0; j < curPat[i].effectCols; j++) {
            int effect = row[fx(j)];
            if (effect == 0xd3 || effect == 0xd4) {
                volPortaTarget = row[COL_VOL] << 8;
                int effectVal = row[fxVal(j)];
                if (effectVal == -1) effectVal = 0;
                effectVal &= 255;
                noApplyVolume = effectVal > 0;
                break;
            }
        }
        if (row[COL_VOL] != -1 && !noApplyVolume) {
            if (!song.compatFlags.oldAlwaysSetVolume || dispatches[song.dispatchOfChan[i]].getLegacyAlwaysSetVolume()
                    || (Math.min(c.volMax, c.volume) >> 8) != row[COL_VOL]) {
                c.volume = row[COL_VOL] << 8;
                dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
            }
        }

        c.retrigSpeed = 0;

        int lastSlide = -1;
        boolean calledPorta = false;
        boolean panChanged = false;
        boolean surroundPanChanged = false;
        boolean sampleOffSet = false;

        // effects
        for (int j = 0; j < curPat[i].effectCols; j++) {
            int effect = row[fx(j)];
            int effectVal = row[fxVal(j)];
            if (effectVal == -1) effectVal = 0;
            effectVal &= 255;

            if (perSystemEffect(i, effect, effectVal)) continue;
            switch (effect) {
                case 0x08:
                    c.panL = (effectVal >> 4) | (effectVal & 0xf0);
                    c.panR = (effectVal & 15) | ((effectVal & 15) << 4);
                    panChanged = true;
                    break;
                case 0x80: {
                    int pan = convertPanLinearToSplit(effectVal, 8, 255);
                    c.panL = (pan >> 8) & 0xff;
                    c.panR = pan & 0xff;
                    panChanged = true;
                    break;
                }
                case 0x81:
                    c.panL = effectVal;
                    panChanged = true;
                    break;
                case 0x82:
                    c.panR = effectVal;
                    panChanged = true;
                    break;
                case 0x83:
                    if (effectVal != 0) {
                        if ((effectVal & 15) != 0) {
                            c.panSpeed = effectVal & 15;
                        } else {
                            c.panSpeed = -(effectVal >> 4);
                        }
                        c.panDepth = 0;
                        c.panRate = 0;
                        c.panPos = 0;
                    } else {
                        c.panSpeed = 0;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_PAN_SLIDE, i, c.panSpeed & 0xff));
                    break;
                case 0x84:
                    if (c.panDepth == 0) {
                        c.panPos = 0;
                    }
                    c.panDepth = effectVal & 15;
                    c.panRate = effectVal >> 4;
                    if (c.panDepth != 0) {
                        c.panSpeed = 0;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_PANBRELLO, i, effectVal));
                    break;
                case 0x88:
                    c.panRL = (effectVal >> 4) | (effectVal & 0xf0);
                    c.panRR = (effectVal & 15) | ((effectVal & 15) << 4);
                    surroundPanChanged = true;
                    break;
                case 0x89:
                    c.panRL = effectVal;
                    surroundPanChanged = true;
                    break;
                case 0x8a:
                    c.panRR = effectVal;
                    surroundPanChanged = true;
                    break;
                case 0x01:
                    if (song.compatFlags.ignoreDuplicateSlides && (lastSlide == 0x01 || lastSlide == 0x1337)) break;
                    lastSlide = 0x01;
                    if (effectVal == 0) {
                        c.portaNote = 0;
                        c.portaSpeed = -1;
                        hintPorta(i);
                        c.inPorta = false;
                        if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                    } else {
                        if ((c.note & NOTE_RAW_FLAG) != 0) {
                            c.portaNote = getMaxFreqChan(i) | NOTE_RAW_FLAG;
                        } else {
                            c.portaNote = song.compatFlags.limitSlides ? 156 : 179;
                        }
                        c.portaSpeed = effectVal;
                        hintPorta(i);
                        c.portaStop = true;
                        c.stopOnOff = false;
                        c.scheduledSlideReset = false;
                        c.wasShorthandPorta = false;
                        c.inPorta = false;
                        if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 0));
                    }
                    break;
                case 0x02:
                    if (song.compatFlags.ignoreDuplicateSlides && (lastSlide == 0x02 || lastSlide == 0x1337)) break;
                    lastSlide = 0x02;
                    if (effectVal == 0) {
                        c.portaNote = 0;
                        c.portaSpeed = -1;
                        hintPorta(i);
                        c.inPorta = false;
                        if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                    } else {
                        if ((c.note & NOTE_RAW_FLAG) != 0) {
                            c.portaNote = NOTE_RAW_FLAG;
                        } else {
                            c.portaNote = portaFloor(i);
                        }
                        c.portaSpeed = effectVal;
                        hintPorta(i);
                        c.portaStop = true;
                        c.stopOnOff = false;
                        c.scheduledSlideReset = false;
                        c.wasShorthandPorta = false;
                        c.inPorta = false;
                        if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 0));
                    }
                    break;
                case 0x03:
                    if (effectVal == 0) {
                        c.portaNote = 0;
                        c.portaSpeed = -1;
                        hintPorta(i);
                        c.inPorta = false;
                        dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                    } else {
                        c.lastPorta = effectVal;
                        calledPorta = true;
                        if (c.note == c.oldNote && !c.inPorta && song.compatFlags.buggyPortaAfterSlide) {
                            c.portaNote = c.note;
                            c.portaSpeed = -1;
                        } else {
                            c.portaNote = c.note;
                            c.portaSpeed = effectVal;
                            c.inPorta = true;
                            c.wasShorthandPorta = false;
                        }
                        hintPorta(i);
                        c.portaStop = true;
                        if (c.keyOn) c.doNote = false;
                        c.stopOnOff = song.compatFlags.stopPortaOnNoteOff;
                        c.scheduledSlideReset = false;
                        dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 1));
                        lastSlide = 0x1337;
                    }
                    break;
                case 0x04:
                    if (effectVal != 0) c.lastVibrato = effectVal;
                    c.vibratoDepth = effectVal & 15;
                    c.vibratoRate = effectVal >> 4;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VIBRATO, i, (c.vibratoDepth & 15) | (c.vibratoRate << 4)));
                    dispatchCmd(new DivCommand(DivCmd.PITCH, i, pitchWithVibrato(c)));
                    break;
                case 0x05:
                    if (effectVal == 0) {
                        c.vibratoDepth = 0;
                        c.vibratoRate = 0;
                    } else {
                        c.vibratoDepth = c.lastVibrato & 15;
                        c.vibratoRate = c.lastVibrato >> 4;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_VIBRATO, i, (c.vibratoDepth & 15) | (c.vibratoRate << 4)));
                    dispatchCmd(new DivCommand(DivCmd.PITCH, i, pitchWithVibrato(c)));
                    volSlide(i, effectVal, 64);
                    break;
                case 0x06:
                    if (effectVal == 0 || c.lastPorta == 0) {
                        c.portaNote = 0;
                        c.portaSpeed = -1;
                        hintPorta(i);
                        c.inPorta = false;
                        dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                    } else {
                        calledPorta = true;
                        if (c.note == c.oldNote && !c.inPorta && song.compatFlags.buggyPortaAfterSlide) {
                            c.portaNote = c.note;
                            c.portaSpeed = -1;
                        } else {
                            c.portaNote = c.note;
                            c.portaSpeed = c.lastPorta;
                            c.inPorta = true;
                            c.wasShorthandPorta = false;
                        }
                        hintPorta(i);
                        c.portaStop = true;
                        if (c.keyOn) c.doNote = false;
                        c.stopOnOff = song.compatFlags.stopPortaOnNoteOff;
                        c.scheduledSlideReset = false;
                        dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 1));
                        lastSlide = 0x1337;
                    }
                    volSlide(i, effectVal, 64);
                    break;
                case 0x07:
                    if (c.tremoloDepth == 0) {
                        c.tremoloPos = 0;
                    }
                    c.tremoloDepth = effectVal & 15;
                    c.tremoloRate = effectVal >> 4;
                    dispatchCmd(new DivCommand(DivCmd.HINT_TREMOLO, i, effectVal));
                    if (c.tremoloDepth != 0) {
                        c.volSpeed = 0;
                        c.volSpeedTarget = -1;
                    } else {
                        dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                        dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                    }
                    break;
                case 0x0a:
                    volSlide(i, effectVal, 64);
                    break;
                case 0x00:
                    if ((c.note & NOTE_RAW_FLAG) != 0) break;
                    c.arp = effectVal;
                    if (c.arp == 0 && song.compatFlags.arp0Reset) {
                        c.resetArp = true;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_ARPEGGIO, i, c.arp));
                    break;
                case 0x0c:
                    if (effectVal != 0) {
                        c.retrigSpeed = effectVal;
                        c.retrigTick = 0;
                    }
                    break;
                case 0x90, 0x91, 0x92, 0x93, 0x94, 0x95, 0x96, 0x97,
                     0x98, 0x99, 0x9a, 0x9b, 0x9c, 0x9d, 0x9e, 0x9f:
                    if (song.compatFlags.oldSampleOffset) {
                        dispatchCmd(new DivCommand(DivCmd.SAMPLE_POS, i, (((effect & 0x0f) << 8) | effectVal) * 256));
                    } else {
                        if (effect < 0x93) {
                            c.sampleOff &= ~(0xff << ((effect - 0x90) << 3));
                            c.sampleOff |= effectVal << ((effect - 0x90) << 3);
                            sampleOffSet = true;
                        }
                    }
                    break;
                case 0xc0, 0xc1, 0xc2, 0xc3:
                    divider = ((effect & 0x3) << 8) | effectVal;
                    if (divider < 1) divider = 1;
                    cycles = (int) (rate / divider);
                    clockDrift = 0;
                    subticks = 0;
                    break;
                case 0xdc:
                    if (effectVal > 0 && (song.compatFlags.delayBehavior == 2 || effectVal < nextSpeed)) {
                        c.volCut = effectVal + 1;
                        c.cutType = 0;
                    }
                    break;
                case 0xd3:
                    c.tremoloDepth = 0;
                    c.tremoloRate = 0;
                    c.volSpeed = volPortaTarget < 0 ? 0 : volPortaTarget > c.volume ? effectVal : -effectVal;
                    c.volSpeedTarget = c.volSpeed == 0 ? -1 : volPortaTarget;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE_TARGET, i, c.volSpeed, c.volSpeedTarget));
                    break;
                case 0xd4:
                    c.tremoloDepth = 0;
                    c.tremoloRate = 0;
                    c.volSpeed = volPortaTarget < 0 ? 0 : volPortaTarget > c.volume ? 256 * effectVal : -256 * effectVal;
                    c.volSpeedTarget = c.volSpeed == 0 ? -1 : volPortaTarget;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE_TARGET, i, c.volSpeed, c.volSpeedTarget));
                    break;
                case 0xe0:
                    if (effectVal > 0) {
                        if (song.compatFlags.arpSpeedGlobal) {
                            for (int k = 0; k < song.chans; k++) {
                                chan[k].arpSpeed = effectVal;
                            }
                        } else {
                            c.arpSpeed = effectVal;
                        }
                        dispatchCmd(new DivCommand(DivCmd.HINT_ARP_TIME, i, effectVal));
                    }
                    break;
                case 0xe1, 0xe2:
                    if ((c.note & NOTE_RAW_FLAG) != 0) break;
                    c.portaNote = effect == 0xe1 ? c.note + (effectVal & 15) : c.note - (effectVal & 15);
                    c.portaSpeed = (effectVal >> 4) * 4;
                    hintPorta(i);
                    c.portaStop = true;
                    c.stopOnOff = song.compatFlags.stopPortaOnNoteOff;
                    c.scheduledSlideReset = false;
                    if ((effectVal & 15) != 0) {
                        c.inPorta = true;
                        c.shorthandPorta = true;
                        c.wasShorthandPorta = true;
                        if (!song.compatFlags.brokenShortcutSlides) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 0));
                        if (song.compatFlags.e1e2AlsoTakePriority) lastSlide = 0x1337;
                    } else {
                        c.inPorta = false;
                        if (!song.compatFlags.brokenShortcutSlides) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                    }
                    break;
                case 0xe3:
                    c.vibratoShape = effectVal;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VIBRATO_SHAPE, i, c.vibratoShape));
                    break;
                case 0xe4:
                    c.vibratoFine = effectVal;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VIBRATO_RANGE, i, c.vibratoFine));
                    break;
                case 0xe5:
                    c.pitch = effectVal - 0x80;
                    dispatchCmd(new DivCommand(DivCmd.PITCH, i, pitchWithVibrato(c)));
                    dispatchCmd(new DivCommand(DivCmd.HINT_PITCH, i, c.pitch));
                    break;
                case 0xe6:
                    if ((effectVal & 15) != 0) {
                        c.legatoDelay = (((effectVal & 0xf0) >> 4) & 7) + 1;
                        if ((effectVal & 128) != 0) {
                            c.legatoTarget = -(effectVal & 15);
                        } else {
                            c.legatoTarget = effectVal & 15;
                        }
                    } else {
                        c.legatoDelay = -1;
                        c.legatoTarget = 0;
                    }
                    break;
                case 0xe7:
                    if (effectVal > 0 && (song.compatFlags.delayBehavior == 2 || effectVal < nextSpeed)) {
                        c.cut = effectVal + 1;
                        c.cutType = 2;
                    }
                    break;
                case 0xe8, 0xe9:
                    if ((effectVal & 15) != 0) {
                        c.legatoDelay = ((effectVal & 0xf0) >> 4) + 1;
                        c.legatoTarget = effect == 0xe8 ? (effectVal & 15) : -(effectVal & 15);
                    } else {
                        c.legatoDelay = -1;
                        c.legatoTarget = 0;
                    }
                    break;
                case 0xea:
                    c.legato = effectVal != 0;
                    break;
                case 0xeb:
                    dispatchCmd(new DivCommand(DivCmd.SAMPLE_BANK, i, effectVal));
                    break;
                case 0xec:
                    if (effectVal > 0 && (song.compatFlags.delayBehavior == 2 || effectVal < nextSpeed)) {
                        c.cut = effectVal + 1;
                        c.cutType = 0;
                    }
                    break;
                case 0xee:
                    extValue = effectVal;
                    extValuePresent = true;
                    dispatchCmd(new DivCommand(DivCmd.EXTERNAL, i, effectVal));
                    break;
                case 0xf0:
                    divider = (double) effectVal * 2.0 / 5.0;
                    if (divider < 1) divider = 1;
                    cycles = (int) (rate / divider);
                    clockDrift = 0;
                    subticks = 0;
                    break;
                case 0xf3:
                    c.tremoloDepth = 0;
                    c.tremoloRate = 0;
                    c.volSpeed = effectVal;
                    c.volSpeedTarget = -1;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, c.volSpeed));
                    break;
                case 0xf4:
                    c.tremoloDepth = 0;
                    c.tremoloRate = 0;
                    c.volSpeed = -effectVal;
                    c.volSpeedTarget = -1;
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, c.volSpeed));
                    break;
                case 0xf5:
                    dispatchCmd(new DivCommand(DivCmd.MACRO_OFF, i, effectVal & 0xff));
                    break;
                case 0xf6:
                    dispatchCmd(new DivCommand(DivCmd.MACRO_ON, i, effectVal & 0xff));
                    break;
                case 0xf7:
                    dispatchCmd(new DivCommand(DivCmd.MACRO_RESTART, i, effectVal & 0xff));
                    break;
                case 0xf8:
                    c.volSpeed = 0;
                    c.volSpeedTarget = -1;
                    c.volume = Math.min(c.volume + effectVal * 256, c.volMax);
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                    break;
                case 0xf9:
                    c.volSpeed = 0;
                    c.volSpeedTarget = -1;
                    c.volume = Math.max(c.volume - effectVal * 256, 0);
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                    break;
                case 0xfa:
                    volSlide(i, effectVal, 256);
                    break;
                case 0xfc:
                    if (song.compatFlags.delayBehavior == 2 || effectVal < nextSpeed) {
                        c.cut = effectVal + 1;
                        c.cutType = 1;
                    }
                    break;
                case 0xff:
                    shallStopSched = true;
                    break;
            }
        }

        if (sampleOffSet) {
            dispatchCmd(new DivCommand(DivCmd.SAMPLE_POS, i, c.sampleOff));
        }

        if (panChanged) {
            dispatchCmd(new DivCommand(DivCmd.PANNING, i, c.panL, c.panR));
            dispatchCmd(new DivCommand(DivCmd.HINT_PANNING, i, c.panL, c.panR));
        }
        if (surroundPanChanged) {
            dispatchCmd(new DivCommand(DivCmd.SURROUND_PANNING, i, 2, c.panRL));
            dispatchCmd(new DivCommand(DivCmd.SURROUND_PANNING, i, 3, c.panRR));
        }

        if (insChanged && (c.inPorta || calledPorta) && song.compatFlags.newInsTriggersInPorta) {
            dispatchCmd(new DivCommand(DivCmd.NOTE_ON, i, NOTE_NULL));
        }

        if (c.doNote) {
            if (!song.compatFlags.continuousVibrato) {
                c.vibratoPos = 0;
            }
            dispatchCmd(new DivCommand(DivCmd.PITCH, i, pitchWithVibrato(c)));
            if (c.legato && (!c.inPorta || song.compatFlags.brokenPortaLegato)) {
                dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note));
                dispatchCmd(new DivCommand(DivCmd.HINT_LEGATO, i, c.note));
            } else {
                if (c.inPorta && c.keyOn && !c.shorthandPorta) {
                    if (song.compatFlags.e1e2StopOnSameNote && c.wasShorthandPorta) {
                        c.portaSpeed = -1;
                        hintPorta(i);
                        if (!song.compatFlags.brokenShortcutSlides) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                        c.wasShorthandPorta = false;
                        c.inPorta = false;
                    } else {
                        c.portaNote = c.note;
                        hintPorta(i);
                    }
                } else if (!c.noteOnInhibit) {
                    dispatchCmd(new DivCommand(DivCmd.NOTE_ON, i, c.note, c.volume >> 8));
                    c.releasing = false;
                    if (song.compatFlags.resetArpPhaseOnNewNote) {
                        c.arpStage = 255;
                    }
                    c.goneThroughNote = true;
                    c.wentThroughNote = true;
                    keyHit[i] = true;
                }
            }
            c.doNote = false;
            if (!c.keyOn && c.scheduledSlideReset) {
                c.portaNote = 0;
                c.portaSpeed = -1;
                hintPorta(i);
                c.scheduledSlideReset = false;
                c.inPorta = false;
            }
            if (!c.keyOn && c.volume > c.volMax) {
                c.volume = c.volMax;
                dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
            }
            c.keyOn = true;
            c.keyOff = false;
        }
        c.shorthandPorta = false;
        c.noteOnInhibit = false;

        // post effects
        for (int j = 0; j < curPat[i].effectCols; j++) {
            int effect = row[fx(j)];
            int effectVal = row[fxVal(j)];
            if (effectVal == -1) effectVal = 0;
            effectVal &= 255;
            if (!perSystemPostEffect(i, effect, effectVal)) {
                if (effect == 0xf1 || effect == 0xf2) {
                    if ((c.note & NOTE_RAW_FLAG) != 0) {
                        c.portaNote = effect == 0xf1 ? getMaxFreqChan(i) | NOTE_RAW_FLAG : NOTE_RAW_FLAG;
                    } else {
                        c.portaNote = effect == 0xf1 ? (song.compatFlags.limitSlides ? 156 : 179) : portaFloor(i);
                    }
                    c.portaSpeed = effectVal;
                    c.portaStop = true;
                    c.stopOnOff = false;
                    c.scheduledSlideReset = false;
                    c.inPorta = false;
                    if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, true, 0));
                    int portaSpeedMultiplier = (song.compatFlags.linearPitch != 0 && (c.note & NOTE_RAW_FLAG) == 0) ? song.compatFlags.pitchSlideSpeed : 1;
                    dispatchCmd(new DivCommand(DivCmd.NOTE_PORTA, i, c.portaSpeed * portaSpeedMultiplier, c.portaNote));
                    c.portaNote = 0;
                    c.portaSpeed = -1;
                    c.inPorta = false;
                    if (!song.compatFlags.arpNonPorta) dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                }
            }
        }
    }

    /** the 0A/05/06/FA volume slide part */
    private void volSlide(int i, int effectVal, int unit) {
        DivChannelState c = chan[i];
        if (effectVal != 0) {
            if ((effectVal & 15) != 0) {
                c.volSpeed = -(effectVal & 15) * unit;
            } else {
                c.volSpeed = (effectVal >> 4) * unit;
            }
            c.tremoloDepth = 0;
            c.tremoloRate = 0;
        } else {
            c.volSpeed = 0;
        }
        c.volSpeedTarget = -1;
        dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, c.volSpeed));
    }

    private boolean hasPortaOrLegato(short[] row, int effectCols) {
        for (int j = 0; j < effectCols; j++) {
            int e = row[fx(j)], v = row[fxVal(j)];
            if ((e == 0x03 || e == 0x06) && v != 0 && v != -1) return true;
            if (e == 0xea && v > 0) return true;
            if (e == 0xed && v > 0) return false;
        }
        return false;
    }

    private int delayAddition(short[] row, int effectCols, boolean checkPorta) {
        for (int j = 0; j < effectCols; j++) {
            int e = row[fx(j)], v = row[fxVal(j)];
            if (checkPorta) {
                if ((e == 0x03 || e == 0x06) && v != 0 && v != -1) return 0;
                if (e == 0xea && v > 0) return 0;
            }
            if (e == 0xed && v > 0) return v & 255;
        }
        return 0;
    }

    void nextRow() {
        prevOrder = curOrder;
        prevRow = curRow;

        for (int i = 0; i < song.chans; i++) {
            processRowPre(i);
        }

        for (int i = 0; i < song.chans; i++) {
            if (song.compatFlags.delayBehavior != 2) {
                chan[i].rowDelay = 0;
            }
            processRow(i, false);
        }

        walked[((curOrder << 5) + (curRow >> 3)) & 8191] |= (byte) (1 << (curRow & 7));

        if (changeOrd != -1) {
            if (repeatPattern) {
                curRow = 0;
                changeOrd = -1;
            } else {
                curRow = changePos;
                changePos = 0;
                if (changeOrd == -2) changeOrd = curOrder + 1;
                curOrder = changeOrd;
                if (curOrder >= curSubSong.ordersLen) {
                    curOrder = 0;
                    endOfSong = true;
                    Arrays.fill(walked, (byte) 0);
                }
                changeOrd = -1;
            }
        } else if (playing) {
            if (++curRow >= curSubSong.patLen) {
                if (shallStopSched) {
                    curRow = curSubSong.patLen - 1;
                } else {
                    nextOrder();
                }
            }
        }

        if (!endOfSong && (walked[((curOrder << 5) + (curRow >> 3)) & 8191] & (1 << (curRow & 7))) != 0 && !shallStopSched) {
            endOfSong = true;
            Arrays.fill(walked, (byte) 0);
        }

        prevSpeed = nextSpeed;
        if (song.compatFlags.brokenSpeedSel) {
            int speed2 = (speeds.len >= 2) ? speeds.val[1] & 0xff : speeds.val[0] & 0xff;
            int speed1 = speeds.val[0] & 0xff;
            if ((curSubSong.patLen & 1) != 0 && (curOrder & 1) != 0) {
                ticks = ((curRow & 1) != 0 ? speed2 : speed1);
                nextSpeed = (curRow & 1) != 0 ? speed1 : speed2;
            } else {
                ticks = ((curRow & 1) != 0 ? speed1 : speed2);
                nextSpeed = (curRow & 1) != 0 ? speed2 : speed1;
            }
        } else {
            ticks = speeds.val[curSpeed];
            curSpeed++;
            if (curSpeed >= speeds.len) curSpeed = 0;
            nextSpeed = speeds.val[curSpeed];
        }

        // pre-note and one tick cut
        for (int i = 0; i < song.chans; i++) {
            DivPattern pat = patternOf(i, curOrder);
            short[] row = pat.newData[curRow];
            int note = row[COL_NOTE];
            if (note == -1 || note == NOTE_OFF || note == NOTE_REL || note == MACRO_REL) continue;
            if (chan[i].legato) continue;
            boolean wantPreNote = false;
            DivDispatch d = dispatches[song.dispatchOfChan[i]];
            if (d != null) {
                wantPreNote = d.getWantPreNote();
                if (wantPreNote) {
                    boolean doPreparePreNote = song.compatFlags.preNoteNoEffect || !hasPortaOrLegato(row, curPat[i].effectCols);
                    int addition = delayAddition(row, curPat[i].effectCols, !song.compatFlags.preNoteNoEffect);
                    if (doPreparePreNote) dispatchCmd(new DivCommand(DivCmd.PRE_NOTE, i, ticks + addition));
                }
            }
            if (song.compatFlags.oneTickCut) {
                boolean doPrepareCut = !hasPortaOrLegato(row, curPat[i].effectCols);
                int addition = delayAddition(row, curPat[i].effectCols, true);
                if (doPrepareCut && !wantPreNote && chan[i].cut <= 0) {
                    chan[i].cut = ticks + addition;
                    chan[i].cutType = 0;
                }
            }
        }

        firstTick = true;
    }

    /**
     * advances one tick.
     * @return whether the song has ended or looped
     */
    public boolean nextTick() {
        return nextTick(false, false);
    }

    boolean nextTick(boolean noAccum, boolean inhibitLowLat) {
        boolean ret = false;
        if (divider < 1) divider = 1;

        tickMult = 1;

        cycles = (int) (rate / (divider * tickMult));
        clockDrift += rate % (divider * tickMult);
        if (clockDrift >= (divider * tickMult)) {
            clockDrift -= (divider * tickMult);
            cycles++;
        }

        if (--subticks <= 0) {
            subticks = tickMult;

            for (int i = 0; i < song.chans; i++) {
                if (chan[i].rowDelay > 0) {
                    if (--chan[i].rowDelay == 0) {
                        processRow(i, true);
                    }
                }
            }

            tempoAccum += virtualTempoN;
            while (tempoAccum >= virtualTempoD) {
                tempoAccum -= virtualTempoD;
                if (--ticks <= 0) {
                    ret = endOfSong;
                    if (shallStopSched) {
                        shallStop = true;
                        break;
                    } else if (endOfSong) {
                        loopCount++;
                        if (song.compatFlags.loopModality != 2) {
                            playSub(true, 0);
                        }
                    }
                    endOfSong = false;
                    nextRow();
                    break;
                }
            }
            if (tempoAccum > 1023) tempoAccum = 1023;

            if (!shallStop) for (int i = 0; i < song.chans; i++) {
                tickChannel(i);
            }
        }

        firstTick = false;

        if (shallStop) {
            playing = false;
            extValuePresent = false;
            remainingLoops = -1;
            ret = true;
            shallStop = false;
            shallStopSched = false;
            return ret;
        }

        for (DivDispatch d : dispatches) d.tick(subticks == tickMult);

        if (!noAccum) {
            totalTicksR++;
        }

        return ret;
    }

    private void tickChannel(int i) {
        DivChannelState c = chan[i];

        // retrigger
        if (c.retrigSpeed != 0) {
            if (--c.retrigTick < 0) {
                c.retrigTick = c.retrigSpeed - 1;
                dispatchCmd(new DivCommand(DivCmd.NOTE_ON, i, NOTE_NULL));
                keyHit[i] = true;
            }
        }

        // volume slides and tremolo
        if (!song.compatFlags.noSlidesOnFirstTick || !firstTick) {
            if (c.volSpeed != 0) {
                c.volume = (c.volume & 0xff) | (dispatchCmd(new DivCommand(DivCmd.GET_VOLUME, i)) << 8);
                int preSpeedVol = c.volume;
                c.volume += c.volSpeed;
                if (c.volSpeedTarget != -1) {
                    boolean atTarget;
                    if (c.volSpeed > 0) {
                        atTarget = c.volume >= c.volSpeedTarget;
                    } else if (c.volSpeed < 0) {
                        atTarget = c.volume <= c.volSpeedTarget;
                    } else {
                        atTarget = true;
                        c.volSpeedTarget = c.volume;
                    }
                    if (atTarget) {
                        if (c.volSpeed > 0) {
                            c.volume = Math.max(preSpeedVol, c.volSpeedTarget);
                        } else if (c.volSpeed < 0) {
                            c.volume = Math.min(preSpeedVol, c.volSpeedTarget);
                        }
                        if (!song.compatFlags.noVolSlideReset) {
                            c.volSpeed = 0;
                            c.volSpeedTarget = -1;
                        }
                        dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                        dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                        dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, 0));
                    }
                }
                if (c.volume > c.volMax) {
                    c.volume = c.volMax;
                    if (!song.compatFlags.noVolSlideReset) {
                        c.volSpeed = 0;
                        c.volSpeedTarget = -1;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, 0));
                } else if (c.volume < 0) {
                    if (!song.compatFlags.noVolSlideReset) {
                        c.volSpeed = 0;
                        c.volSpeedTarget = -1;
                    }
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOL_SLIDE, i, 0));
                    if (song.compatFlags.legacyVolumeSlides) {
                        c.volume = c.volMax + 1;
                    } else {
                        c.volume = 0;
                    }
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                    dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
                } else {
                    dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                }
            } else if (c.tremoloDepth > 0) {
                c.tremoloPos += c.tremoloRate;
                c.tremoloPos &= 127;
                dispatchCmd(new DivCommand(DivCmd.VOLUME, i, Math.max(0, c.volume - (tremTable[c.tremoloPos] * c.tremoloDepth)) >> 8));
            }
        }

        // panning slides
        if (c.panSpeed != 0) {
            int newPanL = c.panL;
            int newPanR = c.panR;
            if (c.panSpeed > 0) {
                if (newPanR >= 0xff) {
                    newPanL -= c.panSpeed;
                } else {
                    newPanR += c.panSpeed;
                }
            } else {
                if (newPanL >= 0xff) {
                    newPanR += c.panSpeed;
                } else {
                    newPanL -= c.panSpeed;
                }
            }
            c.panL = Math.clamp(newPanL, 0, 0xff);
            c.panR = Math.clamp(newPanR, 0, 0xff);
            dispatchCmd(new DivCommand(DivCmd.PANNING, i, c.panL, c.panR));
        } else if (c.panDepth > 0) {
            c.panPos += c.panRate;
            c.panPos &= 255;
            switch (c.panPos & 0xc0) {
                case 0:
                    c.panL = (c.panPos & 0x3f) << 2;
                    c.panR = 0;
                    break;
                case 0x40:
                    c.panL = 0xff - ((c.panPos & 0x3f) << 2);
                    c.panR = 0;
                    break;
                case 0x80:
                    c.panL = 0;
                    c.panR = (c.panPos & 0x3f) << 2;
                    break;
                case 0xc0:
                    c.panL = 0;
                    c.panR = 0xff - ((c.panPos & 0x3f) << 2);
                    break;
            }
            c.panL = (c.panL * c.panDepth) / 15;
            c.panR = (c.panR * c.panDepth) / 15;
            c.panL ^= 0xff;
            c.panR ^= 0xff;
            dispatchCmd(new DivCommand(DivCmd.PANNING, i, c.panL, c.panR));
        }

        // vibrato
        if (c.vibratoDepth > 0) {
            c.vibratoPos += c.vibratoRate;
            while (c.vibratoPos >= 64) c.vibratoPos -= 64;
            c.vibratoPosGiant += c.vibratoRate;
            while (c.vibratoPosGiant >= 512) c.vibratoPosGiant -= 512;

            int vibratoOut = switch (c.vibratoShape) {
                case 1 -> Math.max(0, vibTable[c.vibratoPos]);
                case 2 -> Math.min(0, vibTable[c.vibratoPos]);
                case 3 -> {
                    int v = c.vibratoPos & 31;
                    if ((c.vibratoPos & 16) != 0) v = 32 - (c.vibratoPos & 31);
                    if ((c.vibratoPos & 32) != 0) v = -v;
                    yield v << 3;
                }
                case 4 -> c.vibratoPos << 1;
                case 5 -> -c.vibratoPos << 1;
                case 6 -> (c.vibratoPos >= 32) ? -127 : 127;
                case 7 -> (random.nextInt() & 255) - 128;
                case 8 -> (c.vibratoPos >= 32) ? 0 : 127;
                case 9 -> (c.vibratoPos >= 32) ? 0 : -127;
                case 10 -> vibTable[c.vibratoPos >> 1];
                case 11 -> vibTable[32 | (c.vibratoPos >> 1)];
                default -> vibTable[c.vibratoPos];
            };
            dispatchCmd(new DivCommand(DivCmd.PITCH, i, c.pitch + (((c.vibratoDepth * vibratoOut * c.vibratoFine) >> 4) / 15)));
        }

        // delayed legato
        if (c.legatoDelay > 0) {
            if (--c.legatoDelay < 1) {
                c.note += c.legatoTarget;
                dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note));
                dispatchCmd(new DivCommand(DivCmd.HINT_LEGATO, i, c.note));
                c.legatoDelay = -1;
                c.legatoTarget = 0;
            }
        }

        // portamento and pitch slides
        if (!song.compatFlags.noSlidesOnFirstTick || !firstTick) {
            if ((c.keyOn || c.keyOff) && c.portaSpeed > 0) {
                int portaSpeedMultiplier = (song.compatFlags.linearPitch != 0 && (c.note & NOTE_RAW_FLAG) == 0) ? song.compatFlags.pitchSlideSpeed : 1;
                if (dispatchCmd(new DivCommand(DivCmd.NOTE_PORTA, i, c.portaSpeed * portaSpeedMultiplier, c.portaNote)) == 2
                        && c.portaStop && song.compatFlags.targetResetsSlides) {
                    c.portaSpeed = 0;
                    hintPorta(i);
                    c.oldNote = c.note;
                    c.note = c.portaNote;
                    c.inPorta = false;
                    dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note));
                    dispatchCmd(new DivCommand(DivCmd.HINT_LEGATO, i, c.note));
                }
            }
        }

        // note cut
        if (c.cut > 0) {
            if (--c.cut < 1) {
                if (c.cutType == 2) {
                    dispatchCmd(new DivCommand(DivCmd.ENV_RELEASE, i));
                    c.releasing = true;
                } else {
                    c.oldNote = c.note;
                    if (c.inPorta && song.compatFlags.noteOffResetsSlides) {
                        c.keyOff = true;
                        c.keyOn = false;
                        if (c.stopOnOff) {
                            c.portaNote = 0;
                            c.portaSpeed = -1;
                            hintPorta(i);
                            c.stopOnOff = false;
                        }
                        if (keyOffAffectsPorta(i)) {
                            c.portaNote = 0;
                            c.portaSpeed = -1;
                            hintPorta(i);
                        }
                        dispatchCmd(new DivCommand(DivCmd.PRE_PORTA, i, false, 0));
                        c.scheduledSlideReset = true;
                    }
                    if (c.cutType == 1) {
                        dispatchCmd(new DivCommand(DivCmd.NOTE_OFF_ENV, i));
                    } else {
                        dispatchCmd(new DivCommand(DivCmd.NOTE_OFF, i));
                    }
                    c.releasing = true;
                }
            }
        }

        // volume cut
        if (c.volCut > 0) {
            if (--c.volCut < 1) {
                c.volume = 0;
                dispatchCmd(new DivCommand(DivCmd.VOLUME, i, c.volume >> 8));
                dispatchCmd(new DivCommand(DivCmd.HINT_VOLUME, i, c.volume >> 8));
            }
        }

        // arpeggio
        if (c.resetArp) {
            dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note));
            dispatchCmd(new DivCommand(DivCmd.HINT_LEGATO, i, c.note));
            c.resetArp = false;
        }
        if (song.compatFlags.rowResetsArpPos && firstTick) {
            c.arpStage = 255;
        }
        if (c.arp != 0 && !c.arpYield && c.portaSpeed < 1) {
            if (--c.arpTicks < 1) {
                c.arpTicks = c.arpSpeed;
                c.arpStage = (c.arpStage + 1) & 0xff;
                if (c.arpStage > 2) c.arpStage = 0;
                switch (c.arpStage) {
                    case 0 -> dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note));
                    case 1 -> dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note + (c.arp >> 4)));
                    case 2 -> dispatchCmd(new DivCommand(DivCmd.LEGATO, i, c.note + (c.arp & 15)));
                }
            }
        } else {
            c.arpYield = false;
        }
    }

    /** a dispatch for systems without a port: accepts everything, plays nothing */
    static class DummyDispatch extends DivDispatch {
        private final int[] vol = new int[DivSong.MAX_CHANS];

        @Override
        public int dispatch(DivCommand c) {
            return switch (c.cmd) {
                case GET_VOLMAX -> 15;
                case GET_VOLUME -> vol[c.chan];
                case VOLUME -> vol[c.chan] = c.value;
                default -> 1;
            };
        }

        @Override
        public void reset() {
            java.util.Arrays.fill(vol, 15);
        }
    }
}
