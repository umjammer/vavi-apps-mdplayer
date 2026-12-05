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
 * A sub-song (port of DivSubSong).
 */
public class DivSubSong {

    private static final Logger logger = getLogger(DivSubSong.class.getName());

    public String name = "", notes = "";
    public int hilightA = 4, hilightB = 16;
    public int effectDivider, arpLen = 1;
    public final DivGroovePattern speeds = new DivGroovePattern();
    public int virtualTempoN = 150, virtualTempoD = 150;
    public float hz = 60.0f;
    public int patLen = 64, ordersLen = 1;
    /** orders[chan][order] */
    public final int[][] orders = new int[DivSong.MAX_CHANS][DivSong.MAX_PATTERNS];
    public final DivChannelData[] pat = new DivChannelData[DivSong.MAX_CHANS];
    public final boolean[] chanShow = new boolean[DivSong.MAX_CHANS];
    public final String[] chanName = new String[DivSong.MAX_CHANS];
    public final String[] chanShortName = new String[DivSong.MAX_CHANS];

    public DivSubSong() {
        for (int i = 0; i < DivSong.MAX_CHANS; i++) pat[i] = new DivChannelData();
        Arrays.fill(chanShow, true);
        Arrays.fill(chanName, "");
        Arrays.fill(chanShortName, "");
    }

    public boolean readData(SafeReader reader, int version, int chans) {
        String magic = reader.readMagic();

        if (version >= 240) {
            if (!magic.equals("SNG2")) {
                logger.log(Level.ERROR, "invalid subsong header!");
                return false;
            }
            reader.readI();

            hz = reader.readF();
            arpLen = reader.readUC();
            if (version < 255) arpLen = 1;
            effectDivider = reader.readUC();

            patLen = reader.readS();
            ordersLen = reader.readS();
            if (!checkLens()) return false;

            hilightA = reader.readUC();
            hilightB = reader.readUC();

            virtualTempoN = reader.readS();
            virtualTempoD = reader.readS();
            if (virtualTempoN < 1) virtualTempoN = 1;
            if (virtualTempoD < 1) virtualTempoD = 1;

            speeds.len = reader.readUC();
            for (int i = 0; i < 16; i++) speeds.val[i] = reader.readUS();
            speeds.checkBounds();

            name = reader.readString();
            notes = reader.readString();

            if (!readChannels(reader, version, chans)) return false;

            for (int i = 0; i < chans; i++) reader.readI(); // chanColor
        } else {
            if (!magic.equals("SONG")) {
                logger.log(Level.ERROR, "invalid subsong header!");
                return false;
            }
            reader.readI();

            int oldTimeBase = reader.readUC();
            speeds.len = 2;
            speeds.val[0] = reader.readUC();
            speeds.val[1] = reader.readUC();
            arpLen = reader.readUC();
            if (version < 255) arpLen = 1;
            hz = reader.readF();

            patLen = reader.readS();
            ordersLen = reader.readS();
            if (!checkLens()) return false;

            hilightA = reader.readUC();
            hilightB = reader.readUC();

            if (version >= 96) {
                virtualTempoN = reader.readS();
                virtualTempoD = reader.readS();
                if (virtualTempoN < 1) virtualTempoN = 1;
                if (virtualTempoD < 1) virtualTempoD = 1;
            } else {
                reader.readI();
            }

            name = reader.readString();
            notes = reader.readString();

            if (!readChannels(reader, version, chans)) return false;

            if (version >= 139) {
                speeds.len = reader.readUC();
                for (int i = 0; i < 16; i++) speeds.val[i] = reader.readUC();
                speeds.checkBounds();
            }

            for (int i = 0; i < 16; i++) speeds.val[i] = (speeds.val[i] * (oldTimeBase + 1)) & 0xffff;
        }
        return true;
    }

    private boolean checkLens() {
        if (patLen < 1 || patLen > DivSong.MAX_ROWS) {
            logger.log(Level.ERROR, "invalid pattern length!");
            return false;
        }
        if (ordersLen < 1 || ordersLen > 256) {
            logger.log(Level.ERROR, "invalid orders count!");
            return false;
        }
        return true;
    }

    private boolean readChannels(SafeReader reader, int version, int chans) {
        for (int j = 0; j < chans; j++) {
            for (int k = 0; k < ordersLen; k++) orders[j][k] = reader.readUC();
        }
        for (int i = 0; i < chans; i++) {
            pat[i].effectCols = reader.readUC();
            if (pat[i].effectCols < 1 || pat[i].effectCols > 8) {
                logger.log(Level.ERROR, "invalid effect column count!");
                return false;
            }
        }
        for (int i = 0; i < chans; i++) {
            int c = reader.readUC();
            chanShow[i] = version < 189 ? c != 0 : (c & 1) != 0;
        }
        for (int i = 0; i < chans; i++) reader.readC(); // chanCollapse
        for (int i = 0; i < chans; i++) chanName[i] = reader.readString();
        for (int i = 0; i < chans; i++) chanShortName[i] = reader.readString();
        return true;
    }
}
