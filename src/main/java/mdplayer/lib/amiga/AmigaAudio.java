/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.amiga;

/**
 * The part of an Amiga that {@link Paula}'s audio needs: chip ram, DMACON, and the audio DMA of
 * Agnus, clocked a colour clock (CCK, two master cycles) at a time.
 * <p>
 * A line is 227 CCK (NTSC alternates 227 and 228). Agnus loads Paula's DMA requests (the DMAL) at
 * CCK 0 and gives the audio channels the slots at CCK 13, 15, 17 and 19 (AmiJa's
 * {@code AbstractAgnus}); a slot reads the word at the channel's pointer and hands it to Paula. No
 * CPU, Copper or bitplane DMA competes for the bus.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public final class AmigaAudio {

    /** chip ram, the most an ECS Agnus addresses */
    public static final int RAM_SIZE = 1 << 21;

    private static final int SLOT_AUDIO_0 = 13;

    private final byte[] chipRam = new byte[RAM_SIZE];
    private final Paula paula = new Paula();
    private final boolean ntsc;
    private int cck;
    private boolean longLine;
    private int dmacon;

    /** @param ntsc whether the lines alternate 227 and 228 CCK (NTSC) or are all 227 (PAL) */
    public AmigaAudio(boolean ntsc) {
        this.ntsc = ntsc;
    }

    public Paula paula() {
        return paula;
    }

    public byte[] chipRam() {
        return chipRam;
    }

    /** a write to a custom register, {@code $DFF000 + reg}: DMACON, INTREQ, ADKCON, AUDx */
    public void write(int reg, int value) {
        reg &= 0x1fe;
        value &= 0xffff;
        switch (reg) {
            case 0x96 -> {
                if ((value & 0x8000) != 0) dmacon |= value & 0x7fff;
                else dmacon &= ~value;
                paula.setAudioDmaEnabledMask(dmacon);
            }
            case 0x9c -> paula.setINTREQ(value);
            case 0x9e -> paula.setADKCON(value);
            default -> {
                if (reg >= 0xa0 && reg < 0xe0) paula.writeAudioRegister(reg, value);
            }
        }
    }

    private int lineLength() {
        return ntsc && longLine ? 228 : 227;
    }

    private void nextCck(int n) {
        cck += n;
        if (cck >= lineLength()) {
            cck = 0;
            longLine = !longLine;
        }
    }

    private void slot(int chan) {
        // Agnus runs the audio slots while DMAEN and any AUDxEN are on
        if ((dmacon & 0x200) == 0 || (dmacon & 0xf) == 0 || !paula.isAudioDmaRequest(chan)) return;
        int a = paula.getAudioDmaAddress(chan) & (RAM_SIZE - 2);
        paula.receiveAudioDmaWord(chan, ((chipRam[a] & 0xff) << 8) | (chipRam[a + 1] & 0xff));
    }

    /** runs {@code n} colour clocks */
    public void run(int n) {
        while (n > 0) {
            if (cck == 0) {
                paula.latchDmaRequests();
            } else if (cck >= SLOT_AUDIO_0 && cck <= SLOT_AUDIO_0 + 6) {
                if (((cck - SLOT_AUDIO_0) & 1) == 0) slot((cck - SLOT_AUDIO_0) >> 1);
            } else {
                // nothing happens on the bus until the slots or the next line
                int until = cck < SLOT_AUDIO_0 ? SLOT_AUDIO_0 : lineLength();
                int k = Math.min(n, until - cck);
                paula.tick(2 * k);
                nextCck(k);
                n -= k;
                continue;
            }
            paula.tick(2);
            nextCck(1);
            n--;
        }
    }
}
