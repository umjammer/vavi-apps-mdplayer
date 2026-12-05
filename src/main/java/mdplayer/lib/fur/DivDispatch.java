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
import java.util.List;


/**
 * The base of the chip dispatches (port of DivDispatch in dispatch.h/platform/abstract.cpp).
 * <p>
 * Unlike furnace, a dispatch here does not run its own emulator core: its register writes are
 * only dumped (as furnace does for VGM export), and {@link VgmExport} turns them into a VGM
 * stream that the host's chips play.
 */
public abstract class DivDispatch {

    /** a register write (port of DivRegWrite). addr 0xfffffffe is a delay of val chip samples, 0xffff00xx are stream commands. */
    public record RegWrite(int addr, int val) {}

    public static final int MIN_CUSTOM_CLOCK = 100000;
    public static final int MAX_CUSTOM_CLOCK = 40000000;

    public static final double COLOR_NTSC = 315000000.0 / 88.0;
    public static final double COLOR_PAL = 283.75 * 15625.0 + 25.0;

    protected DivEngine parent;
    protected boolean skipRegisterWrites, dumpWrites;
    protected final List<RegWrite> regWrites = new ArrayList<>();
    public int rate;
    public int chipClock;

    /** register write: rWrite in furnace, the queue for the chip core is the dump here */
    protected void rWrite(int addr, int value) {
        if (!skipRegisterWrites && dumpWrites) regWrites.add(new RegWrite(addr, value & 0xff));
    }

    /** a write whose value is wider than a byte (QSound, stream commands) */
    protected void rWriteWide(int addr, int value) {
        if (!skipRegisterWrites && dumpWrites) regWrites.add(new RegWrite(addr, value));
    }

    /** addWrite in furnace: dumps regardless of skipRegisterWrites */
    protected void addWrite(int addr, int value) {
        if (dumpWrites) regWrites.add(new RegWrite(addr, value));
    }

    public void toggleRegisterDump(boolean enable) {
        dumpWrites = enable;
    }

    public List<RegWrite> getRegisterWrites() {
        return regWrites;
    }

    public abstract int dispatch(DivCommand c);

    public void reset() {
    }

    public void tick(boolean sysTick) {
    }

    public SharedChannel getChanState(int chan) {
        return null;
    }

    public DivMacroInt getChanMacroInt(int chan) {
        return null;
    }

    public int getPan(int chan) {
        return 0;
    }

    public void muteChannel(int ch, boolean mute) {
    }

    public int getOutputCount() {
        return 1;
    }

    public boolean keyOffAffectsArp(int ch) {
        return false;
    }

    public boolean keyOffAffectsPorta(int ch) {
        return false;
    }

    public boolean isVolGlobal() {
        return false;
    }

    public int mapVelocity(int ch, float vel) {
        int volMax = Math.max(1, dispatch(new DivCommand(DivCmd.GET_VOLMAX, Math.max(ch, 0))));
        return Math.round(vel * volMax);
    }

    public float getGain(int ch, int vol) {
        float volMax = Math.max(1, dispatch(new DivCommand(DivCmd.GET_VOLMAX, Math.max(ch, 0))));
        return vol / volMax;
    }

    public int getMaxFreq(int ch) {
        return 0xffff;
    }

    public int getPortaFloor(int ch) {
        return 60;
    }

    public boolean getLegacyAlwaysSetVolume() {
        return true;
    }

    public float getPostAmp() {
        return 1.0f;
    }

    /**
     * the writes of a dispatch with its own chip, waiting for {@link #acquire} (furnace's FixedQueue:
     * a push to a full queue is dropped, which bounds it where nothing acquires, as in an export)
     */
    protected static final class WriteQueue {
        private final int[] addr, val;
        private int head, size;

        public WriteQueue(int capacity) {
            addr = new int[capacity];
            val = new int[capacity];
        }

        public void push(int a, int v) {
            if (size == addr.length) return;
            int i = (head + size) % addr.length;
            addr[i] = a;
            val[i] = v;
            size++;
        }

        public boolean isEmpty() {
            return size == 0;
        }

        /** @return the address of the first write, then {@link #val()} its value, then {@link #pop()} */
        public int addr() {
            return addr[head];
        }

        public int val() {
            return val[head];
        }

        public void pop() {
            head = (head + 1) % addr.length;
            size--;
        }

        public void clear() {
            head = size = 0;
        }
    }

    /** furnace's rWrite of a dispatch with its own chip: queued for {@link #acquire}, dumped if asked */
    protected void qWrite(WriteQueue q, int addr, int value) {
        if (!skipRegisterWrites) {
            q.push(addr, value);
            if (dumpWrites) regWrites.add(new RegWrite(addr, value));
        }
    }

    /**
     * whether this dispatch carries its own emulator ({@link #acquire}): such a system plays by
     * {@link DirectRenderer}, without VGM
     */
    public boolean hasAcquire() {
        return false;
    }

