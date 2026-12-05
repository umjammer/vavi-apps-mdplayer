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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.lib.fur.DivDispatch.RegWrite;
import mdplayer.lib.vgm.VgmExt;

import static java.lang.System.getLogger;
import static mdplayer.lib.fur.DivSample.DEPTH_8BIT;


/**
 * Renders a song to a VGM stream (port of vgmOps.cpp, DivEngine::saveVGM).
 * <p>
 * The song is played by the engine with every exportable dispatch dumping its register writes,
 * those are converted to VGM commands tick by tick. Sample memories become data blocks, and the
 * chips furnace streams samples to (OPN2 DAC, NES DMC, PCE, WonderSwan, MSM6258) get VGM DAC streams.
 * Loop is always on, the song ends where it first loops (or stops).
 */
public class VgmExport {

    private static final Logger logger = getLogger(VgmExport.class.getName());

    /** the VGM version written, 1.71: no Lynx (Mikey is 1.72) */
    public static final int VERSION = 0x171;

    /**
     * systems furnace does not export, which this writes in the forms mdplayer reads: the Bubble System
     * and the MSM5232 in libvgm's draft (header 0xEC / 0xF4, commands 0x42 / 0x43)
     */
    static final java.util.Set<DivSystem> EXTENDED = java.util.EnumSet.of(DivSystem.BUBSYS_WSG, DivSystem.MSM5232,
            DivSystem.VRC6, DivSystem.N163, DivSystem.MMC5, DivSystem.C64_6581, DivSystem.C64_8580, DivSystem.SNES,
            DivSystem.AMIGA, DivSystem.ESFM, DivSystem.VERA, DivSystem.SOUND_UNIT);

    /** @return the {@link VgmExt} type mdplayer plays a system as, 0 for none */
    static int extTypeOf(DivSystem sys) {
        return switch (sys) {
            case VRC6 -> VgmExt.VRC6;
            case N163 -> VgmExt.N163;
            case MMC5 -> VgmExt.MMC5;
            case C64_6581 -> VgmExt.SID_6581;
            case C64_8580 -> VgmExt.SID_8580;
            case SNES -> VgmExt.SNES;
            case AMIGA -> VgmExt.AMIGA;
            case ESFM -> VgmExt.ESFM;
            case VERA -> VgmExt.VERA;
            case SOUND_UNIT -> VgmExt.SOUND_UNIT;
            default -> 0;
        };
    }

    /** the dispatches whose ram goes out as a {@link VgmExt#DATA_BLOCK}, by chip */
    private final DivDispatch[][] extRam = new DivDispatch[16][2];

    /** ram bytes written one by one, sent as one block when they stop following each other */
    private final java.io.ByteArrayOutputStream extRamPending = new java.io.ByteArrayOutputStream();
    private int extRamType, extRamStart;
    private boolean extRamSecond;

    private void extRamByte(int type, boolean second, int addr, int val) {
        if (extRamPending.size() > 0
                && (type != extRamType || second != extRamSecond || addr != extRamStart + extRamPending.size())) {
            flushExtRam();
        }
        if (extRamPending.size() == 0) {
            extRamType = type;
            extRamSecond = second;
            extRamStart = addr;
        }
        extRamPending.write(val);
    }

    private void flushExtRam() {
        if (extRamPending.size() == 0) return;
        byte[] b = extRamPending.toByteArray();
        extRamBlock(extRamType, extRamSecond, extRamStart, b, 0, b.length);
        extRamPending.reset();
    }

    private void extRamBlock(int type, boolean second, int start, byte[] data, int offset, int length) {
        w.writeC(0x67);
        w.writeC(0x66);
        w.writeC(VgmExt.DATA_BLOCK);
        w.writeI((second ? 0x80000000 : 0) | (length + 5));
        w.writeC(type);
        w.writeI(start);
        for (int i = 0; i < length; i++) w.writeC(data[offset + i]);
    }

    /** the K005289 prom banks of the channels, as the Bubble System dispatch dumps its waves */
    private final byte[][] k005289Wave = new byte[2][32];

    /** the export gives up after this many ticks (a song that neither loops nor stops) */
    public static final int MAX_TICKS = 60 * 60 * 60;

    /** what a playing song looks like at each tick, for a visualizer */
    public static class Timeline {
        public final int chans;
        /** the vgm sample (44100 Hz) each tick starts at */
        private long[] samplePos = new long[1024];
        /** per tick and channel: note, volume, volMax, flags (bit0 key on, bit1 key hit), pan L, pan R, ins */
        private int[] state = new int[0];
        public static final int FIELDS = 7;
        private int ticks;
        /** the tick the loop starts at, -1 when the song does not loop */
        public int loopTick = -1;

        Timeline(int chans) {
            this.chans = chans;
            state = new int[1024 * chans * FIELDS];
        }

        void add(long pos, DivEngine e) {
            if (ticks == samplePos.length) {
                samplePos = Arrays.copyOf(samplePos, ticks * 2);
                state = Arrays.copyOf(state, ticks * 2 * chans * FIELDS);
            }
            samplePos[ticks] = pos;
            int o = ticks * chans * FIELDS;
            for (int i = 0; i < chans; i++) {
                DivChannelState c = e.chan[i];
                state[o++] = c.note;
                state[o++] = Math.max(0, c.volume >> 8);
                state[o++] = c.volMax >> 8;
                state[o++] = (c.keyOn ? 1 : 0) | (e.keyHit[i] ? 2 : 0);
                state[o++] = c.panL;
                state[o++] = c.panR;
                state[o++] = c.lastIns;
                e.keyHit[i] = false;
            }
            ticks++;
        }

        public int size() {
            return ticks;
        }

        public long samplePos(int tick) {
            return samplePos[tick];
        }

        /** @return the tick playing at the vgm sample position */
        public int tickAt(long pos) {
            int i = Arrays.binarySearch(samplePos, 0, ticks, pos);
            if (i < 0) i = -i - 2;
            return Math.clamp(i, 0, Math.max(0, ticks - 1));
        }

        public int get(int tick, int chan, int field) {
            return state[(tick * chans + chan) * FIELDS + field];
        }
    }

    /** the export */
    public static class Result {
        public byte[] vgm;
        public Timeline timeline;
        /** samples of the whole vgm and of its loop */
        public long totalSamples, loopSamples;
        /** systems that were not exported */
        public final List<DivSystem> unsupported = new ArrayList<>();
        /** by system index, those that play by {@link DirectRenderer} */
        public boolean[] direct = new boolean[0];
        /**
         * the gain the header's volume modifier asks the player for (as {@code Vgm#getVolumeGain}): it is
         * the exported chips' average volume, which the direct systems, mixing their own, must not get
         */
        public double volumeGain = 1;
    }

    /** a growable little endian writer (SafeWriter) */
    static class Writer {
        byte[] buf = new byte[0x10000];
        int pos, size;

        void ensure(int n) {
            if (pos + n > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, pos + n));
        }

        void writeC(int v) {
            ensure(1);
            buf[pos++] = (byte) v;
            size = Math.max(size, pos);
        }

        void writeS(int v) {
            writeC(v);
            writeC(v >> 8);
        }

        void writeS_BE(int v) {
            writeC(v >> 8);
            writeC(v);
        }

        void writeI(int v) {
            writeC(v);
            writeC(v >> 8);
            writeC(v >> 16);
            writeC(v >> 24);
        }

        void write(byte[] b, int off, int len) {
            ensure(len);
            System.arraycopy(b, off, buf, pos, len);
            pos += len;
            size = Math.max(size, pos);
        }

