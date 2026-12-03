/*
 * Copyright (c) 2025 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.sid;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.lib.sid.Sid;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;
import vavi.util.ByteUtil;

import static java.lang.System.getLogger;


/**
 * The SID driver family.
 * <p>
 * {@link SIDPlugin} is typed by this family rather than by one implementation, so the
 * implementation can be picked at run time by {@link #newInstance}. Another plugin that grows a
 * second driver can do the same: one abstract family class as its {@code BasePlugin} type
 * parameter, and one switch where the plugin creates its driver.
 * <p>
 * system properties
 * <ul>
 *  <li>{@code mdplayer.sid.driver} ... {@code 1}: libsidplayfp port {@link SidMdDriver} (default),
 *      {@code 2}: {@link SidMdDriver2}</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2025-02-16 nsano initial version <br>
 */
public abstract class SidDriver extends BaseDriver {

    private static final Logger logger = getLogger(SidDriver.class.getName());

    /** the number of sub-songs, from the header */
    protected int songs;

    protected SidDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    /** creates the driver {@code mdplayer.sid.driver} names */
    public static SidDriver newInstance(BasePlugin<? extends BaseDriver> plugin) {
        String driver = System.getProperty("mdplayer.sid.driver", "1");
logger.log(Level.DEBUG, "sid driver: " + driver);
        return switch (driver) {
            case "2" -> new SidMdDriver2(plugin);
            default -> new SidMdDriver(plugin);
        };
    }

    public abstract Integer[][] getRegisterFromSid();

    public abstract Map<String, Object> getInfo();

    public int getSongs() {
        return songs;
    }

    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        MetaData md = readHeader(buf);
        if (md != null) {
            songs = ByteUtil.readBeShort(buf, 0x0e) & 0xffff;
        }
        return md;
    }

    /** reads the PSID/RSID header, null when {@code buf} is not a sid */
    public static MetaData readHeader(byte[] buf) {
        if (buf == null || buf.length < 0x76) return null;

        int fcc = ByteUtil.readLeInt(buf, 0);
        if (fcc != Sid.FCC_PSID && fcc != Sid.FCC_RSID) {
            return null;
        }

        MetaData md = new MetaData();
        md.set(Tag.Title, string(buf, 0x16));
        md.set(Tag.Composer, string(buf, 0x36));
        md.set(Tag.Note, string(buf, 0x56));
        md.set(Tag.NumberOfSongs, String.valueOf(ByteUtil.readBeShort(buf, 0x0e) & 0xffff));
        return md;
    }

    /** a 32 byte, nul padded header field */
    private static String string(byte[] buf, int offset) {
        String s = new String(buf, offset, 32, StandardCharsets.US_ASCII);
        int idx = s.indexOf((char) 0);
        return (idx != -1 ? s.substring(0, idx) : s).trim();
    }
}
