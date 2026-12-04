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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import static java.lang.System.getLogger;
import static mdplayer.lib.fur.DivSystem.*;


/**
 * Reads a .fur module (port of DivEngine::loadFur in fileOps/fur.cpp).
 */
public final class FurLoader {

    private static final Logger logger = getLogger(FurLoader.class.getName());

    /** the newest file version the port knows */
    public static final int ENGINE_VERSION = 260;

    public static final String MAGIC = "-Furnace module-";

    private static final int ELEMENT_END = 0, ELEMENT_SUBSONG = 1, ELEMENT_CHIP_FLAGS = 2, ELEMENT_ASSET_DIR = 3,
            ELEMENT_INSTRUMENT = 4, ELEMENT_WAVETABLE = 5, ELEMENT_SAMPLE = 6, ELEMENT_PATTERN = 7,
            ELEMENT_COMPAT_FLAGS = 8, ELEMENT_COMMENTS = 9, ELEMENT_GROOVE = 10, ELEMENT_MAX = 11;

    private FurLoader() {}

    /** thrown on a broken file */
    public static class FurException extends IOException {
        public FurException(String message) {
            super(message);
        }

        public FurException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** inflates a zlib compressed module, returns the input when it is not compressed */
    public static byte[] decompress(byte[] file) throws FurException {
        if (file.length < 2 || (file[0] & 0xff) != 0x78) return file;
        Inflater inflater = new Inflater();
        inflater.setInput(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream(file.length * 4);
        byte[] buf = new byte[65536];
        try {
            while (!inflater.finished()) {
                int n = inflater.inflate(buf);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break;
                out.write(buf, 0, n);
            }
        } catch (DataFormatException e) {
            throw new FurException("zlib error", e);
        } finally {
            inflater.end();
        }
        return out.toByteArray();
    }

    public static boolean isFur(byte[] file) {
        return file.length >= 16 && new String(file, 0, 16, StandardCharsets.ISO_8859_1).equals(MAGIC);
    }

    /**
     * whether {@code file} is a module, compressed or not ({@link #isFur} sees only an uncompressed
     * one, most modules furnace saves are zlib streams)
     */
    public static boolean isModule(byte[] file) {
        if (file == null) return false;
        if (isFur(file)) return true;
        if (file.length < 2 || (file[0] & 0xff) != 0x78 || (((file[0] & 0xff) << 8) | (file[1] & 0xff)) % 31 != 0) return false;
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(file);
            byte[] head = new byte[MAGIC.length()];
            int n = 0;
            while (n < head.length && !inflater.finished() && !inflater.needsInput()) {
                n += inflater.inflate(head, n, head.length - n);
            }
            return n == head.length && isFur(head);
        } catch (java.util.zip.DataFormatException e) {
            return false;
        } finally {
            inflater.end();
        }
    }

    /** loads a (possibly compressed) .fur module */
    public static DivSong load(byte[] file) throws FurException {
        byte[] data = decompress(file);
        if (!isFur(data)) throw new FurException("not a furnace module");
        try {
            return loadFur(data);
        } catch (UncheckedIOException e) {
            throw new FurException("incomplete file", e);
        }
    }

    private static List<Integer> readPtrs(SafeReader reader) {
        int n = reader.readI();
        List<Integer> l = new ArrayList<>(Math.max(0, Math.min(n, 65536)));
        for (int i = 0; i < n; i++) l.add(reader.readI());
        return l;
    }

    private static int readUnique(SafeReader reader) throws FurException {
        int n = reader.readI();
        if (n != 1) throw new FurException("unique element is present more than once!");
        return reader.readI();
    }

    private static void seek(SafeReader reader, int where, String what) throws FurException {
        if (where < 0 || where >= reader.size() || !reader.seek(where)) throw new FurException("couldn't seek to " + what);
    }

