/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.sid;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.Map;

import mdplayer.Common.EnmModel;
import mdplayer.chips.SidChip;
import mdplayer.driver.BaseDriver;
import mdplayer.lib.sid.Sid2;
import mdplayer.driver.BasePlugin;

import static java.lang.System.getLogger;


/**
 * SidMdDriver2.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-03-31 nsano initial version <br>
 */
public class SidMdDriver2 extends SidDriver {

    private static final Logger logger = getLogger(SidMdDriver2.class.getName());

    private final Sid2 sid;

    public SidMdDriver2(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);

        this.sid = new Sid2();
    }

    /**
     * @param args 0: songNo
     */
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

        sid.song = (int) args[0];

        sid.init(dataBuf, setting.getOutputDevice().getSampleRate());

        plugin.chipRegister.chip(SidChip.class).setDriver(this);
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
            //Stopped = !isPlaying();
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
        }
    }

    @Override
    public Integer[][] getRegisterFromSid() {
        return null;
    }

    @Override
    public Map<String, Object> getInfo() {
        return Map.of();
    }

private int CC;
private static final int INTERVAL = 1024;

    @Override
    public int render(short[] buffer, int offset, int sampleCount) {
        if (frameCounter < 0) {
            frameCounter += sampleCount / 2;
            return sampleCount;
        }

        int c = 0;

        try {
            sid.pull(sampleCount);
            for (int i = 0; i < sampleCount / 2 && !sid.deque.isEmpty(); i++) {
                processOneFrame();
                buffer[c + 0] = sid.deque.take();
                buffer[c + 1] = sid.deque.take();
if (CC++ % INTERVAL == 0) {
 logger.log(Level.DEBUG, "SID: %d, %d".formatted(buffer[c + 0], buffer[c + 1]));
}
                fireEventHappened(this, "wave.buffer", buffer[c + 0], buffer[c + 1]);
                c += 2;
            }
        } catch (InterruptedException e) {
            logger.log(Level.ERROR, e.getMessage(), e);
        }

        return c;
    }

    @Override
    public boolean isNotRenderingOnPause() {
        return true;
    }

    @Override
    public String getName() {
        return "SID";
    }
}