        void writeWString(String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_16LE);
            write(b, 0, b.length);
            writeS(0);
        }

        int tell() {
            return pos;
        }

        void seek(int p) {
            pos = p;
        }

        byte[] toByteArray() {
            return Arrays.copyOf(buf, size);
        }
    }

    private record DelayedWrite(int sys, int time, int order, int addr, int val) {}

    private final DivEngine e;
    private final DivSong song;
    private final Writer w = new Writer();

    // stream state
    private final double[] loopTimer = new double[DivSong.MAX_CHANS];
    private final double[] loopFreq = new double[DivSong.MAX_CHANS];
    private final int[] loopSample = new int[DivSong.MAX_CHANS];
    private final boolean[] sampleDir = new boolean[DivSong.MAX_CHANS];
    private final int[] pendingFreq = new int[DivSong.MAX_CHANS];
    private final int[] playingSample = new int[DivSong.MAX_CHANS];
    private final boolean[] sampleStoppable = new boolean[DivSong.MAX_CHANS];
    private final int[] setPos = new int[DivSong.MAX_CHANS];
    private int[] sampleOff8, sampleLen8;
    private int streamID;
    private final DivDispatch[] writeNES = new DivDispatch[2];

    private VgmExport(DivEngine e) {
        this.e = e;
        this.song = e.song;
    }

    /**
     * plays the engine's current sub song into a VGM.
     * @param e an engine with a song {@link DivEngine#load loaded} at 44100 Hz
     */
    public static Result export(DivEngine e) {
        return new VgmExport(e).run();
    }

    /** runs the song once to see where it loops, @return {order, row} or null */
    private int[] findLoopStart() {
        e.play();
        for (DivDispatch d : e.dispatches) d.setSkipRegisterWrites(true);
        try {
            for (int t = 0; t < MAX_TICKS; t++) {
                if (e.nextTick(false, true)) {
                    if (!e.isPlaying()) return null;
                    return new int[] {e.prevOrder, e.prevRow};
                }
            }
            return null;
        } finally {
            e.stop();
            for (DivDispatch d : e.dispatches) d.setSkipRegisterWrites(false);
        }
    }

    private Result run() {
        Result result = new Result();
        int version = VERSION;

        int[] loopStart = findLoopStart();
        int loopOrder = loopStart != null ? loopStart[0] : -1;
        int loopRow = loopStart != null ? loopStart[1] : -1;
        logger.log(Level.DEBUG, "loop point: %d %d".formatted(loopOrder, loopRow));

        e.curOrder = 0;
        e.prevOrder = 0;
        e.prevRow = 0;

        int hasSN = 0, snNoiseConfig = 9, snNoiseSize = 16, snFlags = 0;
        int hasOPLL = 0, hasOPN2 = 0, hasOPM = 0, hasSegaPCM = 0, segaPCMOffset = 0xf8000d;
        int hasRFC = 0, hasOPN = 0, hasOPNA = 0, hasOPNB = 0, hasOPL2 = 0, hasOPL = 0, hasY8950 = 0, hasOPL3 = 0, hasOPL4 = 0;
        int hasOPX = 0, hasZ280 = 0, hasRFC1 = 0, hasPWM = 0, hasAY = 0, ayConfig = 0, ayFlags = 0;
        int hasGB = 0, hasNES = 0, hasMultiPCM = 0, hasuPD7759 = 0, hasOKIM6258 = 0, hasK054539 = 0, hasOKIM6295 = 0;
        int hasK051649 = 0, hasPCE = 0, hasC140 = 0, c140Type = 0, hasK053260 = 0, hasPOKEY = 0, hasQSound = 0, hasSCSP = 0;
        int hasSwan = 0, hasVSU = 0, hasSAA = 0, hasES5503 = 0, hasES5505 = 0, hasX1 = 0, hasC352 = 0, hasGA20 = 0, hasLynx = 0;
        int hasK005289 = 0, hasMSM5232 = 0;
        int[] extClock = new int[16]; // by VgmExt type
        int[] chipVolSum = {0}, chipAccounting = {0};
        List<Integer> chipVol = new ArrayList<>();

        int n = song.systemLen;
        boolean[] willExport = new boolean[n];
        boolean[] isSecond = new boolean[n];
        int[] streamIDs = new int[n];
        int[] bankOffset = new int[n];

        boolean writeDACSamples = false, writeNESSamples = false, writePCESamples = false, writeVOXSamples = false;
        DivDispatch[] writeADPCM_OPNA = new DivDispatch[2], writeADPCM_OPNB = new DivDispatch[2], writeADPCM_Y8950 = new DivDispatch[2];
        DivDispatch[] writeSegaPCM = new DivDispatch[2], writeX1010 = new DivDispatch[2], writeQSound = new DivDispatch[2];
        DivDispatch[] writeES5506 = new DivDispatch[2], writeZ280 = new DivDispatch[2], writeRF5C68 = new DivDispatch[2];
        DivDispatch[] writeMSM6295 = new DivDispatch[2], writeGA20 = new DivDispatch[2], writeK053260 = new DivDispatch[2];
        DivDispatch[] writeC140 = new DivDispatch[2], writeC219 = new DivDispatch[2], writePCM_OPL4 = new DivDispatch[2];
        DivDispatch[] writeMultiPCM = new DivDispatch[2];

        Arrays.fill(loopSample, -1);
        Arrays.fill(pendingFreq, -1);
        Arrays.fill(playingSample, -1);
        Arrays.fill(sampleStoppable, true);

        for (int i = 0; i < n; i++) {
            DivSystem sys = song.system[i];
            DivDispatch d = e.dispatches[i];
            DivSysDef def = DivSysDef.get(sys);
            if (d instanceof DivEngine.DummyDispatch || def == null
                    || ((def.vgmVersion == 0 || def.vgmVersion > version) && !EXTENDED.contains(sys) && sys != DivSystem.YMU759)) {
                if (!d.hasAcquire()) result.unsupported.add(sys);
                continue;
            }
            if (d.preferDirect() && d.hasAcquire()) continue; // played by the engine (result.direct)
            float vol = song.systemVol[i];
            switch (sys) {
                case SMS:
                    if (hasSN == 0) {
                        int chipType = song.systemFlags[i].getInt("chipType", 0);
                        hasSN = snClock(d.chipClock, chipType);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0, 4.0, false);
                        willExport[i] = true;
                        int[] noise = snNoise(chipType);
                        snNoiseConfig = noise[0];
                        snNoiseSize = noise[1];
                    } else if ((hasSN & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0, 4.0, true);
                        hasSN |= 0x40000000;
                    }
                    break;
                case GB:
                    if (hasGB == 0) {
                        hasGB = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 19, 0.75, false);
                        willExport[i] = true;
                    } else if ((hasGB & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 19, 0.75, true);
                        willExport[i] = true;
                        hasGB |= 0x40000000;
                    }
                    break;
                case PCE:
                    if (hasPCE == 0) {
                        hasPCE = d.chipClock / 2;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 27, 0.98, false);
                        willExport[i] = true;
                        writePCESamples = true;
                    } else if ((hasPCE & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 27, 0.98, false);
                        willExport[i] = true;
                        hasPCE |= 0x40000000;
                    }
                    break;
                case NES:
                    if (hasNES == 0) {
                        hasNES = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 20, 1.7, false);
                        willExport[i] = true;
                        writeNESSamples = true;
                        writeNES[0] = d;
                    } else if ((hasNES & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 20, 1.7, true);
                        willExport[i] = true;
                        hasNES |= 0x40000000;
                        writeNES[1] = d;
                    }
                    break;
                case SEGAPCM:
                    if (hasSegaPCM == 0) {
                        hasSegaPCM = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 4, 0.67, false);
                        willExport[i] = true;
                        writeSegaPCM[0] = d;
                        switch (song.systemFlags[i].getInt("memSize", 0)) {
                            case 0 -> segaPCMOffset = 0xf8000d;
                            case 1 -> segaPCMOffset = 0x70000c;
                        }
                    } else if ((hasSegaPCM & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 4, 0.67, true);
                        willExport[i] = true;
                        writeSegaPCM[1] = d;
                        hasSegaPCM |= 0x40000000;
                    }
                    break;
                case X1_010:
                    if (hasX1 == 0) {
                        hasX1 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 38, 2.0, false);
                        willExport[i] = true;
                        writeX1010[0] = d;
                    } else if ((hasX1 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 38, 2.0, true);
                        willExport[i] = true;
                        writeX1010[1] = d;
                        hasX1 |= 0x40000000;
                    }
                    break;
                case YM2610_FULL, YM2610B, YM2610_FULL_EXT, YM2610B_EXT, YM2610_CSM, YM2610B_CSM:
                    if (hasOPNB == 0) {
                        hasOPNB = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 8, 1.0, false);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x88, 1.25, false);
                        willExport[i] = true;
                        writeADPCM_OPNB[0] = d;
                    } else if ((hasOPNB & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 8, 1.0, true);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x88, 1.25, true);
                        willExport[i] = true;
                        writeADPCM_OPNB[1] = d;
                        hasOPNB |= 0x40000000;
                    }
                    if ((sys == DivSystem.YM2610B || sys == DivSystem.YM2610B_EXT || sys == DivSystem.YM2610B_CSM) && (hasOPNB & 0x80000000) == 0) {
                        hasOPNB |= 0x80000000;
                    }
                    break;
                case AY8910, AY8930:
                    if (hasAY == 0) {
                        boolean hasClockDivider = false;
                        boolean hasStereo = true;
                        hasAY = d.chipClock;
                        ayFlags = 1;
                        if (sys == DivSystem.AY8930) {
                            ayConfig = 0x03;
                            hasClockDivider = true;
                        } else {
                            switch (song.systemFlags[i].getInt("chipType", 0)) {
                                case 1 -> {
                                    ayConfig = 0x10;
                                    hasClockDivider = true;
                                }
                                case 2 -> {
                                    ayConfig = 0x10;
                                    ayFlags |= 0x12;
                                    hasStereo = false;
                                }
                                case 3 -> ayConfig = 0x04;
                                default -> ayConfig = 0x00;
                            }
                        }
                        if (hasClockDivider && song.systemFlags[i].getBool("halfClock", false)) {
                            ayFlags |= 0x10;
                        }
                        if (hasStereo && song.systemFlags[i].getBool("stereo", false)) {
                            ayFlags |= 0x80;
                        }
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 18, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasAY & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 18, 1.0, true);
                        willExport[i] = true;
                        hasAY |= 0x40000000;
                    }
                    break;
                case SAA1099:
                    if (hasSAA == 0) {
                        hasSAA = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 35, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasSAA & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 35, 1.0, true);
                        willExport[i] = true;
                        hasSAA |= 0x40000000;
                    }
                    break;
                case YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT, YM2612_CSM:
                    if (hasOPN2 == 0) {
                        hasOPN2 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 2, 1.6, false);
                        willExport[i] = true;
                        writeDACSamples = true;
                    } else if ((hasOPN2 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 2, 1.6, true);
                        willExport[i] = true;
                        hasOPN2 |= 0x40000000;
                    }
                    break;
                case YM2151, OPZ:
                    if (hasOPM == 0) {
                        hasOPM = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 3, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasOPM & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 3, 1.0, true);
                        willExport[i] = true;
                        hasOPM |= 0x40000000;
                    }
                    break;
                case YM2203, YM2203_EXT, YM2203_CSM:
                    if (hasOPN == 0) {
                        hasOPN = d.chipClock;
                        willExport[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 6, 1.0, false);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x86, 1.7, false);
                    } else if ((hasOPN & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 6, 1.0, true);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x86, 1.7, true);
                        hasOPN |= 0x40000000;
                    }
                    break;
                case YM2608, YM2608_EXT, YM2608_CSM:
                    if (hasOPNA == 0) {
                        hasOPNA = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 7, 1.0, false);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x87, 1.3, false);
                        willExport[i] = true;
                        writeADPCM_OPNA[0] = d;
                    } else if ((hasOPNA & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 7, 1.0, true);
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0x87, 1.3, true);
                        willExport[i] = true;
                        writeADPCM_OPNA[1] = d;
                        hasOPNA |= 0x40000000;
                    }
                    break;
                case OPLL, OPLL_DRUMS, VRC7:
                    if (hasOPLL == 0) {
                        hasOPLL = d.chipClock;
                        if (sys == DivSystem.VRC7) hasOPLL |= 0x80000000;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 1, 3.2, false);
                        willExport[i] = true;
                    } else if ((hasOPLL & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 1, 3.2, true);
                        willExport[i] = true;
                        hasOPLL |= 0x40000000;
                    }
                    break;
                case FDS:
                    if (hasNES == 0) {
                        hasNES = 0x80000000 | d.chipClock;
                        willExport[i] = true;
                    } else if ((hasNES & 0x80000000) == 0) {
                        hasNES |= 0x80000000;
                        willExport[i] = true;
                    } else if ((hasNES & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        hasNES |= 0xc0000000;
                    }
                    break;
                case POKEY:
                    if (hasPOKEY == 0) {
                        hasPOKEY = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 30, 0.8, false);
                        willExport[i] = true;
                    } else if ((hasPOKEY & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 30, 0.8, true);
                        willExport[i] = true;
                        hasPOKEY |= 0x40000000;
                    }
                    break;
                case QSOUND:
                    if (hasQSound == 0) {
                        hasQSound = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 31, 1.0, false);
                        willExport[i] = true;
                        writeQSound[0] = d;
                    }
                    break;
                case SWAN:
                    if (hasSwan == 0) {
                        hasSwan = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 33, 1.0, false);
                        willExport[i] = true;
                        writeDACSamples = true;
                    } else if ((hasSwan & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 33, 1.0, true);
                        willExport[i] = true;
                        hasSwan |= 0x40000000;
                    }
                    break;
                case ES5506:
                    if (hasES5505 == 0) {
                        hasES5505 = 0x80000000 | d.chipClock;
                        willExport[i] = true;
                        writeES5506[0] = d;
                    }
                    break;
                case VRC6, N163, MMC5, C64_6581, C64_8580, SNES, AMIGA, ESFM, VERA, SOUND_UNIT: {
                    int t = extTypeOf(sys);
                    boolean hasRam = sys == DivSystem.SNES || sys == DivSystem.AMIGA || sys == DivSystem.VERA || sys == DivSystem.SOUND_UNIT;
                    if (extClock[t] == 0) {
                        extClock[t] = d.chipClock;
                        willExport[i] = true;
                        if (hasRam) extRam[t][0] = d;
                    } else if ((extClock[t] & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        extClock[t] |= 0x40000000;
                        if (hasRam) extRam[t][1] = d;
                    }
                    break;
                }
                case BUBSYS_WSG:
                    if (hasK005289 == 0) {
                        hasK005289 = d.chipClock;
                        willExport[i] = true;
                    } else if ((hasK005289 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        hasK005289 |= 0x40000000;
                    }
                    break;
                case MSM5232:
                    if (hasMSM5232 == 0) {
                        hasMSM5232 = d.chipClock;
                        willExport[i] = true;
                    } else if ((hasMSM5232 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        willExport[i] = true;
                        hasMSM5232 |= 0x40000000;
                    }
                    break;
                case VBOY:
                    if (hasVSU == 0) {
                        hasVSU = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 34, 0.72, false);
                        willExport[i] = true;
                    } else if ((hasVSU & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 34, 0.72, true);
                        willExport[i] = true;
                        hasVSU |= 0x40000000;
                    }
                    break;
                case OPL, OPL_DRUMS:
                    if (hasOPL == 0) {
                        hasOPL = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 9, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasOPL & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 9, 1.0, true);
                        willExport[i] = true;
                        hasOPL |= 0x40000000;
                    }
                    break;
                case Y8950, Y8950_DRUMS:
                    if (hasY8950 == 0) {
                        hasY8950 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 11, 1.0, false);
                        willExport[i] = true;
                        writeADPCM_Y8950[0] = d;
                    } else if ((hasY8950 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 11, 1.0, true);
                        willExport[i] = true;
                        writeADPCM_Y8950[1] = d;
                        hasY8950 |= 0x40000000;
                    }
                    break;
                case OPL2, OPL2_DRUMS:
                    if (hasOPL2 == 0) {
                        hasOPL2 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 10, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasOPL2 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 10, 1.0, true);
                        willExport[i] = true;
                        hasOPL2 |= 0x40000000;
                    }
                    break;
                case OPL3, OPL3_DRUMS, YMU759: // furnace's YMU759 is an OPL3
                    if (hasOPL3 == 0) {
                        hasOPL3 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 12, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasOPL3 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 12, 1.0, true);
                        willExport[i] = true;
                        hasOPL3 |= 0x40000000;
                    }
                    break;
                case SCC, SCC_PLUS:
                    if (hasK051649 == 0) {
                        hasK051649 = d.chipClock;
                        if (sys == DivSystem.SCC_PLUS) hasK051649 |= 0x80000000;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 25, 1.0, false);
                        willExport[i] = true;
                    } else if ((hasK051649 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 25, 1.0, true);
                        willExport[i] = true;
                        hasK051649 |= 0x40000000;
                        if (sys == DivSystem.SCC_PLUS) hasK051649 |= 0x80000000;
                    }
                    break;
                case YMZ280B:
                    if (hasZ280 == 0) {
                        hasZ280 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 15, 0.72, false);
                        willExport[i] = true;
                        writeZ280[0] = d;
                    } else if ((hasZ280 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 15, 0.72, true);
                        willExport[i] = true;
                        writeZ280[1] = d;
                        hasZ280 |= 0x40000000;
                    }
                    break;
                case RF5C68:
                    if (song.systemFlags[i].getInt("chipType", 0) == 1) {
                        if (hasRFC1 == 0) {
                            hasRFC1 = d.chipClock;
                            isSecond[i] = true;
                            chipVol(chipVol, chipVolSum, chipAccounting, vol, 16, 0.8, false);
                            willExport[i] = true;
                            writeRF5C68[1] = d;
                        }
                    } else if (hasRFC == 0) {
                        hasRFC = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 5, 1.1, false);
                        willExport[i] = true;
                        writeRF5C68[0] = d;
                    }
                    break;
                case MSM6258:
                    if (hasOKIM6258 == 0) {
                        hasOKIM6258 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 23, 0.65, false);
                        willExport[i] = true;
                        writeVOXSamples = true;
                    } else if ((hasOKIM6258 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 23, 0.65, true);
                        willExport[i] = true;
                        writeVOXSamples = true;
                        hasOKIM6258 |= 0x40000000;
                    }
                    break;
                case MSM6295:
                    if (hasOKIM6295 == 0) {
                        hasOKIM6295 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 24, 1.0, false);
                        willExport[i] = true;
                        writeMSM6295[0] = d;
                    } else if ((hasOKIM6295 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 24, 1.0, true);
                        willExport[i] = true;
                        writeMSM6295[1] = d;
                        hasOKIM6295 |= 0x40000000;
                    }
                    break;
                case GA20:
                    if (hasGA20 == 0) {
                        hasGA20 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 40, 0.4, false);
                        willExport[i] = true;
                        writeGA20[0] = d;
                    } else if ((hasGA20 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 40, 0.4, true);
                        willExport[i] = true;
                        writeGA20[1] = d;
                        hasGA20 |= 0x40000000;
                    }
                    break;
                case K053260:
                    if (hasK053260 == 0) {
                        hasK053260 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 29, 0.4, false);
                        willExport[i] = true;
                        writeK053260[0] = d;
                    } else if ((hasK053260 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 29, 0.4, true);
                        willExport[i] = true;
                        writeK053260[1] = d;
                        hasK053260 |= 0x40000000;
                    }
                    break;
                case T6W28:
                    if (hasSN == 0) {
                        hasSN = 0xc0000000 | d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 0, 2.0, false);
                        snNoiseConfig = 3;
                        snNoiseSize = 15;
                        willExport[i] = true;
                    }
                    break;
                case C140, C219:
                    if (hasC140 == 0) {
                        hasC140 = d.rate / 2;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 40, 1.0, false);
                        willExport[i] = true;
                        if (sys == DivSystem.C140) {
                            writeC140[0] = d;
                            c140Type = (song.systemFlags[i].getInt("bankType", 0) == 1) ? 1 : 0;
                        } else {
                            writeC219[0] = d;
                            c140Type = 2;
                        }
                    } else if ((hasC140 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 40, 1.0, true);
                        willExport[i] = true;
                        if (sys == DivSystem.C140) {
                            writeC140[1] = d;
                        } else {
                            writeC219[1] = d;
                            c140Type = 2;
                        }
                        hasC140 |= 0x40000000;
                    }
                    break;
                case OPL4, OPL4_DRUMS:
                    if (hasOPL4 == 0) {
                        hasOPL4 = d.chipClock;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 13, 1.0, false);
                        willExport[i] = true;
                        writePCM_OPL4[0] = d;
                    } else if ((hasOPL4 & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 13, 1.0, true);
                        willExport[i] = true;
                        writePCM_OPL4[1] = d;
                        hasOPL4 |= 0x40000000;
                    }
                    break;
                case MULTIPCM:
                    if (hasMultiPCM == 0) {
                        hasMultiPCM = d.rate * 180;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 13, 1.0, false);
                        willExport[i] = true;
                        writeMultiPCM[0] = d;
                    } else if ((hasMultiPCM & 0x40000000) == 0) {
                        isSecond[i] = true;
                        chipVol(chipVol, chipVolSum, chipAccounting, vol, 13, 1.0, true);
                        willExport[i] = true;
                        writeMultiPCM[1] = d;
                        hasMultiPCM |= 0x40000000;
                    }
                    break;
                default:
                    break;
            }
            if (willExport[i]) {
                d.toggleRegisterDump(true);
            } else if (!d.hasAcquire() && !ChipBridge.supports(sys) && !result.unsupported.contains(sys)) {
                result.unsupported.add(sys);
            }
        }
        // what the VGM leaves out, played by the engine itself
        result.direct = new boolean[n];
        for (int i = 0; i < n; i++) {
            result.direct[i] = !willExport[i] && (e.dispatches[i].hasAcquire() || ChipBridge.supports(song.system[i]));
        }
        if (DirectRenderer.any(result.direct)) {
            extClock[VgmExt.FUR_DIRECT] = DirectRenderer.RATE;
        }
        boolean hasDirect = DirectRenderer.any(result.direct);

        // header
        w.write("Vgm ".getBytes(StandardCharsets.US_ASCII), 0, 4);
        w.writeI(0);
        w.writeI(version);
        w.writeI(hasSN);
        w.writeI(hasOPLL);
        w.writeI(0);
        w.writeI(0); // length
        w.writeI(0); // loop
        w.writeI(0); // loop length
        w.writeI(0); // tick rate
        w.writeS(snNoiseConfig);
        w.writeC(snNoiseSize);
        w.writeC(snFlags);
        w.writeI(hasOPN2);
        w.writeI(hasOPM);
        w.writeI(0); // data pointer
        w.writeI(hasSegaPCM);
        w.writeI(segaPCMOffset);
        w.writeI(hasRFC);
        w.writeI(hasOPN);
        w.writeI(hasOPNA);
        w.writeI(hasOPNB);
        w.writeI(hasOPL2);
        w.writeI(hasOPL);
        w.writeI(hasY8950);
        w.writeI(hasOPL3);
        w.writeI(hasOPL4);
        w.writeI(hasOPX);
        w.writeI(hasZ280);
        w.writeI(hasRFC1);
        w.writeI(hasPWM);
        w.writeI(hasAY);
        w.writeC(ayConfig);
        w.writeC(ayFlags);
        w.writeC(ayFlags); // OPN
        w.writeC(ayFlags); // OPNA
        double abnormalVol = song.masterVol * (double) chipVolSum[0] / (256.0 * Math.max(1, chipAccounting[0]));
        int calcVolume = (int) (32.0 * (Math.log(abnormalVol) / Math.log(2.0)));
        calcVolume = Math.clamp(calcVolume, -63, 192);
        if (chipAccounting[0] == 0) calcVolume = 0; // only direct systems: log(0) would be -63
        result.volumeGain = Math.pow(2.0, (calcVolume == -63 ? -64 : calcVolume) / 32.0);
        w.writeC(calcVolume & 0xff);
        w.writeC(0); // reserved
        w.writeC(0); // loop count
        w.writeC(0); // loop modifier
        w.writeI(hasGB);
        w.writeI(hasNES);
        w.writeI(hasMultiPCM);
        w.writeI(hasuPD7759);
        w.writeI(hasOKIM6258);
        w.writeC(hasOKIM6258 != 0 ? 10 : 0);
        w.writeC(0); // K flags
        w.writeC(c140Type);
        w.writeC(0);
        w.writeI(hasOKIM6295);
        w.writeI(hasK051649);
        w.writeI(hasK054539);
        w.writeI(hasPCE);
        w.writeI(hasC140);
        w.writeI(hasK053260);
        w.writeI(hasPOKEY);
        w.writeI(hasQSound);
        w.writeI(hasSCSP);
        w.writeI(0); // extra header
        w.writeI(hasSwan);
        w.writeI(hasVSU);
        w.writeI(hasSAA);
        w.writeI(hasES5503);
        w.writeI(hasES5505);
        w.writeC(0); // 5503 chans
        w.writeC(hasES5505 != 0 ? 1 : 0);
        w.writeC(0); // C352 clock divider
        w.writeC(0);
        w.writeI(hasX1);
        w.writeI(hasC352);
        w.writeI(hasGA20);
        w.writeI(hasLynx);
        w.writeI(0); // 0xE8
        w.writeI(hasK005289); // 0xEC, libvgm's draft
        w.writeI(0); // 0xF0
        w.writeI(hasMSM5232); // 0xF4, libvgm's draft
        w.writeI(0); // 0xF8
        w.writeI(0); // 0xFC

        // the extra header, 16 bytes for mdplayer's own chip list (VgmExt)
        int exHeaderOff = w.tell();
        int extCount = 0;
        for (int c : extClock) if (c != 0) extCount++;
        w.writeI(extCount != 0 ? VgmExt.EXTRA_HEADER_SIZE : 12);
        w.writeI(0);
        w.writeI(extCount != 0 ? 8 : 4);
        if (extCount != 0) w.writeI(0); // the chip list, filled below
        w.writeC(chipVol.size());
        for (int v : chipVol) w.writeI(v);
        if (extCount != 0) {
            int listOff = w.tell();
            w.seek(exHeaderOff + 12);
            w.writeI(listOff - (exHeaderOff + 12));
            w.seek(listOff);
            w.writeC(extCount);
            for (int t = 0; t < extClock.length; t++) {
                if (extClock[t] == 0) continue;
                w.writeC(t);
                w.writeI(extClock[t]);
            }
        }

        int songOff = w.tell();

        // samples
        int sampleCount = song.sample.size();
        sampleOff8 = new int[Math.max(1, sampleCount)];
        sampleLen8 = new int[Math.max(1, sampleCount)];
        int sampleSeek = 0;
        for (int i = 0; i < sampleCount; i++) {
            DivSample sample = song.sample.get(i);
            sampleOff8[i] = sampleSeek;
            sampleLen8[i] = sample.length8();
            sampleSeek += sample.length8();
        }
        if (writeDACSamples) for (DivSample sample : song.sample) {
            dataBlockHeader(0, sample.length8());
            byte[] d8 = sample.data8();
            for (int j = 0; j < sample.length8(); j++) w.writeC((d8[j] & 0xff) ^ 0x80);
        }
        int bankOffsetNESCurrent = 0;
        if (writeNESSamples) for (DivSample sample : song.sample) {
            dataBlockHeader(7, sample.length8());
            byte[] d8 = sample.data8();
            for (int j = 0; j < sample.length8(); j++) w.writeC(((d8[j] & 0xff) ^ 0x80) >> 1);
            bankOffsetNESCurrent += sample.length8();
        }
        if (writePCESamples) for (DivSample sample : song.sample) {
            dataBlockHeader(5, sample.length8());
            byte[] d8 = sample.data8();
            for (int j = 0; j < sample.length8(); j++) w.writeC(((d8[j] & 0xff) ^ 0x80) >> 3);
        }
        if (writeVOXSamples) for (DivSample sample : song.sample) {
            int len = sample.length[DivSample.DEPTH_VOX];
            byte[] vox = sample.data[DivSample.DEPTH_VOX];
            dataBlockHeader(4, len);
            for (int j = 0; j < len; j++) {
                int v = vox[j] & 0xff;
                w.writeC((v >> 4) | (v << 4));
            }
        }
        for (int i = 0; i < 2; i++) {
            romBlock(writeSegaPCM[i], 0, 0x80, i);
            romBlock(writeADPCM_OPNA[i], 0, 0x81, i);
            romBlock(writeADPCM_OPNB[i], 0, 0x82, i);
            romBlock(writeADPCM_OPNB[i], 1, 0x83, i);
            romBlock(writeADPCM_Y8950[i], 0, 0x88, i);
            DivDispatch q = writeQSound[i];
            if (q != null && (q.getSampleMemUsage(0) > 0 || q.getSampleMemUsage(1) > 0)) {
                int blockSize = (q.getSampleMemUsage(0) + q.getSampleMemUsage(1) + 0xffff) & ~0xffff;
                if (blockSize > 0x1000000) blockSize = 0x1000000;
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0x8f);
                w.writeI((blockSize + 8) | (i * 0x80000000));
                w.writeI(q.getSampleMemCapacity(0));
                w.writeI(0);
                byte[] mem = q.getSampleMem(0);
                writePadded(mem, 0, blockSize);
            }
            romBlock(writeX1010[i], 0, 0x91, i);
            romBlock(writeZ280[i], 0, 0x86, i);
            DivDispatch o = writePCM_OPL4[i];
            if (o != null && o.getSampleMemUsage(0) > 0) {
                int usage = o.getSampleMemUsage(0) - o.getSampleMemOffset(0);
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0x84);
                w.writeI((usage + 8) | (i * 0x80000000));
                w.writeI(o.getSampleMemCapacity(0));
                w.writeI(o.getSampleMemOffset(0));
                writePadded(o.getSampleMem(0), o.getSampleMemOffset(0), usage);
            }
            romBlock(writeMultiPCM[i], 0, 0x89, i);
        }
        for (int i = 0; i < 2; i++) {
            DivDispatch x = extRam[VgmExt.SNES][i];
            if (x != null) {
                // the whole ram the dispatch rendered: the sample directory and the BRR samples
                int usage = Math.max(x.getSampleMemUsage(0), 0x400 + 8 * 4 + 8 * 9 * 16);
                extRamBlock(VgmExt.SNES, i == 1, 0, x.getSampleMem(0), 0, usage);
            }
            x = extRam[VgmExt.AMIGA][i];
            if (x != null) {
                // chip ram: the waves, the silent word at $400, the samples
                extRamBlock(VgmExt.AMIGA, i == 1, 0, x.getSampleMem(0), 0, Math.max(x.getSampleMemUsage(0), 1026));
            }
            x = extRam[VgmExt.VERA][i];
            if (x != null && x.getSampleMemUsage(0) > 0) {
                // the samples the chip feeds its fifo from
                extRamBlock(VgmExt.VERA, i == 1, 0, x.getSampleMem(0), 0, x.getSampleMemUsage(0));
            }
            x = extRam[VgmExt.SOUND_UNIT][i];
            if (x != null && x.getSampleMemUsage(0) > 0) {
                // the sample memory
                extRamBlock(VgmExt.SOUND_UNIT, i == 1, 0, x.getSampleMem(0), 0, x.getSampleMemUsage(0));
            }
        }
        for (int i = 0; i < 2; i++) {
            DivDispatch r = writeRF5C68[i];
            if (r != null && r.getSampleMemUsage(0) > 0) {
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0xc0 + i);
                w.writeI(r.getSampleMemUsage(0) + 2);
                w.writeS(0);
                writePadded(r.getSampleMem(0), 0, r.getSampleMemUsage(0));
            }
            romBlock(writeMSM6295[i], 0, 0x8b, i);
            romBlock(writeGA20[i], 0, 0x93, i);
            DivDispatch k = writeK053260[i];
            if (k != null && k.getSampleMemUsage(0) > 0) {
                int usage = k.getSampleMemUsage(0) - k.getSampleMemOffset(0);
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0x8e);
                w.writeI((usage + 8) | (i * 0x80000000));
                w.writeI(k.getSampleMemCapacity(0));
                w.writeI(k.getSampleMemOffset(0));
                writePadded(k.getSampleMem(0), k.getSampleMemOffset(0), usage);
            }
            DivDispatch ne = writeNES[i];
            if (ne != null && ne.getSampleMemUsage(0) > 0) {
                int howMuch = Math.min(ne.getSampleMemUsage(0), 16384);
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0xc2);
                w.writeI((i != 0 ? 0x80000000 : 0) | (howMuch + 2));
                w.writeS(0xc000);
                writePadded(ne.getSampleMem(0), 0, howMuch);
            }
        }
        for (int i = 0; i < 2; i++) {
            DivDispatch es = writeES5506[i];
            if (es != null && es.getSampleMemUsage(0) > 0) {
                int memOffs = es.getSampleMemOffset(0);
                byte[] mem = es.getSampleMem(0);
                for (int b = 0; b < 4; b++) {
                    int offs = b << 22;
                    int memLen = Math.clamp(es.getSampleMemUsage(0) - memOffs - offs, 0, 0x400000 - memOffs);
                    if (memLen > 0) {
                        w.writeC(0x67);
                        w.writeC(0x66);
                        w.writeC(0x90);
                        w.writeI((memLen + 8) | (i * 0x80000000));
                        w.writeI(Math.min(es.getSampleMemCapacity(0), 0x400000));
                        w.writeI(memOffs + (b << 28));
                        writePadded(mem, memOffs + offs, memLen & ~1);
                    }
                }
            }
            DivDispatch c = writeC140[i];
            if (c != null && c.getSampleMemUsage(0) > 0) {
                // 16 bit words, the high byte is the sample
                byte[] mem = c.getSampleMem(0);
                int memLen = c.getSampleMemUsage(0) >> 1;
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0x8d);
                w.writeI((memLen + 8) | (i * 0x80000000));
                w.writeI(c.getSampleMemCapacity(0));
                w.writeI(0);
                for (int j = 0; j < memLen; j++) w.writeC(mem[j * 2 + 1]);
            }
            DivDispatch c2 = writeC219[i];
            if (c2 != null && c2.getSampleMemUsage(0) > 0) {
                int memLen = c2.getSampleMemUsage(0);
                w.writeC(0x67);
                w.writeC(0x66);
                w.writeC(0x8d);
                w.writeI((memLen + 8) | (i * 0x80000000));
                w.writeI(c2.getSampleMemCapacity(0));
                w.writeI(0);
                writePadded(c2.getSampleMem(0), 0, memLen);
            }
        }

        // streams
        streamID = 0;
        for (int i = 0; i < n; i++) {
            if (!willExport[i]) continue;
            streamIDs[i] = streamID;
            switch (song.system[i]) {
                case YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT, YM2612_CSM:
                    streamSetup(0x02, 0, 0x2a, 0, 32000);
                    break;
                case NES:
                    streamSetup(20, 0, 0x11, 7, 32000);
                    break;
                case PCE:
                    for (int j = 0; j < 6; j++) streamSetup(27, j, 0x06, 5, 16000);
                    break;
                case SWAN:
                    streamSetup(isSecond[i] ? 0xa1 : 0x21, 0, 0x09, 0, 24000);
                    break;
                case MSM6258:
                    w.writeC(0x90);
                    w.writeC(streamID);
                    w.writeC(isSecond[i] ? 0x97 : 0x17);
                    w.writeC(0);
                    w.writeC(1);
                    w.writeC(0x91);
                    w.writeC(streamID);
                    w.writeC(4);
                    w.writeC(1);
                    w.writeC(0);
                    streamID++;
                    break;
                default:
                    break;
            }
        }

        // song data
        e.play();
        Timeline timeline = new Timeline(song.chans);
        long tickCount = 0;
        boolean writeLoop = false, alreadyWroteLoop = false;
        int loopPos = -1;
        long loopTick = -1;
        boolean done = false;
        int songTick = 0;
        List<DelayedWrite> sortedWrites = new ArrayList<>();
        // the loop trail: past the loop's end until every channel that played a note has played one again,
        // the loop moving on as many ticks (furnace's automatic trailing ticks)
        boolean trailing = false, beenOneLoopAlready = false;
        int countDown = 1;
        int loopTickSong = -1;
        List<Integer> tickPos = new ArrayList<>();
        List<Long> tickSample = new ArrayList<>();
        for (int i = 0; i < song.chans; i++) {
            if (!willExport[song.dispatchOfChan[i]]) continue;
            e.chan[i].wentThroughNote = false;
            e.chan[i].goneThroughNote = false;
        }

        while (!done) {
            if (loopPos == -1 && !alreadyWroteLoop) {
                if (loopOrder == e.curOrder && loopRow == e.curRow) {
                    if ((e.ticks - ((e.tempoAccum + e.virtualTempoN) / e.virtualTempoD)) <= 0) {
                        writeLoop = true;
                    }
                }
            }
            songTick++;
            if (songTick > MAX_TICKS) {
                logger.log(Level.WARNING, "song neither loops nor stops, cut at %d ticks".formatted(MAX_TICKS));
                done = true;
            }
            tickPos.add(w.tell());
            tickSample.add(tickCount);
            if (e.nextTick(false, true)) {
                if (trailing) beenOneLoopAlready = true;
                trailing = true;
                for (int i = 0; i < song.chans; i++) {
                    if (!willExport[song.dispatchOfChan[i]]) continue;
                    e.chan[i].wentThroughNote = false;
                }
            }
            if (trailing) {
                boolean stillHaveTo = false;
                for (int i = 0; i < song.chans; i++) {
                    if (!willExport[song.dispatchOfChan[i]]) continue;
                    if (!e.chan[i].goneThroughNote) continue;
                    if (!e.chan[i].wentThroughNote) {
                        stillHaveTo = true;
                        break;
                    }
                }
                if (!stillHaveTo) countDown = 0;
                if (song.compatFlags.loopModality != 2) countDown = 0;
                if (countDown > 0 && !beenOneLoopAlready) loopTickSong++;
            }
            if (countDown <= 0 || !e.isPlaying() || beenOneLoopAlready) {
                done = true;
                for (int i = 0; i < streamID; i++) {
                    w.writeC(0x94);
                    w.writeC(i);
                    loopSample[i] = -1;
                }
                if (!e.isPlaying()) {
                    writeLoop = false;
                    loopPos = -1;
                }
            }
            timeline.add(tickCount, e);
            if (hasDirect) {
                // the tick the direct systems are to render
                int t = timeline.size() - 1;
                for (int b = 0; b < 3; b++) {
                    w.writeC(VgmExt.CMD);
                    w.writeC(VgmExt.FUR_DIRECT);
                    w.writeS_BE(VgmExt.FUR_DIRECT_TICK + b);
                    w.writeC((t >> (b * 8)) & 0xff);
                }
            }

            int totalWait = e.cycles;
            int writeNum = 0;
            for (int i = 0; i < n; i++) {
                int curDelay = 0;
                List<RegWrite> writes = e.dispatches[i].getRegisterWrites();
                for (RegWrite rw : writes) {
                    if (rw.addr() == 0xfffffffe) {
                        curDelay += (int) (rw.val() * (44100.0 / e.dispatches[i].rate));
                        if (curDelay > totalWait) curDelay = totalWait - 1;
                    } else {
                        sortedWrites.add(new DelayedWrite(i, curDelay, writeNum++, rw.addr(), rw.val()));
                    }
                }
                writes.clear();
            }

            if (!sortedWrites.isEmpty()) {
                sortedWrites.sort((a, b) -> a.time == b.time ? Integer.compare(a.order, b.order) : Integer.compare(a.time, b.time));
                int lastOne = 0;
                for (DelayedWrite dw : sortedWrites) {
                    if (dw.time > lastOne) {
                        flushExtRam();
                        int delay = dw.time - lastOne;
                        long[] acc = {0};
                        delay = runStreams(delay, acc);
                        if (delay > 16) {
                            w.writeC(0x61);
                            w.writeS(delay);
                        } else if (delay > 0) {
                            w.writeC(0x70 + delay - 1);
                        }
                        lastOne = dw.time;
                    }
                    performVGMWrite(song.system[dw.sys], dw.addr, dw.val, streamIDs[dw.sys], isSecond[dw.sys], bankOffset[dw.sys]);
                }
                flushExtRam();
                sortedWrites.clear();
                totalWait -= lastOne;
                tickCount += lastOne;
            }

            long[] wtAccum = {0};
            totalWait = runStreams(totalWait, wtAccum);
            tickCount += wtAccum[0];

            if (totalWait > 0) {
                if (totalWait == 735) {
                    w.writeC(0x62);
                } else if (totalWait == 882) {
                    w.writeC(0x63);
                } else {
                    while (totalWait > 0xffff) {
                        w.writeC(0x61);
                        w.writeS(0xffff);
                        totalWait -= 0xffff;
                        tickCount += 0xffff;
                    }
                    w.writeC(0x61);
                    w.writeS(totalWait);
                }
                tickCount += totalWait;
            }
            if (writeLoop && !alreadyWroteLoop) {
                writeLoop = false;
                alreadyWroteLoop = true;
                loopPos = w.tell();
                loopTick = tickCount;
                loopTickSong = songTick;
            }
        }
        if (loopPos != -1 && loopTickSong >= 0) {
            // the trail moved the loop on
            if (loopTickSong < tickPos.size()) {
                loopPos = tickPos.get(loopTickSong);
                loopTick = tickSample.get(loopTickSong);
            } else if (loopTickSong > tickPos.size()) {
                logger.log(Level.WARNING, "loopTickSong out of range! %d>%d".formatted(loopTickSong, tickPos.size()));
                loopPos = -1;
            }
            timeline.loopTick = loopPos == -1 ? -1 : Math.min(loopTickSong, timeline.size() - 1);
        }
        w.writeC(0x66);

        for (DivDispatch d : e.dispatches) d.toggleRegisterDump(false);

        // gd3
        int gd3Off = w.tell();
        w.write("Gd3 ".getBytes(StandardCharsets.US_ASCII), 0, 4);
        w.writeI(0x100);
        w.writeI(0);
        w.writeWString(song.name);
        w.writeWString(song.nameJ);
        w.writeWString(song.category);
        w.writeWString(song.categoryJ);
        w.writeWString(song.systemName);
        w.writeWString(song.systemNameJ);
        w.writeWString(song.author);
        w.writeWString(song.authorJ);
        w.writeS(0); // date
        w.writeWString("Furnace (chiptune tracker)");
        w.writeWString(song.notes);
        int gd3Len = w.tell() - gd3Off - 12;
        w.seek(gd3Off + 8);
        w.writeI(gd3Len);

        int len = w.size - 4;
        w.seek(4);
        w.writeI(len);
        w.seek(0x14);
        w.writeI(gd3Off - 0x14);
        w.writeI((int) tickCount);
        if (loopPos == -1 || loopTick < 0) {
            w.writeI(0);
            w.writeI(0);
            result.loopSamples = 0;
        } else {
            w.writeI(loopPos - 0x1c);
            w.writeI((int) (tickCount - loopTick));
            result.loopSamples = tickCount - loopTick;
        }
        float hz = e.curSubSong.hz;
        if (Math.abs(hz - Math.round(hz)) < 0.00001) {
            w.writeI(Math.round(hz));
        }
        w.seek(0x34);
        w.writeI(songOff - 0x34);
        w.seek(0xbc);
        w.writeI(exHeaderOff - 0xbc);

        e.stop();

        result.vgm = w.toByteArray();
        result.timeline = timeline;
        result.totalSamples = tickCount;
        return result;
    }

    private static void chipVol(List<Integer> chipVol, int[] chipVolSum, int[] chipAccounting, float systemVol, int id, double mult, boolean second) {
        double vol = Math.abs(systemVol) * 256.0 * mult;
        if (vol < 0.0) vol = 0.0;
        if (vol > 32767.0) vol = 32767.0;
        chipVolSum[0] += (int) (vol / mult);
        chipAccounting[0]++;
        chipVol.add(id | (second ? 0x80000100 : 0x80000000) | (((int) vol) << 16));
    }

    private void dataBlockHeader(int type, int len) {
        w.writeC(0x67);
        w.writeC(0x66);
        w.writeC(type);
        w.writeI(len);
    }

    /** a rom data block of a sample memory */
    private void romBlock(DivDispatch d, int index, int type, int second) {
        if (d == null || d.getSampleMemUsage(index) <= 0) return;
        int usage = d.getSampleMemUsage(index);
        w.writeC(0x67);
        w.writeC(0x66);
        w.writeC(type);
        w.writeI((usage + 8) | (second * 0x80000000));
        w.writeI(d.getSampleMemCapacity(index));
        w.writeI(0);
        writePadded(d.getSampleMem(index), 0, usage);
    }

    /** writes len bytes of mem from off, zeros past its end */
    private void writePadded(byte[] mem, int off, int len) {
        int avail = mem == null ? 0 : Math.clamp(mem.length - off, 0, len);
        if (avail > 0) w.write(mem, off, avail);
        for (int j = avail; j < len; j++) w.writeC(0);
    }

    /**
     * the clock of an SN76489 that steps as a furnace SMS chip type does: SN94624 and SN76494 step every 2
     * clocks (sms.cpp divider 2), the rest every 16, the VGM's SN76489. furnace's own export writes the
     * clock as is, 3 octaves low for those two.
     */
    static int snClock(int chipClock, int chipType) {
        return chipType == 8 || chipType == 9 ? chipClock * 8 : chipClock;
    }

    /**
     * the VGM header's noise feedback and shift register width for a furnace SMS chip type: the taps and
     * the feedback mask's width of furnace's (MAME's) sn76496 devices. furnace's own export knows only
     * Sega's and the SN76489's.
     */
    static int[] snNoise(int chipType) {
        return switch (chipType) {
            case 1, 2, 8 -> new int[] {0x0003, 15}; // SN76489, TI+Atari, SN94624
            case 4, 5, 9 -> new int[] {0x000C, 17}; // SN76489A, SN76496, SN76494
            case 6, 7 -> new int[] {0x0022, 16}; // NCR 8496, Tandy PSSJ
            default -> new int[] {0x0009, 16}; // Sega, Game Gear
        };
    }

    private void streamSetup(int chipType, int port, int reg, int bank, int freq) {
        w.writeC(0x90);
        w.writeC(streamID);
        w.writeC(chipType);
        w.writeC(port);
        w.writeC(reg);
        w.writeC(0x91);
        w.writeC(streamID);
        w.writeC(bank);
        w.writeC(1);
        w.writeC(0);
        w.writeC(0x92);
        w.writeC(streamID);
        w.writeI(freq);
        streamID++;
    }

    /** loops streamed samples, @return the time left */
    private int runStreams(int runTime, long[] wtAccum) {
        for (int i = 0; i < streamID; i++) {
            if (loopSample[i] >= 0) {
                loopTimer[i] -= (loopFreq[i] / 44100.0) * runTime;
            }
        }
        boolean haveNegatives = false;
        for (int i = 0; i < streamID; i++) {
            if (loopSample[i] >= 0 && loopTimer[i] < 0) haveNegatives = true;
        }
        while (haveNegatives) {
            int nextToTouch = -1;
            for (int i = 0; i < streamID; i++) {
                if (loopSample[i] >= 0 && loopTimer[i] < 0) {
                    if (nextToTouch >= 0) {
                        if (loopTimer[nextToTouch] > loopTimer[i]) nextToTouch = i;
                    } else {
                        nextToTouch = i;
                    }
                }
            }
            if (nextToTouch >= 0) {
                double waitTime = runTime + (loopTimer[nextToTouch] * (44100.0 / Math.max(1, loopFreq[nextToTouch])));
                if (waitTime > 0) {
                    w.writeC(0x61);
                    w.writeS((int) waitTime);
                    // C's int -= double: the difference is truncated, not the wait
                    runTime = (int) (runTime - waitTime);
                    wtAccum[0] = (int) (wtAccum[0] + waitTime);
                }
                if (loopSample[nextToTouch] < song.sample.size()) {
                    DivSample sample = song.sample.get(loopSample[nextToTouch]);
                    if (sample.getLoopStartPosition(DEPTH_8BIT) < sample.getLoopEndPosition(DEPTH_8BIT)) {
                        w.writeC(0x93);
                        w.writeC(nextToTouch);
                        w.writeI(sampleOff8[loopSample[nextToTouch]] + sample.getLoopStartPosition(DEPTH_8BIT));
                        w.writeC(0x81);
                        w.writeI(sample.getLoopEndPosition(DEPTH_8BIT) - sample.getLoopStartPosition(DEPTH_8BIT));
                    }
                }
                loopSample[nextToTouch] = -1;
            } else {
                haveNegatives = false;
            }
        }
        return runTime;
    }

    /** starts a stream on a sample, the common part of furnace's play/freq/pos stream commands */
    private void startStream(int sid, int sampleNo) {
        DivSample sample = song.sample.get(sampleNo);
        int pos = sampleOff8[sampleNo & 0x7fff] + setPos[sid];
        int len = sampleLen8[sampleNo & 0x7fff] - setPos[sid];
        if (len < 0) len = 0;
        boolean loopAtStart = sample.getLoopStartPosition(DEPTH_8BIT) == 0 && sample.isLoopable();
        if (setPos[sid] != 0) {
            if (len <= 0) {
                w.writeC(0x94);
                w.writeC(sid);
            } else {
                w.writeC(0x93);
                w.writeC(sid);
                w.writeI(pos);
                w.writeC(1 | (loopAtStart ? 0x80 : 0) | (sampleDir[sid] ? 0x10 : 0));
                w.writeI(len);
            }
        } else {
            w.writeC(0x95);
            w.writeC(sid);
            w.writeS(sampleNo);
            w.writeC((loopAtStart ? 1 : 0) | (sampleDir[sid] ? 0x10 : 0));
        }
        if (sample.isLoopable() && !sampleDir[sid]) {
            loopTimer[sid] = len;
            loopSample[sid] = sampleNo;
        }
    }

    private void performVGMWrite(DivSystem sys, int addr, int val, int streamOff, boolean isSecond, int bankOffset) {
        int baseAddr1 = isSecond ? 0xa0 : 0x50;
        int baseAddr2 = isSecond ? 0x80 : 0;
        int baseAddr2S = isSecond ? 0x8000 : 0;
        int smsAddr = isSecond ? 0x30 : 0x50;
        int ggAddr = isSecond ? 0x3f : 0x4f;
        int rf5c68Addr = isSecond ? 0xb1 : 0xb0;

        if (addr == 0xffff0004) { // switch sample bank
            if (sys == DivSystem.NES) {
                DivDispatch ne = writeNES[isSecond ? 1 : 0];
                int howMuch = ne.getSampleMemUsage(0);
                if ((val << 14) < howMuch) {
                    howMuch -= val << 14;
                    if (howMuch > 16384) howMuch = 16384;
                    w.writeC(0x67);
                    w.writeC(0x66);
                    w.writeC(0xc2);
                    w.writeI((isSecond ? 0x80000000 : 0) | (howMuch + 2));
                    w.writeS(0xc000);
                    writePadded(ne.getSampleMem(0), val << 14, howMuch);
                }
            }
        }
        if (Integer.compareUnsigned(addr, 0xffff0000) >= 0) { // furnace stream command
            int sid = (streamOff + ((addr & 0xff00) >> 8)) & 0xff;
            switch (addr & 0xff) {
                case 0: // play sample
                    sampleStoppable[sid] = true;
                    if (val >= 0 && val < song.sample.size()) {
                        if (playingSample[sid] != val) {
                            pendingFreq[sid] = val;
                        } else {
                            startStream(sid, val);
                            playingSample[sid] = val;
                            setPos[sid] = 0;
                        }
                    }
                    break;
                case 1: { // set sample freq
                    sampleStoppable[sid] = true;
                    int realFreq = Math.clamp(val, 0, 44100);
                    w.writeC(0x92);
                    w.writeC(sid);
                    w.writeI(realFreq);
                    loopFreq[sid] = realFreq;
                    if (pendingFreq[sid] != -1) {
                        startStream(sid, pendingFreq[sid]);
                        playingSample[sid] = pendingFreq[sid];
                        pendingFreq[sid] = -1;
                        setPos[sid] = 0;
                    }
                    break;
                }
                case 2: // stop sample
                    if (sampleStoppable[sid]) {
                        w.writeC(0x94);
                        w.writeC(sid);
                        loopSample[sid] = -1;
                        playingSample[sid] = -1;
                        pendingFreq[sid] = -1;
                        sampleStoppable[sid] = false;
                    }
                    break;
                case 3: // set sample direction
                    sampleDir[sid] = val != 0;
                    break;
                case 5: // set sample pos
                    setPos[sid] = val;
                    if (playingSample[sid] != -1 && pendingFreq[sid] == -1) {
                        startStream(sid, playingSample[sid]);
                    }
                    break;
            }
            return;
        }

        switch (sys) {
            case YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT, YM2612_CSM:
                switch (addr >> 8) {
                    case 0 -> w3(2 | baseAddr1, addr, val);
                    case 1 -> w3(3 | baseAddr1, addr, val);
                    case 2 -> {
                        w.writeC(smsAddr);
                        w.writeC(val);
                    }
                }
                break;
            case SMS:
                w.writeC(addr == 1 ? ggAddr : smsAddr);
                w.writeC(val);
                break;
            case T6W28:
                w.writeC(addr != 0 ? 0x30 : 0x50);
                w.writeC(val);
                break;
            case GB:
                w.writeC(0xb3);
                w.writeC(baseAddr2 | ((addr - 16) & 0xff));
                w.writeC(val);
                break;
            case PCE:
                w.writeC(0xb9);
                w.writeC(baseAddr2 | (addr & 0xff));
                w.writeC(val);
                break;
            case NES:
                w.writeC(0xb4);
                w.writeC(baseAddr2 | (addr & 0xff));
                w.writeC(val);
                break;
            case FDS:
                w.writeC(0xb4);
                if ((addr & 0xff) == 0x23) {
                    w.writeC(baseAddr2 | 0x3f);
                } else if ((addr & 0xff) >= 0x80) {
                    w.writeC(baseAddr2 | (0x20 + (addr & 0x7f)));
                } else {
                    w.writeC(baseAddr2 | (addr & 0xff));
                }
                w.writeC(val);
                break;
            case YM2151:
                w3(4 | baseAddr1, addr, val);
                break;
            case OPZ:
                // the VGM carries the OPZ as an OPM. its extra registers share OPM addresses, told apart by a bit
                // of the data (0x40-0x5f bit 7: waveform/fine, 0xc0-0xdf bit 5: EG shift/reverb), and an OPM takes
                // them as its own: MUL 0 drops a note an octave, so drop them here (furnace writes them as-is)
                if (isOpzOnly(addr & 0xff, val)) break;
                opzPan[isSecond ? 1 : 0].write(addr & 0xff, val, (a, v) -> w3(4 | baseAddr1, a, v));
                break;
            case SEGAPCM:
                w.writeC(0xc0);
                w.writeS(baseAddr2S | (addr & 0xffff));
                w.writeC(val);
                break;
            case X1_010:
                w.writeC(0xc8);
                w.writeS_BE(baseAddr2S | (addr & 0x1fff));
                w.writeC(val);
                break;
            case YM2610_FULL, YM2610B, YM2610_FULL_EXT, YM2610B_EXT, YM2610_CSM, YM2610B_CSM:
                switch (addr >> 8) {
                    case 0 -> w3(8 | baseAddr1, addr, val);
                    case 1 -> w3(9 | baseAddr1, addr, val);
                }
                break;
            case YM2203, YM2203_EXT, YM2203_CSM:
                w3(5 | baseAddr1, addr, val);
                break;
            case YM2608, YM2608_EXT, YM2608_CSM:
                switch (addr >> 8) {
                    case 0 -> w3(6 | baseAddr1, addr, val);
                    case 1 -> w3(7 | baseAddr1, addr, val);
                }
                break;
            case OPLL, OPLL_DRUMS, VRC7:
                w3(1 | baseAddr1, addr, val);
                break;
            case AY8910, AY8930:
                w.writeC(0xa0);
                w.writeC(baseAddr2 | (addr & 0xff));
                w.writeC(val);
                break;
            case SAA1099:
                w.writeC(0xbd);
                w.writeC(baseAddr2 | (addr & 0xff));
                w.writeC(val);
                break;
            case POKEY:
                w.writeC(0xbb);
                w.writeC(baseAddr2 | (addr & 0x0f));
                w.writeC(val & 0xff);
                break;
            case QSOUND:
                w.writeC(0xc4);
                w.writeC((val >> 8) & 0xff);
                w.writeC(val & 0xff);
                w.writeC(addr & 0xff);
                break;
            case SWAN:
                if ((addr & 0x7f) < 0x40) {
                    w.writeC(0xbc);
                    w.writeC(baseAddr2 | (addr & 0x3f));
                    w.writeC(val & 0xff);
                } else {
                    w.writeC(0xc6);
                    w.writeS_BE(baseAddr2S | (addr & 0x3f));
                    w.writeC(val & 0xff);
                }
                break;
            case ES5506:
                w.writeC(0xbe);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val & 0xff);
                break;
            case SNES:
                if (addr >= mdplayer.lib.fur.platform.PlatformSNES.RAM) {
                    extRamByte(VgmExt.SNES, isSecond, addr & 0xffff, val);
                    break;
                }
                flushExtRam();
                w.writeC(VgmExt.CMD);
                w.writeC((isSecond ? 0x80 : 0) | VgmExt.SNES);
                w.writeS_BE(addr & 0xffff); // the delay after it, the register
                w.writeC(val & 0xff);
                break;
            case AMIGA:
                if ((addr & mdplayer.lib.fur.platform.PlatformAmiga.RAM) != 0) {
                    extRamByte(VgmExt.AMIGA, isSecond, addr & (VgmExt.AMIGA_RAM_SIZE - 1), val);
                    break;
                }
                flushExtRam();
                // a 16 bit register: the high byte to the odd address, then the low byte to the even one
                w.writeC(VgmExt.CMD);
                w.writeC((isSecond ? 0x80 : 0) | VgmExt.AMIGA);
                w.writeS_BE((addr & 0xfffe) | 1);
                w.writeC((val >> 8) & 0xff);
                w.writeC(VgmExt.CMD);
                w.writeC((isSecond ? 0x80 : 0) | VgmExt.AMIGA);
                w.writeS_BE(addr & 0xfffe);
                w.writeC(val & 0xff);
                break;
            case VRC6, N163, MMC5, C64_6581, C64_8580, ESFM, VERA, SOUND_UNIT:
                w.writeC(VgmExt.CMD);
                w.writeC((isSecond ? 0x80 : 0) | extTypeOf(sys));
                w.writeS_BE(addr & 0xffff);
                w.writeC(val & 0xff);
                break;
            case BUBSYS_WSG: {
                int id = isSecond ? 0x80 : 0;
                if (addr >= mdplayer.lib.fur.platform.PlatformBubSysWSG.WAVE_BASE) {
                    // a channel's wave: its prom bank, sent once the 32 steps are in
                    int ch = ((addr - mdplayer.lib.fur.platform.PlatformBubSysWSG.WAVE_BASE) >> 5) & 1;
                    int step = (addr - mdplayer.lib.fur.platform.PlatformBubSysWSG.WAVE_BASE) & 31;
                    k005289Wave[ch][step] = (byte) (val & 0x0f);
                    if (step == 31) {
                        w.writeC(0x67);
                        w.writeC(0x66);
                        w.writeC(0xc3);
                        w.writeI((isSecond ? 0x80000000 : 0) | (32 + 2));
                        w.writeS(ch << 8);
                        for (int i = 0; i < 32; i++) w.writeC(k005289Wave[ch][i]);
                    }
                } else if (addr < 2) {
                    // the period: latch it (LD), then load it (TG)
                    w.writeC(0x42);
                    w.writeC(id | ((2 + addr) << 4) | ((val >> 8) & 0x0f));
                    w.writeC(val & 0xff);
                    w.writeC(0x42);
                    w.writeC(id | ((4 + addr) << 4));
                    w.writeC(0);
                } else if (addr < 4) {
                    // wave << 5 | volume: furnace's wave index is not a prom bank, a channel plays bank 0 of its own
                    w.writeC(0x42);
                    w.writeC(id | ((addr - 2) << 4));
                    w.writeC(val & 0x0f);
                }
                break;
            }
            case MSM5232:
                w.writeC(0x43);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val & 0xff);
                break;
            case VBOY:
                w.writeC(0xc7);
                w.writeS_BE(baseAddr2S | (addr >> 2));
                w.writeC(val & 0xff);
                break;
            case OPL, OPL_DRUMS:
                w3(0x0b | baseAddr1, addr, val);
                break;
            case Y8950, Y8950_DRUMS:
                w3(0x0c | baseAddr1, addr, val);
                break;
            case OPL2, OPL2_DRUMS:
                w3(0x0a | baseAddr1, addr, val);
                break;
            case OPL3, OPL3_DRUMS, YMU759:
                switch (addr >> 8) {
                    case 0 -> w3(0x0e | baseAddr1, addr, val);
                    case 1 -> w3(0x0f | baseAddr1, addr, val);
                }
                break;
            case SCC:
                if (addr < 0x80) scc(baseAddr2, 0, addr, val);
                else if (addr < 0x8a) scc(baseAddr2, 1, addr - 0x80, val);
                else if (addr < 0x8f) scc(baseAddr2, 2, addr - 0x8a, val);
                else if (addr < 0x90) scc(baseAddr2, 3, addr - 0x8f, val);
                else if (addr >= 0xe0) scc(baseAddr2, 5, addr - 0xe0, val);
                break;
            case SCC_PLUS:
                if (addr < 0x80) scc(baseAddr2, 0, addr, val);
                else if (addr < 0xa0) {
                    w.writeC(0xd2);
                    w.writeC(baseAddr2 | 4);
                    w.writeC(addr);
                    w.writeC(val & 0xff);
                } else if (addr < 0xaa) scc(baseAddr2, 1, addr - 0xa0, val);
                else if (addr < 0xaf) scc(baseAddr2, 2, addr - 0xaa, val);
                else if (addr < 0xb0) scc(baseAddr2, 3, addr - 0xaf, val);
                else if (addr >= 0xe0) scc(baseAddr2, 5, addr - 0xe0, val);
                break;
            case YMZ280B:
                w3(0x0d | baseAddr1, addr, val);
                break;
            case RF5C68:
                w3(rf5c68Addr, addr, val);
                break;
            case MSM6258:
                w.writeC(0xb7);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val);
                break;
            case MSM6295:
                w.writeC(0xb8);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val);
                break;
            case GA20:
                w.writeC(0xbf);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val);
                break;
            case K053260:
                w.writeC(0xba);
                w.writeC(baseAddr2 | (addr & 0x3f));
                w.writeC(val & 0xff);
                break;
            case C140, C219:
                w.writeC(0xd4);
                w.writeS_BE(baseAddr2S | (addr & 0x1ff));
                w.writeC(val & 0xff);
                break;
            case OPL4, OPL4_DRUMS:
                w.writeC(0xd0);
                w.writeC(((addr >> 8) & 0x7f) | baseAddr2);
                w.writeC(addr & 0xff);
                w.writeC(val);
                break;
            case MULTIPCM:
                w.writeC(0xb5);
                w.writeC(baseAddr2 | (addr & 0x7f));
                w.writeC(val);
                break;
            default:
                break;
        }
    }

    private void w3(int cmd, int addr, int val) {
        w.writeC(cmd);
        w.writeC(addr & 0xff);
        w.writeC(val);
    }

    private void scc(int baseAddr2, int port, int reg, int val) {
        w.writeC(0xd2);
        w.writeC(baseAddr2 | port);
        w.writeC(reg & 0x7f);
        w.writeC(val & 0xff);
    }

    /** per VGM OPM that carries an OPZ, its panning */
    private final OpzPan[] opzPan = {new OpzPan(), new OpzPan()};

    /**
     * an OPZ's register write to an OPM's, its panning made the OPM's. the OPZ turns a channel's output on
     * by $20 bit 7 and to both sides by $30 bit 0 (ymfm: left = $30.0 | !$20.7, right = $20.7 | $30.0); an
     * OPM has $20 bit 6 left and bit 7 right, and no use for $30's low bits. alone, furnace's $20 writes
     * (bit 7 only) leave the OPM's left silent.
     */
    static final class OpzPan {
        private final int[] r20 = new int[8], r30 = new int[8];
        private final boolean[] has20 = new boolean[8];

        void write(int addr, int val, java.util.function.BiConsumer<Integer, Integer> out) {
            if (addr >= 0x20 && addr < 0x28) {
                int ch = addr & 7;
                r20[ch] = val;
                has20[ch] = true;
                out.accept(addr, opm20(ch));
            } else if (addr >= 0x30 && addr < 0x38) {
                int ch = addr & 7;
                out.accept(addr, val);
                if (((r30[ch] ^ val) & 1) != 0 && has20[ch]) {
                    r30[ch] = val;
                    out.accept(0x20 + ch, opm20(ch));
                }
                r30[ch] = val;
            } else {
                out.accept(addr, val);
            }
        }

        private int opm20(int ch) {
            boolean both = (r30[ch] & 1) != 0, on = (r20[ch] & 0x80) != 0;
            boolean l = both || !on, r = on || both;
            return (r20[ch] & 0x3f) | (l ? 0x40 : 0) | (r ? 0x80 : 0);
        }
    }

    /** whether an OPZ register write has no OPM register to go to */
    static boolean isOpzOnly(int addr, int val) {
        if (addr < 0x20) {
            return switch (addr) {
                case 0x01, 0x08, 0x0f, 0x10, 0x11, 0x12, 0x14, 0x18, 0x19, 0x1b -> false;
                default -> true;
            };
        }
        if (addr >= 0x40 && addr < 0x60) return (val & 0x80) != 0;
        if (addr >= 0xc0 && addr < 0xe0) return (val & 0x20) != 0;
        return false;
    }
}
