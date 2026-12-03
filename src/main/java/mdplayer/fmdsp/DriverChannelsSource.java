/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.fmdsp;


/**
 * A driver whose own channels the fmdsp shows instead of its chips'.
 * <p>
 * A tracker turned into a register stream plays real chips, and the chip readers would show them
 * as well as they show any VGM. But the tracker knows more than the chips do - which channel a
 * note belongs to, its instrument, its volume as the composer wrote it - and covers chips no
 * reader exists for. While such a driver plays, the readers of chips ({@link ChipReader}) stand
 * aside and the driver's own reader takes the rows, or every channel would be shown twice.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public interface DriverChannelsSource {
}
