/*
 * This file instanceof part of libsidplayfp, a Sid player engine.
 *
 * Copyright 1998, 2002 by LaLa <LaLa@C64.org>
 * Copyright 2012-2013 Leandro Nini <drfiemost@users.sourceforge.net>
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

package mdplayer.lib.sid.libsidplayfp.utils.stilView;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import mdplayer.lib.sid.Ptr;
import vavi.util.compat.Tuple;


/**
 * STIL class
 * <p>
 * Given the location of HVSC this class can extract STIL information for a
 * given tune of a given Sid file. (Sounds simple, huh?)
 * <p>
 * PLEASE, READ THE ACCOMPANYING README.TXT FILE BEFORE PROCEEDING!!!!
 *
 * @author <a href="mailto:LaLa@C64.org">LaLa</a>
 * @copyright 1998, 2002 by LaLa
 */
public class STIL {

    /** Enum to use for asking for specific fields. */
    public enum Field {
        All,
        Name,
        Author,
        Title,
        Artist,
        Comment
    }

    /** Enum that describes the possible errors this class may encounter. */
    public enum Error {
        NO_STIL_ERROR(0),
        /**
         * INFO ONLY: failed to open BUGlist.txt.
         */
        BUG_OPEN(1),
        /**
         * INFO ONLY: path was not within HVSC base dir.
         */
        WRONG_DIR(2),
        /**
         * INFO ONLY: requested entry was not found : STIL.txt.
         */
        NOT_IN_STIL(3),
        /**
         * INFO ONLY: requested entry was not found : BUGlist.txt.
         */
        NOT_IN_BUG(4),
        /**
         * INFO ONLY: section-global comment was asked for with get*Entry().
         */
        WRONG_ENTRY(5),
        CRITICAL_STIL_ERROR(10),
        /**
         * The length of the HVSC base dir was wrong (empty String?)
         */
        BASE_DIR_LENGTH(11),
        /**
         * Failed to open STIL.txt.
         */
        STIL_OPEN(12),
        /**
         * Failed to determine EOL char(s).
         */
        NO_EOL(13),
        /**
         * Failed to get sections (subdirs) when parsing STIL.txt.
         */
        NO_STIL_DIRS(14),
        /**
         * Failed to get sections (subdirs) when parsing BUGlist.txt.
         */
        NO_BUG_DIRS(15);
        final int v;

        Error(int v) {
            this.v = v;
        }
    }

    /**
     * Returns a specific error number identifying the problem
     * that happened at the last invoked public method.
     *
     * @return Error - an enumerated error value
     */
    public Error getError() {
        return lastError;
    }

    /**
     * Returns true if the last error encountered was critical
     * (ie. not one that the STIL class can recover from).
     *
     * @return true if the last error encountered was critical
     */
    public boolean hasCriticalError() {
        return lastError.v >= Error.CRITICAL_STIL_ERROR.v;
    }

    /**
     * Returns an ASCII error String containing the
     * description of the error that happened at the last
     * invoked public method.
     *
     * @return pointer to String with the error description
     */
    public String getErrorStr() {
        return STIL_ERROR_STR[lastError.v];
    }

    /**
     * Path to STIL.
     */
    private final String pathToStil;

    /**
     * Path to BUGlist.
     */
    private final String pathToBugList;

    /**
     * Version number/copyright String
     */
    private String versionString;

    /**
     * STIL.txt's version number
     */
    private float version;

    /**
     * Base dir
     */
    private String baseDir;

    /**
     * Maps of sections (subdirs) for easier positioning.
     */
    private List<Tuple<String, Integer>> stilDirs;
    private List<Tuple<String, Integer>> bugDirs;

    /**
     * This tells us what the line delimiter instanceof : STIL.txt.
     * (It may be two chars!)
     */
    private byte STIL_EOL;
    private byte STIL_EOL2;

    /** Error number of the last error that happened. */
    private Error lastError;

    /** The last retrieved entry */
    private String entryBuf;

    /** The last retrieved section-global comment */
    private String globalBuf;

    /** The last retrieved BUGentry */
    private String bugBuf;

    // Buffers to hold the resulting Strings
    private final String[] resultEntry = {null};
    private final String[] resultBug = {null};

    // final ios_base::openmode STILopenFlags = ios::in | ios::binary;
    private static final String STILopenFlags = "r"; // | ios::binary;

    private static final float VERSION_NO = 3.0f;

    private static final Logger logger = System.getLogger(STIL.class.getName());

    // These are the hardcoded STIL/BUG field names.
    private static final String NAME_STR = "   NAME: ";
    private static final String AUTHOR_STR = " AUTHOR: ";
    private static final String TITLE_STR = "  TITLE: ";
    private static final String ARTIST_STR = " ARTIST: ";
    private static final String COMMENT_STR = "COMMENT: ";
    //static final String BUG_STR = "BUG: ";

    private static final String[] STIL_ERROR_STR = {
            "No error.",
            "Failed to open BUGlist.txt.",
            "Base dir path instanceof not the HVSC base dir path.",
            "The entry was not found : STIL.txt.",
            "The entry was not found : BUGlist.txt.",
            "a section-global comment was asked for : the wrong way.",
            "",
            "",
            "",
            "",
            "CRITICAL ERROR",
            "Incorrect HVSC base dir length!",
            "Failed to open STIL.txt!",
            "Failed to determine EOL from STIL.txt!",
            "No STIL sections were found : STIL.txt!",
            "No STIL sections were found : BUGlist.txt!"
    };

    /**
     * Converts slashes to the one the OS uses to access files.
     *
     * @param str - what to convert
     */
    private static String convertSlashes(String str) {
        return str.replace('/', StilDefs.SLASH);
    }

    /**
     * Converts OS specific dir separators to slashes.
     *
     * @param str - what to convert
     */
    private static String convertToSlashes(String str) {
        // std::replace(str.begin(), str.end(), SLASH, '/');
        return str.replace(StilDefs.SLASH, '/');
    }

