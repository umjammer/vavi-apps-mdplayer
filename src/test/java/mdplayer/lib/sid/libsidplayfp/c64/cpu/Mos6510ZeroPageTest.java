/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.lib.sid.libsidplayfp.c64.cpu;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import mdplayer.lib.sid.Sid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * A zero page operand of $80 or above was sign extended from the java byte, so {@code STA $fc}
 * went to $fffc and {@code LDA ($fc),y} read its pointer from the KERNAL vector there.
 * Cantina_Band.sid kept its per voice pointer at $fc/$fd and played all three voices alike.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-13 nsano initial version <br>
 */
class Mos6510ZeroPageTest {

    /** a PSID v2 whose play routine writes $0a to $d418 through the zero page pointer $fc/$fd */
    static byte[] psid() {
        byte[] code = {
                // init $1000: $fc/$fd = $d400
                (byte) 0xa9, 0x00, (byte) 0x85, (byte) 0xfc,       // LDA #$00, STA $fc
                (byte) 0xa9, (byte) 0xd4, (byte) 0x85, (byte) 0xfd, // LDA #$d4, STA $fd
                0x60,                                               // RTS
                // play $1009: ($fc),y = $d418
                (byte) 0xa0, 0x18,                                  // LDY #$18
                (byte) 0xa9, 0x0a,                                  // LDA #$0a
                (byte) 0x91, (byte) 0xfc,                           // STA ($fc),y
                0x60,                                               // RTS
        };
        byte[] b = new byte[0x7c + code.length];
        b[0] = 'P'; b[1] = 'S'; b[2] = 'I'; b[3] = 'D';
        b[5] = 2;                       // version
        b[7] = 0x7c;                    // data offset
        b[8] = 0x10; b[9] = 0x00;       // load address
        b[10] = 0x10; b[11] = 0x00;     // init address
        b[12] = 0x10; b[13] = 0x09;     // play address
        b[15] = 1;                      // songs
        b[17] = 1;                      // start song
        byte[] name = "zp".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(name, 0, b, 0x16, name.length);
        System.arraycopy(code, 0, b, 0x7c, code.length);
        return b;
    }

    @Test
    void testIndirectThroughHighZeroPage() {
        Sid sid = new Sid();
        sid.init(psid(), null, null, null, 5000, 44100, 1, 0, 0, false, false);
        List<Integer> writes = new ArrayList<>();
        sid.engine.setSidWriteListener((addr, data) -> writes.add(((addr & 0x1f) << 8) | (data & 0xff)));

        short[] buf = new short[4096];
        for (int i = 0; i < 20; i++) sid.engine.play(buf, buf.length);

        assertTrue(writes.contains(0x180a), "no $0a written to $d418: " + writes);
    }
}
