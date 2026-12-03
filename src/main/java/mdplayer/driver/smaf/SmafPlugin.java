/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.smaf;

import mdplayer.Common;
import mdplayer.driver.BasePlugin;


/**
 * SMAF (".mmf") Plugin.
 * <p>
 * The driver is {@link SmafDriver2}, the MA-7 in pure java, unless {@code -Dmdplayer.smaf.driver=1}
 * asks for {@link SmafDriver} - mmftoolc.exe on an emulated PC. See {@link BaseSmafDriver} and the
 * readme.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-08-10 nsano initial version <br>
 *          0.01 2026-09-21 nsano SmafDriver2 <br>
 *          0.02 2026-11-26 nsano switchable by a system property <br>
 */
public class SmafPlugin extends BasePlugin<BaseSmafDriver> {

    @Override
    public void prepare() {
        // a song that ended by itself was never stopped (Audio#stop skips a stopped plugin)
        if (driverVirtual != null) {
            driverVirtual.release();
        }
        driverVirtual = BaseSmafDriver.newInstance(this);

        driverReal = null;

        super.prepare();
        initChips();
    }

    @Override
    protected void initChips() {
        // the synthesizer renders the audio itself, so no mdsound chip is registered

        driverVirtual.init(Common.EnmModel.VirtualModel,
                setting.getOutputDevice().getSampleRate() * setting.getLatencyEmulation() / 1000,
                setting.getOutputDevice().getSampleRate() * setting.getOutputDevice().getWaitTime() / 1000);
    }

    /** the synthesizer, or the emulated machine, is the song's */
    @Override
    public void stop() {
        if (driverVirtual != null) {
            driverVirtual.release();
        }
        super.stop();
    }
}