    private static DivSong loadFur(byte[] file) throws FurException {
        List<Integer> insPtr = new ArrayList<>();
        List<Integer> wavePtr = new ArrayList<>();
        List<Integer> samplePtr = new ArrayList<>();
        List<Integer> subSongPtr = new ArrayList<>();
        List<Integer> sysFlagsPtr = new ArrayList<>();
        List<Integer> groovePtr = new ArrayList<>();
        List<Integer> patPtr = new ArrayList<>();
        int compatFlagPtr = 0;
        int commentPtr = 0;
        int tchans = 0;
        SafeReader reader = new SafeReader(file);

        DivSong ds = new DivSong();
        DivSubSong subSong = ds.subsong.get(0);
        DivCompatFlags cf = ds.compatFlags;

        // HEADER
        reader.seek(16);
        ds.version = reader.readUS();
        logger.log(Level.DEBUG, "module version " + ds.version);
        if (ds.version > ENGINE_VERSION) {
            logger.log(Level.WARNING, "this module was created with a more recent version of Furnace! " + ds.version);
        }

        applyVersionCompatFlags(ds);

        reader.readS(); // reserved
        int infoSeek = reader.readI();

        seek(reader, infoSeek, "info header");

        if (ds.version >= 240) {
            if (!reader.readMagic().equals("INF2")) throw new FurException("invalid info header! (new)");
            reader.readI();

            ds.subsong.clear();
            subSong = null;

            ds.name = reader.readString();
            ds.author = reader.readString();
            ds.systemName = reader.readString();
            ds.category = reader.readString();
            ds.nameJ = reader.readString();
            ds.authorJ = reader.readString();
            ds.systemNameJ = reader.readString();
            ds.categoryJ = reader.readString();

            ds.tuning = reader.readF();
            ds.autoSystem = reader.readC() != 0;

            ds.masterVol = reader.readF();
            ds.chans = reader.readUS();
            ds.systemLen = reader.readUS();

            if (ds.systemLen < 1) throw new FurException("zero chips!");
            if (ds.systemLen > DivSong.MAX_CHIPS) throw new FurException("too many chips!");

            for (int i = 0; i < DivSong.MAX_CHIPS; i++) ds.system[i] = NULL;

            for (int i = 0; i < ds.systemLen; i++) {
                int sysID = reader.readUS();
                if (sysID == 0) throw new FurException("unrecognized system ID " + sysID);
                ds.system[i] = DivSysDef.systemFromFileFur(sysID);
                if (ds.system[i] == NULL) throw new FurException(String.format("unrecognized system ID %04x!", sysID));
                DivSysDef sysDef = DivSysDef.get(ds.system[i]);
                if (sysDef == null) throw new FurException(String.format("no definition for system ID %04x!", sysID));
                if (sysDef.isCompound) throw new FurException(String.format("system ID %04x is compound!", sysID));

                ds.systemChans[i] = reader.readUS();
                tchans += ds.systemChans[i];
                if (ds.systemChans[i] < 1) throw new FurException("invalid channel count for chip!");

                ds.systemVol[i] = reader.readF();
                ds.systemPan[i] = reader.readF();
                ds.systemPanFR[i] = reader.readF();
            }

            if (ds.chans != tchans) throw new FurException("chip channel counts and total channels do not match!");
            if (tchans > DivSong.MAX_CHANS) throw new FurException("too many channels!");

            int conns = reader.readI();
            for (int i = 0; i < conns; i++) ds.patchbay.add(reader.readI());
            ds.patchbayAuto = reader.readC() != 0;

            boolean[] seen = new boolean[ELEMENT_MAX];
            boolean hasElement = true;
            while (hasElement) {
                int elementType = reader.readUC();
                if (elementType < ELEMENT_MAX) {
                    if (seen[elementType]) throw new FurException("duplicate element type!");
                    seen[elementType] = true;
                }
                switch (elementType) {
                    case ELEMENT_SUBSONG -> subSongPtr.addAll(readPtrs(reader));
                    case ELEMENT_CHIP_FLAGS -> {
                        sysFlagsPtr.addAll(readPtrs(reader));
                        if (sysFlagsPtr.size() != ds.systemLen) throw new FurException("more chip flag pointers than there should be!");
                    }
                    case ELEMENT_ASSET_DIR -> readPtrs(reader); // not needed for playback
                    case ELEMENT_INSTRUMENT -> {
                        insPtr.addAll(readPtrs(reader));
                        if (insPtr.size() > 256) throw new FurException("invalid instrument count!");
                    }
                    case ELEMENT_WAVETABLE -> {
                        wavePtr.addAll(readPtrs(reader));
                        if (wavePtr.size() > 32768) throw new FurException("invalid wavetable count!");
                    }
                    case ELEMENT_SAMPLE -> {
                        samplePtr.addAll(readPtrs(reader));
                        if (samplePtr.size() > 32768) throw new FurException("invalid sample count!");
                    }
                    case ELEMENT_PATTERN -> patPtr.addAll(readPtrs(reader));
                    case ELEMENT_COMPAT_FLAGS -> compatFlagPtr = readUnique(reader);
                    case ELEMENT_COMMENTS -> commentPtr = readUnique(reader);
                    case ELEMENT_GROOVE -> groovePtr.addAll(readPtrs(reader));
                    case ELEMENT_END -> hasElement = false;
                    default -> readPtrs(reader);
                }
            }

            if (subSongPtr.isEmpty()) throw new FurException("song is empty!");
        } else {
            tchans = readOldInfo(reader, ds, subSong, insPtr, wavePtr, samplePtr, patPtr, subSongPtr, sysFlagsPtr);
        }

        // compatibility flags
        if (compatFlagPtr != 0) {
            seek(reader, compatFlagPtr, "compat flags");
            if (!cf.readData(reader)) throw new FurException("invalid compat flag header!");
        }

        // song comments
        if (commentPtr != 0) {
            seek(reader, commentPtr, "song comments");
            if (!reader.readMagic().equals("CMNT")) throw new FurException("invalid comment header!");
            reader.readI();
            ds.notes = reader.readString();
        }

        // grooves
        for (int i = 0; i < groovePtr.size(); i++) {
            if (groovePtr.get(i) == 0) continue;
            seek(reader, groovePtr.get(i), "groove " + i);
            DivGroovePattern groove = new DivGroovePattern();
            if (!groove.readData(reader)) throw new FurException("invalid groove data!");
            ds.grooves.add(groove);
        }

        // system flags
        if (ds.version >= 119) {
            for (int i = 0; i < sysFlagsPtr.size(); i++) {
                if (sysFlagsPtr.get(i) == 0) continue;
                seek(reader, sysFlagsPtr.get(i), "chip " + (i + 1) + " flags");
                if (!reader.readMagic().equals("FLAG")) throw new FurException("invalid flag header!");
                reader.readI();
                ds.systemFlags[i].loadFromMemory(reader.readString());
            }
        } else {
            for (int i = 0; i < ds.systemLen; i++) {
                OldFlags.convert(sysFlagsPtr.get(i), ds.systemFlags[i], ds.system[i]);
            }
        }

        // subsongs
        if (ds.version >= 95) {
            for (int i = 0; i < subSongPtr.size(); i++) {
                subSong = new DivSubSong();
                ds.subsong.add(subSong);
                seek(reader, subSongPtr.get(i), "subsong " + (i + 1));
                if (!subSong.readData(reader, ds.version, ds.chans)) throw new FurException("invalid subsong data!");
            }
        }

        // instruments
        for (int i = 0; i < insPtr.size(); i++) {
            DivInstrument ins = new DivInstrument();
            seek(reader, insPtr.get(i), "instrument " + i);
            if (!ins.readInsData(reader, ds.version, ds)) throw new FurException("invalid instrument header/data!");
            ds.ins.add(ins);
        }

        // wavetables
        for (int i = 0; i < wavePtr.size(); i++) {
            DivWavetable wave = new DivWavetable();
            seek(reader, wavePtr.get(i), "wavetable " + i);
            if (!wave.readWaveData(reader, ds.version)) throw new FurException("invalid wavetable header/data!");
            ds.wave.add(wave);
        }

        // samples
        for (int i = 0; i < samplePtr.size(); i++) {
            DivSample sample = new DivSample();
            seek(reader, samplePtr.get(i), "sample " + i);
            if (!sample.readSampleData(reader, ds.version)) throw new FurException("invalid sample header/data!");
            ds.sample.add(sample);
        }

        // patterns
        for (int p : patPtr) {
            readPattern(reader, ds, p, tchans);
        }

        postLoad(ds);

        ds.recalcChans();
        return ds;
    }