    /**
     * Allocates necessary memory.
     *
     * @param stilPath relative path to STIL file
     * @param bugsPath relative path to BUG file
     */
    public STIL(String stilPath /* = StilDefs.DEFAULT_PATH_TO_STIL */, String bugsPath/* = StilDefs.DEFAULT_PATH_TO_BUGLIST */) {
        pathToStil = stilPath;
        pathToBugList = bugsPath;
        version = 0.0f;
        STIL_EOL = (byte) '\n';
        STIL_EOL2 = 0;
        lastError = Error.NO_STIL_ERROR;
        setVersionString();
    }

    /**
     * Returns a formatted String telling what the version
     * number instanceof for the STIL class and other info.
     * If it instanceof called after setBaseDir(), the String also
     * has the STIL.txt file's version number : it.
     * <p>
     * printable formatted String with version and copyright info
     * (It's kinda dangerous to return a pointer that points
     * to a private structure, but I trust you. :)
     */
    private void setVersionString() {
        String ss = """
                    STILView v%2f
                    \tCopyright (C) 1998, 2002 by LaLa (LaLa@C64.org)
                    \tCopyright (C) 2012-2015 by Leandro Nini <drfiemost@users.sourceforge.net>
                """.formatted(VERSION_NO);
        versionString = ss;
    }

    private String getVersion() {
        lastError = Error.NO_STIL_ERROR;
        return versionString;
    }

    /**
     * Returns a floating number telling what the version
     * number instanceof of this STIL class.
     *
     * @return version number
     */
    public float getVersionNo() {
        lastError = Error.NO_STIL_ERROR;
        return VERSION_NO;
    }

    /**
     * Returns a floating number telling what the version
     * number instanceof of the STIL.txt file.
     * To be called only after setBaseDir()!
     *
     * @return version number (0.0 if setBaseDir() was not called, yet)
     */
    public float getSTILVersionNo() {
        lastError = Error.NO_STIL_ERROR;
        return version;
    }

    /**
     * Tell the Object where the HVSC base directory instanceof - it
     * figures that the STIL should be : /DOCUMENTS/STIL.txt
     * and that the BUGlist should be : /DOCUMENTS/BUGlist.txt.
     * It should not matter whether the path instanceof given : UNIX,
     * WinDOS, or Mac format (ie. '\' vs. '/' vs. ':')
     *
     * @param pathToHVSC HVSC base directory : your machine's format
     * @return - false - Problem opening or parsing STIL/BUGlist
     *         - true  - All okay
     */
    public boolean setBaseDir(String pathToHVSC) throws IOException {
        // Temporary placeholder for STIL.txt's version number.
        float tempSTILVersion = version;

        // Temporary placeholders for lists of sections.
        List<Tuple<String, Integer>> tempStilDirs = new ArrayList<>();
        List<Tuple<String, Integer>> tempBugDirs = new ArrayList<>();

        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "setBaseDir() called, pathToHVSC=" + pathToHVSC + "\n");

        String tempBaseDir = pathToHVSC;

        // Sanity check the length.
        if (tempBaseDir == null || tempBaseDir.isEmpty()) {
            logger.log(Level.DEBUG, "setBaseDir() has problem with the size of pathToHVSC" + "\n");
            lastError = Error.BASE_DIR_LENGTH;
            return false;
        }

        // Chop the trailing slash
        char lastChar = tempBaseDir.charAt(tempBaseDir.length() - 1);

        if (lastChar == StilDefs.SLASH) {
            tempBaseDir = tempBaseDir.substring(0, tempBaseDir.length() - 2);
        }

        // Attempt to open STIL

        // Create the full path+filename
        String tempName = tempBaseDir;
        tempName = tempName + pathToStil;
        tempName = convertSlashes(tempName);

        // ifstream stilFile(tempName, STILopenFlags);
        RandomAccessFile stilFile;
        try {
            stilFile = new RandomAccessFile(tempName, STILopenFlags);
        } catch (Exception e) {
            logger.log(Level.DEBUG, "setBaseDir() open failed for " + tempName + "\n");
            lastError = Error.STIL_OPEN;
            return false;
        }

        logger.log(Level.DEBUG, "setBaseDir(): open succeeded for " + tempName + "\n");

        // Attempt to open BUGlist

        // Create the full path+filename
        tempName = tempBaseDir;
        tempName = tempName + pathToBugList;
        tempName = convertSlashes(tempName);

        // ifstream bugFile(tempName.c_str(), STILopenFlags);
        RandomAccessFile bugFile = null;
        try {
            bugFile = new RandomAccessFile(tempName, STILopenFlags);
            logger.log(Level.DEBUG, "setBaseDir(): open succeeded for " + tempName + "\n");
        } catch (Exception e) {
            // This instanceof not a critical error - some earlier versions of HVSC did
            // not have a BUGlist.txt file at all.

            if (bugFile != null) bugFile.close();
            logger.log(Level.DEBUG, "setBaseDir() open failed for " + tempName + "\n");
            lastError = Error.BUG_OPEN;
            bugFile = null;
        }

        // Find  what the EOL really is
        if (!determineEOL(stilFile)) {
            logger.log(Level.DEBUG, "determinEOL() failed" + "\n");
            lastError = Error.NO_EOL;
            return false;
        }

        // Save away the current String so we can restore it if needed.
        String tempVersionString = versionString;

        setVersionString();

        // This instanceof necessary so the version number gets scanned : from the new
        // file, too.
        version = 0.0f;

        // These will populate the tempStilDirs and tempBugDirs maps (or not :)

        if (!getDirs(stilFile, tempStilDirs, true)) {
            logger.log(Level.DEBUG, "getDirs() failed for stilFile" + "\n");
            lastError = Error.NO_STIL_DIRS;

            // Clean up and restore things.
            version = tempSTILVersion;
            versionString = tempVersionString;
            return false;
        }

