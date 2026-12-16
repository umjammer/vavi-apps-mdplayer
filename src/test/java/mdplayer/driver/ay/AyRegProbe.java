package mdplayer.driver.ay;

import java.nio.file.Files;
import java.nio.file.Path;

import mdplayer.lib.ay.AY;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


/** Per second: AY register state after the frame, and how many writes changed it. Not a regression test. */
class AyRegProbe {

    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "diag")
    void dump() throws Exception {
        byte[] buf = Files.readAllBytes(Path.of(System.getProperty("diag.file")));
        int songNo = Integer.parseInt(System.getProperty("diag.song", "0"));
        int seconds = Integer.parseInt(System.getProperty("diag.limit", "120"));

        AY ay = new AY();
        ay.setZxClock();
        ay.setSampleRate(44100);
        ay.run(buf);
        AY.SongData sd = ay.songData(songNo);
        System.err.printf("songs=%d length=%d fade=%d%n", ay.information.numOfSongs, sd.songLength, sd.fadeLength);
        int[] regs = new int[16];
        int[] w = new int[3];
        ay.setup(songNo, (r, d) -> { w[0]++; if (regs[r & 15] != d) { w[1]++; regs[r & 15] = d; } }, () -> w[2]++);
        for (int s = 0; s < seconds; s++) {
            w[0] = w[1] = w[2] = 0;
            while (ay.frames < (s + 1) * 50L) ay.oneFrame();
            StringBuilder sb = new StringBuilder();
            for (int r = 0; r < 14; r++) sb.append("%02x ".formatted(regs[r]));
            System.err.printf("%3ds w=%4d chg=%4d beep=%5d  %s%n", s, w[0], w[1], w[2], sb);
        }
    }
}
