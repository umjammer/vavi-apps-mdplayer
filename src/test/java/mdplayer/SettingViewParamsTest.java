/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.junit.jupiter.api.Test;
import vavi.util.serdes.Serdes;

import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * The visualizers' settings go through the setting file's xml. In memory: the user's file is not touched.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-22 nsano initial version <br>
 */
class SettingViewParamsTest {

    @Test
    void roundTrip() throws Exception {
        Setting.Location location = new Setting.Location();
        location.getViewParams().put("vis.magnetosphere", "5,false");
        location.getViewParams().put("vis.magnetosphereorig", "3,0.78125,825,true,false");
        Setting setting = new Setting();
        setting.setLocation(location.clone());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Serdes.Util.serialize(setting, out);
        Setting read = Serdes.Util.deserialize(new ByteArrayInputStream(out.toByteArray()), new Setting());
        assertEquals(location.getViewParams(), read.getLocation().getViewParams());

        // a file from before there were any
        String old = out.toString("UTF-8").replaceAll("(?s)<viewParams>.*?</viewParams>", "");
        read = Serdes.Util.deserialize(new ByteArrayInputStream(old.getBytes("UTF-8")), new Setting());
        assertEquals(0, read.getLocation().getViewParams().size());
    }
}
