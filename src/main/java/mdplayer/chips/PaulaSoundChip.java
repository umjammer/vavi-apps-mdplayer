/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.chips;

import mdplayer.instruments.PaulaSoundInst;
import mdsound.Instrument;


/**
 * The Amiga's Paula played on its own, written register by register (a .mod is played
 * elsewhere).
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class PaulaSoundChip extends ExtSoundChip {

    @Override
    @SuppressWarnings("unchecked")
    public Class<? extends Instrument>[] implementations() {
        return new Class[] {PaulaSoundInst.class};
    }
}
