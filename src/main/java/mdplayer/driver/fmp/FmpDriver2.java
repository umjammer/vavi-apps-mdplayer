/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fmp;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import mdplayer.Common;
import mdplayer.Common.EnmModel;
import mdplayer.chips.Ppz8Chip;
import mdplayer.chips.Ym2608Chip;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.emu.common.Utils;
import mdplayer.fmdsp.FmDriverWorkSource;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp.DriverFmp;
import mdplayer.lib.fmp.fmplayer98.FmDriverFmp.Work;
import vavi.util.compat.Tuple;

import static java.lang.System.getLogger;
import static vavi.util.compat.Util.isNullOrEmpty;


/**
 * FMP, played by {@link FmDriverFmp} - 98fmplayer's reverse engineered FMP, ported to java - so
 * neither FMP.COM nor the PC-98 emulator is needed.
 * <p>
 * The driver is written against an OPNA, its timer and a PPZ8, the way 98fmplayer wires it up:
 * <ul>
 * <li>the OPNA writes go to {@link Ym2608Chip}, and their shadow answers the driver's reads</li>
 * <li>the timer is emulated here, as libopna's {@code opnatimer.c} does it: the driver programs
 * timer B and its interrupt is what moves the song on, one tick per overflow. Timer B counts
 * OPNA samples (clock / 144), 16 of them per step of register 0x26</li>
 * <li>the PPZ8 calls of a PDZF song go to {@link Ppz8Chip}, whose PPZ8 takes the same rates,
 * volumes and pans as 98fmplayer's own</li>
 * </ul>
 * The PCM the song names in its header, the PVI for the OPNA ADPCM and the PPZ for the PPZ8, is
 * looked for next to the song, then along the setting's search path and {@code mdplayer.fmp.pvi}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 * @see "https://github.com/myon98/98fmplayer"
 */
public class FmpDriver2 extends BaseFmpDriver implements FmDriverWorkSource {

    private static final Logger logger = getLogger(FmpDriver2.class.getName());

    /** what the OPNA's timers count, its sample rate */
    private static final double OPNA_RATE = getBaseClock() / 144.0;

    /** timer B counts up to this from its register value shifted by {@link #TIMERB_SHIFT} */
    private static final int TIMERB_SHIFT = 4;
    private static final int TIMERB_END = 1 << (8 + TIMERB_SHIFT);

    private static final int TIMERA_END = 1 << 10;

    /** what 98fmplayer takes a PVI's rate to be, {@code (0x49ba * 55467) >> 16} */
    private static final int PVI_RATE = 16000;

    private Work work;

    private DriverFmp fmp;

    /** the OPNA registers as last written, for {@code opna_readreg} */
    private final int[] regs = new int[0x200];

    // ----- the timer, see opnatimer.c

    private int timerA;
    private boolean timerALoad, timerAEnable;
    private int timerACnt;
    private int timerB;
    private boolean timerBLoad, timerBEnable;
    private int timerBCnt;
    /** bit 0 timer A, bit 1 timer B overflowed */
    private int timerStatus;

    /** OPNA samples owed to the timers, the fraction carried over from one frame to the next */
    private double opnaSamples;

    // ----- PCM

    private String pviName;
    private String ppzName;
    private boolean pviError;
    private boolean ppzError;

    /** the PPZ8 banks as loaded, and whether each is a PZI - which carries a rate per voice */
    private final byte[][] ppzData = new byte[2][];
    private final boolean[] ppzIsPzi = new boolean[2];

    /** the PPZ8 channels, as {@link Ppz8Chip#getInfo} says, refreshed once per tick */
    private volatile Map<String, Object> ppz8Info = Collections.emptyMap();

