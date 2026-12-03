/*
 * Copyright (c) 2025 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.nsf;

import java.io.ByteArrayOutputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.Common;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.lib.nsf.Nsf;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;
import vavi.util.ByteUtil;

import static java.lang.System.getLogger;


/**
 * The NSF driver family.
 * <p>
 * {@link NSFPlugin} is typed by this family rather than by one implementation, so the
 * implementation can be picked at run time by {@link #newInstance}.
 * <p>
 * system properties
 * <ul>
 *  <li>{@code mdplayer.nsf.driver} ... {@code 1}: NP {@link NsfMdDriver} (default),
 *      {@code 2}: NsfPlayer {@link NsfMdDriver2}</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2025-02-16 nsano initial version <br>
 */
public abstract class NsfDriver extends BaseDriver {

    private static final Logger logger = getLogger(NsfDriver.class.getName());

    protected NsfDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    /** creates the driver {@code mdplayer.nsf.driver} names */
    public static NsfDriver newInstance(BasePlugin<? extends BaseDriver> plugin) {
        String driver = System.getProperty("mdplayer.nsf.driver", "1");
logger.log(Level.DEBUG, "nsf driver: " + driver);
        return switch (driver) {
            case "2" -> new NsfMdDriver2(plugin);
            default -> new NsfMdDriver(plugin);
        };
    }

    public abstract void setSong(int songNo);

    public abstract boolean useFds();

    public abstract boolean useFme7();

    public abstract boolean useMmc5();

    public abstract boolean useN106();

    public abstract boolean useVrc6();

    public abstract boolean useVrc7();

    public abstract int getSongs();

    /** reads the NESM header, null when {@code buf} is not an nsf (NSFe is not supported) */
    public static MetaData readHeader(byte[] buf) {
        if (buf == null || buf.length < 4 || ByteUtil.readLeInt(buf, 0) != Nsf.FCC_NSF) {
            logger.log(Level.WARNING, "NSFe not supported.");
            return null;
        }

        if (buf.length < 0x80) { // no header?
            logger.log(Level.WARNING, "no header?");
            return null;
        }

        String title = string(buf, 0x0e);
        String artist = string(buf, 0x2e);
        String copyright = string(buf, 0x4e);

        MetaData md = new MetaData();
        md.set(Tag.GameTitle, title);
        md.set(Tag.GameTitleJ, title);
        md.set(Tag.Composer, artist);
        md.set(Tag.ComposerJ, artist);
        md.set(Tag.Title, title);
        md.set(Tag.TitleJ, title);
        md.set(Tag.GameSystem, copyright);
        md.set(Tag.GameSystemJ, copyright);
        md.set(Tag.NumberOfSongs, String.valueOf(buf[0x06] & 0xff));
        return md;
    }

    /** a 32 byte, nul terminated header field, as Nsf#initInfo reads it */
    private static String string(byte[] buf, int offset) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        for (int i = 0; i < 32 && buf[offset + i] != 0; i++) {
            baos.write(buf[offset + i]);
        }
        return baos.toString(Common.charset);
    }
}
