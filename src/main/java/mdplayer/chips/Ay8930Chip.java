/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import java.util.Collections;
import java.util.Map;

import mdplayer.Common.EnmModel;
import mdsound.Instrument;
import mdsound.instrument.Ay8930Inst;


/**
 * Microchip AY8930, an AY-3-8910 with an expanded mode: a VGM AY whose type (header 0x78) is 0x03.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class Ay8930Chip extends BaseChip {

    public static final int CHANNELS = 3;

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {Ay8930Inst.class};
    }

    /** @param addr the register 0..15, register 0x0d chooses the expanded bank */
    public void write(int chipId, int addr, int data, EnmModel model) {
        fireEventHappened("led.on", chipId);

        if (model == EnmModel.VirtualModel) {
            context.mds.write(inst(chipId), chipId, 0, addr, data);
        }
    }

    /**
     * {@code clock}, {@code expanded}, {@code registers} (32, bank B at 0x10..) and {@code voices}, a list of
     * three maps with {@code period}, {@code volume} (0..31), {@code envelope}, {@code envelopeVolume} (0..31),
     * {@code duty} (0..8) and {@code output}.
     */
    @Override
    public Map<String, Object> getInfo(int chipId) {
        Ay8930Inst inst = context.mds.inst(Ay8930Inst.class);
        return inst == null ? Collections.emptyMap() : inst.getView(chipId, "info");
    }
}