    public FmpDriver2(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    @Override
    public Work fmDriverWork() {
        return work;
    }

    @Override
    public void init(EnmModel model, int latency, int waitTime, Object... args) {
        // the plugin may have compiled the MML into its buffer after this driver was made
        if (plugin != null && plugin.getData() != null) dataBuf = plugin.getData();

        metaData = retrieveMetaData(dataBuf, 0);

        loopCounter = 0;
        curLoop = 0;
        stopped = false;
        this.model = model;
        frameCounter = -latency - waitTime;

        Arrays.fill(regs, 0);
        timerA = timerACnt = timerB = timerBCnt = timerStatus = 0;
        timerALoad = timerAEnable = timerBLoad = timerBEnable = false;
        opnaSamples = 0;

        work = new Work();
        work.opna_writereg = this::opnaWrite;
        work.opna_readreg = addr -> regs[addr & 0x1ff];
        work.opna_status = flag -> timerStatus;
        work.ppz8_functbl = new Ppz8Functions();
        work.ppz8 = new Ppz8View();

        initPpz8();

        fmp = new DriverFmp();
        // the driver writes into its data as it plays (the loop counters), keep the plugin's clean
        byte[] data = dataBuf.clone();
        if (!FmDriverFmp.fmp_load(fmp, data, data.length)) {
            logger.log(Level.ERROR, "not an fmp song: " + plugin.playingFileName);
            stopped = true;
            return;
        }
        // what FMP.COM sets the chip to before a song, which 98fmplayer leaves to the chip's reset:
        // the hardware LFO off and every FM channel panned to the centre
        opnaWrite(0x22, 0x00);
        for (int a : new int[] {0x0b4, 0x0b5, 0x0b6, 0x1b4, 0x1b5, 0x1b6}) opnaWrite(a, 0xc0);
        FmDriverFmp.fmp_init(work, fmp);

        pviName = cstr(work.pcmname[0]);
        ppzName = cstr(work.pcmname[1]);
        loadPvi();
        loadPpz();
logger.log(Level.DEBUG, "pvi: %s (%s), ppz: %s (%s)".formatted(pviName, pviError ? "error" : "ok", ppzName, ppzError ? "error" : "ok"));
    }

    @Override
    public void processOneFrame() {
        if (work == null || stopped) return;
        try {
            speedCounter += (double) Common.VGMProcSampleRate / setting.getOutputDevice().getSampleRate() * speed;
            while (speedCounter >= 1.0) {
                speedCounter -= 1.0;

                if (frameCounter > -1) {
                    counter++;
                    opnaSamples += OPNA_RATE / Common.VGMProcSampleRate;
                    int n = (int) opnaSamples;
                    opnaSamples -= n;
                    if (n > 0) runTimers(n);
                }
                frameCounter++;
            }
        } catch (Exception e) {
            logger.log(Level.ERROR, e.getMessage(), e);
        }
    }

    // ----- OPNA

    private void opnaWrite(int addr, int data) {
        addr &= 0x1ff;
        data &= 0xff;
        regs[addr] = data;
        switch (addr) {
        case 0x24 -> timerA = (timerA & 0x300) | data;
        case 0x25 -> timerA = (timerA & 0xff) | ((data & 3) << 8);
        case 0x26 -> {
            timerB = data;
            timerBCnt = timerB << TIMERB_SHIFT;
        }
        case 0x27 -> {
            timerALoad = (data & 0x01) != 0;
            timerBLoad = (data & 0x02) != 0;
            timerAEnable = (data & 0x04) != 0;
            timerBEnable = (data & 0x08) != 0;
            if ((data & 0x10) != 0) timerStatus &= ~1;
            if ((data & 0x20) != 0) timerStatus &= ~2;
        }
        default -> {}
        }
        // register 0x27's timer bits are the emulated timer's business, but its ch3 mode is the chip's
        plugin.chipRegister.chip(Ym2608Chip.class).write(0, addr >> 8, addr & 0xff, data, model);
    }

    /** advances the timers by {@code n} OPNA samples, calling the driver on each timer overflow */
    private void runTimers(int n) {
        if (timerALoad) {
            timerACnt += n;
            int period = TIMERA_END - timerA;
            while (timerACnt >= period) {
                timerACnt -= period;
                if (timerAEnable && (timerStatus & 1) == 0) {
                    timerStatus |= 1;
                    interrupt();
                }
            }
        }
        if (timerBLoad) {
            timerBCnt += n;
            if (timerBCnt >= TIMERB_END) {
                // reloads, and the driver writes register 0x26 again in its interrupt anyway
                timerBCnt = (timerB << TIMERB_SHIFT) + (timerBCnt - TIMERB_END);
                if (timerBEnable && (timerStatus & 2) == 0) {
                    timerStatus |= 2;
                    interrupt();
                }
            }
        }
    }

    private void interrupt() {
        ppz8Info = ppz8Chip().getInfo(0);
        work.driver_opna_interrupt.opna_interrupt();

        if (work.loop_cnt == 0xff) {
            // the song has no loop and has come to its end
            stopped = true;
        } else {
            curLoop = work.loop_cnt;
        }
        if (!work.playing) stopped = true;
    }

    // ----- PPZ8

    private Ppz8Chip ppz8Chip() {
        return plugin.chipRegister.chip(Ppz8Chip.class);
    }

    /** {@code dPort} is the PPZ8 function number, see {@code mdsound.chips.PPZ8#write} */
    private void ppz8Write(int function, int adr, int data) {
        ppz8Chip().write(0, function, adr, data, model);
    }

    private void initPpz8() {
        ppz8Write(0x00, 0, 0);
        for (int ch = 0; ch < 8; ch++) {
            ppz8Write(0x15, ch, PVI_RATE);
        }
    }

    /** 98fmplayer's {@code struct ppz8_functbl} */
    private class Ppz8Functions implements FmDriverFmp.Ppz8FuncTbl {

        @Override
        public void channel_play(int ch, int voice) {
            if (ch >= 8) return;
            // 98fmplayer's bank is the voice's bit 7, the PPZ8 call's is bit 15
            int bank = (voice >> 7) & 1;
            int num = voice & 0x7f;
            ppz8Write(0x15, ch, voiceRate(bank, num));
            ppz8Write(0x01, ch, (bank << 15) | num);
        }

        @Override
        public void channel_stop(int ch) {
            if (ch >= 8) return;
            ppz8Write(0x02, ch, 0);
        }

        @Override
        public void channel_volume(int ch, int vol) {
            if (ch >= 8 || vol >= 16) return;
            ppz8Write(0x07, ch, vol);
        }

        @Override
        public void channel_freq(int ch, long freq) {
            if (ch >= 8) return;
            ppz8Write(0x0b, ch, (int) freq);
        }

        @Override
        public void channel_loopoffset(int ch, long startoff, long endoff) {
            if (ch >= 8) return;
            ppz8Write(0x0e + (ch << 8), (int) startoff, (int) endoff);
        }

        @Override
        public void channel_pan(int ch, int pan) {
            if (ch >= 8 || pan >= 10) return;
            ppz8Write(0x13, ch, pan);
        }
    }

    /** the rate voice {@code num} of PPZ8 bank {@code bank} was sampled at */
    private int voiceRate(int bank, int num) {
        byte[] data = ppzData[bank];
        if (!ppzIsPzi[bank] || data == null) return PVI_RATE;
        int p = 0x20 + 18 * num + 16;
        if (p + 1 >= data.length) return PVI_RATE;
        int rate = (data[p] & 0xff) | ((data[p + 1] & 0xff) << 8);
        return rate != 0 ? rate : PVI_RATE;
    }

    /** what the driver's status display asks of the PPZ8, {@code struct ppz8} in 98fmplayer */
    private class Ppz8View implements FmDriverFmp.Ppz8Status {

        @Override
        public int voice(int ch) {
            return ppz8Info.get("channels." + ch + ".flg16") instanceof Integer i ? i : 0;
        }

        @Override
        public boolean playing(int ch) {
            return ppz8Info.get("channels." + ch + ".playing") instanceof Boolean b && b;
        }
    }

    // ----- PCM files

    /** the PVI the header names, into the OPNA's ADPCM memory */
    private void loadPvi() {
        if (isNullOrEmpty(pviName)) return;
        byte[] pvi = readPcm(pviName, ".PVI");
        pviError = pvi == null || !FmDriverFmp.fmp_adpcm_load(work, pvi, pvi.length);
    }

    /** the PPZ the header names, a PVI (or failing that a PZI) into PPZ8 bank 0 */
    private void loadPpz() {
        if (isNullOrEmpty(ppzName)) return;
        byte[] data = readPcm(ppzName, ".PVI");
        boolean pzi = false;
        if (data == null) {
            data = readPcm(ppzName, ".PZI");
            pzi = data != null;
        }
        if (data == null) {
            ppzError = true;
            return;
        }
        ppzData[0] = data;
        ppzIsPzi[0] = pzi;
        ppz8Chip().writePcm(0, 0, pzi ? 1 : 0, new byte[][] {data, null}, model);
        ppzError = false;
    }

    /**
     * Reads PCM file {@code name + ext}: one the format already found, then next to the song, then
     * along the search paths. FMP names its PCM in upper case 8.3, so the match ignores the case.
     */
    private byte[] readPcm(String name, String ext) {
        String fileName = name.trim() + ext;

        if (plugin.getExtendFiles() != null) {
            for (Tuple<String, byte[]> extendFile : plugin.getExtendFiles()) {
                if (extendFile.getItem1().equalsIgnoreCase(fileName) && extendFile.getItem2() != null) {
                    return extendFile.getItem2();
                }
            }
        }

        for (Path dir : searchPaths()) {
            Path path = Utils.fileExistsIgnoreCase(dir.resolve(fileName));
            if (path != null) {
                try {
logger.log(Level.DEBUG, "pcm: " + path);
                    return Files.readAllBytes(path);
                } catch (IOException e) {
                    logger.log(Level.WARNING, e.getMessage(), e);
                }
            }
        }
logger.log(Level.INFO, "no pcm: " + fileName);
        return null;
    }

    private List<Path> searchPaths() {
        List<Path> result = new ArrayList<>();
        if (plugin.playingFileName != null) {
            Path parent = Path.of(plugin.playingFileName).toAbsolutePath().getParent();
            if (parent != null) result.add(parent);
        }
        for (String paths : new String[] {setting.getFileSearchPathList(), System.getProperty("mdplayer.fmp.pvi")}) {
            if (isNullOrEmpty(paths)) continue;
            Arrays.stream(paths.split(";")).filter(p -> !p.isBlank()).map(Path::of).forEach(result::add);
        }
        return result;
    }

    private static String cstr(char[] s) {
        int len = 0;
        while (len < s.length && s[len] != 0) len++;
        return new String(s, 0, len).trim();
    }

    @Override
    public String pcmFilename(int index) {
        return switch (index) {
            case 0 -> pviName;
            case 1 -> ppzName;
            default -> null;
        };
    }

    @Override
    public boolean pcmError(int index) {
        return switch (index) {
            case 0 -> pviError;
            case 1 -> ppzError;
            default -> false;
        };
    }
}