    private static void readPattern(SafeReader reader, DivSong ds, int ptr, int tchans) throws FurException {
        boolean isNewFormat = false;
        seek(reader, ptr, String.format("pattern in %x", ptr));
        String magic = reader.readMagic();
        if (!magic.equals("PATR")) {
            if (!magic.equals("PATN") || ds.version < 157) throw new FurException(String.format("%x: invalid pattern header!", ptr));
            isNewFormat = true;
        }
        reader.readI();

        int subs, chan, index;
        if (isNewFormat) {
            subs = reader.readUC();
            chan = reader.readUC();
            index = reader.readS();
        } else {
            chan = reader.readS();
            index = reader.readS();
            subs = 0;
            if (ds.version >= 95) {
                subs = reader.readS();
            } else {
                reader.readS();
            }
            reader.readS();
        }
        if (chan < 0 || chan >= tchans) throw new FurException("pattern channel out of range!");
        if (index < 0 || index > DivSong.MAX_PATTERNS - 1) throw new FurException("pattern index out of range!");
        if (subs < 0 || subs >= ds.subsong.size()) throw new FurException("pattern subsong out of range!");

        DivSubSong ss = ds.subsong.get(subs);
        DivPattern pat = ss.pat[chan].getPattern(index, true);

        if (isNewFormat) {
            pat.name = reader.readString();
            for (int j = 0; j < ss.patLen; j++) {
                int mask = reader.readUC();
                int effectMask = 0;

                if (mask == 0xff) break;
                if ((mask & 128) != 0) {
                    j += (mask & 127) + 1;
                    continue;
                }

                if ((mask & 32) != 0) effectMask |= reader.readUC();
                if ((mask & 64) != 0) effectMask |= reader.readUC() << 8;
                if ((mask & 8) != 0) effectMask |= 1;
                if ((mask & 16) != 0) effectMask |= 2;

                short[] row = pat.newData[j];
                if ((mask & 1) != 0) {
                    int note = reader.readUC();
                    if (note == 180) {
                        row[0] = DivSong.NOTE_OFF;
                    } else if (note == 181) {
                        row[0] = DivSong.NOTE_REL;
                    } else if (note == 182) {
                        row[0] = DivSong.MACRO_REL;
                    } else if (note == 183) {
                        row[0] = DivSong.NOTE_RAW;
                        for (int r = 0; r < 4; r++) row[DivSong.PAT_RAW0 + r] = (short) reader.readUC();
                    } else if (note < 180) {
                        row[DivPattern.COL_NOTE] = (short) note;
                    } else {
                        row[0] = -1;
                    }
                }
                if ((mask & 2) != 0) row[DivPattern.COL_INS] = (short) reader.readUC();
                if ((mask & 4) != 0) row[DivPattern.COL_VOL] = (short) reader.readUC();
                for (int k = 0; k < 16; k++) {
                    if ((effectMask & (1 << k)) != 0) row[DivPattern.fx(0) + k] = (short) reader.readUC();
                }
            }
        } else {
            for (int j = 0; j < ss.patLen; j++) {
                short[] row = pat.newData[j];
                int note = (short) reader.readS();
                int octave = (short) reader.readS();
                if (note == 0 && octave != 0) {
                    note = 12;
                    octave--;
                }
                row[DivPattern.COL_NOTE] = (short) DivSong.splitNoteToNote(note, octave);
                row[DivPattern.COL_INS] = (short) reader.readS();
                row[DivPattern.COL_VOL] = (short) reader.readS();
                for (int k = 0; k < ss.pat[chan].effectCols; k++) {
                    row[DivPattern.fx(k)] = (short) reader.readS();
                    row[DivPattern.fxVal(k)] = (short) reader.readS();
                }
            }
            if (ds.version >= 51) pat.name = reader.readString();
        }
    }

