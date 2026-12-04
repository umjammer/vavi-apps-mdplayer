/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fur;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.LinkedHashSet;
import java.util.Set;

import mdplayer.driver.BasePlugin;
import mdplayer.driver.BaseDriver;
import mdplayer.driver.vgm.VgmDriver;
import mdplayer.fmdsp.DriverChannelsSource;
import mdplayer.lib.fur.DivSong;
import mdplayer.lib.fur.DivSysDef;
import mdplayer.lib.fur.FurLoader;
import mdplayer.lib.fur.VgmExport;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;

import static java.lang.System.getLogger;


/**
 * FurDriver.
 * <p>
 * Plays the VGM {@link FurPlugin} made of a module. What it adds to the VGM driver is the module
 * itself: the tags of the module, and where in the song's timeline it is, for the visualizer.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public class FurDriver extends VgmDriver implements DriverChannelsSource {

    private static final Logger logger = getLogger(FurDriver.class.getName());

    public FurDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    public FurDriver() {
        this(null); // gross
    }

    /** the module playing, null when nothing is */
    public DivSong getSong() {
        return plugin instanceof FurPlugin p ? p.getSong() : null;
    }

    /** the song's timeline, null when nothing is playing */
    public VgmExport.Timeline getTimeline() {
        return plugin instanceof FurPlugin p && p.getExport() != null ? p.getExport().timeline : null;
    }

    /**
     * Where the song is, in the VGM's samples from its start. The VGM driver counts from the loop
     * point again once it has looped.
     */
    public long getPosition() {
        if (!(plugin instanceof FurPlugin p) || p.getExport() == null) return 0;
        VgmExport.Result e = p.getExport();
        return curLoop > 0 && e.loopSamples > 0 ? e.totalSamples - e.loopSamples + counter : counter;
    }

    /**
     * @param buf a module, or the VGM made of it
     * @param args for a VGM, see {@link VgmDriver#retrieveMetaData}
     */
    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        if (!FurLoader.isModule(buf)) {
            return super.retrieveMetaData(buf, args);
        }
        try {
            return metaDataOf(FurLoader.load(buf));
        } catch (IOException e) {
            logger.log(Level.WARNING, e.getMessage());
            return null;
        }
    }

    /** the tags of a module */
    static MetaData metaDataOf(DivSong song) {
        MetaData md = new MetaData();
        md.set(Tag.Title, song.name);
        md.set(Tag.TitleJ, song.nameJ);
        md.set(Tag.Composer, song.author);
        md.set(Tag.ComposerJ, song.authorJ);
        md.set(Tag.GameTitle, song.category);
        md.set(Tag.GameTitleJ, song.categoryJ);
        md.set(Tag.GameSystem, song.systemName);
        md.set(Tag.GameSystemJ, song.systemNameJ);
        md.set(Tag.Note, song.notes);
        md.set(Tag.NumberOfSongs, String.valueOf(song.subsong.size()));
        Set<String> chips = new LinkedHashSet<>();
        for (int i = 0; i < song.systemLen; i++) {
            DivSysDef def = DivSysDef.get(song.system[i]);
            chips.add(def != null ? def.name : song.system[i].name());
        }
        md.set(Tag.Chip, String.join(", ", chips));
        md.set(Tag.Converter, "Furnace %d".formatted(song.version));
        return md;
    }
}
