/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.ay;

import java.io.BufferedInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import mdplayer.PlayList.Music;
import mdplayer.Setting;
import mdplayer.SilenceDetector;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.driver.FileFormat;
import vavi.util.archive.Archives;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


/**
 * When, and by what, does each .ay song end: the driver itself, or the output going silent (what
 * {@link mdplayer.Audio} would fade on)? diag.file is a file or a directory. Not a regression test.
 */
class AyEndProbe {

    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "diag")
    void probe() throws Exception {
        Path root = Path.of(System.getProperty("diag.file"));
        int limit = Integer.parseInt(System.getProperty("diag.limit", "330"));
        int rate = Setting.getInstance().getOutputDevice().getSampleRate();

        int[] count = new int[4]; // driver, silence, limit, failed
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : files.filter(f -> f.toString().toLowerCase().endsWith(".ay")).sorted().toList()) {
                String file = p.toString();
                try {
                    FileFormat format = FileFormat.getFileFormat(file);
                    format.load(Archives.getInputStream(new BufferedInputStream(Files.newInputStream(p))), null);
                    List<Music> musics = format.getMusic(file, format.getData(), null, null, null);

                    @SuppressWarnings("unchecked")
                    var plugin = (BasePlugin<? extends BaseDriver>) format.getPlugin();
                    plugin.setParams(format, Map.of("fileName", file, "songNo", Math.max(0, musics.getFirst().songNo)));
                    plugin.prepare();
                    plugin.stopped = false;
                    plugin.paused = false;
                    plugin.fadeout = false;

                    BaseDriver driver = plugin.getDriver();
                    SilenceDetector sd = new SilenceDetector();
                    sd.reset(rate);
                    short[] buffer = new short[1024];
                    long n = 0;
                    String by = "limit";
                    for (; n < (long) limit * rate; n += buffer.length / 2) {
                        if (driver.stopped) { by = "driver"; break; }
                        driver.render(buffer, 0, buffer.length);
                        if (sd.update(buffer, 0, buffer.length)) { by = "silence"; break; }
                    }
                    count[switch (by) { case "driver" -> 0; case "silence" -> 1; default -> 2; }]++;
                    System.err.printf("%-7s %6.1fs %s%n", by, n / (double) rate, root.relativize(p).toString().isEmpty() ? file : root.relativize(p));
                } catch (Exception | StackOverflowError e) {
                    count[3]++;
                    System.err.println("FAILED " + file + ": " + e);
                }
            }
        }
        System.err.printf("--- driver=%d silence=%d limit=%d failed=%d%n", count[0], count[1], count[2], count[3]);
    }
}