    /** the old "INFO" header, returns the channel count */
    private static int readOldInfo(SafeReader reader, DivSong ds, DivSubSong subSong,
                                   List<Integer> insPtr, List<Integer> wavePtr, List<Integer> samplePtr,
                                   List<Integer> patPtr, List<Integer> subSongPtr, List<Integer> sysFlagsPtr) throws FurException {
        DivCompatFlags cf = ds.compatFlags;
        int tchans = 0;
        if (!reader.readMagic().equals("INFO")) throw new FurException("invalid info header! (old)");
        reader.readI();

        int oldTimeBase = reader.readUC();
        subSong.speeds.len = 2;
        subSong.speeds.val[0] = reader.readUC();
        subSong.speeds.val[1] = reader.readUC();
        subSong.arpLen = reader.readUC();
        if (ds.version < 255) subSong.arpLen = 1;
        subSong.hz = reader.readF();

        subSong.patLen = reader.readS();
        subSong.ordersLen = reader.readS();

        subSong.hilightA = reader.readUC();
        subSong.hilightB = reader.readUC();

        int insLen = reader.readUS();
        int waveLen = reader.readUS();
        int sampleLen = reader.readUS();
        int numberOfPats = reader.readI();

        if (subSong.patLen < 0 || subSong.patLen > DivSong.MAX_ROWS) throw new FurException("invalid pattern length!");
        if (subSong.ordersLen < 0 || subSong.ordersLen > DivSong.MAX_PATTERNS) throw new FurException("invalid song length!");
        if (insLen > 256) throw new FurException("invalid instrument count!");
        if (waveLen > 32768) throw new FurException("invalid wavetable count!");
        if (sampleLen > 32768) throw new FurException("invalid sample count!");
        if (numberOfPats < 0) throw new FurException("invalid pattern count!");

        ds.systemLen = 0;
        for (int i = 0; i < DivSong.MAX_CHIPS; i++) {
            int sysID = reader.readUC();
            ds.system[i] = DivSysDef.systemFromFileFur(sysID);
            ds.systemChans[i] = DivSysDef.getChannelCount(ds.system[i]);
            if (sysID != 0 && ds.system[i] == NULL) throw new FurException(String.format("unrecognized system ID %02x!", sysID));
            if (ds.system[i] != NULL) ds.systemLen = i + 1;
        }
        for (int i = 0; i < ds.systemLen; i++) tchans += ds.systemChans[i];
        if (tchans > DivSong.MAX_CHANS) throw new FurException("too many channels!");
        if (ds.systemLen < 1) throw new FurException("zero chips!");

        for (int i = 0; i < DivSong.MAX_CHIPS; i++) {
            ds.systemVol[i] = reader.readC() / 64.0f;
            if (ds.version < 59 && ds.system[i] == NES) ds.systemVol[i] /= 4;
        }
        for (int i = 0; i < DivSong.MAX_CHIPS; i++) {
            ds.systemPan[i] = reader.readC() / 127.0f;
        }
        for (int i = 0; i < DivSong.MAX_CHIPS; i++) sysFlagsPtr.add(reader.readI());

        // handle compound systems
        for (int i = 0; i < DivSong.MAX_CHIPS; i++) {
            if (ds.system[i] == GENESIS || ds.system[i] == GENESIS_EXT || ds.system[i] == ARCADE) {
                for (int j = 31; j > i; j--) {
                    ds.system[j] = ds.system[j - 1];
                    ds.systemVol[j] = ds.systemVol[j - 1];
                    ds.systemPan[j] = ds.systemPan[j - 1];
                }
                if (++ds.systemLen > DivSong.MAX_CHIPS) ds.systemLen = DivSong.MAX_CHIPS;

                if (ds.system[i] == GENESIS) {
                    ds.system[i] = YM2612;
                    if (i < 31) {
                        ds.system[i + 1] = SMS;
                        ds.systemVol[i + 1] = ds.systemVol[i] * 0.375f;
                    }
                } else if (ds.system[i] == GENESIS_EXT) {
                    ds.system[i] = YM2612_EXT;
                    if (i < 31) {
                        ds.system[i + 1] = SMS;
                        ds.systemVol[i + 1] = ds.systemVol[i] * 0.375f;
                    }
                } else if (ds.system[i] == ARCADE) {
                    ds.system[i] = YM2151;
                    if (i < 31) ds.system[i + 1] = SEGAPCM_COMPAT;
                }
                i++;
            }
        }

        ds.initDefaultSystemChans();
        ds.chans = tchans;

        for (int i = 0; i < ds.systemLen; i++) {
            if (ds.system[i] == SEGAPCM_COMPAT) {
                ds.system[i] = SEGAPCM;
            } else if (ds.system[i] == YM2610_CRAP) {
                ds.system[i] = YM2610_FULL;
            } else if (ds.system[i] == YM2610_CRAP_EXT) {
                ds.system[i] = YM2610_FULL_EXT;
            }
        }

        ds.name = reader.readString();
        ds.author = reader.readString();

        if (ds.version >= 33) {
            ds.tuning = reader.readF();
        } else {
            reader.readI();
        }

        // compatibility flags
        if (ds.version >= 37) {
            cf.limitSlides = reader.readC() != 0;
            cf.linearPitch = reader.readUC();
            cf.loopModality = reader.readUC();
            int v = ds.version;
            int b;
            b = reader.readC(); if (v >= 43) cf.properNoiseLayout = b != 0;
            b = reader.readC(); if (v >= 43) cf.waveDutyIsVol = b != 0;
            b = reader.readC(); if (v >= 45) cf.resetMacroOnPorta = b != 0;
            b = reader.readC(); if (v >= 45) cf.legacyVolumeSlides = b != 0;
            b = reader.readC(); if (v >= 45) cf.compatibleArpeggio = b != 0;
            b = reader.readC(); if (v >= 45) cf.noteOffResetsSlides = b != 0;
            b = reader.readC(); if (v >= 45) cf.targetResetsSlides = b != 0;
            b = reader.readC(); if (v >= 47) cf.arpNonPorta = b != 0;
            b = reader.readC(); if (v >= 47) cf.algMacroBehavior = b != 0;
            b = reader.readC(); if (v >= 49) cf.brokenShortcutSlides = b != 0;
            b = reader.readC(); if (v >= 50) cf.ignoreDuplicateSlides = b != 0;
            b = reader.readC(); if (v >= 62) cf.stopPortaOnNoteOff = b != 0;
            b = reader.readC(); if (v >= 62) cf.continuousVibrato = b != 0;
            b = reader.readC(); if (v >= 64) cf.brokenDACMode = b != 0;
            b = reader.readC(); if (v >= 65) cf.oneTickCut = b != 0;
            b = reader.readC(); if (v >= 66) cf.newInsTriggersInPorta = b != 0;
            b = reader.readC(); if (v >= 69) cf.arp0Reset = b != 0;
        } else {
            for (int i = 0; i < 20; i++) reader.readC();
        }

        // pointers
        for (int i = 0; i < insLen; i++) insPtr.add(reader.readI());
        for (int i = 0; i < waveLen; i++) wavePtr.add(reader.readI());
        for (int i = 0; i < sampleLen; i++) samplePtr.add(reader.readI());
        for (int i = 0; i < numberOfPats; i++) patPtr.add(reader.readI());

        for (int i = 0; i < tchans; i++) {
            for (int j = 0; j < subSong.ordersLen; j++) subSong.orders[i][j] = reader.readUC();
        }
        for (int i = 0; i < tchans; i++) {
            subSong.pat[i].effectCols = reader.readUC();
            if (subSong.pat[i].effectCols < 1 || subSong.pat[i].effectCols > DivSong.MAX_EFFECTS) {
                throw new FurException("channel " + i + " has too many effect columns! (" + subSong.pat[i].effectCols + ")");
            }
        }

        if (ds.version >= 39) {
            for (int i = 0; i < tchans; i++) {
                int c = reader.readUC();
                subSong.chanShow[i] = ds.version < 189 ? c != 0 : (c & 1) != 0;
            }
            for (int i = 0; i < tchans; i++) reader.readC(); // chanCollapse
            for (int i = 0; i < tchans; i++) subSong.chanName[i] = reader.readString();
            for (int i = 0; i < tchans; i++) subSong.chanShortName[i] = reader.readString();
            ds.notes = reader.readString();
        }

        if (ds.version >= 59) {
            ds.masterVol = reader.readF();
        } else {
            ds.masterVol = 2.0f;
        }

        if (ds.version >= 70) {
            int v = ds.version;
            int b;
            cf.brokenSpeedSel = reader.readC() != 0;
            b = reader.readC(); if (v >= 71) cf.noSlidesOnFirstTick = b != 0;
            b = reader.readC(); if (v >= 71) cf.rowResetsArpPos = b != 0;
            b = reader.readC(); if (v >= 71) cf.ignoreJumpAtEnd = b != 0;
            b = reader.readC(); if (v >= 72) cf.buggyPortaAfterSlide = b != 0;
            b = reader.readC(); if (v >= 72) cf.gbInsAffectsEnvelope = b != 0;
            b = reader.readC(); if (v >= 78) cf.sharedExtStat = b != 0;
            b = reader.readC(); if (v >= 83) cf.ignoreDACModeOutsideIntendedChannel = b != 0;
            b = reader.readC(); if (v >= 83) cf.e1e2AlsoTakePriority = b != 0;
            b = reader.readC(); if (v >= 84) cf.newSegaPCM = b != 0;
            b = reader.readC(); if (v >= 85) cf.fbPortaPause = b != 0;
            b = reader.readC(); if (v >= 86) cf.snDutyReset = b != 0;
            b = reader.readC(); if (v >= 90) cf.pitchMacroIsLinear = b != 0;
            b = reader.readUC(); if (v >= 94) cf.pitchSlideSpeed = b;
            b = reader.readC(); if (v >= 97) cf.oldOctaveBoundary = b != 0;
            b = reader.readC(); if (v >= 98) cf.noOPN2Vol = b != 0;
            b = reader.readC(); if (v >= 99) cf.newVolumeScaling = b != 0;
            b = reader.readC(); if (v >= 99) cf.volMacroLinger = b != 0;
            b = reader.readC(); if (v >= 99) cf.brokenOutVol = b != 0;
            b = reader.readC(); if (v >= 100) cf.e1e2StopOnSameNote = b != 0;
            b = reader.readC(); if (v >= 101) cf.brokenPortaArp = b != 0;
            b = reader.readC(); if (v >= 108) cf.snNoLowPeriods = b != 0;
            b = reader.readUC(); if (v >= 110) cf.delayBehavior = b;
            b = reader.readUC(); if (v >= 113) cf.jumpTreatment = b;
            b = reader.readC(); if (v >= 115) ds.autoSystem = b != 0;
            b = reader.readC(); if (v >= 117) cf.disableSampleMacro = b != 0;
            b = reader.readC(); if (v >= 121) cf.brokenOutVol2 = b != 0;
            b = reader.readC(); if (v >= 130) cf.oldArpStrategy = b != 0;
        }

        if (ds.version >= 96) {
            subSong.virtualTempoN = reader.readS();
            subSong.virtualTempoD = reader.readS();
            if (subSong.virtualTempoN < 1) subSong.virtualTempoN = 1;
            if (subSong.virtualTempoD < 1) subSong.virtualTempoD = 1;
        } else {
            reader.readI();
        }

        // subsongs
        if (ds.version >= 95) {
            subSong.name = reader.readString();
            subSong.notes = reader.readString();
            int numberOfSubSongs = reader.readUC();
            reader.readC();
            reader.readC();
            reader.readC();
            for (int i = 0; i < numberOfSubSongs; i++) subSongPtr.add(reader.readI());
        }

        if (ds.version >= 103) {
            ds.systemName = reader.readString();
            ds.category = reader.readString();
            ds.nameJ = reader.readString();
            ds.authorJ = reader.readString();
            ds.systemNameJ = reader.readString();
            ds.categoryJ = reader.readString();
        } else {
            ds.autoSystem = true;
        }

        if (ds.version >= 135) {
            for (int i = 0; i < ds.systemLen; i++) {
                ds.systemVol[i] = reader.readF();
                ds.systemPan[i] = reader.readF();
                ds.systemPanFR[i] = reader.readF();
            }
            int conns = reader.readI();
            for (int i = 0; i < conns; i++) ds.patchbay.add(reader.readI());
        }

        if (ds.version >= 136) ds.patchbayAuto = reader.readC() != 0;

        if (ds.version >= 138) {
            int v = ds.version;
            int b;
            cf.brokenPortaLegato = reader.readC() != 0;
            b = reader.readC(); if (v >= 155) cf.brokenFMOff = b != 0;
            b = reader.readC(); if (v >= 168) cf.preNoteNoEffect = b != 0;
            b = reader.readC(); if (v >= 183) cf.oldDPCM = b != 0;
            b = reader.readC(); if (v >= 184) cf.resetArpPhaseOnNewNote = b != 0;
            b = reader.readC(); if (v >= 188) cf.ceilVolumeScaling = b != 0;
            b = reader.readC(); if (v >= 191) cf.oldAlwaysSetVolume = b != 0;
            b = reader.readC(); if (v >= 200) cf.oldSampleOffset = b != 0;
        }

        if (ds.version >= 139) {
            subSong.speeds.len = reader.readUC();
            for (int i = 0; i < 16; i++) subSong.speeds.val[i] = reader.readUC();
            subSong.speeds.checkBounds();

            int grooveCount = reader.readUC();
            for (int i = 0; i < grooveCount; i++) {
                DivGroovePattern gp = new DivGroovePattern();
                gp.len = reader.readUC();
                for (int j = 0; j < 16; j++) gp.val[j] = reader.readUC();
                gp.checkBounds();
                ds.grooves.add(gp);
            }
        }

        for (int i = 0; i < 16; i++) subSong.speeds.val[i] = (subSong.speeds.val[i] * (oldTimeBase + 1)) & 0xffff;

        if (ds.version >= 156) {
            // asset directories, not needed for playback
            reader.readI();
            reader.readI();
            reader.readI();
        }
        return tchans;
    }