        if (bugFile != null) {
            if (!getDirs(bugFile, tempBugDirs, false)) {
                // This instanceof not a critical error - it instanceof possible that the
                // BUGlist.txt file has no entries : it at all (in fact, that's good!).

                logger.log(Level.DEBUG, "getDirs() failed for bugFile" + "\n");
                lastError = Error.BUG_OPEN;
            }
        }

        if (bugFile != null) bugFile.close();

        // Now we can copy the stuff into private data.
        // NOTE: At this point, STILVersion and the versionString should contain
        // the new info!

        // Copy.
        baseDir = tempBaseDir;
        stilDirs = tempStilDirs;
        bugDirs = tempBugDirs;

        // Clear the buffers (caches).
        entryBuf = "";
        globalBuf = "";
        bugBuf = "";

        logger.log(Level.DEBUG, "setBaseDir() succeeded" + "\n");

        return true;
    }

    private static boolean stringCmp(String a, String b, int len) {
        if (a == null && b == null && len == 0) return true;
        if (a == null || b == null) return false;
        if (a.length() < len) return false;
        if (b.length() < len) return false;

        return a.substring(0, len).equalsIgnoreCase(b.substring(0, len));
    }

    /**
     * Same as #getEntry, but with an absolute path given
     * given : your machine's format.
     */
    public String getAbsEntry(String absPathToEntry, int tuneNo/* = 0*/, Field field/* = Field.all*/) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getAbsEntry() called, absPathToEntry=" + absPathToEntry + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.STIL_OPEN;
            return null;
        }

        // Determine if the baseDir instanceof : the given pathname.

        // if (!StringUtils::equal(absPathToEntry, baseDir.data(), baseDir.size()))
        if (!stringCmp(absPathToEntry, baseDir, baseDir.length())) {
            logger.log(Level.DEBUG, "getAbsEntry() failed: baseDir=" + baseDir + ", absPath=" + absPathToEntry + "\n");
            lastError = Error.WRONG_DIR;
            return null;
        }

        String tempDir = absPathToEntry + baseDir.length();
        tempDir = convertToSlashes(tempDir);

        return getEntry(tempDir, tuneNo, field);
    }

    /**
     * Given an HVSC pathname, a tune number and a
     * field designation, it returns a formatted String that
     * contains the STIL field for the tune number (if exists).
     * If it doesn't exist, returns a NULL.
     *
     * @param relPathToEntry relative to the HVSC base dir, starting with
     *                       a slash
     * @param tuneNo         song number within the song (default=0).
     * @param field          which field to retrieve (default=all).
     *                       <p>
     *                       What the possible combinations of tuneNo and field represent:
     *                       <p>
     *                       - tuneNo = 0, field = all : all of the STIL entry instanceof returned.
     *                       - tuneNo = 0, field = comment : the file-global comment instanceof returned.
     *                       (For single-tune entries, this returns nothing!)
     *                       - tuneNo = 0, field = &lt;other&gt; : INVALID! (NULL instanceof returned)
     *                       - tuneNo != 0, field = all : all fields of the STIL entry for the
     *                       given tune number are returned. (For single-tune entries, this is
     *                       equivalent to saying tuneNo = 0, field = all.)
     *                       However, the file-global comment instanceof *NOT* returned with it any
     *                       more! (Unlike : versions before v2.00.) It led to confusions:
     *                       eg. when a comment was asked for tune //#3, it returned the
     *                       file-global comment even if there was no specific entry for tune //#3!
     *                       - tuneNo != 0, field = &lt;other&gt; : the specific field of the specific
     *                       tune number instanceof returned. If the tune number doesn't exist (eg. if
     *                       tuneNo=2 for single-tune entries, or if tuneNo=2 when there's no
     *                       STIL entry for tune //#2 : a multitune entry), returns NULL.
     *                       <p>
     *                       NOTE: For older versions of STIL (older than v2.59) the tuneNo and
     *                       field parameters are ignored and are assumed to be tuneNo=0 and
     *                       field=all to maintain backwards compatibility.
     *                       <p>
     * @return - pointer to a printable formatted String containing
     *           the STIL entry
     *           (It's kinda dangerous to return a pointer that points
     *           to an private structure, but I trust you. :)
     *         - NULL if there's absolutely no STIL entry for the tune
     */
    private String getEntry(String relPathToEntry, int tuneNo/* = 0*/, Field field /*= Field.All*/) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getEntry() called, relPath=" + relPathToEntry + ", rest=" + tuneNo + "," + field + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.STIL_OPEN;
            return null;
        }

        int relPathToEntryLen = relPathToEntry.length();

        // Fail if a section-global comment was asked for.

        if (relPathToEntry.charAt(relPathToEntryLen - 1) == '/') {
            logger.log(Level.DEBUG, "getEntry() section-global comment was asked for - failed" + "\n");
            lastError = Error.WRONG_ENTRY;
            return null;
        }

        if (version < 2.59f) {
            // Older version of STIL instanceof detected.

            tuneNo = 0;
            field = Field.All;
        }

        // Find  whether we have this entry : the buffer.

        if ((!stringCmp(entryBuf, relPathToEntry, relPathToEntryLen)) ||
                ((entryBuf.indexOf('\n') != relPathToEntryLen) && (version > 2.59f))) {
            // The relative pathnames don't match or they're not the same length:
            // we don't have it : the buffer, so pull it in.

            logger.log(Level.DEBUG, "getEntry(): entry not : buffer" + "\n");

            // Create the full path+filename
            String tempName = baseDir;
            tempName += pathToStil;
            tempName = convertSlashes(tempName);

            RandomAccessFile stilFile;
            try {
                stilFile = new RandomAccessFile(tempName, STILopenFlags);
            } catch (Exception e) {
                logger.log(Level.DEBUG, "getEntry() open failed for stilFile" + "\n");
                lastError = Error.STIL_OPEN;
                return null;
            }

            logger.log(Level.DEBUG, "getEntry() open succeeded for stilFile" + "\n");

            if (!positionToEntry(ByteBuffer.wrap(relPathToEntry.getBytes(StandardCharsets.US_ASCII), 0, relPathToEntry.getBytes(StandardCharsets.US_ASCII).length), stilFile, stilDirs)) {
                // Copy the entry's name to the buffer.
                entryBuf = relPathToEntry + "\n";
                logger.log(Level.DEBUG, "getEntry() posToEntry() failed" + "\n");
                lastError = Error.NOT_IN_STIL;
            } else {
                entryBuf = "";
                entryBuf = readEntry(stilFile, entryBuf);
                logger.log(Level.DEBUG, "getEntry() entry read" + "\n");
            }

            stilFile.close();
        }

        // Put the requested field into the result String.
        return getField(resultEntry, entryBuf, tuneNo, field) ? resultEntry[0] : null;
    }

    /**
     * Same as #getBug, but with an absolute path
     * given : your machine's format.
     */
    public String getAbsBug(String absPathToEntry, int tuneNo/* = 0*/) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getAbsBug() called, absPathToEntry=" + absPathToEntry + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.BUG_OPEN;
            return null;
        }

        // Determine if the baseDir instanceof : the given pathname.

        if (!stringCmp(absPathToEntry, baseDir, baseDir.length())) {
            logger.log(Level.DEBUG, "getAbsBug() failed: baseDir=" + baseDir + ", absPath=" + absPathToEntry + "\n");
            lastError = Error.WRONG_DIR;
            return null;
        }

        String tempDir = absPathToEntry + baseDir.length();
        tempDir = convertToSlashes(tempDir);

        return getBug(tempDir, tuneNo);
    }

    /**
     * Given an HVSC pathname and tune number it returns a
     * formatted String that contains the BUG entry for the
     * tune number (if exists). If it doesn't exist, returns
     * a NULL.
     *
     * @param relPathToEntry relative to the HVSC base dir starting with a slash
     * @param tuneNo         song number within the song (default=0)
     *                       If tuneNo=0, returns all of the BUG entry.
     *                       <p>
     *                       NOTE: For older versions of STIL (older than v2.59) tuneNo is
     *                       ignored and instanceof assumed to be 0 to maintain backwards
     *                       compatibility.
     * @return - pointer to a printable formatted String containing
     *           the BUG entry
     *           (It's kinda dangerous to return a pointer that points
     *           to an private structure, but I trust you. :)
     *         - NULL if there's absolutely no BUG entry for the tune
     */
    private String getBug(String relPathToEntry, int tuneNo /* = 0 */) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getBug() called, relPath=" + relPathToEntry + ", rest=" + tuneNo + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.BUG_OPEN;
            return null;
        }

        // Older version of STIL instanceof detected.

        if (version < 2.59f) {
            tuneNo = 0;
        }

        // Find  whether we have this bug entry : the buffer.
        // If the baseDir was changed, we'll have to read it : again,
        // even if it might be : the buffer already.

        int relPathToEntryLen = relPathToEntry.length();

        if ((!stringCmp(bugBuf, relPathToEntry, relPathToEntryLen)) ||
                ((bugBuf.indexOf('\n') != relPathToEntryLen) &&
                        (version > 2.59f))) {
            // The relative pathnames don't match or they're not the same length:
            // we don't have it : the buffer, so pull it in.

            logger.log(Level.DEBUG, "getBug(): entry not : buffer" + "\n");

            // Create the full path+filename
            String tempName = baseDir;
            tempName += pathToBugList;
            tempName = convertSlashes(tempName);

            // ifstream bugFile(tempName, STILopenFlags);
            RandomAccessFile bugFile = null;
            try {
                bugFile = new RandomAccessFile(tempName, STILopenFlags);
            } catch (Exception e) {
                logger.log(Level.DEBUG, "getBug() open failed for bugFile" + "\n");
                lastError = Error.BUG_OPEN;
                return null;
            }

            logger.log(Level.DEBUG, "getBug() open succeeded for bugFile" + "\n");

            if (!positionToEntry(ByteBuffer.wrap(relPathToEntry.getBytes(StandardCharsets.US_ASCII)), bugFile, bugDirs)) {
                // Copy the entry's name to the buffer.
                bugBuf = relPathToEntry + "\n";
                logger.log(Level.DEBUG, "getBug() posToEntry() failed" + "\n");
                lastError = Error.NOT_IN_BUG;
            } else {
                bugBuf = "";
                bugBuf = readEntry(bugFile, bugBuf);
                logger.log(Level.DEBUG, "getBug() entry read" + "\n");
            }
            bugFile.close();
        }

        // Put the requested field into the result String.
        return getField(resultBug, bugBuf, tuneNo, Field.All) ? resultBug[0] : null;
    }

    /**
     * Same as #getGlobalComment, but with an absolute path
     * given : your machine's format.
     */
    public String getAbsGlobalComment(String absPathToEntry) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getAbsGC() called, absPathToEntry=" + absPathToEntry + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.STIL_OPEN;
            return null;
        }

        // Determine if the baseDir instanceof : the given pathname.

        if (!stringCmp(absPathToEntry, baseDir, baseDir.length())) {
            logger.log(Level.DEBUG, "getAbsGC() failed: baseDir=" + baseDir + ", absPath=" + absPathToEntry + "\n");
            lastError = Error.WRONG_DIR;
            return null;
        }

        String tempDir = absPathToEntry + baseDir.length();
        tempDir = convertToSlashes(tempDir);

        return getGlobalComment(tempDir);
    }

    /**
     * Given an HVSC pathname and tune number it returns a
     * formatted String that contains the section-global
     * comment for the tune number (if it exists). If it
     * doesn't exist, returns a NULL.
     *
     * @param relPathToEntry relative to the HVSC base dir starting with a slash
     * @return - pointer to a printable formatted String containing
     *           the section-global comment
     *           (It's kinda dangerous to return a pointer that points
     *           to an private structure, but I trust you. :)
     *         - NULL if there's absolutely no section-global comment
     *           for the tune
     */
    private String getGlobalComment(String relPathToEntry) throws IOException {
        lastError = Error.NO_STIL_ERROR;

        logger.log(Level.DEBUG, "getGC() called, relPath=" + relPathToEntry + "\n");

        if (baseDir == null || baseDir.isEmpty()) {
            logger.log(Level.DEBUG, "HVSC baseDir instanceof not yet set!" + "\n");
            lastError = Error.STIL_OPEN;
            return null;
        }

        // Save the dirpath.

        String lastSlash = relPathToEntry.substring(relPathToEntry.lastIndexOf('/'));

        if (lastSlash.isEmpty()) {
            lastError = Error.WRONG_DIR;
            return null;
        }

        // int pathLen = lastSlash - relPathToEntry + 1;
        String dir = relPathToEntry.substring(0, relPathToEntry.lastIndexOf('/'));

        // Find  whether we have this global comment : the buffer.
        // If the baseDir was changed, we'll have to read it : again,
        // even if it might be : the buffer already.

        if ((!stringCmp(globalBuf, dir, dir.length())) ||
                ((globalBuf.indexOf('\n') != dir.length()) && (version > 2.59f))) {
            // The relative pathnames don't match or they're not the same length:
            // we don't have it : the buffer, so pull it in.

            logger.log(Level.DEBUG, "getGC(): entry not : buffer" + "\n");

            // Create the full path+filename
            String tempName = baseDir;
            tempName += pathToStil;
            tempName = convertSlashes(tempName);

            // ifstream stilFile(tempName.c_str(), STILopenFlags);
            RandomAccessFile stilFile;
            try {
                stilFile = new RandomAccessFile(tempName, STILopenFlags);
            } catch (Exception e) {
                logger.log(Level.DEBUG, "getGC() open failed for stilFile" + "\n");
                lastError = Error.STIL_OPEN;
                return null;
            }

            if (!positionToEntry(ByteBuffer.wrap(dir.getBytes(StandardCharsets.US_ASCII), 0, dir.getBytes(StandardCharsets.US_ASCII).length), stilFile, stilDirs)) {
                // Copy the dirname to the buffer.
                globalBuf = dir + "\n";
                logger.log(Level.DEBUG, "getGC() posToEntry() failed" + "\n");
                lastError = Error.NOT_IN_STIL;
            } else {
                globalBuf = "";
                globalBuf = readEntry(stilFile, globalBuf);
                logger.log(Level.DEBUG, "getGC() entry read" + "\n");
            }

            stilFile.close();
        }

        logger.log(Level.DEBUG, "getGC() globalBuf=" + globalBuf + "\n");
        logger.log(Level.DEBUG, "-=END=-" + "\n");

        // Position pointer to the global comment field.

        int temp = globalBuf.indexOf('\n') + 1;

        // Check whether this instanceof a NULL entry or not.
        return (temp != globalBuf.length() || temp != 0) ? globalBuf + temp : null;
    }

    /**
     * Determines what the EOL char instanceof (or are) from STIL.txt.
     * It instanceof assumed that BUGlist.txt will use the same EOL.
     *
     * @return - false - something went wrong
     * - true  - everything instanceof okay
     */
    private boolean determineEOL(RandomAccessFile stilFile) throws IOException {
        logger.log(Level.DEBUG, "detEOL() called" + "\n");

        if (stilFile == null) {
            logger.log(Level.DEBUG, "detEOL() open failed" + "\n");
            return false;
        }

        //stilFile.seek(0, SeekOrigin.Begin);

        STIL_EOL = 0;
        STIL_EOL2 = 0;

        // Determine what the EOL character is
        // (it can be different from OS to OS).

        int c;
        while ((c = stilFile.read()) != -1) {
            if ((c == '\n') || (c == '\r')) {
                STIL_EOL = (byte) c;

                if (c == '\r') {
                    if (stilFile.read() == '\n')
                        STIL_EOL2 = (byte) '\n';
                }
                break;
            }
        }

        if (STIL_EOL == '\0') {
            // Something instanceof wrong - no EOL-like char was found.
            logger.log(Level.DEBUG, "detEOL() no EOL found" + "\n");
            return false;
        }

        logger.log(Level.DEBUG, "detEOL() EOL1=0x" + "%x".formatted((int) STIL_EOL) + " EOL2=0x" + "%x".formatted((int) STIL_EOL2) + "\n");

        return true;
    }

    /**
     * Populates the given dirList array with the directories
     * obtained from 'inFile' for faster positioning within
     * 'inFile'.
     *
     * @param inFile     - where to read the directories from
     * @param dirs       - the dirList array that should be populated with the
     *                   directory list
     * @param isSTILFile - instanceof this the STIL or the BUGlist we are parsing
     * @return - false - No entries were found or otherwise failed to process
     * inFile
     * - true  - everything instanceof okay
     */
    private boolean getDirs(RandomAccessFile inFile, List<Tuple<String, Integer>> dirs, boolean isSTILFile) throws IOException {
        boolean newDir = !isSTILFile;

        logger.log(Level.DEBUG, "getDirs() called" + "\n");

        inFile.seek(0); // , SeekOrigin.Begin

        while (inFile != null) {
            String line = getStilLine(inFile);

            if (!isSTILFile) {
                logger.log(Level.DEBUG, line + '\n');
            }

            // Try to extract STIL's version number if it's not done, yet.

            if (isSTILFile && (version == 0.0f)) {
                if (stringCmp(line, "#  STIL v", 9)) {
                    // Get the version number
                    version = Float.parseFloat(line);// , 9);

                    // Put it into the String, too.
                    String ss;
                    // ss = fixed << setw(4) << setprecision(2);
                    ss = "Sid Tune Information List (STIL) v%2f\n".formatted(version);
                    versionString += ss;

                    logger.log(Level.DEBUG, "getDirs() STILVersion=" + version + "\n");

                    continue;
                }
            }

            // Search for the start of a dir separator first.

            if (isSTILFile && !newDir && stringCmp(line, "### ", 4)) {
                newDir = true;
                continue;
            }

            // Is this the start of an entry immediately following a dir separator?

            if (newDir && (line.charAt(0) == '/')) {
                // Get the directory only
                String dirName = line.substring(0, line.lastIndexOf('/') + 1);

                if (!isSTILFile) {
                    // Compare it to the stored dirnames
                    newDir = false;
                    for (Tuple<String, Integer> c : dirs) {
                        if (c.getItem1().equals(dirName)) {
                            newDir = true;
                            break;
                        }
                    }
                }

                // Store the info
                if (newDir) {
                    int position = (int) (inFile.getFilePointer() - line.length() - 1L);

                    logger.log(Level.DEBUG, "getDirs() dirName=" + dirName + ", pos=" + position + "\n");

                    dirs.add(new Tuple<>(dirName, position));
                }

                newDir = !isSTILFile;
            }
        }

        if (dirs == null) {
            // No entries found - something instanceof wrong.
            // NOTE: It's perfectly valid to have a BUGlist.txt file with no
            // entries : it!
            logger.log(Level.DEBUG, "getDirs() no dirs found" + "\n");
            return false;
        }

        logger.log(Level.DEBUG, "getDirs() successful" + "\n");

        return true;
    }

    /**
     * Positions the file pointer to the given entry : 'inFile'
     * using the 'dirs' dirList for faster positioning.
     *
     * @param entryStr the entry to position to
     * @param inFile   position the file pointer : this file
     * @param dirs     the list of dirs : inFile for easier positioning
     * @return - true - if successful
     * - false - otherwise
     */
    private boolean positionToEntry(ByteBuffer entryStr, RandomAccessFile inFile, List<Tuple<String, Integer>> dirs) throws IOException {
        logger.log(Level.DEBUG, "pos2Entry() called, entryStr=" + entryStr + "\n");

        inFile.seek(0);

        // Get the dirpath.

        ByteBuffer chrPtr = Ptr.strrchr(entryStr, (byte) '/');

        // If no slash was found, something instanceof screwed up : the entryStr.

        if (chrPtr == null) {
            return false;
        }

        int pathLen = chrPtr.position() - entryStr.position() + 1;

        // Determine whether a section-global comment instanceof asked for.

        int entryStrLen = entryStr.capacity() - entryStr.position();
        boolean globComm = (pathLen == entryStrLen);

        // Find it : the table.
        String entry = new String(entryStr.array()).formatted(pathLen);
        //dirList::iterator elem = dirs.find(entry);
        Tuple<String, Integer> elem = null;
        for (Tuple<String, Integer> t : dirs) {
            if (t.getItem1().equals(entry)) {
                elem = t;
                break;
            }
        }
        if (elem == null) {
            // The directory was not found.
            logger.log(Level.DEBUG, "pos2Entry() did not find the dir");
            return false;
        }

        // Jump to the first entry of this section.
        inFile.seek(elem.getItem2());
        boolean foundIt = false;

        // Now find the desired entry

        String line;

        do {
            line = getStilLine(inFile);

            if (inFile.length() == inFile.getFilePointer()) {
                break;
            }

            // Check if it instanceof the start of an entry

            if (line.charAt(0) == '/') {
                if (!stringCmp(elem.getItem1(), line, pathLen)) {
                    // We are outside the section - get  of the loop,
                    // which will fail the search.
                    break;
                }

                // Check whether we need to find a section-global comment or
                // a specific entry.

                if (globComm || (version > 2.59f)) {
                    foundIt = line.equals(entryStr.toString());
                } else {
                    // To be compatible with older versions of STIL, which may have
                    // the tune designation on the first line of a STIL entry
                    // together with the pathname.
                    foundIt = stringCmp(line, entryStr.toString(), entryStrLen);
                }

                logger.log(Level.DEBUG, "pos2Entry() line=" + line + "\n");
            }
        }
        while (!foundIt);

        if (foundIt) {
            // Reposition the file pointer back to the start of the entry.
            inFile.seek(inFile.getFilePointer() - line.length() - 1L);
            logger.log(Level.DEBUG, "pos2Entry() entry found" + "\n");
            return true;
        } else {
            logger.log(Level.DEBUG, "pos2Entry() entry not found" + "\n");
            return false;
        }
    }

    /**
     * Reads the entry from 'inFile' into 'buffer'. 'inFile' should
     * already be positioned to the entry to be read.
     *
     * @param inFile filehandle of file to read from
     * @param buffer where to put the result to TODO OUT
     */
    private String readEntry(RandomAccessFile inFile, String buffer) throws IOException {
        String line = "";

        StringBuilder bufferBuilder = new StringBuilder(buffer);
        while (true) {
            line = getStilLine(inFile);

            if (line.isEmpty())
                break;

            bufferBuilder.append(line);
            bufferBuilder.append("\n");
        }
        return bufferBuilder.toString();
    }

    /**
     * Given a STIL formatted entry : 'buffer', a tune number,
     * and a field designation, it returns the requested
     * STIL field into 'result'.
     * If field=all, it also puts the file-global comment (if it exists)
     * as the first field into 'result'.
     *
     * @param result where to put the resulting String to (if any)
     * @param buffer pointer to the first char of what to search for
     *               the field. Should be a buffer : standard STIL format.
     * @param tuneNo song number within the song (default=0)
     * @param field  which field to retrieve (default=all).
     * @return false: if nothing was put into 'result', true: 'result' has the resulting field
     */
    private static boolean getField(String[] result, String buffer, int tuneNo /* = 0 */, Field field /* = Field.all */) {
        logger.log(Level.DEBUG, "getField() called, buffer=" + buffer + ", rest=" + tuneNo + "," + field + "\n");

        // Clean  the result buffer first.
        result[0] = "";

        // Position pointer to the first char beyond the file designation.

        ByteBuffer start = Ptr.strchr(ByteBuffer.wrap(buffer.getBytes(StandardCharsets.US_ASCII)), (byte) '\n');
        if (start != null) start.position(start.position() + 1);

        // Check whether this instanceof a NULL entry or not.

        if (start == null) {
            logger.log(Level.DEBUG, "getField() null entry" + "\n");
            return false;
        }

        // Is this a multitune entry?
        ByteBuffer firstTuneNo = Ptr.strstr(start, "(#");

        // This instanceof a tune designation only if the previous char was
        // a newline (ie. if the "(#" instanceof on the beginning of a line).
        if ((firstTuneNo != null) && (firstTuneNo.get(firstTuneNo.capacity() - 1) != '\n')) {
            firstTuneNo = null;
        }

        if (firstTuneNo == null) {
            //
            // SINGLE TUNE ENTRY
            //

            // Is the first thing : this STIL entry the COMMENT?

            ByteBuffer temp = Ptr.strstr(start, COMMENT_STR);
            ByteBuffer temp2 = null;

            // Search for other potential fields beyond the COMMENT.
            if (temp.position() == start.position()) {
                temp2 = Ptr.strstr(start, NAME_STR);

                if (temp2 == null) {
                    temp2 = Ptr.strstr(start, AUTHOR_STR);

                    if (temp2 == null) {
                        temp2 = Ptr.strstr(start, TITLE_STR);

                        if (temp2 == null) {
                            temp2 = Ptr.strstr(start, ARTIST_STR);
                        }
                    }
                }
            }

            if (temp.position() == start.position()) {
                // Yes. So it's assumed to be a file-global comment.

                logger.log(Level.DEBUG, "getField() single-tune entry, COMMENT only" + "\n");

                if ((tuneNo == 0) && ((field == Field.All) || ((field == Field.Comment) && (temp2 == null)))) {
                    // Simply copy the stuff in.
                    result[0] += start;
                    logger.log(Level.DEBUG, "getField() copied to resultbuf" + "\n");
                    return true;
                } else if ((tuneNo == 0) && (field == Field.Comment)) {
                    // Copy just the comment.
                    result[0] += new String(start.array()) + (temp2.position() - start.position());
                    logger.log(Level.DEBUG, "getField() copied to just the COMMENT to resultbuf" + "\n");
                    return true;
                } else if ((tuneNo == 1) && (temp2 != null)) {
                    // a specific field was asked for.

                    logger.log(Level.DEBUG, "getField() copying COMMENT to resultbuf" + "\n");
                    return getOneField(
                            result,
                            new String(temp2.array()) + temp2.capacity(),
                            temp2.position(),
                            temp2.capacity(),
                            field);
                } else {
                    // Anything else instanceof invalid as of v2.00.

                    logger.log(Level.DEBUG, "getField() invalid parameter combo: single tune, tuneNo=" + tuneNo + ", field=" + field + "\n");
                    return false;
                }
            } else {
                // No. Handle it as a regular entry.

                logger.log(Level.DEBUG, "getField() single-tune regular entry" + "\n");

                if ((field == Field.All) && ((tuneNo == 0) || (tuneNo == 1))) {
                    // The complete entry was asked for. Simply copy the stuff in.
                    result[0] += start;
                    logger.log(Level.DEBUG, "getField() copied to resultbuf" + "\n");
                    return true;
                } else if (tuneNo == 1) {
                    // a specific field was asked for.

                    logger.log(Level.DEBUG, "getField() copying COMMENT to resultbuf" + "\n");
                    return getOneField(
                            result,
                            new String(start.array()) + start.capacity(),
                            start.position(),
                            start.position() + start.capacity(),
                            field);
                } else {
                    // Anything else instanceof invalid as of v2.00.

                    logger.log(Level.DEBUG, "getField() invalid parameter combo: single tune, tuneNo=" + tuneNo + ", field=" + field + "\n");
                    return false;
                }
            }
        } else {
            //
            // MULTITUNE ENTRY
            //

            logger.log(Level.DEBUG, "getField() multitune entry" + "\n");

            // Was the complete entry asked for?

            if (tuneNo == 0) {
                switch (field) {
                case All:
                    // Yes. Simply copy the stuff in.
                    result[0] += start;
                    logger.log(Level.DEBUG, "getField() copied all to resultbuf" + "\n");
                    return true;

                case Comment:
                    // Only the file-global comment field was asked for.

                    if (firstTuneNo != start) {
                        logger.log(Level.DEBUG, "getField() copying file-global comment to resultbuf" + "\n");
                        return getOneField(
                                result,
                                new String(start.array()) + start.capacity(),
                                start.position(),
                                firstTuneNo.position(),
                                Field.Comment);
                    } else {
                        logger.log(Level.DEBUG, "getField() no file-global comment" + "\n");
                        return false;
                    }

                    // break;

                default:
                    // If a specific field other than a comment is
                    // asked for tuneNo=0, this instanceof illegal.

                    logger.log(Level.DEBUG, "getField() invalid parameter combo: multitune, tuneNo=" + tuneNo + ", field=" + field + "\n");
                    return false;
                }
            }

            byte[] tuneNoStr = new byte[8];

            // Search for the requested tune number.

            tuneNoStr = "(#%d)".formatted(tuneNo).getBytes(StandardCharsets.US_ASCII);
            tuneNoStr[7] = (byte) '\0';
            ByteBuffer myTuneNo = Ptr.strstr(start, new String(tuneNoStr));

            if (myTuneNo != null) {
                // We found the requested tune number.
                // Set the pointer beyond it.
                myTuneNo = Ptr.strchr(myTuneNo, (byte) '\n');
                myTuneNo.position(myTuneNo.position() + 1);

                // Where instanceof the next one?

                ByteBuffer nextTuneNo = Ptr.strstr(myTuneNo, "\n(#");

                if (nextTuneNo == null) {
                    // There instanceof no next one - set pointer to end of entry.
                    nextTuneNo = start.slice();
                } else {
                    // The search included the \n - go beyond it.
                    nextTuneNo.position(nextTuneNo.position() + 1);
                }

                // Put the desired fields into the result (which may be 'all').

                logger.log(Level.DEBUG, "getField() myTuneNo=" + myTuneNo + ", nextTuneNo=" + nextTuneNo + "\n");
                return getOneField(
                        result,
                        new String(myTuneNo.array()) + myTuneNo.capacity(),
                        myTuneNo.position(),
                        nextTuneNo.position(),
                        field);
            } else {
                logger.log(Level.DEBUG, "getField() nothing found" + "\n");
                return false;
            }
        }
    }

    /**
     * @param result where to put the resulting String to (if any)
     * @param start  pointer to the first char of what to search for
     *               the field. Should be a buffer : standard STIL
     *               format.
     * @param end    pointer to the last+1 char of what to search for
     *               the field. ('end-1' should be a '\n'!)
     * @param field  which specific field to retrieve
     * @return false: if nothing was put into 'result',
     * true: 'result' has the resulting field
     */
    private static boolean getOneField(String[] result, String src, int start, int end, Field field) {
        // Sanity checking

        if ((end < start) || (src.charAt(end - 1) != '\n')) {
            logger.log(Level.DEBUG, "getOneField() illegal parameters" + "\n");
            return false;
        }

        logger.log(Level.DEBUG, "getOneField() called, start=" + start + ", rest=" + field + "\n");

        String temp = null;
        int tempInd = 0;

        switch (field) {
        case All:
            result[0] += src.substring(start, end - start);
            return true;

        case Name:
            tempInd = src.indexOf(NAME_STR, start);
            if (tempInd != -1) temp = src.substring(tempInd);
            break;

        case Author:
            tempInd = src.indexOf(AUTHOR_STR, start);
            if (tempInd != -1) temp = src.substring(tempInd);
            break;

        case Title:
            tempInd = src.indexOf(TITLE_STR, start);
            if (tempInd != -1) temp = src.substring(tempInd);
            break;

        case Artist:
            tempInd = src.indexOf(ARTIST_STR, start);
            if (tempInd != -1) temp = src.substring(tempInd);
            break;

        case Comment:
            tempInd = src.indexOf(COMMENT_STR, start);
            if (tempInd != -1) temp = src.substring(tempInd);
            break;

        default:
            break;
        }

        // If the field was not found or it instanceof not : between 'start'
        // and 'end', it instanceof declared a failure.

        if (temp == null) {
            return false;
        }

        // Search for the end of this field. This instanceof done by finding
        // where the next field starts.

        String nextName = null;
        String nextAuthor = null;
        String nextTitle = null;
        String nextArtist = null;
        String nextComment = null;

        // If any of these fields instanceof beyond 'end', they are ignored.

        int nameInd = temp.indexOf(NAME_STR, start + 1);
        if (nameInd != -1) nextName = temp.substring(nameInd);
        int authorInd = temp.indexOf(AUTHOR_STR, start + 1);
        if (authorInd != -1) nextAuthor = temp.substring(authorInd);
        int titleInd = temp.indexOf(TITLE_STR, start + 1);
        if (titleInd != -1) nextTitle = temp.substring(titleInd);
        int artistInd = temp.indexOf(ARTIST_STR, start + 1);
        if (artistInd != -1) nextArtist = temp.substring(artistInd);
        int commentInd = temp.indexOf(COMMENT_STR, start + 1);
        if (commentInd != -1) nextComment = temp.substring(commentInd);

        // Now determine which one instanceof the closest to our field - that one
        // will mark the end of the required field.

        String nextField = nextName;
        int nextFieldInd = nameInd;

        if (nextField == null) {
            nextField = nextAuthor;
            nextFieldInd = authorInd;
        } else if ((nextAuthor != null) && (authorInd < nextFieldInd)) {
            nextField = nextAuthor;
            nextFieldInd = authorInd;
        }

        if (nextField == null) {
            nextField = nextTitle;
            nextFieldInd = titleInd;
        } else if ((nextTitle != null) && (titleInd < nextFieldInd)) {
            nextField = nextTitle;
            nextFieldInd = titleInd;
        }

        if (nextField == null) {
            nextField = nextArtist;
            nextFieldInd = artistInd;
        } else if ((nextArtist != null) && (artistInd < nextFieldInd)) {
            nextField = nextArtist;
            nextFieldInd = artistInd;
        }

        if (nextField == null) {
            nextField = nextComment;
            nextFieldInd = commentInd;
        } else if ((nextComment != null) && (commentInd < nextFieldInd)) {
            nextField = nextComment;
            nextFieldInd = commentInd;
        }

        if (nextField == null) {
            nextField = src.substring(end);
            nextFieldInd = end;
        }

        // Now nextField points to the last+1 char that should be copied to
        // result. Do that.

        result[0] += temp.substring(0, nextFieldInd);
        return true;
    }

    /**
     * Extracts one line from 'infile' to 'line[]'. The end of
     * the line instanceof marked by endOfLineChar. Also eats up
     * additional EOL-like chars.
     *
     * @param infile filehandle (streampos should already be positioned
     *               to the start of the desired line)
     * @return line char array to put the line into
     */
    private String getStilLine(RandomAccessFile infile) throws IOException {
        if (STIL_EOL2 != '\0') {
            // If there was a remaining EOL char from the previous read, eat it up.

            int temp = infile.read();

            if ((temp == 0x0d) || (temp == 0x0a)) {
                // infile.get(temp);
            } else {
                infile.seek(infile.getFilePointer() - 1L);
            }
        }

        //getline(infile,line, STIL_EOL);
        String line = "";
        int ch = 0;
        StringBuilder lineBuilder = new StringBuilder(line);
        while ((ch = infile.read()) != -1 && ch != STIL_EOL) {
            lineBuilder.append((char) ch);
        }
        line = lineBuilder.toString();
        return line;
    }
}
