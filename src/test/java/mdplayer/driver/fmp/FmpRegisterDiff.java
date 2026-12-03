/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fmp;

import java.io.PrintWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;

import mdplayer.Setting;
import mdplayer.emu.nise98.FileTemp;
import mdplayer.lib.fmp.FMP;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;


/**
 * Headless diagnostic: logs the OPNA writes of one fmp song, tick by tick, from FMP.COM on
 * nise98 and from the 98fmplayer port, so the two can be diffed. Not a regression test.
 * <p>
 * Run with {@code -Dvavi.test=diff -Dfmp.file=<in> -Dfmp.out=<prefix> [-Dfmp.ticks=3000]};
 * writes {@code <prefix>.1.txt} and {@code <prefix>.2.txt}, one line per tick:
 * {@code tick: reg=val ...}. ADPCM memory writes (0x108) are left out.
 */
class FmpRegisterDiff {

    @Test
    @EnabledIfSystemProperty(named = "vavi.test", matches = "diff")
    void diff() throws Exception {
        Path in = Path.of(System.getProperty("fmp.file"));
        String out = System.getProperty("fmp.out");
        int ticks = Integer.parseInt(System.getProperty("fmp.ticks", "3000"));
        if (Files.isDirectory(in)) {
            // every compiled song in it, logged into directory fmp.out
            Files.createDirectories(Path.of(out));
            try (var files = Files.list(in)) {
                for (Path f : files.filter(f -> f.getFileName().toString().toUpperCase().matches(".*\\.O[PVZ]I")).sorted().toList()) {
                    try {
                        diff(f.toString(), Path.of(out, f.getFileName().toString()).toString(), ticks);
                    } catch (Throwable t) {
                        System.err.println("FAILED " + f + ": " + t);
                    }
                }
            }
        } else {
            diff(in.toString(), out, ticks);
        }
    }

    private static void diff(String file, String out, int ticks) throws Exception {
        byte[] data = Files.readAllBytes(Path.of(file));

        // FMP.COM
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(Path.of(out + ".1.txt")))) {
            StringBuilder line = new StringBuilder();
            FMP fmp = new FMP();
            fmp.ft = new FileTemp();
            fmp.ft.saveCompiledFile = Setting.getInstance().getOther().getSaveCompiledFile();
            fmp.setSearchPath(System.getProperty("mdplayer.fmp.pvi"));
            fmp.sampleRate = 44100;
            fmp.charset = Charset.forName("MS932");
            fmp.dir = System.getProperty("mdplayer.fmp.dir");
            fmp.blockWrite = b -> {};
            fmp.setPPZ8PCMData = (a, b, c) -> {};
            fmp.setPPZ8PCMFilename = (a, b) -> {};
            fmp.setPPZ8Data = (a, b, c) -> line.append(" ppz").append(a).append(':').append(Integer.toHexString(b)).append('=').append(Integer.toHexString(c));
            fmp.opnaWrite = (p, a, d) -> {
                int port = (p & 0xff) == 0x8a ? 0 : 1;
                int reg = port << 8 | (a & 0xff);
                if (reg != 0x108) line.append(' ').append("%03x=%02x".formatted(reg, d & 0xff));
            };
            fmp.playingFileName = file;
            fmp.run(data);
            pw.println("-1:" + line);
            line.setLength(0);
            int tick = 0;
            for (long i = 0; tick < ticks && i < 44100L * 60 * 20; i++) {
                fmp.nise98.runTimer();
                if (!fmp.nise98.intTimer()) continue;
                fmp.processOneFrame(() -> {});
                pw.println(tick + ":" + line);
                line.setLength(0);
                tick++;
            }
        }

        // the port
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(Path.of(out + ".2.txt")))) {
            StringBuilder line = new StringBuilder();
            FmDriverFmp.Work work = new FmDriverFmp.Work();
            int[] regs = new int[0x200];
            work.opna_writereg = (a, d) -> {
                regs[a & 0x1ff] = d & 0xff;
                if (a != 0x108) line.append(' ').append("%03x=%02x".formatted(a & 0x1ff, d & 0xff));
            };
            work.opna_readreg = a -> regs[a & 0x1ff];
            work.opna_status = f -> 2;
            FmDriverFmp.DriverFmp fmp = new FmDriverFmp.DriverFmp();
            byte[] copy = data.clone();
            if (!FmDriverFmp.fmp_load(fmp, copy, copy.length)) throw new IllegalStateException("load");
            FmDriverFmp.fmp_init(work, fmp);
            pw.println("-1:" + line);
            line.setLength(0);
            for (int tick = 0; tick < ticks; tick++) {
                work.driver_opna_interrupt.opna_interrupt();
                pw.println(tick + ":" + line);
                line.setLength(0);
            }
        }
    }
}
