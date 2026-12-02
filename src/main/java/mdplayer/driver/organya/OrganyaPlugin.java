/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.organya;

import mdplayer.Common;
import mdplayer.driver.BasePlugin;


/**
 * Organya (Org Maker, Cave Story) Plugin.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
public class OrganyaPlugin extends BasePlugin<OrganyaDriver> {

    @Override
    public void prepare() {
        driverVirtual = new OrganyaDriver(this);

        driverReal = null;

        super.prepare();
        initChips();
    }

    @Override
    protected void initChips() {
        // organya mixes its own wave tables and drum samples, no emulated chips are used

        driverVirtual.init(Common.EnmModel.VirtualModel,
                setting.getOutputDevice().getSampleRate() * setting.getLatencyEmulation() / 1000,
                setting.getOutputDevice().getSampleRate() * setting.getOutputDevice().getWaitTime() / 1000);
    }
}
