/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.smaf;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;

import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.lib.smaf.SmafFile;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;

import static java.lang.System.getLogger;


/**
 * The SMAF driver family.
 * <p>
 * {@link SmafPlugin} is typed by this family rather than by one implementation, so the
 * implementation can be picked at run time by {@link #newInstance}.
 * <p>
 * system properties
 * <ul>
 *  <li>{@code mdplayer.smaf.driver} ... {@code 2}: the MA-7 in pure java {@link SmafDriver2} (default),
 *      {@code 1}: mmftoolc.exe on an emulated PC {@link SmafDriver}</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-11-26 nsano initial version <br>
 */
public abstract class BaseSmafDriver extends BaseDriver {

    private static final Logger logger = getLogger(BaseSmafDriver.class.getName());

    /** the system property that picks the driver */
    public static final String DRIVER_KEY = "mdplayer.smaf.driver";

    protected BaseSmafDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    /** the driver class {@link #DRIVER_KEY} names, for the tests of the one not in use to skip against */
    public static Class<? extends BaseSmafDriver> driverClass() {
        return "1".equals(System.getProperty(DRIVER_KEY, "2")) ? SmafDriver.class : SmafDriver2.class;
    }

    /** creates the driver {@link #DRIVER_KEY} names */
    public static BaseSmafDriver newInstance(BasePlugin<? extends BaseDriver> plugin) {
        Class<? extends BaseSmafDriver> clazz = driverClass();
logger.log(Level.DEBUG, "smaf driver: " + clazz.getSimpleName());
        return clazz == SmafDriver.class ? new SmafDriver(plugin) : new SmafDriver2(plugin);
    }

    /**
     * Lets go of what the song is played on - the synthesizer, or the emulated machine, which is a
     * JVM-wide singleton. A song that ended by itself was never stopped (Audio#stop skips a stopped
     * plugin), so the plugin calls this on the driver before it as well.
     */
    public abstract void release();

    /**
     * Reads the song's information, null when {@code buf} is not a smaf. {@link Tag#Chip} is the
     * generation the file was made for; a driver that sounds it on something else says so itself.
     */
    public static MetaData readHeader(byte[] buf) {
        SmafFile smaf;
        try {
            smaf = SmafFile.decode(buf);
        } catch (IOException e) {
logger.log(Level.DEBUG, "not a smaf: " + e.getMessage());
            return null;
        }

        MetaData md = new MetaData();
        String title = smaf.getTitle() != null ? smaf.getTitle() : "";
        md.set(Tag.Title, title);
        md.set(Tag.TitleJ, title);
        set(md, Tag.Composer, smaf.getComposer());
        set(md, Tag.ComposerJ, smaf.getComposer());
        set(md, Tag.Maker, smaf.getCopyright());
        set(md, Tag.Note, smaf.getComment());
        md.set(Tag.NumberOfSongs, "1");
        // the driver registers no chip, so this is what names it on the fmdsp header
        md.set(Tag.Chip, smaf.getFormat().label);
        return md;
    }

    private static void set(MetaData md, Tag tag, String value) {
        if (value != null && !value.isEmpty()) {
            md.set(tag, value);
        }
    }
}
