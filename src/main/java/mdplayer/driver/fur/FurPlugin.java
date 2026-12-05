/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fur;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.Common;
import mdplayer.driver.BasePlugin.Compilable;
import mdplayer.driver.BasePlugin.HasSongNo;
import mdplayer.driver.vgm.VGMPlugin;
import mdplayer.driver.vgm.VgmDriver;
import mdplayer.lib.fur.DivEngine;
import mdplayer.lib.fur.DivSong;
import mdplayer.lib.fur.FurLoader;
import mdplayer.instruments.FurDirectSoundInst;
import mdplayer.lib.fur.DirectRenderer;
import mdplayer.lib.fur.VgmExport;
import mdplayer.lib.fur.platform.Platforms;

import static java.lang.System.getLogger;


/**
 * Furnace module Plugin.
 * <p>
 * Furnace drives its chips through "dispatches" that turn tracker commands into register writes,
 * and can export a song as a VGM. That is what this does before playing: {@link #compile} runs the
 * ported engine and dispatches over the chosen sub song and records their register writes as a
 * VGM, and from there on the song is an ordinary VGM - the VGM plugin sets up the chips, the VGM
 * driver plays them.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public class FurPlugin extends VGMPlugin implements Compilable, HasSongNo {

    private static final Logger logger = getLogger(FurPlugin.class.getName());

    /** the module being played */
    private DivSong song;

    /** what the export made of it */
    private VgmExport.Result export;

    @Override
    public void setSongNo(int songNo) {
        this.songNo = songNo;
    }

    /** the module being played, null before {@link #compile} */
    public DivSong getSong() {
        return song;
    }

    /** the VGM the module was turned into and its timeline, null before {@link #compile} */
    public VgmExport.Result getExport() {
        return export;
    }

    /** turns the module's sub song {@link #songNo} into a VGM */
    @Override
    public void compile() {
        if (dataBuf == null || !FurLoader.isModule(dataBuf)) {
            return;
        }
        try {
            long t = System.currentTimeMillis();
            byte[] module = dataBuf;
            song = FurLoader.load(module);
            DivEngine engine = new DivEngine();
            engine.load(song, Common.VGMProcSampleRate, Platforms.factory());
            engine.changeSong(Math.clamp(songNo, 0, song.subsong.size() - 1));
            export = VgmExport.export(engine);
            engine.quit();
            dataBuf = export.vgm;
            // the systems the VGM leaves out play by the engine itself, on a song of their own
            int sub = Math.clamp(songNo, 0, song.subsong.size() - 1);
            boolean[] direct = export.direct;
            FurDirectSoundInst.setSource(!DirectRenderer.any(direct) ? null : new FurDirectSoundInst.Source(() -> {
                try {
                    return new DirectRenderer(FurLoader.load(module), sub, direct);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, export.timeline.size(), export.timeline.loopTick, export.volumeGain));
            if (!export.unsupported.isEmpty()) {
                logger.log(Level.WARNING, "fur: systems not played: " + export.unsupported);
            }
            logger.log(Level.DEBUG, "fur: %s, sub song %d: %d bytes of vgm, %.1f s, loop %.1f s in %d ms".formatted(
                    song.name, songNo, dataBuf.length, export.totalSamples / (double) Common.VGMProcSampleRate,
                    export.loopSamples / (double) Common.VGMProcSampleRate, System.currentTimeMillis() - t));
        } catch (IOException e) {
            throw new UncheckedIOException("fur: " + playingFileName, e);
        }
    }

    @Override
    protected VgmDriver newDriver() {
        return new FurDriver(this);
    }

    @Override
    public void prepare() {
        compile();
        super.prepare();
    }
}
