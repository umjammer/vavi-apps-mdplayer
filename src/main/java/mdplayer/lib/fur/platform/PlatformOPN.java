/*
 * Furnace Tracker - multi-system chiptune tracker
 * Copyright (C) 2021-2026 tildearrow and contributors
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdplayer.lib.fur.platform;

import mdplayer.lib.fur.DivCommand;
import mdplayer.lib.fur.DivConfig;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivPitchTable;
import mdplayer.lib.fur.SharedChannel;


/**
 * What the OPN family shares (port of platform/fmshared_OPN.h).
 */
public abstract class PlatformOPN extends PlatformFMBase {

    protected static final int ADDR_MULT_DT = 0x30;
    protected static final int ADDR_TL = 0x40;
    protected static final int ADDR_RS_AR = 0x50;
    protected static final int ADDR_AM_DR = 0x60;
    protected static final int ADDR_DT2_D2R = 0x70;
    protected static final int ADDR_SL_RR = 0x80;
    protected static final int ADDR_SSG = 0x90;
    protected static final int ADDR_FREQ = 0xa0;
    protected static final int ADDR_FREQH = 0xa4;
    protected static final int ADDR_FB_ALG = 0xb0;
    protected static final int ADDR_LRAF = 0xb4;

    protected static final int[] OP_OFFS = {0x00, 0x04, 0x08, 0x0c};

    public static class OPNChannel extends FMChannel {
        public int psgMode = 1, autoEnvNum, autoEnvDen;
        public int sample = -1, macroVolMul = 255;

        public OPNChannel(boolean linear) {
            super(linear);
        }
    }

    public static class OPNChannelStereo extends OPNChannel {
        public int pan = 3;

        public OPNChannelStereo(boolean linear) {
            super(linear);
        }
    }

    public static class OPNOpChannel extends SharedChannel {
        public int freqH, freqL;
        public int portaPauseFreq;
        public int konCycles;
        public int block;
        public boolean mask = true, hardReset;

        public OPNOpChannel(boolean linear) {
            super(0, linear);
        }
    }

    public static class OPNOpChannelStereo extends OPNOpChannel {
        public int pan = 3;

        public OPNOpChannelStereo(boolean linear) {
            super(linear);
        }
    }

    protected int extChanOffs, psgChanOffs, adpcmAChanOffs, adpcmBChanOffs, chanNum;

    protected double fmFreqBase;
    protected int fmDivBase;
    protected int ayDiv;
    protected int csmChan;
    protected int lfoValue;
    protected int lastExtChPan = 3;
    protected int ssgVol = 128;
    protected int fmVol = 256;
    protected boolean extSys, fbAllOps;
    /** the extended channel's operators are played one by one (FM_EXTCH) */
    protected boolean extMode, noExtMacros, sharedExtBlock;
    protected int useCombo;

    protected DivConfig ayFlags = new DivConfig();

    protected final DivPitchTable csmPitchTable = new DivPitchTable();

    protected PlatformOPN(int ext, int psg, int adpcmA, int adpcmB, int chanCount, double f, int d, int a, boolean isExtSys, int cc) {
        extChanOffs = ext;
        psgChanOffs = psg;
        adpcmAChanOffs = adpcmA;
        adpcmBChanOffs = adpcmB;
        chanNum = chanCount;
        fmFreqBase = f;
        fmDivBase = d;
        ayDiv = a;
        extSys = isExtSys;
        csmChan = cc;
    }

    // what OPNExt, which is not a dispatch, needs of its host

    DivEngine engine() {
        return parent;
    }

    int clock() {
        return chipClock;
    }

    /** VOL_SCALE_LOG_BROKEN(x, y, 127) */
    int scaleTL(int x, int y) {
        return volScaleLogBroken(x, y, 127);
    }

    boolean arpStrat() {
        return newArpStrat();
    }

    /** NOTE_FNUM_BLOCK with this chip's frequency base */
    protected int noteFnumBlock(int x, int bits, int blk) {
        return noteFnumBlock(x, bits, blk, fmFreqBase);
    }

    /** the portamento state PLEASE_HELP_ME works on, which may be a channel or an operator */
    protected interface PortaTarget {
        int baseFreq();
        void baseFreq(int v);
        boolean portaPause();
        void portaPause(boolean v);
        int portaPauseFreq();
        void portaPauseFreq(int v);
        SharedChannel shared();
    }

    protected static PortaTarget porta(FMChannel c) {
        return new PortaTarget() {
            public int baseFreq() { return c.baseFreq; }
            public void baseFreq(int v) { c.baseFreq = v; }
            public boolean portaPause() { return c.portaPause; }
            public void portaPause(boolean v) { c.portaPause = v; }
            public int portaPauseFreq() { return c.portaPauseFreq; }
            public void portaPauseFreq(int v) { c.portaPauseFreq = v; }
            public SharedChannel shared() { return c; }
        };
    }