    private static void applyVersionCompatFlags(DivSong ds) {
        DivCompatFlags cf = ds.compatFlags;
        int v = ds.version;
        if (v < 37) {
            cf.limitSlides = true;
            cf.linearPitch = 1;
            cf.loopModality = 0;
        }
        if (v < 43) {
            cf.properNoiseLayout = false;
            cf.waveDutyIsVol = false;
        }
        if (v < 45) {
            cf.resetMacroOnPorta = true;
            cf.legacyVolumeSlides = true;
            cf.compatibleArpeggio = true;
            cf.noteOffResetsSlides = true;
            cf.targetResetsSlides = true;
        }
        cf.arpNonPorta = v < 46;
        cf.algMacroBehavior = v < 46;
        if (v < 49) cf.brokenShortcutSlides = true;
        if (v < 50) cf.ignoreDuplicateSlides = false;
        if (v < 62) cf.stopPortaOnNoteOff = true;
        if (v < 64) cf.brokenDACMode = false;
        if (v < 65) cf.oneTickCut = false;
        if (v < 66) cf.newInsTriggersInPorta = false;
        if (v < 69) cf.arp0Reset = false;
        if (v < 71) {
            cf.noSlidesOnFirstTick = false;
            cf.rowResetsArpPos = false;
            cf.ignoreJumpAtEnd = true;
        }
        if (v < 72) {
            cf.buggyPortaAfterSlide = true;
            cf.gbInsAffectsEnvelope = false;
        }
        if (v < 78) cf.sharedExtStat = false;
        if (v < 83) {
            cf.ignoreDACModeOutsideIntendedChannel = true;
            cf.e1e2AlsoTakePriority = false;
        }
        if (v < 84) cf.newSegaPCM = false;
        if (v < 85) cf.fbPortaPause = true;
        if (v < 86) cf.snDutyReset = true;
        if (v < 90) cf.pitchMacroIsLinear = false;
        if (v < 97) {
            cf.oldOctaveBoundary = true;
            cf.noOPN2Vol = true;
        }
        if (v < 99) {
            cf.newVolumeScaling = false;
            cf.volMacroLinger = false;
            cf.brokenOutVol = true;
        }
        if (v < 100) cf.e1e2StopOnSameNote = false;
        if (v < 101) cf.brokenPortaArp = true;
        if (v < 108) cf.snNoLowPeriods = true;
        if (v < 110) cf.delayBehavior = 1;
        if (v < 113) cf.jumpTreatment = 1;
        if (v < 115) ds.autoSystem = false;
        if (v < 117) cf.disableSampleMacro = true;
        if (v < 121) cf.brokenOutVol2 = false;
        if (v < 130) cf.oldArpStrategy = true;
        if (v < 138) cf.brokenPortaLegato = true;
        if (v < 155) cf.brokenFMOff = true;
        if (v < 168) cf.preNoteNoEffect = true;
        if (v < 183) cf.oldDPCM = true;
        if (v < 184) cf.resetArpPhaseOnNewNote = false;
        if (v < 188) cf.ceilVolumeScaling = false;
        if (v < 191) cf.oldAlwaysSetVolume = true;
        if (v < 200) cf.oldSampleOffset = true;
        if (v < 255) cf.arpSpeedGlobal = true;
        if (v < 256) cf.oldCenterRate = true;
    }