    /**
     * renders {@code len} samples at {@link #rate} (furnace's acquire()), the chip state having
     * every write the dispatch made so far.
     *
     * @param buf one array per output ({@link #getOutputCount}), {@code len} long at least
     */
    public void acquire(short[][] buf, int len) {
    }

    /**
     * whether this system plays by its own chip ({@link #acquire}) even where the VGM has a form for it: the
     * VGM players' emulation of the chip differs from furnace's
     */
    /** whether the first sample is a DC offset, not a step into blip_buf (with the high pass) */
    public boolean getDCOffRequired() {
        return false;
    }

    public boolean preferDirect() {
        return false;
    }

    /** where {@link #acquireDirect} puts a chip's output: a change of an output's level at a chip clock */
    public interface DeltaSink {
        void delta(int out, int time, int delta);
    }

    /**
     * whether this dispatch renders by {@link #acquireDirect} instead of {@link #acquire} (furnace's
     * hasAcquireDirect(): the chip writes its level changes to blip_buf at the clock they happen)
     */
    public boolean hasAcquireDirect() {
        return false;
    }

    /**
     * renders {@code len} chip clocks (at {@link #rate}) as level changes (furnace's acquireDirect()).
     * a level is the sum of its deltas so far, in the units {@link #acquire} would write.
     */
    public void acquireDirect(DeltaSink sink, int len) {
    }

    public boolean getWantPreNote() {
        return false;
    }

    public int getClockRangeMin() {
        return MIN_CUSTOM_CLOCK;
    }

    public int getClockRangeMax() {
        return MAX_CUSTOM_CLOCK;
    }

    public void setFlags(DivConfig flags) {
    }

    public void setSkipRegisterWrites(boolean value) {
        skipRegisterWrites = value;
    }

    public void notifyInsChange(int ins) {
    }

    public void notifyWaveChange(int wave) {
    }

    public void notifyInsDeletion(DivInstrument ins) {
    }

    public void notifyPlaybackStop() {
    }

    public void forceIns() {
    }

    public void poke(int addr, int val) {
    }

    /** sample memory image for chips with sample rom/ram, index is the memory number */
    public byte[] getSampleMem(int index) {
        return null;
    }

    public int getSampleMemCapacity(int index) {
        return 0;
    }

    public int getSampleMemUsage(int index) {
        return 0;
    }

    public int getSampleMemOffset(int index) {
        return 0;
    }

    public void renderSamples(int sysID) {
    }

    public void notifyPitchTable(int sample) {
    }

    /** the chip clock the host chip must be started with */
    public int getChipClock() {
        return chipClock;
    }

    public int init(DivEngine parent, int channels, int sugRate, DivConfig flags) {
        this.parent = parent;
        return 0;
    }

    public void quit() {
    }

    // helpers of dispatch.h

    protected int volScaleLinear(int x, int y, int range) {
        return parent.song.compatFlags.ceilVolumeScaling ? ((x * y) + (range - 1)) / range : (x * y) / range;
    }

    protected static int volScaleLog(int x, int y, int range) {
        return Math.clamp((long) (x + y) - range, 0, range);
    }

    protected int volScaleLinearBroken(int x, int y, int range) {
        return parent.song.compatFlags.newVolumeScaling ? volScaleLinear(x, y, range) : volScaleLog(x, y, range);
    }

    protected int volScaleLogBroken(int x, int y, int range) {
        return parent.song.compatFlags.newVolumeScaling ? volScaleLog(x, y, range) : volScaleLinear(x, y, range);
    }

    protected boolean newArpStrat() {
        return parent.song.compatFlags.linearPitch != 0 && !parent.song.compatFlags.oldArpStrategy;
    }

    /** HACKY_LEGATO_MESS */
    protected boolean hackyLegatoMess(SharedChannel ch) {
        return !ch.rawFreq && ch.std.arp.will && ((ch.std.arp.val & 0xc0000000) == 0 || (ch.std.arp.val & 0xc0000000) == 0xc0000000) && !newArpStrat();
    }

    /** CHECK_CUSTOM_CLOCK */
    protected void checkCustomClock(DivConfig flags) {
        if (flags.getInt("customClock", 0) > 0) {
            chipClock = flags.getInt("customClock", getClockRangeMin());
            if (chipClock > getClockRangeMax()) chipClock = getClockRangeMax();
            if (chipClock < getClockRangeMin()) chipClock = getClockRangeMin();
        }
    }

    /** NOTE_FNUM_BLOCK */
    protected int noteFnumBlock(int x, int bits, int blk, double freqBase) {
        return (x & DivEngine.NOTE_RAW_FLAG) != 0 ? x : parent.calcBaseFreqFNumBlock(chipClock, freqBase, x & ~DivEngine.NOTE_RAW_FLAG, bits, blk);
    }
}
