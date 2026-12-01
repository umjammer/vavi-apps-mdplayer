/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.driver.fmp;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;

import mdplayer.driver.BaseDriver;
import mdplayer.driver.BasePlugin;
import mdplayer.lib.fmp.FMP;
import musicDriverInterface.MetaData;
import musicDriverInterface.MetaData.Tag;
import vavi.util.ByteUtil;

import static java.lang.System.getLogger;
import static mdplayer.lib.fmp.FMP.decodePc98ShiftJis;
import static mdplayer.lib.fmp.FMP.normalizeKanji;


/**
 * The FMP driver family.
 * <p>
 * {@link FMPPlugin} is typed by this family rather than by one implementation, so the
 * implementation can be picked at run time by {@link #newInstance}, the way the sid and the nsf
 * drivers are.
 * <p>
 * system properties
 * <ul>
 *  <li>{@code mdplayer.fmp.driver} ... {@code 1}: FMP.COM on the nise98 emulator {@link FmpDriver}
 *      (default), {@code 2}: the 98fmplayer port {@link FmpDriver2}</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public abstract class BaseFmpDriver extends BaseDriver {

    private static final Logger logger = getLogger(BaseFmpDriver.class.getName());

    protected BaseFmpDriver(BasePlugin<? extends BaseDriver> plugin) {
        super(plugin);
    }

    /** creates the driver {@code mdplayer.fmp.driver} names */
    public static BaseFmpDriver newInstance(BasePlugin<? extends BaseDriver> plugin) {
        String driver = System.getProperty("mdplayer.fmp.driver", "1");
logger.log(Level.DEBUG, "fmp driver: " + driver);
        return switch (driver) {
            case "2" -> new FmpDriver2(plugin);
            default -> new FmpDriver(plugin);
        };
    }

    /** the OPNA clock FMP is written for */
    public static int getBaseClock() {
        return FMP.baseClock;
    }

    @Override
    public String pcmType(int index) {
        return switch (index) {
            case 0 -> "PVI";
            case 1 -> "PPZ";
            default -> null;
        };
    }

    @Override
    public MetaData retrieveMetaData(byte[] buf, Object... args) {
        MetaData md = new MetaData();

        if (buf == null || buf.length < 2) {
            return md;
        }

        try {
            List<String> rawLines = new ArrayList<>();
            int memoPtr = (ByteUtil.readLeShort(buf, 0) & 0xffff);
            boolean isBinaryFmc = (memoPtr > 0 && memoPtr + 4 <= buf.length &&
                    buf[memoPtr] == 'F' && buf[memoPtr + 1] == 'M' && buf[memoPtr + 2] == 'C');

            if (isBinaryFmc) {
                int ptr = memoPtr + 4;
                while (ptr < buf.length) {
                    if (buf[ptr] == 0) {
                        ptr++;
                        if (ptr >= buf.length || buf[ptr] == 0) break;
                    }
                    int start = ptr;
                    while (ptr < buf.length && buf[ptr] != 0 && buf[ptr] != 0x0d && buf[ptr] != 0x0a) {
                        ptr++;
                    }
                    String s = stripEscapes(decodePc98ShiftJis(buf, start, ptr)).stripTrailing();
                    if (!s.isEmpty()) {
                        rawLines.add(s);
                    }
                    if (ptr < buf.length && buf[ptr] == 0x0d) ptr++;
                    if (ptr < buf.length && buf[ptr] == 0x0a) ptr++;
                }
            } else {
                String text = decodePc98ShiftJis(buf, 0, buf.length);
                String[] lines = text.split("\\r?\\n");
                for (String line : lines) {
                    rawLines.add(stripEscapes(line).stripTrailing());
                }
            }

            // as they are to be displayed: an FMC memo is an 80 column screen image, so the leading
            // spaces are its layout - see Tag.Memo below. The tags are read from them stripped.
            List<String> plainComments = new ArrayList<>();

            for (String raw : rawLines) {
                String line = raw.strip();
                if (line.isEmpty()) continue;

                String lower = line.toLowerCase();
                if (lower.startsWith("#title")) {
                    String val = normalizeKanji(extractTagValue(line, "#title"));
                    if (!val.isEmpty()) {
                        md.set(Tag.Title, val);
                        md.set(Tag.TitleJ, val);
                    }
                } else if (lower.startsWith("#composer")) {
                    String val = normalizeKanji(extractTagValue(line, "#composer"));
                    if (!val.isEmpty()) {
                        md.set(Tag.Composer, val);
                        md.set(Tag.ComposerJ, val);
                    }
                } else if (lower.startsWith("#author")) {
                    String val = normalizeKanji(extractTagValue(line, "#author"));
                    if (!val.isEmpty()) {
                        if (md.getFirst(Tag.Composer).isEmpty()) {
                            md.set(Tag.Composer, val);
                            md.set(Tag.ComposerJ, val);
                        } else {
                            md.set(Tag.Maker, val);
                        }
                    }
                } else if (lower.startsWith("#arranger")) {
                    String val = normalizeKanji(extractTagValue(line, "#arranger"));
                    if (!val.isEmpty()) {
                        md.set(Tag.Arranger, val);
                    }
                } else if (lower.startsWith("#memo") || lower.startsWith("#comment")) {
                    String val = normalizeKanji(extractTagValue(line, lower.startsWith("#memo") ? "#memo" : "#comment"));
                    if (!val.isEmpty()) {
                        String existing = md.getFirst(Tag.Note);
                        md.set(Tag.Note, existing.isEmpty() ? val : existing + "\n" + val);
                    }
                } else if (lower.startsWith("#game")) {
                    String val = normalizeKanji(extractTagValue(line, "#game"));
                    if (!val.isEmpty()) {
                        md.set(Tag.GameTitle, val);
                        md.set(Tag.GameTitleJ, val);
                    }
                } else if (lower.startsWith("#maker")) {
                    String val = normalizeKanji(extractTagValue(line, "#maker"));
                    if (!val.isEmpty()) {
                        md.set(Tag.Maker, val);
                    }
                } else if (isBinaryFmc) {
                    plainComments.add(normalizeKanji(raw));
                } else if (line.startsWith(";")) {
                    String comment = normalizeKanji(line.substring(1).trim());
                    if (!comment.isEmpty()) {
                        plainComments.add(comment);
                    }
                }
            }

            if (md.getFirst(Tag.Title).isEmpty() && !plainComments.isEmpty()) {
                md.set(Tag.Title, plainComments.getFirst().strip());
                md.set(Tag.TitleJ, plainComments.getFirst().strip());
            }
            if (md.getFirst(Tag.Composer).isEmpty() && plainComments.size() > 1) {
                md.set(Tag.Composer, plainComments.get(1).strip());
                md.set(Tag.ComposerJ, plainComments.get(1).strip());
            }
            if (md.getFirst(Tag.Note).isEmpty() && md.getFirst(Tag.Arranger).isEmpty() && plainComments.size() > 2) {
                md.set(Tag.Note, plainComments.get(2).strip());
            }

            // the memo as the PC-98 screen had it: the credits FMC puts at the top, indented to
            // wherever the author placed them, which is what the fmdsp comment lines want
            if (isBinaryFmc && !plainComments.isEmpty())
                md.setAll(Tag.Comments, plainComments.subList(0, Math.min(3, plainComments.size())));

        } catch (Exception e) {
            logger.log(Level.ERROR, e.getMessage(), e);
        }

        return md;
    }

    /**
     * Drops the terminal control an FMC memo may carry, leaving the text: ANSI escape sequences,
     * which the author uses to colour the credits and to place the lyrics on the screen, and FMP's
     * own {@code ESC ! n} markers, which sync a lyric page to the music. The three comment lines
     * have no room to honour any of it, and it would otherwise be drawn as its own characters.
     *
     * TODO common?
     */
    private static String stripEscapes(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != 0x1b) {
                // the C0 controls left over are markers too, and no font has a glyph for them
                if (c >= 0x20 || c == '\t') sb.append(c);
                i++;
                continue;
            }
            i++;
            if (i >= s.length()) break;
            char c2 = s.charAt(i);
            if (c2 == '[') { // CSI: parameters, then intermediates, then the one byte that ends it
                i++;
                while (i < s.length() && s.charAt(i) >= 0x30 && s.charAt(i) <= 0x3f) i++;
                while (i < s.length() && s.charAt(i) >= 0x20 && s.charAt(i) <= 0x2f) i++;
                if (i < s.length()) i++;
            } else if (c2 >= 0x20 && c2 <= 0x2f) { // ESC ! n, and the character set designations
                i += 2;
            } else if (c2 >= 0x30 && c2 <= 0x7e) { // the two byte escapes
                i++;
            } // anything else was a stray ESC, and only it is dropped
        }
        return sb.toString();
    }

    /** TODO common? */
    private static String extractTagValue(String line, String tag) {
        String val = line.substring(tag.length()).trim();
        if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
            val = val.substring(1, val.length() - 1).trim();
        } else if (val.startsWith("'") && val.endsWith("'") && val.length() >= 2) {
            val = val.substring(1, val.length() - 1).trim();
        }
        return val;
    }
}