    private static boolean is(DivSystem s, DivSystem... any) {
        for (DivSystem a : any) if (s == a) return true;
        return false;
    }

    /** conversions after loading, from the end of loadFur */
    private static void postLoad(DivSong ds) {
        int v = ds.version;
        DivSystem[] sys = ds.system;
        DivConfig[] fl = ds.systemFlags;

        // convert OPM/NES instrument types
        if (v < 117) {
            int opnCount = 0, opmCount = 0, snCount = 0, nesCount = 0;
            for (int i = 0; i < ds.systemLen; i++) {
                DivSystem s = sys[i];
                if (is(s, NES, MMC5)) nesCount++;
                else if (s == SMS) snCount++;
                else if (is(s, YM2151, OPZ)) opmCount++;
                else if (is(s, YM2610_FULL, YM2610_FULL_EXT, YM2610B, YM2610B_EXT, YM2203, YM2203_EXT, YM2608,
                        YM2608_EXT, YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT)) opnCount++;
            }
            if (opmCount > opnCount) {
                for (DivInstrument i : ds.ins) if (i.type == DivInstrument.INS_FM) i.type = DivInstrument.INS_OPM;
            }
            if (nesCount > snCount) {
                for (DivInstrument i : ds.ins) if (i.type == DivInstrument.INS_STD) i.type = DivInstrument.INS_NES;
            }
        }

        for (int i = 0; i < ds.systemLen; i++) {
            DivSystem s = sys[i];
            boolean extCh = is(s, YM2612_EXT, YM2612_DUALPCM_EXT, YM2610_FULL_EXT, YM2610B_EXT, YM2203_EXT, YM2608_EXT,
                    YM2612_CSM, YM2203_CSM, YM2608_CSM, YM2610_CSM, YM2610B_CSM);
            boolean c64 = is(s, C64_8580, C64_6581);
            if (extCh) {
                if (v < 125) fl[i].set("noExtMacros", true);
                if (v < 133) fl[i].set("fbAllOps", true);
                if (v < 252) fl[i].set("sharedExtBlock", true);
            }
            if (v < 128 && is(s, SMS, T6W28)) fl[i].set("noEasyNoise", true);
            if (v < 134 && is(s, OPL3, OPL3_DRUMS)) fl[i].set("compatPan", true);
            if (v < 137) {
                if (is(s, YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT, YM2612_CSM)) ds.systemVol[i] /= 2.0f;
                else if (is(s, SMS, T6W28, OPLL, OPLL_DRUMS)) ds.systemVol[i] /= 1.5f;
                else if (s == X1_010) ds.systemVol[i] /= 4.0f;
            }
            if (v < 145 && s == NAMCO_CUS30) fl[i].set("newNoise", false);
            if (v < 153 && s == SEGAPCM) fl[i].set("oldSlides", true);
            if (v < 154 && s == NES) fl[i].set("dpcmMode", false);
            if (v < 160 && c64) fl[i].set("keyPriority", false);
            if (v < 165 && s == N163) fl[i].set("lenCompensate", true);
            if (v < 176 && is(s, YM2151, OPZ)) fl[i].set("brokenPitch", true);
            if (v < 186 && c64) fl[i].set("no1EUpdate", true);
            if (v < 187 && c64) {
                fl[i].set("initResetTime", 1);
                fl[i].set("multiplyRel", true);
            }
            if (v < 194 && is(s, OPLL, OPLL_DRUMS) && !fl[i].has("fixedAll")) fl[i].set("fixedAll", false);
            if (v < 195 && c64) fl[i].set("macroRace", true);
            if (v < 213) {
                if (s == VERA) fl[i].set("chipType", 0);
                if (s == TIA) fl[i].set("oldPitch", true);
            } else if (v < 217) {
                if (s == VERA) fl[i].set("chipType", 1);
            } else if (v < 229) {
                if (s == VERA) fl[i].set("chipType", 2);
            }
            if (v < 220 && s == SNES) fl[i].set("antiClick", false);
            if (v < 223 && is(s, Y8950, Y8950_DRUMS)) fl[i].set("compatYPitch", true);
            if (v < 231 && is(s, YM2612, YM2612_EXT, YM2612_DUALPCM, YM2612_DUALPCM_EXT, YM2612_CSM)) {
                if (!fl[i].has("chipType") && !fl[i].has("ladderEffect")) fl[i].set("chipType", 0);
            }
            if (v < 242 && is(s, OPL4, OPL4_DRUMS)) {
                fl[i].set("fmMixL", 7);
                fl[i].set("fmMixR", 7);
                fl[i].set("pcmMixL", 7);
                fl[i].set("pcmMixR", 7);
            }
            if (v < 244 && s == N163) fl[i].set("posLatch", false);
            if (v < 257 && is(s, SAA1099, SAA1099_NEW)) fl[i].set("envCombine", false);
            if (v < 258 && s == POKEY) fl[i].set("audctlCombine", false);
            if (v < 260 && is(s, SAA1099, SAA1099_NEW)) fl[i].set("envControl3T", false);
        }

        // YM2151 E5xx range was different
        if (v < 236) {
            int ch = 0;
            for (int i = 0; i < ds.systemLen; i++) {
                if (sys[i] == YM2151) {
                    for (int j = ch; j < ch + 8; j++) {
                        for (DivSubSong ss : ds.subsong) {
                            for (DivPattern p : ss.pat[j].data) {
                                if (p == null) continue;
                                for (short[] row : p.newData) {
                                    for (int n = 0; n < ss.pat[j].effectCols; n++) {
                                        if (row[DivPattern.fx(n)] == 0xe5 && row[DivPattern.fxVal(n)] != -1) {
                                            int newVal = (2 * ((row[DivPattern.fxVal(n)] & 0xff) - 0x80)) + 0x80;
                                            row[DivPattern.fxVal(n)] = (short) Math.max(0, Math.min(0xff, newVal));
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ch += ds.systemChans[i];
            }
        }

        if (ds.compatFlags.linearPitch > 1) {
            ds.compatFlags.linearPitch = 1;
        }

        if (v < 239) {
            // TODO convertLegacySampleMode (legacySample.cpp): 17xx / DAC modes of songs older than 239
            logger.log(Level.DEBUG, "legacy sample mode is not converted (version " + v + ")");
        }
    }
}
