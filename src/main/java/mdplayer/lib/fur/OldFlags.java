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
 * Converts the chip flags of files before version 119 (DivEngine::convertOldFlags, generated from fur.cpp).
 */
final class OldFlags {

    private OldFlags() {}

    @SuppressWarnings("DuplicateBranchesInSwitch")
    static void convert(int oldFlags, DivConfig newFlags, DivSystem sys) {
        newFlags.clear();

    switch (sys) {
      case SMS:
        switch (oldFlags&0xff03) {
          case 0x0000:
            newFlags.set("clockSel",0);
            break;
          case 0x0001:
            newFlags.set("clockSel",1);
            break;
          case 0x0002:
            newFlags.set("clockSel",2);
            break;
          case 0x0003:
            newFlags.set("clockSel",3);
            break;
          case 0x0100:
            newFlags.set("clockSel",4);
            break;
          case 0x0101:
            newFlags.set("clockSel",5);
            break;
          case 0x0102:
            newFlags.set("clockSel",6);
            break;
        }
        switch (oldFlags&0xcc) {
          case 0x00:
            newFlags.set("chipType",0);
            break;
          case 0x04:
            newFlags.set("chipType",1);
            break;
          case 0x08:
            newFlags.set("chipType",2);
            break;
          case 0x0c:
            newFlags.set("chipType",3);
            break;
          case 0x40:
            newFlags.set("chipType",4);
            break;
          case 0x44:
            newFlags.set("chipType",5);
            break;
          case 0x48:
            newFlags.set("chipType",6);
            break;
          case 0x4c:
            newFlags.set("chipType",7);
            break;
          case 0x80:
            newFlags.set("chipType",8);
            break;
          case 0x84:
            newFlags.set("chipType",9);
            break;
        }
        if ((oldFlags&16) != 0) newFlags.set("noPhaseReset",true);
        break;
      case GB:
        newFlags.set("chipType",(int)(oldFlags&3));
        if ((oldFlags&8) != 0) newFlags.set("noAntiClick",true);
        break;
      case PCE:
        newFlags.set("clockSel",(int)(oldFlags&1));
        newFlags.set("chipType",((oldFlags&4) != 0)?1:0);
        if ((oldFlags&8) != 0) newFlags.set("noAntiClick",true);
        break;
      case NES:
      case VRC6:
      case FDS:
      case MMC5:
      case SAA1099:
      case OPZ:
        switch (oldFlags) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        break;
      case C64_6581:
      case C64_8580:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        break;
      case YM2610_CRAP:
      case YM2610_CRAP_EXT:
      case YM2610_FULL:
      case YM2610_FULL_EXT:
      case YM2610B:
      case YM2610B_EXT:
        switch (oldFlags&0xff) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
        }
        break;
      case AY8910:
      case AY8930:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
          case 5:
            newFlags.set("clockSel",5);
            break;
          case 6:
            newFlags.set("clockSel",6);
            break;
          case 7:
            newFlags.set("clockSel",7);
            break;
          case 8:
            newFlags.set("clockSel",8);
            break;
          case 9:
            newFlags.set("clockSel",9);
            break;
          case 10:
            newFlags.set("clockSel",10);
            break;
          case 11:
            newFlags.set("clockSel",11);
            break;
          case 12:
            newFlags.set("clockSel",12);
            break;
          case 13:
            if (sys==DivSystem.AY8910) newFlags.set("clockSel",13);
            break;
          case 14:
            if (sys==DivSystem.AY8910) newFlags.set("clockSel",14);
            break;
        }
        if (sys==DivSystem.AY8910) switch ((oldFlags>>>4)&3) {
          case 0:
            newFlags.set("chipType",0);
            break;
          case 1:
            newFlags.set("chipType",1);
            break;
          case 2:
            newFlags.set("chipType",2);
            break;
          case 3:
            newFlags.set("chipType",3);
            break;
        }
        if ((oldFlags&64) != 0) newFlags.set("stereo",true);
        if ((oldFlags&128) != 0) newFlags.set("halfClock",true);
        newFlags.set("stereoSep",(int)((oldFlags>>>8)&255));
        break;
      case AMIGA:
        if ((oldFlags&1) != 0) newFlags.set("clockSel",1);
        if ((oldFlags&2) != 0) newFlags.set("chipType",1);
        if ((oldFlags&4) != 0) newFlags.set("bypassLimits",true);
        newFlags.set("stereoSep",(int)((oldFlags>>>8)&127));
        break;
      case YM2151:
        switch (oldFlags&255) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        break;
      case YM2612:
      case YM2612_EXT:
      case YM2612_DUALPCM:
      case YM2612_DUALPCM_EXT:
        switch (oldFlags&0x7fffffff) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
        }
        if ((oldFlags&0x80000000) != 0) newFlags.set("ladderEffect",true);
        break;
      case TIA:
        newFlags.set("clockSel",(int)(oldFlags&1));
        switch ((oldFlags>>>1)&3) {
          case 0:
            newFlags.set("mixingType",0);
            break;
          case 1:
            newFlags.set("mixingType",1);
            break;
          case 2:
            newFlags.set("mixingType",2);
            break;
        }
        break;
      case VIC20:
        newFlags.set("clockSel",(int)(oldFlags&1));
        break;
      case SNES:
        newFlags.set("volScaleL",(int)(oldFlags&127));
        newFlags.set("volScaleR",(int)((oldFlags>>>8)&127));
        break;
      case OPLL:
      case OPLL_DRUMS:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
        }
        switch (oldFlags>>>4) {
          case 0:
            newFlags.set("patchSet",0);
            break;
          case 1:
            newFlags.set("patchSet",1);
            break;
          case 2:
            newFlags.set("patchSet",2);
            break;
          case 3:
            newFlags.set("patchSet",3);
            break;
        }
        break;
      case N163:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        newFlags.set("channels",(int)((oldFlags>>>4)&7));
        if ((oldFlags&128) != 0) newFlags.set("multiplex",true);
        break;
      case YM2203:
      case YM2203_EXT:
        switch (oldFlags&31) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
          case 5:
            newFlags.set("clockSel",5);
            break;
        }
        switch ((oldFlags>>>5)&3) {
          case 0:
            newFlags.set("prescale",0);
            break;
          case 1:
            newFlags.set("prescale",1);
            break;
          case 2:
            newFlags.set("prescale",2);
            break;
        }
        break;
      case YM2608:
      case YM2608_EXT:
        switch (oldFlags&31) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
        }
        switch ((oldFlags>>>5)&3) {
          case 0:
            newFlags.set("prescale",0);
            break;
          case 1:
            newFlags.set("prescale",1);
            break;
          case 2:
            newFlags.set("prescale",2);
            break;
        }
        break;
      case OPL:
      case OPL2:
      case Y8950:
      case OPL_DRUMS:
      case OPL2_DRUMS:
      case Y8950_DRUMS:
      case YMZ280B:
        switch (oldFlags&0xff) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
          case 5:
            newFlags.set("clockSel",5);
            break;
        }
        break;
      case OPL3:
      case OPL3_DRUMS:
        switch (oldFlags&0xff) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
        }
        break;
      case PCSPKR:
        newFlags.set("speakerType",(int)(oldFlags&3));
        break;
      case RF5C68:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        switch (oldFlags>>>4) {
          case 0:
            newFlags.set("chipType",0);
            break;
          case 1:
            newFlags.set("chipType",1);
            break;
        }
        break;
      case VRC7:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
        }
        break;
      case SFX_BEEPER:
      case SFX_BEEPER_QUADTONE:
        newFlags.set("clockSel",(int)(oldFlags&1));
        break;
      case SCC:
      case SCC_PLUS:
        switch (oldFlags&63) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
        }
        break;
      case MSM6295:
        switch (oldFlags&63) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
          case 4:
            newFlags.set("clockSel",4);
            break;
          case 5:
            newFlags.set("clockSel",5);
            break;
          case 6:
            newFlags.set("clockSel",6);
            break;
          case 7:
            newFlags.set("clockSel",7);
            break;
          case 8:
            newFlags.set("clockSel",8);
            break;
          case 9:
            newFlags.set("clockSel",9);
            break;
          case 10:
            newFlags.set("clockSel",10);
            break;
          case 11:
            newFlags.set("clockSel",11);
            break;
          case 12:
            newFlags.set("clockSel",12);
            break;
          case 13:
            newFlags.set("clockSel",13);
            break;
          case 14:
            newFlags.set("clockSel",14);
            break;
        }
        if ((oldFlags&128) != 0) newFlags.set("rateSel",true);
        break;
      case MSM6258:
        switch (oldFlags) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
          case 3:
            newFlags.set("clockSel",3);
            break;
        }
        break;
      case OPL4:
      case OPL4_DRUMS:
        switch (oldFlags&0xff) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
          case 2:
            newFlags.set("clockSel",2);
            break;
        }
        break;
      case X1_010:
        switch (oldFlags&15) {
          case 0:
            newFlags.set("clockSel",0);
            break;
          case 1:
            newFlags.set("clockSel",1);
            break;
        }
        if ((oldFlags&16) != 0) newFlags.set("stereo",true);
        break;
      case SOUND_UNIT:
        newFlags.set("clockSel",(int)(oldFlags&1));
        if ((oldFlags&4) != 0) newFlags.set("echo",true);
        if ((oldFlags&8) != 0) newFlags.set("swapEcho",true);
        newFlags.set("sampleMemSize",(int)((oldFlags>>>4)&1));
        if ((oldFlags&32) != 0) newFlags.set("pdm",true);
        newFlags.set("echoDelay",(int)((oldFlags>>>8)&63));
        newFlags.set("echoFeedback",(int)((oldFlags>>>16)&15));
        newFlags.set("echoResolution",(int)((oldFlags>>>20)&15));
        newFlags.set("echoVol",(int)((oldFlags>>>24)&255));
        break;
      case PCM_DAC:
        if (oldFlags == 0) oldFlags=0x1f0000|44099;
        newFlags.set("rate",(int)((oldFlags&0xffff)+1));
        newFlags.set("outDepth",(int)((oldFlags>>>16)&15));
        if ((oldFlags&0x100000) != 0) newFlags.set("stereo",true);
        break;
      case QSOUND:
        newFlags.set("echoDelay",(int)(oldFlags&0xfff));
        newFlags.set("echoFeedback",(int)((oldFlags>>>12)&255));
        break;
      default:
        break;
    }
    }
}
