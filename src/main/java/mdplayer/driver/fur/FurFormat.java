/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fur;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import javax.sound.sampled.AudioFileFormat.Type;
import javax.sound.sampled.AudioFormat.Encoding;

import mdplayer.Common.EnmArcType;
import mdplayer.PlayList;
import mdplayer.PlayList.Music;
import mdplayer.driver.BaseFileFormat;
import mdplayer.driver.Plugin;
import mdplayer.lib.fur.DivSong;
import mdplayer.lib.fur.DivSubSong;
import mdplayer.lib.fur.FurLoader;
import musicDriverInterface.MetaData;
import vavi.sound.sampled.md.MdEncoding;
import vavi.sound.sampled.md.MdFileFormatType;
import vavi.util.archive.Archive;
import vavi.util.archive.Entry;

import static java.lang.System.getLogger;


/**
 * Furnace module (.fur) FileFormat. A module with sub songs is one playlist entry per sub song.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-03 nsano initial version <br>
 */
public class FurFormat extends BaseFileFormat {

    private static final Logger logger = getLogger(FurFormat.class.getName());

    @Override
    public String[] getExtensions() {
        return new String[] {".fur"};
    }

    @Override
    public MetaData getMetaData() {
        return new FurDriver().retrieveMetaData(this.srcBuf);
    }

    @Override
    public List<PlayList.Music> getMusic(String file, byte[] buf, String zipFile /* = null */, Archive archive, Entry entry /* = null */) {
        DivSong song;
        try {
            song = FurLoader.load(buf);
        } catch (IOException | RuntimeException e) {
            logger.log(Level.WARNING, file + ": " + e.getMessage());
            return Collections.singletonList(new PlayList.Music());
        }

        String name = song.name;
        if (name == null || name.isEmpty()) {
            String fn = Path.of(file).getFileName().toString();
            name = fn.toLowerCase().endsWith(".fur") ? fn.substring(0, fn.length() - 4) : fn;
        }

        List<PlayList.Music> musics = new ArrayList<>();
        for (int s = 0; s < song.subsong.size(); s++) {
            DivSubSong sub = song.subsong.get(s);
            PlayList.Music music = new PlayList.Music();
            music.format = this;
            music.fileName = file;
            music.arcFileName = zipFile;
            music.arcType = EnmArcType.unknown;
            if (zipFile != null && !zipFile.isEmpty())
                music.arcType = zipFile.toLowerCase().lastIndexOf(".zip") != -1 ? EnmArcType.ZIP : EnmArcType.LZH;
            String subName = sub.name != null && !sub.name.isEmpty() ? sub.name : "#%d".formatted(s + 1);
            music.title = song.subsong.size() > 1 ? name + " - " + subName : name;
            music.titleJ = song.nameJ != null && !song.nameJ.isEmpty() ? song.nameJ : music.title;
            music.game = song.category;
            music.gameJ = song.categoryJ;
            music.system = song.systemName;
            music.systemJ = song.systemNameJ;
            music.composer = song.author;
            music.composerJ = song.authorJ;
            music.vgmby = "";
            music.converted = "";
            music.notes = song.notes;
            music.songNo = s;
            musics.add(music);
        }
        return musics;
    }

    @Override
    public List<Music> getMusic(Music ms, byte[] buf, String zipFile) {
        return getMusicCommon(ms, buf, zipFile);
    }

    @Override
    public String[] getPresetMixerBalance() {
        return new String[] {"DriverBalance_FUR.mbc", "/resources/DefaultVolumeBalance_FUR.xml"};
    }

    @Override
    public Plugin getPlugin() {
        return Plugin.getPlugin(FurPlugin.class);
    }

    @Override
    public Encoding getEncoding() {
        return new MdEncoding("FUR", "fur");
    }

    @Override
    public Type getType() {
        return new MdFileFormatType("FUR", "fur");
    }

    @Override
    public int getMarkSize() {
        // a zlib stream's dynamic Huffman tables come before the first byte: the magic of
        // demos/quickstart.fur inflates out of 200 bytes or so, the tables are 300 at most
        return 1024;
    }

    private static final byte[] MAGIC = FurLoader.MAGIC.getBytes(StandardCharsets.US_ASCII);

    /** a module starts with its magic, or is a zlib stream that inflates to one */
    @Override
    public boolean isSupported(InputStream is) throws IOException {
        byte[] buf = new byte[getMarkSize()];
        int n = is.readNBytes(buf, 0, buf.length);
        if (n < MAGIC.length) return false;
        if (startsWithMagic(buf)) return true;
        // zlib: CMF 0x78 and a header checksum that divides by 31
        if ((buf[0] & 0xff) != 0x78 || (((buf[0] & 0xff) << 8) | (buf[1] & 0xff)) % 31 != 0) return false;
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(buf, 0, n);
            byte[] out = new byte[MAGIC.length];
            int m = inflater.inflate(out);
            return m == MAGIC.length && startsWithMagic(out);
        } catch (DataFormatException e) {
            return false;
        } finally {
            inflater.end();
        }
    }

    private static boolean startsWithMagic(byte[] b) {
        for (int i = 0; i < MAGIC.length; i++) {
            if (b[i] != MAGIC[i]) return false;
        }
        return true;
    }
}
