/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.organya;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFileFormat.Type;
import javax.sound.sampled.AudioFormat.Encoding;

import mdplayer.Common.EnmArcType;
import mdplayer.PlayList;
import mdplayer.PlayList.Music;
import mdplayer.driver.BaseFileFormat;
import mdplayer.driver.Plugin;
import mdplayer.lib.organya.Song;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;
import vavi.sound.sampled.md.MdEncoding;
import vavi.sound.sampled.md.MdFileFormatType;
import vavi.util.archive.Archive;
import vavi.util.archive.Entry;


/**
 * Organya (Org Maker, Cave Story) FileFormat.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-02 nsano initial version <br>
 */
public class OrganyaFormat extends BaseFileFormat {

    @Override
    public String[] getExtensions() {
        return new String[] {".org"};
    }

    @Override
    public MetaData getMetaData() {
        return new OrganyaDriver().retrieveMetaData(this.srcBuf);
    }

    @Override
    public List<PlayList.Music> getMusic(String file, byte[] buf, String zipFile /* = null */, Archive archive, Entry entry /* = null */) {
        List<PlayList.Music> musics = new ArrayList<>();

        MetaData md = getMetaData();
        int songs = Integer.parseInt(md.getFirst(Tag.NumberOfSongs));

        for (int s = 0; s < songs; s++) {
            PlayList.Music music = new PlayList.Music();
            music.format = this;
            music.fileName = file;
            music.arcFileName = zipFile;
            music.arcType = EnmArcType.unknown;
            if (zipFile != null && zipFile.isEmpty())
                music.arcType = zipFile.toLowerCase().lastIndexOf(".zip") != -1 ? EnmArcType.ZIP : EnmArcType.LZH;
            // an org has no title of its own
            String title = md.getFirst(Tag.Title);
            if (title == null || title.isEmpty()) {
                String name = Path.of(file).getFileName().toString();
                title = name.toLowerCase().endsWith(".org") ? name.substring(0, name.length() - 4) : name;
            }
            music.title = title;
            music.titleJ = music.title;
            music.game = "";
            music.gameJ = "";
            music.composer = "";
            music.composerJ = "";
            music.vgmby = "";
            music.converted = "";
            music.notes = "";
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
        return new String[] {"DriverBalance_ORG.mbc", "/resources/DefaultVolumeBalance_ORG.xml"};
    }

    @Override
    public Plugin getPlugin() {
        return Plugin.getPlugin(OrganyaPlugin.class);
    }

    @Override
    public Encoding getEncoding() {
        return new MdEncoding("ORG", "org");
    }

    @Override
    public Type getType() {
        return new MdFileFormatType("ORG", "org");
    }

    @Override
    public int getMarkSize() {
        return 6;
    }

    @Override
    public boolean isSupported(InputStream is) throws IOException {
        // "Org-01".."Org-03": the magic says it all, the extension is shared with too much else
        byte[] buf = new byte[getMarkSize()];
        return is.readNBytes(buf, 0, buf.length) == buf.length && Song.versionOf(buf) != null;
    }
}