    protected static PortaTarget porta(OPNOpChannel c) {
        return new PortaTarget() {
            public int baseFreq() { return c.baseFreq; }
            public void baseFreq(int v) { c.baseFreq = v; }
            public boolean portaPause() { return c.portaPause; }
            public void portaPause(boolean v) { c.portaPause = v; }
            public int portaPauseFreq() { return c.portaPauseFreq; }
            public void portaPauseFreq(int v) { c.portaPauseFreq = v; }
            public SharedChannel shared() { return c; }
        };
    }

    /**
     * PLEASE_HELP_ME: an FM portamento across octave boundaries.
     *
     * @return 2 when the slide arrived, 1 otherwise (the macro's break, too)
     */
    protected int pleaseHelpMe(PortaTarget t, DivCommand c, int blk) {
        int boundaryBottom = (int) parent.calcBaseFreq(chipClock, fmFreqBase, 60, false);
        int boundaryTop = (int) parent.calcBaseFreq(chipClock, fmFreqBase, 72, false);
        int destFreq = noteFnumBlock(c.value2, 11, blk);
        int newFreq;
        boolean return2 = false;
        int value = c.value;
        if (t.portaPause()) {
            if (parent.song.compatFlags.oldOctaveBoundary) {
                if ((t.portaPauseFreq() & 0xf800) > (t.baseFreq() & 0xf800)) {
                    t.baseFreq(((t.baseFreq() & 0x7ff) >> 1) | (t.portaPauseFreq() & 0xf800));
                } else {
                    t.baseFreq(((t.baseFreq() & 0x7ff) << 1) | (t.portaPauseFreq() & 0xf800));
                }
                value *= 2;
            } else {
                t.baseFreq(t.portaPauseFreq());
            }
        }
        if (destFreq > t.baseFreq()) {
            newFreq = t.baseFreq() + value;
            if (newFreq >= destFreq) {
                newFreq = destFreq;
                return2 = true;
            }
        } else {
            newFreq = t.baseFreq() - value;
            if (newFreq <= destFreq) {
                newFreq = destFreq;
                return2 = true;
            }
        }
        if (!t.portaPause()) {
            if ((newFreq & 0x7ff) > boundaryTop && (newFreq & 0xf800) < 0x3800) {
                if (parent.song.compatFlags.fbPortaPause) {
                    t.portaPauseFreq((boundaryBottom) | ((newFreq + 0x800) & 0xf800));
                    t.portaPause(true);
                    return 1;
                } else {
                    newFreq = ((newFreq & 0x7ff) >> 1) | ((newFreq + 0x800) & 0xf800);
                }
            }
            if ((newFreq & 0x7ff) < boundaryBottom && (newFreq & 0xf800) > 0) {
                if (parent.song.compatFlags.fbPortaPause) {
                    newFreq = (boundaryTop - 1) | ((newFreq - 0x800) & 0xf800);
                    t.portaPauseFreq(newFreq);
                    t.portaPause(true);
                    return 1;
                } else {
                    newFreq = ((newFreq & 0x7ff) << 1) | ((newFreq - 0x800) & 0xf800);
                }
            }
        }
        t.portaPause(false);
        t.shared().freqChanged = true;
        t.baseFreq(newFreq);
        if (return2) {
            t.shared().inPorta = false;
            return 2;
        }
        return 1;
    }

    public void setCombo(int combo) {
        useCombo = combo;
    }

    @Override
    public int getMaxFreq(int ch) {
        return 0x3fff;
    }

    @Override
    public int mapVelocity(int ch, float vel) {
        if (ch == csmChan) return (int) (vel * 127.0);
        if (ch == adpcmBChanOffs) return (int) (vel * 255.0);
        if (ch >= adpcmAChanOffs) {
            if (vel == 0) return 0;
            if (vel >= 1.0) return 31;
            return (int) Math.clamp(Math.round(32.0 - (56.0 - (Math.log(vel * 127.0) / Math.log(2)) * 8.0)), 0, 31);
        }
        if (ch >= psgChanOffs) return (int) Math.round(15.0 * Math.pow(vel, 0.33));
        return super.mapVelocity(ch, vel);
    }

    @Override
    public float getGain(int ch, int vol) {
        if (extSys) {
            if (ch >= extChanOffs + 4) {
                ch -= 4;
            } else if (ch >= extChanOffs) {
                ch = extChanOffs;
            }
        }
        if (vol == 0) return 0;
        if (ch == csmChan) return 1;
        if (ch == adpcmBChanOffs) return vol / 255.0f;
        if (ch >= adpcmAChanOffs) {
            return (float) (1.0 / Math.pow(10.0, (31 - vol) * 0.75 / 20.0));
        }
        if (ch >= psgChanOffs) {
            return (float) (1.0 / Math.pow(10.0, (15 - vol) * 1.5 / 20.0));
        }
        return super.getGain(ch, vol);
    }
}
