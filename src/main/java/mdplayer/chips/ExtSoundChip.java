/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import java.util.Map;

import mdplayer.Common.EnmModel;
import mdplayer.lib.vgm.VgmExt;


/**
 * A chip a VGM carries through mdplayer's own extension ({@link mdplayer.lib.vgm.VgmExt}).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public abstract class ExtSoundChip extends BaseChip {

    private static final Map<Integer, Class<? extends ExtSoundChip>> TYPES = Map.ofEntries(
            Map.entry(VgmExt.VRC6, Vrc6SoundChip.class),
            Map.entry(VgmExt.N163, N163SoundChip.class),
            Map.entry(VgmExt.MMC5, Mmc5SoundChip.class),
            Map.entry(VgmExt.SID_6581, Sid6581SoundChip.class),
            Map.entry(VgmExt.SID_8580, Sid8580SoundChip.class),
            Map.entry(VgmExt.SNES, SpcSoundChip.class),
            Map.entry(VgmExt.AMIGA, PaulaSoundChip.class),
            Map.entry(VgmExt.ESFM, EsfmSoundChip.class),
            Map.entry(VgmExt.VERA, VeraSoundChip.class),
            Map.entry(VgmExt.SOUND_UNIT, SoundUnitSoundChip.class),
            Map.entry(VgmExt.FUR_DIRECT, FurDirectSoundChip.class)
    );

    /** @return the chip of one of {@link VgmExt}'s types, null when mdplayer has none */
    public static Class<? extends ExtSoundChip> of(int type) {
        return TYPES.get(type);
    }

    public void write(int chipId, int addr, int data, EnmModel model) {
        fireEventHappened("led.on", chipId);

        if (model == EnmModel.VirtualModel) {
            context.mds.write(inst(chipId), chipId, 0, addr, data);
        }
    }

    /** loads the chip's memory, from a {@link mdplayer.lib.vgm.VgmExt#DATA_BLOCK} */
    public void writeRam(int chipId, int start, byte[] buf, int adr, int size, EnmModel model) {
        fireEventHappened("led.on", chipId);

        if (model == EnmModel.VirtualModel) {
            if (context.mds.inst(inst(chipId)) instanceof mdplayer.instruments.RamInstrument ram) {
                ram.writeRam(chipId, start, buf, adr, size);
            }
        }

        dumpData(model, "RAMData", adr, buf, size);
    }
}
