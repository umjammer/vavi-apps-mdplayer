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
import mdsound.instrument.VsuInst;


/**
 * Nintendo Virtual Boy VSU, 5 wavetable channels and a noise one.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class VsuChip extends BaseChip {

    public static final int CHANNELS = 6;

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {VsuInst.class};
    }

    /** @param addr the register, as a VGM gives it: the byte address &gt;&gt; 2 */
    public void write(int chipId, int addr, int data, EnmModel model) {
        fireEventHappened("led.on", chipId);

        if (model == EnmModel.VirtualModel) {
            context.mds.write(inst(chipId), chipId, 0, addr, data);
        }
    }

    /**
     * {@code clock} and {@code voices}, a list of six maps with {@code keyOn}, {@code freq} (0..0x7ff),
     * {@code envelope} (0..15), {@code left}, {@code right} (0..15) and {@code wave} (the wave ram, 0..4).
     */
    @Override
    public Map<String, Object> getInfo(int chipId) {
        VsuInst inst = context.mds.inst(VsuInst.class);
        return inst == null ? Collections.emptyMap() : inst.getView(chipId, "info");
    }
}
