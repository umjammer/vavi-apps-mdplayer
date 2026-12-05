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
    /**
     * Commodore Amiga, Paula: the custom registers {@code $DFF000 + reg} (AUDx, DMACON, ADKCON,
     * INTREQ), 16 bit each, sent as two writes, the high byte to the odd address first, then the low
     * byte to the even one, which writes the register. the chip ram by data block. clock is the
     * colour clock (3.58 MHz NTSC, 3.55 MHz PAL). above the registers, pseudo registers:
     * $300 the LED filter (bit 0), $302 the model (0 A500, 1 A1200), $304 the stereo separation
     * (0..127), $310 + x * 16 + 0, 2, 4 the location (high, low) and length of channel x's next
     * block, written to AUDxLC/AUDxLEN once the channel has loaded its pointer
     */
    public static final int AMIGA = 7;

    /**
     * ESS ESFM, native mode: the registers 0x000..0x7ff, clock 14.32 MHz (a sample is clock / 288).
     * the pseudo register {@link #ESFM_REVISION} picks the revision (0 clips, 1 overflows as the
     * ES1869 and later do). the writes reach the chip one a sample, as in furnace
     */
    public static final int ESFM = 8;

    /** see {@link #ESFM} */
    public static final int ESFM_REVISION = 0x800;

    /**
     * Commander X16 VERA, its PSG and PCM: the registers 0x00..0x3f (PSG), 0x40 AUDIO_CTRL, 0x41
     * AUDIO_RATE, 0x42 AUDIO_DATA, clock 25 MHz (a sample is clock / 512). the samples by data block.
     * furnace keeps the FIFO fed itself, so does the chip, with the pseudo registers:
     * {@link #VERA_CHIP_TYPE}, {@link #VERA_FEED_PAN}, {@link #VERA_FEED_POS},
     * {@link #VERA_FEED_SAMPLE}, {@link #VERA_FEED_CTRL}
     */
    public static final int VERA = 9;

    /** see {@link #VERA}: the PSG's revision, 0..3 (furnace's chip type) */
    public static final int VERA_CHIP_TYPE = 0x100;
    /** see {@link #VERA}: the feed's pan, bit 0 left, bit 1 right */
    public static final int VERA_FEED_PAN = 0x101;
    /** see {@link #VERA}: 3 bytes, low first, the frame the feed reads next, set by the last */
    public static final int VERA_FEED_POS = 0x104;
    /**
     * see {@link #VERA}: 16 bytes, each a 32 bit little endian value: the sample's ram address, its
     * frames, its loop start and loop end, taken by {@link #VERA_FEED_CTRL}
     */
    public static final int VERA_FEED_SAMPLE = 0x108;
    /** see {@link #VERA}: bit 0 16 bit, bit 1 loops, starting the feed; bit 7 stops it */
    public static final int VERA_FEED_CTRL = 0x118;

    /**
     * tildearrow's Sound Unit: the registers 0x00..0xff (32 a channel, the C struct's bytes), clock
     * 1.236 MHz (a sample is clock / 4), the sample memory by data block. the pseudo register
     * {@link #SU_CONFIG} sets the memory size and the PDM output and resets the chip
     */
    public static final int SOUND_UNIT = 10;

    /** see {@link #SOUND_UNIT}: bit 0 64 KiB of sample memory (else 8), bit 1 PDM; resets the registers */
    public static final int SU_CONFIG = 0x100;

    /**
     * furnace's systems that play without VGM ({@code mdplayer.lib.fur.DirectRenderer}): the player
     * runs the engine itself, alongside the VGM. clock 44100. a tick's start is marked by the writes
     * {@link #FUR_DIRECT_TICK} + 0, 1, 2: the tick's index, low byte first, taken by the last
     */
    public static final int FUR_DIRECT = 11;

    /** see {@link #FUR_DIRECT} */
    public static final int FUR_DIRECT_TICK = 0;

    /** the most chip ram an Amiga has */
    public static final int AMIGA_RAM_SIZE = 1 << 21;

    /** a name for the used chips list */
    public static String nameOf(int type) {
        return switch (type) {
            case VRC6 -> "VRC6";
            case N163 -> "N163";
            case MMC5 -> "MMC5";
            case SID_6581 -> "SID6581";
            case SID_8580 -> "SID8580";
            case SNES -> "S-DSP";
            case AMIGA -> "Paula";
            case ESFM -> "ESFM";
            case VERA -> "VERA";
            case SOUND_UNIT -> "SoundUnit";
            case FUR_DIRECT -> "Furnace";
            default -> "EXT" + type;
        };
    }
}
