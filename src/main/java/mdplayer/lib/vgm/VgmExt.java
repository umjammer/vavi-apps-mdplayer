/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.vgm;

/**
 * mdplayer's own VGM extension, for chips VGM has no slot for.
 * <p>
 * Nothing here is in the VGM spec; another player skips all of it and plays the rest of the file.
 * <ul>
 * <li>the extra header (0xBC) is 16 bytes, not 12: its 4th field, like the other two relative to
 * where it stands, points at a chip list {@code u8 count, count × (u8 type, u32 clock)}, bit 30 of
 * the clock marking a second chip</li>
 * <li>a write is {@code E2 tt aa aa dd}: {@code tt} the type, bit 7 set for the second chip, then a
 * 16 bit big-endian address and a byte. 0xE0..0xFF take four operands in the spec, so other players
 * step over it</li>
 * <li>memory is loaded by a data block of type {@code 0xDF}: {@code u8 type, u32 start, data...}
 * (bit 31 of the block length marks the second chip, as usual)</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public final class VgmExt {

    private VgmExt() {
    }

    /** the write command */
    public static final int CMD = 0xe2;

    /** the data block type of a memory load */
    public static final int DATA_BLOCK = 0xdf;

    /** the size of the extra header that carries the chip list */
    public static final int EXTRA_HEADER_SIZE = 16;

    /** Konami VRC6: the cartridge addresses 0x9000..0xb002, clock is the 2A03's (1.79 MHz) */
    public static final int VRC6 = 1;
    /** Namco 163: an address is a byte of its 128 byte ram, clock is the 2A03's */
    public static final int N163 = 2;
    /** Nintendo MMC5: the addresses 0x5000..0x5015, clock is the 2A03's */
    public static final int MMC5 = 3;
    /** MOS 6581: the registers 0x00..0x18 */
    public static final int SID_6581 = 4;
    /** MOS 8580: the registers 0x00..0x18 */
    public static final int SID_8580 = 5;
    /** Sony S-DSP: the registers 0x00..0x7f, its 64 KiB ram by data block */
    public static final int SNES = 6;

    /** a name for the used chips list */
    public static String nameOf(int type) {
        return switch (type) {
            case VRC6 -> "VRC6";
            case N163 -> "N163";
            case MMC5 -> "MMC5";
            case SID_6581 -> "SID6581";
            case SID_8580 -> "SID8580";
            case SNES -> "S-DSP";
            default -> "EXT" + type;
        };
    }
}
