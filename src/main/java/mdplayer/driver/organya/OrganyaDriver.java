/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.organya;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.Common.EnmModel;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.lib.organya.PlaybackEngine;
import mdplayer.lib.organya.Song;
import mdplayer.lib.organya.SoundBank;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;

import static java.lang.System.getLogger;


/**
 * OrganyaDriver.
 * <p>
 * Organya (Pixel's Org Maker, Cave Story) plays wave tables and drum samples
 * through DirectSound buffers, so there is no chip: like the hvl driver, this
 * overrides {@link #render} with organism's software mixer.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
public class OrganyaDriver extends BaseDriver {

    private static final Logger logger = getLogger(OrganyaDriver.class.getName());

    private PlaybackEngine engine;

    public OrganyaDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    public OrganyaDriver() {
        this(null); // gross
    }

    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        Song.Version version = Song.versionOf(buf);
        if (version == null) return null;

        MetaData md = new MetaData();
        // an org carries no title, the file name is all there is
        md.set(Tag.Title, "");
        md.set(Tag.Note, "Org-0%d".formatted(version.ordinal() + 1));
        md.set(Tag.NumberOfSongs, "1");
        return md;
    }

    @Override
    public void init(EnmModel model, int latency, int waitTime, Object... args) {
        this.model = model;
        this.latency = latency;
        this.waitTime = waitTime;

        if (model == EnmModel.RealModel) {
            stopped = true;
            curLoop = 9999;
            return;
        }

        counter = 0;
        totalCounter = 0;
        loopCounter = 0;
        curLoop = 0;
        stopped = false;
        frameCounter = -latency - waitTime;
        speed = 1;
        speedCounter = 0;

        // a compiling plugin may have replaced the data since the constructor, see BaseDriver#dataBuf
        if (plugin != null) dataBuf = plugin.getData();

        metaData = retrieveMetaData(dataBuf);

        try {
            Song song = Song.load(dataBuf);
            engine = new PlaybackEngine(song, SoundBank.getDefault(), setting.getOutputDevice().getSampleRate());
        } catch (IOException e) {
            logger.log(Level.ERROR, e.getMessage(), e);
            throw new IllegalStateException("not an organya file", e);
        }

        loopCounter = engine.getLoopFrames();
        totalCounter = engine.getIntroFrames() + loopCounter;
        logger.log(Level.DEBUG, "organya: %s, wait %d, loop %d..%d".formatted(engine.song.version, engine.song.wait, engine.song.loopStart, engine.song.loopEnd));
    }

    @Override
    public void processOneFrame() {
        if (model == EnmModel.RealModel) return;
        try {
            speedCounter += speed;
            while (speedCounter >= 1.0 && !stopped) {
                speedCounter -= 1.0;
                if (frameCounter > -1) {
                    counter++;
                } else {
                    frameCounter++;
                }
            }
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
        }
    }

    @Override
    public int render(short[] b, int offset, int length) {
        if (engine == null) {
            return length;
        }
        if (frameCounter < 0) {
            frameCounter += length / 2;
            return length;
        }

        int frames = length / 2;
        engine.renderTo(b, offset, frames);
        for (int i = 0; i < frames; i++) {
            processOneFrame();
            fireEventHappened(this, "wave.buffer", b[offset + i * 2], b[offset + i * 2 + 1]);
        }
        curLoop = engine.loops;

        return frames * 2;
    }

    /**
     * The player's tracks, for the visualizer: organya registers no chip.
     *
     * @return null before the song has started
     */
    public PlaybackEngine getEngine() {
        return engine;
    }
}
