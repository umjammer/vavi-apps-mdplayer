/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.nsf;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.Common;
import mdplayer.Common.EnmModel;
import mdplayer.driver.BaseDriver;
import mdplayer.lib.nsf.Nsf2;
import mdplayer.driver.BasePlugin;
import musicDriverInterface.MetaData;

import static java.lang.System.getLogger;


/**
 * Nsf Driver powered by NsfPlayer.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-04-01 nsano initial version <br>
 */
public class NsfMdDriver2 extends NsfDriver {

    private static final Logger logger = getLogger(NsfMdDriver2.class.getName());

    private final Nsf2 nsf;

    public NsfMdDriver2(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);

        this.nsf = new Nsf2();
        nsf.charset = Common.charset;
        nsf.sampleRate = setting.getOutputDevice().getSampleRate();
    }

    @Override
    public int getSongs() {
        return nsf.songs;
    }

    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        MetaData md = readHeader(buf);
        if (md != null) {
            nsf.initInfo(buf);
        }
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

        metaData = retrieveMetaData(dataBuf);

        nsf.init(dataBuf);
    }

    @Override
    public void setSong(int songNo) {
        nsf.song = songNo;
    }

    @Override
    public boolean useFds() {
        return nsf.useFds;
    }

    @Override
    public boolean useFme7() {
        return nsf.useFme7;
    }

    @Override
    public boolean useMmc5() {
        return nsf.useMmc5;
    }

    @Override
    public boolean useN106() {
        return nsf.useN106;
    }

    @Override
    public boolean useVrc6() {
        return nsf.useVrc6;
    }

    @Override
    public boolean useVrc7() {
        return nsf.useVrc7;
    }

    @Override
    public void processOneFrame() {
    }

private int CC;
private static final int INTERVAL = 1024;

    @Override
    public int render(short[] buffer, int offset, int sampleCount) {
        // TODO loop, silent detector
        short[] b = new short[sampleCount / 2];
        int r = nsf.renderer.render(b, offset, sampleCount / 2);
        for (int i = 0; i < r; i++) {
            buffer[i * 2 + 0] = b[i];
            buffer[i * 2 + 1] = b[i];
if (CC++ % INTERVAL == 0) { logger.log(Level.DEBUG, "NSF: %d, %d".formatted(b[i], b[i])); }
        }
        return r * 2;
    }

    @Override
    public boolean isNotRenderingOnPause() {
        return true;
    }

    @Override
    public String getName() {
        return "NSF";
    }
}
