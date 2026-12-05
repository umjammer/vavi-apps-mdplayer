/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.instruments;

/**
 * An instrument whose chip plays out of its own ram, loaded by a VGM data block.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public interface RamInstrument {

    /** copies {@code size} bytes of {@code buf} from {@code adr} into the ram at {@code start} */
    void writeRam(int chipId, int start, byte[] buf, int adr, int size);
}
