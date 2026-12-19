/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.ay;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

import mdplayer.Setting;
import mdplayer.Setting.ChipType2;
import mdplayer.chips.Ay8910Chip;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * The state a song finds the AY in.
 */
class AyResetTest {

    private boolean[] useEmu;

    @BeforeEach
    void setup() {
        useEmu = type().getUseEmu();
    }

    @AfterEach
    void teardown() {
        type().setUseEmu(useEmu);
    }

    private static ChipType2 type() {
        return Setting.getInstance().getAY8910Type()[0];
    }

    /** a one song file that plays a steady note on channel A, and never writes the mixer */
    private static byte[] song() {
        ByteArrayOutputStream code = new ByteArrayOutputStream();
        int[][] writes = {{0, 0x00}, {1, 0x01}, {8, 0x0f}};
        for (int[] w : writes) {
            code.writeBytes(new byte[] {
                    0x01, (byte) 0xfd, (byte) 0xff, 0x3e, (byte) w[0], (byte) 0xed, 0x79, // ld bc,#fffd; ld a,reg; out (c),a
                    0x06, (byte) 0xbf, 0x3e, (byte) w[1], (byte) 0xed, 0x79}); // ld b,#bf; ld a,value; out (c),a
        }
        code.write(0xc9); // ret

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.writeBytes("ZXAYEMUL".getBytes());
        file.writeBytes(new byte[] {
                0, 3, 0, 0, 0, 12, 0, 10, 0, 0, 0, 2, // 8: versions, author and misc -> 24, one song -> 20
                0, 4, 0, 4, // 20: song name -> 24, song data -> 26
                0, 0, // 24: empty string
                0, 1, 2, 3, 0, 0, 0, 0, 0, 0, 0, 4, 0, 8, // 26: channels, no length, registers, points -> 40, blocks -> 46
                (byte) 0xc0, 0, (byte) 0x80, 0, (byte) 0x80, 0, // 40: stack, init, interrupt
                (byte) 0x80, 0, 0, (byte) code.size(), 0, 4, 0, 0}); // 46: the block at #8000 -> 54
        file.writeBytes(code.toByteArray());
        return file.toByteArray();
    }

    @Test
    @DisplayName("a tune that never writes the mixer sounds on every emulator")
    void testMixerOpen() throws Exception {
        for (int variant = 0; variant < 3; variant++) mixerOpen(variant);
    }

    @SuppressWarnings("unchecked")
    private static void mixerOpen(int variant) throws Exception {
        boolean[] only = new boolean[3];
        only[variant] = true;
        type().setUseEmu(only);

        AyFileFormat format = new AyFileFormat();
        format.load(new ByteArrayInputStream(song()), null);
        var plugin = (BasePlugin<? extends BaseDriver>) format.getPlugin();
        plugin.setParams(format, Map.of("fileName", "test.ay"));
        plugin.prepare();
        plugin.stopped = false;

        int[] regs = (int[]) plugin.chipRegister.chip(Ay8910Chip.class).getInfo(0).get("register");
        assertEquals(0, regs[7] & 0xff);

        // past the wait before the song and its first note, the level must go on moving
        short[] buffer = new short[4];
        for (int i = 0; i < 44100 / 2; i++) plugin.getDriver().render(buffer, 0, buffer.length);
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int i = 0; i < 4410; i++) {
            plugin.getDriver().render(buffer, 0, buffer.length);
            min = Math.min(min, buffer[0]);
            max = Math.max(max, buffer[0]);
        }
        assertTrue(max - min > 100, "variant " + variant + ": " + min + " .. " + max);
    }
}
