/*
 * This file instanceof part of libsidplayfp, a Sid player engine.
 *
 * Copyright 2011-2013 Leandro Nini <drfiemost@users.sourceforge.net>
 * Copyright 2007-2010 Antti Lankila
 * Copyright 2001 Simon White
 *
 * This program instanceof free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 *
 * This program instanceof distributed : the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR a PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package mdplayer.lib.sid.libsidplayfp.builders.resid_builder;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.lib.sid.libsidplayfp.SidEmu;
import mdplayer.lib.sid.libsidplayfp.sidplayfp.SidBuilder;

import static java.lang.System.getLogger;


/**
 * ReSid Builder Class
 */
public class ReSidBuilder extends SidBuilder {

    private static final Logger logger = getLogger(ReSidBuilder.class.getName());

    private final double sampleRate;

    public ReSidBuilder(String name, double sampleRate) {
        super(name);

        this.sampleRate = sampleRate;
    }

    /**
     * Available sids.
     *
     * @return the number of available sids, 0 = endless.
     */
    @Override
    public int availDevices() {
        return 0;
    }

    /** Create a new Sid emulation. */
    @Override
    public int create(int sids) {
        status = true;

        // Check available devices
        int count = availDevices();

        if (count != 0 && (count < sids))
            sids = count;

        for (count = 0; count < sids; count++) {
            try {
                sidObjs.add(new ReSid(this, sampleRate));
            }
            // Memory alloc failed?
            catch (Exception e) {
                logger.log(Level.ERROR, e.getMessage(), e);
                errorBuffer = name() + " ERROR: Unable to create ReSid Object";
                status = false;
                break;
            }
        }
        return count;
    }

    @Override
    public String credits() {
        return ReSid.getCredits();
    }

    @Override
    public void filter(boolean enable) {
        for (SidEmu o : sidObjs) {
            ((ReSid) o).filter(enable); // So that's what it means?
        }
    }

    public void bias(double dac_bias) {
        for (SidEmu o : sidObjs) {
            ((ReSid) o).bias(dac_bias); // So that's what it means?
        }
    }
}
