/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.fur.platform;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;

import mdplayer.lib.fur.DivDispatch;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivSystem;


/**
 * The ported dispatches, by system (the part of dispatchContainer.cpp that picks a platform).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public final class Platforms {

    private Platforms() {}

    private static final Map<DivSystem, Supplier<DivDispatch>> platforms = new EnumMap<>(DivSystem.class);

    static {
        platforms.put(DivSystem.SMS, PlatformSMS::new);
        platforms.put(DivSystem.AY8910, PlatformAY8910::new);
        platforms.put(DivSystem.YM2151, PlatformArcade::new);
        platforms.put(DivSystem.OPLL, PlatformOPLL::new);
        platforms.put(DivSystem.NES, PlatformNES::new);
        platforms.put(DivSystem._5E01, () -> {
            PlatformNES p = new PlatformNES();
            p.set5E01(true);
            return p;
        });
        platforms.put(DivSystem.GB, PlatformGB::new);
        platforms.put(DivSystem.PCE, PlatformPCE::new);
        platforms.put(DivSystem.T6W28, PlatformT6W28::new);
        platforms.put(DivSystem.YM2203, PlatformYM2203::new);
        platforms.put(DivSystem.YM2608, PlatformYM2608::new);
        platforms.put(DivSystem.SWAN, PlatformSwan::new);
        platforms.put(DivSystem.AY8930, PlatformAY8930::new);
        platforms.put(DivSystem.FDS, PlatformFDS::new);
        platforms.put(DivSystem.POKEY, PlatformPOKEY::new);
        platforms.put(DivSystem.VBOY, PlatformVB::new);
        platforms.put(DivSystem.BUBSYS_WSG, PlatformBubSysWSG::new);
        platforms.put(DivSystem.MSM5232, PlatformMSM5232::new);
        platforms.put(DivSystem.VRC6, PlatformVRC6::new);
        platforms.put(DivSystem.N163, PlatformN163::new);
        platforms.put(DivSystem.MMC5, PlatformMMC5::new);
        platforms.put(DivSystem.SNES, PlatformSNES::new);
        platforms.put(DivSystem.AMIGA, PlatformAmiga::new);
        platforms.put(DivSystem.C64_6581, () -> {
            PlatformC64 d = new PlatformC64();
            d.setChipModel(true);
            return d;
        });
        platforms.put(DivSystem.C64_8580, () -> {
            PlatformC64 d = new PlatformC64();
            d.setChipModel(false);
            return d;
        });
        platforms.put(DivSystem.YM2610_FULL, PlatformYM2610::new);
        platforms.put(DivSystem.YM2610B, () -> new PlatformYM2610(true));
        platforms.put(DivSystem.SAA1099, () -> {
            PlatformSAA1099 d = new PlatformSAA1099();
            d.setCompat(true);
            return d;
        });
        platforms.put(DivSystem.SCC, PlatformSCC::new);
        platforms.put(DivSystem.SCC_PLUS, () -> {
            PlatformSCC d = new PlatformSCC();
            d.setChipModel(true);
            return d;
        });
        platforms.put(DivSystem.OPLL_DRUMS, () -> {
            PlatformOPLL d = new PlatformOPLL();
            d.setProperDrums(true);
            return d;
        });
        platforms.put(DivSystem.VRC7, () -> {
            PlatformOPLL d = new PlatformOPLL();
            d.setVRC7(true);
            return d;
        });
        opl(DivSystem.OPL, 1, false);
        opl(DivSystem.OPL_DRUMS, 1, true);
        opl(DivSystem.OPL2, 2, false);
        opl(DivSystem.OPL2_DRUMS, 2, true);
        opl(DivSystem.OPL3, 3, false);
        opl(DivSystem.OPL3_DRUMS, 3, true);
        opl(DivSystem.Y8950, 8950, false);
        opl(DivSystem.Y8950_DRUMS, 8950, true);
        opl(DivSystem.OPL4, 4, false);
        opl(DivSystem.OPL4_DRUMS, 4, true);
        opl(DivSystem.YMU759, 759, false);
        platforms.put(DivSystem.SEGAPCM, PlatformSegaPCM::new);
        platforms.put(DivSystem.RF5C68, PlatformRF5C68::new);
        platforms.put(DivSystem.MSM6295, PlatformMSM6295::new);
        platforms.put(DivSystem.GA20, PlatformGA20::new);
        platforms.put(DivSystem.K053260, PlatformK053260::new);
        platforms.put(DivSystem.X1_010, PlatformX1_010::new);
        platforms.put(DivSystem.C140, PlatformC140::new);
        platforms.put(DivSystem.C219, () -> {
            PlatformC140 d = new PlatformC140();
            d.set219(true);
            return d;
        });
        platforms.put(DivSystem.YMZ280B, PlatformYMZ280B::new);
        platforms.put(DivSystem.MSM6258, PlatformMSM6258::new);
        platforms.put(DivSystem.MULTIPCM, PlatformMultiPCM::new);
        platforms.put(DivSystem.QSOUND, PlatformQSound::new);
        platforms.put(DivSystem.OPZ, PlatformTX81Z::new);
        platforms.put(DivSystem.ES5506, PlatformES5506::new);
        platforms.put(DivSystem.ESFM, PlatformESFM::new);
        platforms.put(DivSystem.VERA, PlatformVERA::new);
        platforms.put(DivSystem.SOUND_UNIT, PlatformSoundUnit::new);
        platforms.put(DivSystem.PCM_DAC, PlatformPCMDAC::new);
        platforms.put(DivSystem.KLATTSCH, PlatformKlattsch::new);
        platforms.put(DivSystem.NDS, PlatformNDS::new);
        platforms.put(DivSystem.GBA_MINMOD, PlatformGBAMinMod::new);
        platforms.put(DivSystem.GBA_DMA, PlatformGBADMA::new);
        platforms.put(DivSystem.SID2, PlatformSID2::new);
        platforms.put(DivSystem.SID3, PlatformSID3::new);
        platforms.put(DivSystem.DAVE, PlatformDave::new);
        platforms.put(DivSystem.K007232, PlatformK007232::new);
        platforms.put(DivSystem.POWERNOISE, PlatformPowerNoise::new);
        platforms.put(DivSystem.SUPERVISION, PlatformSupervision::new);
        platforms.put(DivSystem.PET, PlatformPET::new);
        platforms.put(DivSystem.TED, PlatformTED::new);
        platforms.put(DivSystem.VIC20, PlatformVIC20::new);
        platforms.put(DivSystem.SFX_BEEPER, PlatformZXBeeper::new);
        platforms.put(DivSystem.SFX_BEEPER_QUADTONE, PlatformZXBeeperQuadTone::new);
        platforms.put(DivSystem.PCSPKR, PlatformPCSpeaker::new);
        platforms.put(DivSystem.POKEMINI, PlatformPokeMini::new);
        platforms.put(DivSystem.LYNX, PlatformLynx::new);
        platforms.put(DivSystem.SM8521, PlatformSM8521::new);
        platforms.put(DivSystem.BIFURCATOR, PlatformBifurcator::new);
        platforms.put(DivSystem.PV1000, PlatformPV1000::new);
        platforms.put(DivSystem.PONG, PlatformPong::new);
        platforms.put(DivSystem.UPD1771C, PlatformSCV::new);
        platforms.put(DivSystem.TIA, PlatformTIA::new);
        platforms.put(DivSystem.NAMCO, () -> new PlatformNamcoWSG(1));
        platforms.put(DivSystem.NAMCO_POLEPOS, () -> new PlatformNamcoWSG(2));
        platforms.put(DivSystem.NAMCO_15XX, () -> new PlatformNamcoWSG(15));
        platforms.put(DivSystem.NAMCO_CUS30, () -> new PlatformNamcoWSG(30));
        platforms.put(DivSystem.YM2612, PlatformGenesis::new);
        platforms.put(DivSystem.YM2612_DUALPCM, () -> {
            PlatformGenesis g = new PlatformGenesis();
            g.setSoftPCM(true);
            return g;
        });
        // the extended channel 3, and CSM
        platforms.put(DivSystem.YM2612_EXT, PlatformGenesisExt::new);
        platforms.put(DivSystem.YM2612_CSM, () -> {
            PlatformGenesisExt g = new PlatformGenesisExt();
            g.setCSMChannel(6);
            return g;
        });
        platforms.put(DivSystem.YM2612_DUALPCM_EXT, () -> {
            PlatformGenesisExt g = new PlatformGenesisExt();
            g.setSoftPCM(true);
            return g;
        });
        opnExt(DivSystem.YM2203_EXT, DivSystem.YM2203_CSM, PlatformYM2203Ext::new);
        opnExt(DivSystem.YM2608_EXT, DivSystem.YM2608_CSM, PlatformYM2608Ext::new);
        opnExt(DivSystem.YM2610_FULL_EXT, DivSystem.YM2610_CSM, PlatformYM2610Ext::new);
        opnExt(DivSystem.YM2610B_EXT, DivSystem.YM2610B_CSM, () -> new PlatformYM2610Ext(true));
    }

    private static void opnExt(DivSystem ext, DivSystem csm, Supplier<? extends PlatformYM2203> factory) {
        platforms.put(ext, () -> {
            PlatformYM2203 d = factory.get();
            d.setCSM(false);
            return d;
        });
        platforms.put(csm, () -> {
            PlatformYM2203 d = factory.get();
            d.setCSM(true);
            return d;
        });
    }

    private static void opl(DivSystem system, int type, boolean drums) {
        platforms.put(system, () -> {
            PlatformOPL d = new PlatformOPL();
            d.setOPLType(type, drums);
            return d;
        });
    }

    /** @return null when the system has no port */
    public static DivDispatch create(DivSystem system) {
        Supplier<DivDispatch> s = platforms.get(system);
        return s != null ? s.get() : null;
    }

    public static boolean isSupported(DivSystem system) {
        return platforms.containsKey(system);
    }

    /** for {@link DivEngine#load} */
    public static DivEngine.DispatchFactory factory() {
        return (system, index) -> create(system);
    }
}
