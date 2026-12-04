/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

import mdsound.np.chip.NesN106;


/**
 * Namco 163 on its own, nsfplay's emulation. An address is a byte of the chip's ram.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class N163SoundInst extends NpSoundInst<NesN106> {

    @Override
    protected NesN106 newChip() {
        return new NesN106();
    }

    /** the chip renders a pulse at full volume about ±1200; furnace mixes it 30 dB louder */
    @Override
    protected int gainShift() {
        return 4;
    }

    @Override
    public String getName() {
        return "N163Sound";
    }

    @Override
    public String getShortName() {
        return "N163";
    }

    /** @param adr a byte of the ram, 0x00..0x7f */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        NesN106 chip = chip(chipId);
        if (chip != null) {
            chip.write(0xf800, adr & 0x7f, 0); // select, no auto increment
            chip.write(0x4800, data, 0);
        }
        return 0;
    }
}
