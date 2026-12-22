package mdplayer.form.sys;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Image;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.Random;
import java.util.ResourceBundle;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;

import mdplayer.Common;
import mdplayer.Common.EnmArcType;
import mdplayer.PlayList;
import mdplayer.Setting;
import mdplayer.driver.FileFormat;
import vavi.awt.dnd.Droppable;
import vavi.util.compat.Tuple4;

import static java.lang.System.getLogger;
import static vavi.util.compat.Util.getExtension;
import static vavi.util.compat.Util.getFileNameWithoutExtension;


/**
 * The play list window.
 * <p>
 * The table shows {@link PlayList#getMusics()} as it is, so the list and the rows cannot drift
 * apart: every edit is made to the list and then the table is told. The song being played is
 * followed by identity, not by row number, so that moving, sorting, adding or removing rows does
 * not lose it.
 */
public class FormPlayList extends JFrame {

    private static final ResourceBundle rb = ResourceBundle.getBundle("mdplayer/properties/resources");

    private static final Logger logger = getLogger(FormPlayList.class.getName());

    /** true while the window is not shown */
    public boolean isClosed = true;
    public Setting setting;

    public FileFormat playFormat = FileFormat.unknown;
    public EnmArcType playArcType = EnmArcType.unknown;

    private PlayList playList;
    private final FormMain frmMain;

    /** set while the song on the list is playing; the screen loop reads it off the EDT */
    private volatile boolean playing = false;

    /** the song being played, or the last one that was */
    private PlayList.Music playingMusic;
    /**
     * where {@link #playingMusic} was when it was last seen; when that song has been removed, the
     * song after this row is the next one
     */
    private int lastPlayIndex = -1;

    /** the kind of list last opened or saved, so that saving offers the same kind back */
    private boolean m3u = false;

    private final Random rand = new Random();
    /** the songs a random play went through, most recent last, for "previous" to walk back */
    private final Deque<PlayList.Music> randomStack = new ArrayDeque<>();
    /**
     * songs in a row that could not be played while going on to the next one, so that a list of
     * nothing but those stops rather than goes round forever
     */
    private int failures;
    private boolean isInitialOpenFolder = true;

    /**
     * the file extensions a drop or a folder is searched for: whatever a registered
     * {@link FileFormat} reads, so a new driver's files can be dropped as soon as it is registered
     */
    private static final Set<String> sext = ServiceLoader.load(FileFormat.class).stream()
            .map(ServiceLoader.Provider::get)
            .map(FileFormat::getExtensions)
            .filter(Objects::nonNull)
            .flatMap(Arrays::stream)
            .map(ex -> ex.toLowerCase(Locale.ROOT))
            .collect(Collectors.toUnmodifiableSet());

    /** the column being sorted by and which way, -1 while the list is in the order it was made */
    private int sortColumn = -1;
    private boolean sortAscending = true;

    /** the window scale, as the main window's "zoom" */
    private int zoom = 1;

    public FormPlayList(FormMain frm) {
        frmMain = frm;
        setting = frm.setting;
        initializeComponent();

        attach(PlayList.load(null));

        restoreBounds();
        restoreViewState();
    }

    /** Makes the table show {@code pl}. */
    private void attach(PlayList pl) {
        playList = pl;
        playList.changed = this::listChanged;
        playingMusic = null;
        lastPlayIndex = -1;
        randomStack.clear();
        undos.clear();
        redos.clear();
        clearSort();
        refresh();
        restoreLastPlayed();
    }

    /**
     * Goes to the song that was played last when the list was saved: it is marked as the one
     * played last, so that "play" and "next" go on from it, and is selected and scrolled to.
     */
    private void restoreLastPlayed() {
        List<PlayList.Music> musics = playList.getMusics();
        int last = playList.getLastPlayed();
        if (last < 0 || last >= musics.size()) return;

        playingMusic = musics.get(last);
        lastPlayIndex = last;
        dgvList.setRowSelectionInterval(last, last);
        // the table has no size until the window is laid out
        SwingUtilities.invokeLater(() -> {
            int row = indexOf(playingMusic);
            if (row >= 0 && row < dgvList.getRowCount()) {
                dgvList.scrollRectToVisible(dgvList.getCellRect(row, 0, true));
            }
        });
    }

    /** {@link PlayList#changed}: songs were added, possibly from another thread. */
    private void listChanged() {
        if (SwingUtilities.isEventDispatchThread()) {
            refresh();
        } else {
            SwingUtilities.invokeLater(this::refresh);
        }
    }

    public boolean isPlaying() {
        return playing;
    }

    public int getMusicCount() {
        return playList.getMusics().size();
    }

    public PlayList getPlayList() {
        return playList;
    }

    /**
     * Marks a song as the one being played.
     *
     * @param n the row, or -1 for the last one, or -2 for the first one, or -3 for the one played
     *          last (the first one when none was)
     * @return the song's type, song number, file and archive, or null when the list is empty
     */
    public Tuple4<Integer, Integer, String, String> setStart(int n) {
        List<PlayList.Music> musics = playList.getMusics();
        if (musics.isEmpty()) return null;

        int i = switch (n) {
            case -1 -> musics.size() - 1;
            case -2 -> 0;
            case -3 -> Math.max(indexOf(playingMusic), 0);
            default -> n;
        };
        if (i < 0 || i >= musics.size()) return null;

        PlayList.Music music = musics.get(i);
        markPlaying(music);
        return new Tuple4<>(typeOf(music), music.songNo, music.fileName, music.arcFileName);
    }

    public void play() {
        playing = true;
    }

    public void stop() {
        playing = false;
    }

    public void save() {
        if (setting.getOther().getEmptyPlayList()) {
            playList.setMusics(new ArrayList<>());
        }
        playList.setLastPlayed(indexOf(playingMusic));
        try {
            playList.save(null);
        } catch (Exception e) {
            // the old list is still there; the player ending goes on with the rest of what it saves
            logger.log(Level.ERROR, "the play list was not saved: " + e.getMessage(), e);
        }
    }

    /** Makes the table show the list as it is now. */
    public void refresh() {
        model.fireTableDataChanged();
    }

    /** The row {@link #playingMusic} is at, or -1. */
    private int indexOf(PlayList.Music music) {
        if (music == null) return -1;
        List<PlayList.Music> musics = playList.getMusics();
        for (int i = 0; i < musics.size(); i++) {
            if (musics.get(i) == music) return i;
        }
        return -1;
    }

    /**
     * The row of the song being played. When that song is no longer on the list this is the row
     * before where it was, so that "next" goes on with the song that took its place.
     */
    private int playIndex() {
        int i = indexOf(playingMusic);
        if (i >= 0) {
            lastPlayIndex = i;
            return i;
        }
        return Math.min(lastPlayIndex, playList.getMusics().size() - 1);
    }

    private void markPlaying(PlayList.Music music) {
        playingMusic = music;
        lastPlayIndex = indexOf(music);
        playFormat = music.format != null ? music.format : FileFormat.unknown;
        playArcType = music.arcType != null ? music.arcType : EnmArcType.unknown;
        dgvList.repaint();
        if (lastPlayIndex >= 0) {
            SwingUtilities.invokeLater(() -> {
                int row = indexOf(playingMusic);
                if (row >= 0 && row < dgvList.getRowCount()) {
                    dgvList.scrollRectToVisible(dgvList.getCellRect(row, 0, true));
                }
            });
        }
    }

    /** The music driver type a song was set to, A to J, as an index. */
    private static int typeOf(PlayList.Music music) {
        if (music.type == null || music.type.isEmpty() || music.type.equals("-")) return 0;
        int m = music.type.charAt(0) - 'A';
        return m < 0 || m > 9 ? 0 : m;
    }

    /** Loads and starts a song and marks it as the one being played. */
    private boolean load(PlayList.Music music) {
        return load(music, true);
    }

    /**
     * Loads and starts a song and marks it as the one being played.
     *
     * @param report whether a song that cannot be loaded is told about in a dialog
     */
    private boolean load(PlayList.Music music, boolean report) {
        playing = false;
        try {
            if (!frmMain.loadAndPlay(typeOf(music), music.songNo, music.fileName, music.arcFileName, report)) {
                return false;
            }
        } catch (Exception e) {
            logger.log(Level.ERROR, e.getMessage(), e);
            return false;
        }
        markPlaying(music);
        playing = true;
        return true;
    }

    private void playRow(int row) {
        if (row < 0 || row >= playList.getMusics().size()) return;
        load(playList.getMusics().get(row));
    }

    public void nextPlay() {
        nextPlayMode(0);
    }

    /**
     * Plays the song after the one being played.
     *
     * @param mode 0: in order, stopping after the last one, 1: at random, 2: in order, going round,
     *             3: the same song again
     */
    public void nextPlayMode(int mode) {
        List<PlayList.Music> musics = playList.getMusics();
        int size = musics.size();
        // go on from the song played last even when it was stopped, as the list shows it
        int pi = playIndex();
        playing = false;
        if (size == 0) return;

        if (mode == 1 && playingMusic != null && indexOf(playingMusic) >= 0) {
            randomStack.addLast(playingMusic);
            while (randomStack.size() > 1000) randomStack.removeFirst();
        }

        // a song that cannot be loaded is passed over, as one that cannot be set up is (skipFailed);
        // a dialog here would hold the screen loop that asked for the song until it was answered
        while (true) {
            pi = nextIndex(mode, pi, size);
            if (pi < 0) return;
            if (load(musics.get(pi), mode == 3)) return;
            if (!skips(mode, size)) return;
        }
    }

    /**
     * @param pi the song played last
     * @return the song to play after it, or -1 for none
     */
    private int nextIndex(int mode, int pi, int size) {
        return switch (mode) {
            case 0 -> pi + 1 < size ? pi + 1 : -1; // normal
            case 1 -> rand.nextInt(size); // random
            case 2 -> pi + 1 < size ? pi + 1 : 0; // all songs loop
            case 3 -> Math.max(pi, 0); // one song loop
            default -> -1;
        };
    }

    /**
     * Counts a song that could not be played, and tells whether to go on to another one.
     * Playing the same song again would fail the same way, and once as many songs as the list
     * holds have failed in a row, the rest most likely would too.
     */
    private boolean skips(int mode, int size) {
        if (mode != 3 && ++failures < size) return true;
        failures = 0;
        return false;
    }

    /**
     * Tells that the song being played has really started coming out.
     */
    public void songStarted() {
        failures = 0;
    }

    /**
     * A song that was loaded could not be set up to play. Goes on to the next one as the play mode
     * says, rather than stopping the list on it.
     *
     * @param mode as {@link #nextPlayMode}
     * @return false when nothing else could be started, and the list has stopped
     */
    public boolean skipFailed(int mode) {
        playing = false;
        if (!skips(mode, playList.getMusics().size())) return false;
        nextPlayMode(mode);
        return playing;
    }

    /**
     * Plays the song before the one being played.
     *
     * @param mode as {@link #nextPlayMode}; at random, this goes back through the songs played
     */
    public void prevPlay(int mode) {
        List<PlayList.Music> musics = playList.getMusics();
        if (musics.isEmpty()) return;

        PlayList.Music music = null;
        if (mode == 1) {
            while (!randomStack.isEmpty()) {
                PlayList.Music m = randomStack.removeLast();
                if (indexOf(m) >= 0) {
                    music = m;
                    break;
                }
            }
        }
        if (music == null) {
            int pi = playIndex();
            if (pi < 1) {
                if (mode != 2 || musics.size() < 2 || pi < 0) return;
                pi = musics.size();
            }
            music = musics.get(pi - 1);
        }

        load(music);
    }

    /** The song being played, as it is on the list, or null. */
    public PlayList.Music getPlayingSongInfo() {
        PlayList.Music music = playingMusic;
        if (music == null) return null;
        if (music.format == null && music.fileName != null) {
            // what a list read from a file carries does not include the format
            try {
                music.format = FileFormat.getFileFormat(music.fileName);
            } catch (Exception e) {
                logger.log(Level.DEBUG, e.getMessage(), e);
            }
        }
        return music;
    }

    // ---- editing

    /** The songs on the selected rows, in row order. */
    private List<PlayList.Music> selectedMusics() {
        List<PlayList.Music> musics = playList.getMusics();
        List<PlayList.Music> selected = new ArrayList<>();
        for (int r : dgvList.getSelectedRows()) {
            if (r < musics.size()) selected.add(musics.get(r));
        }
        return selected;
    }

    /** Selects the rows the songs are at. */
    private void select(List<PlayList.Music> selected) {
        dgvList.clearSelection();
        for (PlayList.Music music : selected) {
            int i = indexOf(music);
            if (i >= 0) dgvList.addRowSelectionInterval(i, i);
        }
        int lead = selected.isEmpty() ? -1 : indexOf(selected.getFirst());
        if (lead >= 0) dgvList.scrollRectToVisible(dgvList.getCellRect(lead, 0, true));
    }

    private void tsmiDelThis_Click(ActionEvent ev) {
        int[] rows = dgvList.getSelectedRows();
        if (rows.length < 1) return;

        List<PlayList.Music> musics = playList.getMusics();
        int pi = playIndex();
        Set<PlayList.Music> removed = Collections.newSetFromMap(new IdentityHashMap<>());
        removed.addAll(selectedMusics());
        int before = 0; // how many rows above the song being played go
        for (int r : rows) {
            if (r < pi) before++;
        }
        boolean playingRemoved = removed.contains(playingMusic);
        remember();
        musics.removeIf(removed::contains);
        randomStack.removeIf(removed::contains);
        clearSort();
        refresh();

        if (playingRemoved) {
            lastPlayIndex = pi - before - 1;
        } else {
            playIndex();
        }

        if (!musics.isEmpty()) {
            int next = Math.min(rows[0], musics.size() - 1);
            dgvList.setRowSelectionInterval(next, next);
        }
    }

    private void tsmiDelAllMusic_Click(ActionEvent ev) {
        if (playList.getMusics().isEmpty()) return;

        int res = JOptionPane.showConfirmDialog(this, text("msgDelAllMusic", "All songs in the playlist will be removed. Is that okay?"),
                getTitle(), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (res != JOptionPane.YES_OPTION) return;

        remember();
        playList.getMusics().clear();
        randomStack.clear();
        playingMusic = null;
        lastPlayIndex = -1;
        clearSort();
        refresh();
    }

    /**
     * The same song: the same file, the same entry in the same archive and the same song number.
     * A file with several songs in it may be on the list once per song.
     */
    private static List<Object> identity(PlayList.Music music) {
        return Arrays.asList(normalized(music.fileName), normalized(music.arcFileName), music.songNo);
    }

    private static String normalized(String path) {
        if (path == null || path.isEmpty()) return null;
        try {
            return Path.of(path).toAbsolutePath().normalize().toString();
        } catch (InvalidPathException e) {
            return path;
        }
    }

    /**
     * Removes the songs that are on the list more than once, keeping the first of each. The song
     * being played is kept in place of an earlier copy of it, so that it goes on being played.
     */
    private void tsmiDelDuplicated_Click(ActionEvent ev) {
        removeDuplicates(FormPlayList::identity);
    }

    /**
     * Removes the songs whose {@code identity} is that of an earlier one, keeping the song being
     * played as {@link #tsmiDelDuplicated_Click} does. A song whose identity is null is kept.
     */
    private void removeDuplicates(Function<PlayList.Music, Object> identity) {
        List<PlayList.Music> musics = playList.getMusics();
        Object playingId = playingMusic != null && indexOf(playingMusic) >= 0 ? identity.apply(playingMusic) : null;
        Set<Object> seen = new HashSet<>();
        Set<PlayList.Music> removed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PlayList.Music music : musics) {
            Object id = identity.apply(music);
            if (id == null) continue;
            if (id.equals(playingId) ? music != playingMusic : !seen.add(id)) removed.add(music);
        }
        if (removed.isEmpty()) return;

        List<PlayList.Music> selected = selectedMusics();
        remember();
        musics.removeIf(removed::contains);
        randomStack.removeIf(removed::contains);
        clearSort();
        refresh();
        playIndex();
        select(selected.stream().filter(m -> !removed.contains(m)).toList());
        logger.log(Level.INFO, removed.size() + " duplicated songs were removed from the play list");
    }

    /**
     * Removes the songs whose files have the same contents as an earlier one's, the same song of
     * the same file under another name or in another folder. The files are hashed on
     * {@link #reader}, which may take a while on a long list; songs added meanwhile are kept.
     * A song in an archive is the archive's contents plus its entry, the entry is not unpacked.
     */
    private void tsmiDelDuplicatedByHash_Click(ActionEvent ev) {
        PlayList target = playList;
        List<PlayList.Music> snapshot = new ArrayList<>(playList.getMusics());
        batches++;
        progress("msgHashing", "hashing", 0, 0);
        reading = reader.submit(() -> {
            Map<PlayList.Music, Object> ids = new IdentityHashMap<>();
            try {
                Map<String, String> hashes = new HashMap<>(); // a file's path to its contents' hash
                long last = System.nanoTime();
                for (int i = 0; i < snapshot.size(); i++) {
                    PlayList.Music music = snapshot.get(i);
                    boolean inArchive = music.arcFileName != null && !music.arcFileName.isEmpty();
                    String file = normalized(inArchive ? music.arcFileName : music.fileName);
                    String hash = file == null ? null : hashes.computeIfAbsent(file, FormPlayList::hash);
                    if (hash != null) {
                        ids.put(music, Arrays.asList(hash, inArchive ? music.fileName : null, music.songNo));
                    }
                    long now = System.nanoTime();
                    if (now - last >= chunkNanos) {
                        last = now;
                        int done = i + 1;
                        SwingUtilities.invokeLater(() -> progress("msgHashing", "hashing", done, snapshot.size()));
                    }
                }
            } catch (Exception ex) {
                logger.log(Level.ERROR, ex.getMessage(), ex);
                ids.clear();
            } finally {
                SwingUtilities.invokeLater(() -> {
                    batches--;
                    progress(0, 0);
                    if (target == playList && !ids.isEmpty()) removeDuplicates(ids::get);
                });
            }
        });
    }

    /** The hash of a file's contents, or null when it cannot be read. */
    private static String hash(String file) {
        try (InputStream is = Files.newInputStream(Path.of(file))) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = is.read(buf)) > 0; ) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (IOException | InvalidPathException | NoSuchAlgorithmException e) {
            logger.log(Level.DEBUG, file + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Moves the selected songs one row up or down, keeping them selected. A song that is already
     * against the end, or against another selected song that is, stays.
     */
    private void move(int direction) {
        List<PlayList.Music> selected = selectedMusics();
        if (selected.isEmpty()) return;

        List<PlayList.Music> musics = playList.getMusics();
        Set<PlayList.Music> sel = Collections.newSetFromMap(new IdentityHashMap<>());
        sel.addAll(selected);
        remember();
        if (direction < 0) {
            for (int i = 1; i < musics.size(); i++) {
                if (sel.contains(musics.get(i)) && !sel.contains(musics.get(i - 1))) {
                    musics.add(i - 1, musics.remove(i));
                }
            }
        } else {
            for (int i = musics.size() - 2; i >= 0; i--) {
                if (sel.contains(musics.get(i)) && !sel.contains(musics.get(i + 1))) {
                    musics.add(i + 1, musics.remove(i));
                }
            }
        }
        clearSort();
        refresh();
        playIndex();
        select(selected);
    }

    private void tsbUp_Click(ActionEvent ev) {
        move(-1);
    }

    private void tsbDown_Click(ActionEvent ev) {
        move(1);
    }

    /** Sets the music driver type of the selected songs to the menu item's action command, "-" for none. */
    private void tsmiA_Click(ActionEvent ev) {
        String type = ((JMenuItem) ev.getSource()).getActionCommand();
        List<PlayList.Music> selected = selectedMusics();
        if (selected.isEmpty()) return;
        remember(selected);
        for (PlayList.Music music : selected) {
            music.type = type;
        }
        refresh();
        select(selected);
    }

    // ---- undoing

    /** how many edits of the list can be undone */
    private static final int undoSize = 10;

    /**
     * The list as it was at one time: the songs in their order, and the types of the songs an edit
     * set the type of. A song is kept by reference, so its tags are not copied.
     */
    private record State(List<PlayList.Music> musics, Map<PlayList.Music, String> types,
                         PlayList.Music playingMusic, int sortColumn, boolean sortAscending,
                         List<PlayList.Music> selected) {}

    /** the states before the edits that can be undone, the latest last */
    private final Deque<State> undos = new ArrayDeque<>();
    /** the states before the undos that can be redone, the latest last */
    private final Deque<State> redos = new ArrayDeque<>();

    /** The list as it is now, with the types of {@code typed} when not null. */
    private State state(Collection<PlayList.Music> typed) {
        Map<PlayList.Music, String> types = null;
        if (typed != null) {
            types = new IdentityHashMap<>();
            for (PlayList.Music music : typed) types.put(music, music.type);
        }
        return new State(new ArrayList<>(playList.getMusics()), types, playingMusic, sortColumn, sortAscending, selectedMusics());
    }

    /** Keeps the list as it is now, before it is edited, so that the edit can be undone. */
    private void remember() {
        remember(null);
    }

    /** @param typed the songs whose type the edit sets, or null when it sets none */
    private void remember(Collection<PlayList.Music> typed) {
        push(undos, state(typed));
        redos.clear();
    }

    private static void push(Deque<State> states, State state) {
        states.addLast(state);
        while (states.size() > undoSize) states.removeFirst();
    }

    /** Takes the list back to before the last edit. */
    void undo() {
        swap(undos, redos);
    }

    /** Does again the edit undone last. */
    void redo() {
        swap(redos, undos);
    }

    /** Takes the list to the latest state of {@code from}, keeping the list as it is now on {@code to}. */
    private void swap(Deque<State> from, Deque<State> to) {
        if (from.isEmpty()) return;
        State s = from.removeLast();
        push(to, state(s.types() == null ? null : s.types().keySet()));

        List<PlayList.Music> musics = playList.getMusics();
        musics.clear();
        musics.addAll(s.musics());
        if (s.types() != null) s.types().forEach((music, type) -> music.type = type);
        // the song being played may have changed since, only a list emptied lost it
        if (playingMusic == null) playingMusic = s.playingMusic();
        sortColumn = s.sortColumn();
        sortAscending = s.sortAscending();
        updateHeaders();
        refresh();
        playIndex();
        select(s.selected());
    }

    boolean canUndo() {
        return !undos.isEmpty();
    }

    boolean canRedo() {
        return !redos.isEmpty();
    }

    // ---- searching

    /**
     * A search's text as it is compared: case, and full width against half width (ＡＢＣ, ｶﾅ),
     * do not count.
     */
    static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /** Whether a song's titles, game, composer or file name have {@code query} in them. */
    static boolean matches(PlayList.Music m, String query) {
        for (String s : new String[] {m.title, m.titleJ, m.game, m.gameJ, m.composer, m.composerJ,
                m.fileName == null ? null : Path.of(m.fileName).getFileName().toString(), m.arcFileName}) {
            if (s != null && normalize(s).contains(query)) return true;
        }
        return false;
    }

    /**
     * The row of the first song from {@code from} on that has {@code query} in it, going round at
     * the end of the list.
     *
     * @param step 1 to go down, -1 to go up
     * @return the row, or -1 when no song has it
     */
    int find(String query, int from, int step) {
        List<PlayList.Music> musics = playList.getMusics();
        int size = musics.size();
        if (query.isEmpty() || size == 0) return -1;
        String q = normalize(query);
        for (int i = 0; i < size; i++) {
            int row = Math.floorMod(from + i * step, size);
            if (matches(musics.get(row), q)) return row;
        }
        return -1;
    }

    /**
     * Goes to a song with the search box's text in it and selects it.
     *
     * @param next false while the text is being typed: the song selected stays while it still
     *             matches; true for the one after it (Enter)
     * @param step 1 to go down, -1 to go up
     */
    private void search(boolean next, int step) {
        String query = tstSearch.getText();
        if (query.isEmpty()) {
            tstSearch.setBackground(UIManager.getColor("TextField.background"));
            return;
        }
        int current = dgvList.getSelectedRow();
        int from = current < 0 ? (step > 0 ? 0 : -1) : next ? current + step : current;
        int row = find(query, from, step);
        tstSearch.setBackground(row < 0 ? notFoundBackground : UIManager.getColor("TextField.background"));
        if (row < 0) return;
        dgvList.setRowSelectionInterval(row, row);
        dgvList.scrollRectToVisible(dgvList.getCellRect(row, 0, true));
    }

    private static final Color notFoundBackground = new Color(0xff, 0xd0, 0xd0);

    // ---- sorting

    /** Sorts the list by a column; the same column again turns the order round. */
    private void sortBy(int column) {
        if (column < 0 || column == cols.clmPlayingNow.ordinal()) return;
        List<PlayList.Music> selected = selectedMusics();

        sortAscending = column != sortColumn || !sortAscending;
        sortColumn = column;

        Comparator<PlayList.Music> c = Comparator.comparing(m -> sortKey(m, column), (a, b) -> {
            if (a == null) return b == null ? 0 : 1; // blanks go last either way
            if (b == null) return -1;
            int r = a instanceof Integer ia && b instanceof Integer ib
                    ? Integer.compare(ia, ib)
                    : naturalCompare(a.toString(), b.toString());
            return sortAscending ? r : -r;
        });
        remember();
        playList.getMusics().sort(c); // a stable sort, so sorting by one column then another works
        updateHeaders();
        refresh();
        playIndex();
        select(selected);
    }

    private static Object sortKey(PlayList.Music m, int column) {
        // the file name column shows the name only, but sorts by where the file is, so a folder stays together
        Object v = column == cols.clmDispFileName.ordinal() ? fullPath(m) : value(m, cols.values()[column]);
        if (v instanceof String s && s.isBlank()) return null;
        return v;
    }

    /**
     * The song's file with its folders, an archive member after the archive it is in.
     * The separators become the lowest character, so {@code a/b/x} sorts before {@code a/b-c/x}
     * and a folder's files stay together.
     */
    private static String fullPath(PlayList.Music m) {
        String path = path(m);
        return path == null ? null : path.replace(File.separatorChar, '\0').replace('/', '\0');
    }

    /** The song's file with its folders, an archive member after the archive it is in. */
    private static String path(PlayList.Music m) {
        if (m.fileName == null) return null;
        return m.arcFileName == null || m.arcFileName.isEmpty() ? m.fileName : m.arcFileName + '/' + m.fileName;
    }

    /**
     * Compares like {@link String#CASE_INSENSITIVE_ORDER}, but a run of digits counts as the number it is,
     * so {@code Trk 2} goes before {@code Trk 10} and {@code 2.m} before {@code 10.m}.
     * Numbers equal in value fall back to fewer leading zeros first.
     */
    static int naturalCompare(String a, String b) {
        int i = 0, j = 0;
        int zeros = 0; // the first difference in leading zeros, used only when all else is equal
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i), cb = b.charAt(j);
            if (isDigit(ca) && isDigit(cb)) {
                int si = i, sj = j;
                while (i < a.length() && a.charAt(i) == '0') i++;
                while (j < b.length() && b.charAt(j) == '0') j++;
                int ni = i, nj = j;
                while (i < a.length() && isDigit(a.charAt(i))) i++;
                while (j < b.length() && isDigit(b.charAt(j))) j++;
                int r = Integer.compare(i - ni, j - nj); // a longer number is a bigger one
                if (r == 0) r = a.substring(ni, i).compareTo(b.substring(nj, j));
                if (r != 0) return r;
                if (zeros == 0) zeros = Integer.compare(ni - si, nj - sj);
            } else {
                if (ca != cb) {
                    ca = Character.toLowerCase(Character.toUpperCase(ca));
                    cb = Character.toLowerCase(Character.toUpperCase(cb));
                    if (ca != cb) return ca - cb;
                }
                i++;
                j++;
            }
        }
        int r = Integer.compare(a.length() - i, b.length() - j);
        return r != 0 ? r : zeros;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** The list order is no longer the sorted one. */
    private void clearSort() {
        if (sortColumn == -1) return;
        sortColumn = -1;
        updateHeaders();
    }

    private void updateHeaders() {
        for (cols c : cols.values()) {
            String h = header(c.name());
            if (c.ordinal() == sortColumn) h += sortAscending ? " ▲" : " ▼";
            dgvList.getColumnModel().getColumn(c.ordinal()).setHeaderValue(h);
        }
        dgvList.getTableHeader().repaint();
    }

    // ---- adding

    private void tsbOpenPlayList_Click(ActionEvent ev) {
        JFileChooser ofd = new JFileChooser();
        FileFilter xmlFilter = Common.toFileFilters("XML file(*.xml)|*.xml").getFirst();
        FileFilter m3uFilter = Common.toFileFilters("M3U file(*.m3u)|*.m3u").getFirst();
        ofd.addChoosableFileFilter(xmlFilter);
        ofd.addChoosableFileFilter(m3uFilter);
        ofd.setFileFilter(m3u ? m3uFilter : xmlFilter);
        ofd.setDialogTitle(text("dlgOpenPlayList", "Select a playlist file"));
        setInitialDirectory(ofd);

        if (ofd.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        isInitialOpenFolder = false;

        try {
            String filename = ofd.getSelectedFile().getPath();

            m3u = filename.toLowerCase().endsWith(".m3u");
            playing = false;

            if (!m3u) {
                // a large list takes a while to parse, the window is shown the list when it is done
                reading = reader.submit(() -> {
                    PlayList pl = PlayList.load(filename);
                    SwingUtilities.invokeLater(() -> attach(pl));
                });
            } else {
                attach(new PlayList());
                read(() -> PlayList.loadM3U(filename).getMusics().stream().map(ms -> ms.fileName).toList(), null);
            }
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
            JOptionPane.showMessageDialog(this, text("msgLoadFailed", "File loading failed."));
        }
    }

    private void tsbSavePlayList_Click(ActionEvent ev) {
        JFileChooser sfd = new JFileChooser();
        FileFilter xmlFilter = Common.toFileFilters("XML file(*.xml)|*.xml").getFirst();
        FileFilter m3uFilter = Common.toFileFilters("M3U file(*.m3u)|*.m3u").getFirst();
        sfd.addChoosableFileFilter(xmlFilter);
        sfd.addChoosableFileFilter(m3uFilter);
        // upstream STBL546: a list opened as an m3u is offered back as an m3u
        sfd.setFileFilter(m3u ? m3uFilter : xmlFilter);
        sfd.setDialogTitle(text("dlgSavePlayList", "Save the playlist file"));
        setInitialDirectory(sfd);

        if (sfd.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        isInitialOpenFolder = false;
        String filename = sfd.getSelectedFile().getPath();

        if (getExtension(Path.of(filename).getFileName().toString()).isEmpty()) {
            filename += sfd.getFileFilter() == m3uFilter ? ".m3u" : ".xml";
        }

        try {
            m3u = filename.toLowerCase().endsWith(".m3u");

            if (!m3u) {
                playList.setLastPlayed(indexOf(playingMusic));
                playList.save(filename);
            } else {
                playList.saveM3U(filename);
            }
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
            JOptionPane.showMessageDialog(this, text("msgSaveFailed", "File saving failed."));
        }
    }

    private void setInitialDirectory(JFileChooser fc) {
        String dataPath = setting.getOther().getDefaultDataPath();
        if (dataPath != null && !dataPath.isEmpty() && Files.exists(Path.of(dataPath)) && isInitialOpenFolder) {
            fc.setCurrentDirectory(new File(dataPath));
        }
    }

    private void tsbAddMusic_Click(ActionEvent ev) {
        JFileChooser ofd = new JFileChooser();
        supportFileFilters().forEach(ofd::addChoosableFileFilter);
        ofd.setDialogTitle(text("dlgAddMusic", "Select a file"));
        int filterIndex = setting.getOther().getFilterIndex();
        FileFilter[] filters = ofd.getChoosableFileFilters();
        if (filterIndex >= 0 && filterIndex < filters.length) {
            ofd.setFileFilter(filters[filterIndex]);
        } else {
            ofd.setFileFilter(filters[filters.length - 1]); // all supported files
        }
        setInitialDirectory(ofd);
        ofd.setMultiSelectionEnabled(true);

        if (ofd.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        isInitialOpenFolder = false;
        setting.getOther().setFilterIndex(Common.getFilterIndex(ofd));

        addFiles(Arrays.stream(ofd.getSelectedFiles()).map(File::getAbsolutePath).toList(), -1);
    }

    /**
     * The filters of the add music dialog. The resource names the formats it knew of in their own
     * words, but it is written by hand and fell behind the drivers (".mmf" could not be chosen at
     * all), so a registered {@link FileFormat} it does not name gets a filter of its own, and "all
     * supported files" is {@link #sext}, what a drop or a folder takes.
     */
    static List<FileFilter> supportFileFilters() {
        List<FileFilter> filters = new ArrayList<>(Common.toFileFilters(rb.getString("cntSupportFile")));
        // the resource ends with "all supported files" then "all files"
        FileFilter allFiles = filters.removeLast();
        String allSupported = filters.removeLast().getDescription().replaceFirst("\\s*\\(.*$", "");

        File probe = new File("_");
        ServiceLoader.load(FileFormat.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(f -> f.getExtensions() != null && f.getExtensions().length > 0)
                .filter(f -> Arrays.stream(f.getExtensions()).noneMatch(ex -> filters.stream().anyMatch(ff -> ff.accept(new File(probe + ex)))))
                .forEach(f -> {
                    String name = f.getType() != null ? f.getType().toString() : f.getClass().getSimpleName().replaceFirst("(File)?Format$", "");
                    String exts = Arrays.stream(f.getExtensions()).map(ex -> "*" + ex.toLowerCase(Locale.ROOT)).collect(Collectors.joining(";"));
                    filters.add(Common.toFileFilters(name + " (" + exts + ")|" + exts).getFirst());
                });

        String all = sext.stream().sorted().map(ex -> "*" + ex).collect(Collectors.joining(";"));
        filters.add(Common.toFileFilters(allSupported + "|" + all).getFirst());
        filters.add(allFiles);
        return filters;
    }

    private void tsbAddFolder_Click(ActionEvent ev) {
        JFileChooser fbd = new JFileChooser();
        fbd.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fbd.setDialogTitle(text("dlgAddFolder", "Please specify the folder."));
        String dataPath = setting.getOther().getDefaultDataPath();
        if (dataPath != null && !dataPath.isEmpty() && Files.exists(Path.of(dataPath))) {
            fbd.setCurrentDirectory(new File(dataPath));
        }

        if (fbd.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        addFiles(List.of(fbd.getSelectedFile().getAbsolutePath()), -1);
    }

    /** Adds songs to the end of the list, what is in a folder included. They come in as they are read. */
    public void addFiles(List<String> files) {
        addFiles(files, -1);
    }

    /**
     * Adds songs to the list, what is in a folder included. The files are looked for and read on
     * {@link #reader}, and the songs come into the list a few at a time as they are read, so that a
     * large folder does not hold up the window.
     *
     * @param files files or folders
     * @param row the row to insert them before, or -1 for after the last one
     * @return true when there was anything to look at; whether songs were found in it is known later
     */
    private boolean addFiles(List<String> files, int row) {
        if (files.isEmpty()) return false;

        List<PlayList.Music> musics = playList.getMusics();
        // the rows may move while the files are read, the song they go before stays the same
        PlayList.Music before = row >= 0 && row < musics.size() ? musics.get(row) : null;
        read(() -> trueFileNameList(files), before);
        return true;
    }

    // ---- reading songs away from the window

    /** reads the files songs are added from, one batch after another, in the order they were given */
    private final ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mdplayer-playlist-reader");
        t.setDaemon(true);
        return t;
    });

    /** the last job handed to {@link #reader} */
    private volatile Future<?> reading = CompletableFuture.completedFuture(null);

    /** the batches handed to {@link #reader} and not yet done, touched on the EDT only */
    private int batches = 0;

    /** how often the songs read so far are put on the list */
    private static final long chunkNanos = 200_000_000L;

    /**
     * Reads the songs of the files {@code names} lists on {@link #reader} and puts them on the list
     * before {@code before}, or at the end when that is null or no longer there.
     *
     * @param names gives the files; it is called on the reader, a folder may take a while to list
     */
    private void read(Supplier<List<String>> names, PlayList.Music before) {
        PlayList target = playList;
        // the first song the batch added, to select what was added once it is all in
        PlayList.Music[] first = new PlayList.Music[1];
        int[] count = new int[1];
        batches++;
        reading = reader.submit(() -> {
            try {
                List<String> filenames = names.get();
                List<PlayList.Music> chunk = new ArrayList<>();
                long last = System.nanoTime();
                for (int i = 0; i < filenames.size(); i++) {
                    chunk.addAll(PlayList.read(filenames.get(i)));
                    long now = System.nanoTime();
                    if (now - last >= chunkNanos || i == filenames.size() - 1) {
                        List<PlayList.Music> c = chunk;
                        chunk = new ArrayList<>();
                        last = now;
                        int done = i + 1;
                        SwingUtilities.invokeLater(() -> {
                            progress(done, filenames.size());
                            insert(target, before, c, first, count);
                        });
                    }
                }
            } catch (Exception ex) {
                logger.log(Level.ERROR, ex.getMessage(), ex);
            } finally {
                SwingUtilities.invokeLater(() -> {
                    batches--;
                    progress(0, 0);
                    if (target == playList && count[0] > 0) {
                        int at = indexOf(first[0]);
                        if (at >= 0) {
                            int end = Math.min(at + count[0], playList.getMusics().size()) - 1;
                            dgvList.setRowSelectionInterval(at, end);
                            dgvList.scrollRectToVisible(dgvList.getCellRect(at, 0, true));
                        }
                    }
                });
            }
        });
    }

    /** Puts songs read on {@link #reader} on the list, on the EDT. */
    private void insert(PlayList target, PlayList.Music before, List<PlayList.Music> added, PlayList.Music[] first, int[] count) {
        if (target != playList || added.isEmpty()) return; // another list was opened meanwhile

        List<PlayList.Music> musics = playList.getMusics();
        int at = indexOf(before);
        if (at < 0) at = musics.size();
        if (first[0] == null) {
            remember(); // undoing takes the whole batch away, the songs read so far
            first[0] = added.getFirst();
            dgvList.scrollRectToVisible(dgvList.getCellRect(at, 0, true));
        }
        musics.addAll(at, added);
        count[0] += added.size();

        clearSort();
        refresh();
        playIndex();
        int from = indexOf(first[0]);
        dgvList.setRowSelectionInterval(from, Math.min(from + count[0], musics.size()) - 1);
    }

    /** Shows how far the reading has got in the title, nothing when {@code total} is 0. */
    private void progress(int done, int total) {
        progress("msgReading", "reading", done, total);
    }

    /** Shows how far {@code what} has got in the title, nothing when {@code total} is 0 and nothing is going on. */
    private void progress(String what, String defaultWhat, int done, int total) {
        String title = text("$this.Text", "play list");
        if (total > 0) {
            title += " - " + text(what, defaultWhat) + " " + done + " / " + total;
        } else if (batches > 0) {
            title += " - " + text(what, defaultWhat);
        }
        setTitle(title);
    }

    /** Waits until what has been handed to {@link #reader} so far is read, for tests. */
    void awaitReading() throws Exception {
        reading.get();
    }

    /** A file or a folder dropped on the list. */
    private boolean dropped(Path path) {
        try {
            return addFiles(List.of(path.toAbsolutePath().toString()), dropRow());
        } catch (Exception ex) {
            logger.log(Level.ERROR, ex.getMessage(), ex);
            JOptionPane.showMessageDialog(this, text("msgLoadFailed", "File loading failed."));
            return false;
        }
    }

    /**
     * The row a drop goes before, or -1 for after the last one. The drop carries no place, but the
     * pointer is still where it was let go ({@link JComponent#getMousePosition()} is null during a
     * native drag on some platforms, so the screen position is used). The lower half of a row
     * means after it, so a song let go just under the one playing is played next.
     */
    private int dropRow() {
        PointerInfo pointer = MouseInfo.getPointerInfo();
        if (pointer == null) return -1;
        Point p = pointer.getLocation();
        SwingUtilities.convertPointFromScreen(p, dgvList);
        int row = dgvList.rowAtPoint(p);
        if (row < 0) return -1;
        Rectangle r = dgvList.getCellRect(row, 0, true);
        return p.y >= r.y + r.height / 2 ? row + 1 : row;
    }

    /** Lists the playable files among {@code files}, going into folders, each once. */
    private static List<String> trueFileNameList(List<String> files) {
        Set<String> res = new LinkedHashSet<>();
        trueFileNameList(res, files);
        return new ArrayList<>(res);
    }

    private static void trueFileNameList(Set<String> res, List<String> files) {
        for (String f : files) {
            Path path = Path.of(f);
            if (Files.isDirectory(path)) {
                try (Stream<Path> s = Files.list(path)) {
                    trueFileNameList(res, s.map(Path::toString).sorted().toList());
                } catch (IOException e) {
                    logger.log(Level.WARNING, e.getMessage(), e);
                }
            } else if (Files.exists(path)) {
                if (sext.contains(getExtension(f).toLowerCase())) {
                    res.add(f);
                }
            }
        }
    }

    // ---- the files that go with a song

    /** the song {@link #text}, {@link #mml} and {@link #img} were looked up for */
    private PlayList.Music checkedMusic;
    private String text = "";
    private String mml = "";
    private String img = "";

    /** Looks for a text, an MML and an image next to a song when it starts. */
    private void timer1_Tick(ActionEvent ev) {
        if (setting == null) return;
        PlayList.Music music = playing ? playingMusic : null;
        if (music == checkedMusic) return;
        checkedMusic = music;

        text = mml = img = "";
        String fn = music == null ? null : music.arcFileName != null && !music.arcFileName.isEmpty() ? music.arcFileName : music.fileName;
        Path dir = fn == null ? null : Path.of(fn).toAbsolutePath().getParent();
        if (dir != null) {
            String bfn = dir.resolve(getFileNameWithoutExtension(Path.of(fn).getFileName().toString())).toString();
            String bfnFld = dir.getFileName() != null ? dir.resolve(dir.getFileName()).toString() : bfn;

            text = find(bfn, bfnFld, setting.getOther().getTextExt());
            mml = find(bfn, bfnFld, setting.getOther().getMMLExt());
            img = find(bfn, bfnFld, setting.getOther().getImageExt());
        }

        tsbTextExt.setEnabled(!text.isEmpty());
        tsbMMLExt.setEnabled(!mml.isEmpty());
        tsbImgExt.setEnabled(!img.isEmpty());

        if (setting.getOther().getAutoOpenText()) open(text);
        if (setting.getOther().getAutoOpenMML()) open(mml);
        if (setting.getOther().getAutoOpenImg()) open(img);
    }

    /** The first of {@code base.ext} or {@code folderBase.ext} that is there, or "". */
    private static String find(String base, String folderBase, String exts) {
        if (exts == null) return "";
        for (String ext : exts.split(";")) {
            ext = ext.trim();
            if (ext.isEmpty()) continue;
            if (Files.exists(Path.of(base + "." + ext))) return base + "." + ext;
            if (Files.exists(Path.of(folderBase + "." + ext))) return folderBase + "." + ext;
        }
        return "";
    }

    /** Opens a file or a folder with what the desktop opens it with. */
    private void open(String path) {
        if (path == null || path.isEmpty()) return;
        try {
            Desktop.getDesktop().open(new File(path));
        } catch (Exception e) {
            logger.log(Level.WARNING, "cannot open " + path + ": " + e.getMessage());
        }
    }

    private void tsbTextExt_Click(ActionEvent ev) {
        open(text);
    }

    private void tsbMMLExt_Click(ActionEvent ev) {
        open(mml);
    }

    private void tsbImgExt_Click(ActionEvent ev) {
        open(img);
    }

    private void tsmiOpenFolder_Click(ActionEvent ev) {
        List<PlayList.Music> selected = selectedMusics();
        if (selected.isEmpty()) return;
        PlayList.Music music = selected.getFirst();
        String fn = music.arcFileName != null && !music.arcFileName.isEmpty() ? music.arcFileName : music.fileName;
        Path dir = Path.of(fn).toAbsolutePath().getParent();
        if (dir != null) open(dir.toString());
    }

    // ---- the window

    private void restoreBounds() {
        Point p = setting.getLocation().getPPlayList();
        if (p != null && !p.equals(Setting.EmptyPoint)) {
            setLocation(p);
        }
        Dimension d = setting.getLocation().getPPlayListWH();
        if (d != null && d.width > 0 && d.height > 0) {
            setSize(d);
            setPreferredSize(d);
        }
    }

    private void storeBounds() {
        setting.getLocation().setPPlayList(getLocation());
        setting.getLocation().setPPlayListWH(getSize());
        storeViewState();
    }

    /** Puts back which titles were shown and how wide the columns were. */
    private void restoreViewState() {
        switch (setting.getLocation().getPlayListLang()) {
        case "en" -> tsbEnglish.setSelected(true);
        case "ja" -> tsbJapanese.setSelected(true);
        default -> tsbAll.setSelected(true);
        }

        String widths = setting.getLocation().getPlayListColumnWidths();
        if (widths != null && !widths.isEmpty()) {
            String[] parts = widths.split(",");
            for (int i = 0; i < parts.length && i < baseWidths.length; i++) {
                try {
                    int w = Integer.parseInt(parts[i].trim());
                    if (w > 0) baseWidths[i] = w;
                } catch (NumberFormatException e) {
                    logger.log(Level.DEBUG, "bad play list column width: " + parts[i]);
                }
            }
        }
        updateColumnVisibility();
    }

    /** Puts which titles are shown and the columns' widths into the settings. */
    public void storeViewState() {
        setting.getLocation().setPlayListLang(tsbEnglish.isSelected() ? "en" : tsbJapanese.isSelected() ? "ja" : "all");
        setting.getLocation().setPlayListColumnWidths(Arrays.stream(baseWidths)
                .mapToObj(String::valueOf)
                .collect(Collectors.joining(",")));
    }

    @Override
    public void setVisible(boolean b) {
        if (!b && isVisible()) storeBounds();
        super.setVisible(b);
        isClosed = !b;
    }

    /**
     * Scales the tool bar as the other windows are. The list and its menu stay at x1: they are
     * text to read, and a zoomed list shows only a few songs.
     *
     * @param zoom the main window's zoom, 1 to 4
     */
    public void setZoom(int zoom) {
        zoom = Math.max(1, zoom);
        int old = this.zoom;
        this.zoom = zoom;

        for (Component c : toolStrip1.getComponents()) {
            // the search box is text to read, as the list is, so it stays at x1 with it
            if (c != tstSearch && c instanceof JComponent jc) {
                Font base = (Font) jc.getClientProperty(BASE_FONT);
                if (base == null) {
                    base = c.getFont();
                    jc.putClientProperty(BASE_FONT, base);
                }
                // a UIResource font is the look and feel's to replace, and aqua puts its own tool bar
                // font back over it: a zoomed one has to be a plain font to stay
                c.setFont(zoom == 1 ? base : new Font(base.getAttributes()).deriveFont(base.getSize2D() * zoom));
            }
            if (c instanceof AbstractButton b && b.getClientProperty(BASE_ICON) instanceof BufferedImage image) {
                b.setIcon(scaled(image, zoom));
            }
        }

        if (old != zoom) {
            // the window keeps its size, only growing so that the zoomed tool bar fits
            Dimension bar = toolStrip1.getPreferredSize();
            Insets in = getInsets();
            Dimension min = new Dimension(Math.max(400, bar.width + in.left + in.right), 120 + bar.height);
            setMinimumSize(min);
            Dimension d = getSize();
            if (d.width < min.width || d.height < min.height) {
                Dimension size = new Dimension(Math.max(min.width, d.width), Math.max(min.height, d.height));
                setPreferredSize(size);
                setSize(size);
            }
        }
        revalidate();
        repaint();
    }

    private static ImageIcon scaled(BufferedImage image, int zoom) {
        return new ImageIcon(zoom == 1 ? image
                : image.getScaledInstance(image.getWidth() * zoom, image.getHeight() * zoom, Image.SCALE_REPLICATE));
    }

    private static final String BASE_ICON = "mdplayer.baseIcon";
    /** a tool bar component's own font, at x1 */
    private static final String BASE_FONT = "mdplayer.baseFont";

    private static void icon(AbstractButton b, String name) {
        BufferedImage image = Common.getImage(name);
        b.putClientProperty(BASE_ICON, image);
        b.setIcon(new ImageIcon(image));
    }

    // ---- the table

    /**
     * The columns of {@link #dgvList}; an ordinal is the column index.
     */
    enum cols {
        clmKey,
        clmSongNo,
        clmZipFileName,
        clmFileName,
        clmPlayingNow,
        clmEXT,
        clmType,
        clmTitle,
        clmTitleJ,
        clmDispFileName,
        clmGame,
        clmGameJ,
        clmComposer,
        clmComposerJ,
        clmVGMby,
        clmConverted,
        clmNotes,
        clmDuration
    }

    /** {@code ".../foo.vgz"} is a {@code VGZ}, not everything up to the dot. */
    private static String extension(String fileName) {
        String name = Path.of(fileName).getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toUpperCase();
    }

    /** What a column shows of a song. */
    private static Object value(PlayList.Music music, cols column) {
        return switch (column) {
            case clmKey -> 0;
            case clmSongNo -> music.songNo;
            case clmZipFileName -> music.arcFileName;
            case clmFileName -> music.fileName;
            case clmPlayingNow -> " ";
            case clmEXT -> extension(music.fileName);
            case clmType -> music.type;
            case clmTitle -> music.title;
            case clmTitleJ -> music.titleJ;
            case clmDispFileName -> Path.of(music.fileName).getFileName().toString();
            case clmGame -> music.game;
            case clmGameJ -> music.gameJ;
            case clmComposer -> music.composer;
            case clmComposerJ -> music.composerJ;
            case clmVGMby -> music.vgmby;
            case clmConverted -> music.converted;
            case clmNotes -> music.notes;
            case clmDuration -> music.duration;
        };
    }

    /** {@link PlayList#getMusics()} as a table, one song a row. */
    private final AbstractTableModel model = new AbstractTableModel() {
        @Override
        public int getRowCount() {
            return playList == null ? 0 : playList.getMusics().size();
        }

        @Override
        public int getColumnCount() {
            return cols.values().length;
        }

        @Override
        public String getColumnName(int column) {
            return header(cols.values()[column].name());
        }

        @Override
        public Object getValueAt(int row, int column) {
            List<PlayList.Music> musics = playList.getMusics();
            if (row >= musics.size()) return null; // the list changed under a paint
            PlayList.Music music = musics.get(row);
            if (column == cols.clmPlayingNow.ordinal()) return music == playingMusic ? ">" : " ";
            return value(music, cols.values()[column]);
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };

    private static final Color foreground = new Color(192, 192, 255);
    private static final Color playingForeground = Color.green.brighter();

    /** Shows the song being played in green, and the full path over the file name. */
    private final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, false, row, column);
            List<PlayList.Music> musics = playList.getMusics();
            boolean isPlaying = row < musics.size() && musics.get(row) == playingMusic;
            boolean isFileName = table.convertColumnIndexToModel(column) == cols.clmDispFileName.ordinal();
            setToolTipText(isFileName && row < musics.size() ? path(musics.get(row)) : null);
            setForeground(isPlaying ? playingForeground : isSelected ? table.getSelectionForeground() : foreground);
            setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
            return this;
        }
    };

    private void updateColumnVisibility() {
        setColumnVisibility(cols.clmKey, false);
        setColumnVisibility(cols.clmSongNo, false);
        setColumnVisibility(cols.clmZipFileName, false);
        setColumnVisibility(cols.clmFileName, false);

        boolean showEN = tsbAll.isSelected() || tsbEnglish.isSelected();
        boolean showJA = tsbAll.isSelected() || tsbJapanese.isSelected();

        setColumnVisibility(cols.clmPlayingNow, true);
        setColumnVisibility(cols.clmEXT, true);
        setColumnVisibility(cols.clmType, true);
        setColumnVisibility(cols.clmTitle, showEN);
        setColumnVisibility(cols.clmTitleJ, showJA);
        setColumnVisibility(cols.clmDispFileName, true);
        setColumnVisibility(cols.clmGame, showEN);
        setColumnVisibility(cols.clmGameJ, showJA);
        setColumnVisibility(cols.clmComposer, showEN);
        setColumnVisibility(cols.clmComposerJ, showJA);
        setColumnVisibility(cols.clmVGMby, true);
        setColumnVisibility(cols.clmConverted, true);
        setColumnVisibility(cols.clmNotes, true);
        setColumnVisibility(cols.clmDuration, true);
    }

    /** the columns' widths, as the user left them; the list is not zoomed */
    private final int[] baseWidths = new int[cols.values().length];

    private void setColumnVisibility(cols column, boolean visible) {
        TableColumn col = dgvList.getColumnModel().getColumn(column.ordinal());
        if (visible) {
            col.setMinWidth(15);
            col.setMaxWidth(Integer.MAX_VALUE);
            col.setPreferredWidth(baseWidths[column.ordinal()]);
            col.setWidth(baseWidths[column.ordinal()]);
        } else {
            col.setMinWidth(0);
            col.setMaxWidth(0);
            col.setPreferredWidth(0);
            col.setWidth(0);
        }
    }

    /** the designer's captions and widths, converted from frmPlayList.resx */
    private static final ResourceBundle resources = ResourceBundle.getBundle("mdplayer/form/sys/frmPlayList", Locale.getDefault());

    /** The caption the designer gave a column, or its name if it has none. */
    private static String header(String column) {
        return text(column + ".HeaderText", column);
    }

    /** A string of the window's, or {@code defaultValue} when there is none. */
    private static String text(String key, String defaultValue) {
        try {
            return resources.getString(key);
        } catch (MissingResourceException e) {
            return defaultValue;
        }
    }

    /** The width the designer gave a column. */
    private static int designWidth(cols column) {
        String baseName = column.name();
        if (baseName.endsWith("J")) baseName = baseName.substring(0, baseName.length() - 1);
        try {
            return Integer.parseInt(resources.getString(baseName + ".Width").trim());
        } catch (MissingResourceException | NumberFormatException e) {
            return switch (column) {
                case clmTitleJ, clmGameJ -> 200;
                case clmComposer, clmComposerJ, clmDispFileName -> 150;
                default -> 100;
            };
        }
    }

    /** Names a tool bar button and gives it the designer's caption as its tool tip. */
    private void button(AbstractButton b, String name, String icon, String tip) {
        b.setName(name);
        if (icon != null) icon(b, icon);
        b.setToolTipText(text(name + ".ToolTipText", tip));
        b.setFocusable(false);
    }

    private void menuItem(JMenuItem item, String name, String defaultText) {
        item.setName(name);
        item.setText(text(name + ".Text", defaultText));
    }

    private void initializeComponent() {
        this.toolStripContainer1 = new JPanel();
        this.dgvList = new JTable(model);
        this.cmsPlayList = new JPopupMenu();
        this.typeSettingsToolStripMenuItem = new JMenu();
        this.tsmiPlayThis = new JMenuItem();
        this.tsmiJumpToPlaying = new JMenuItem();
        this.tsmiDelThis = new JMenuItem();
        this.tsmiDelAllMusic = new JMenuItem();
        this.tsmiDelDuplicated = new JMenuItem();
        this.tsmiDelDuplicatedByHash = new JMenuItem();
        this.tsmiOpenFolder = new JMenuItem();
        this.tsmiUndo = new JMenuItem();
        this.tsmiRedo = new JMenuItem();
        this.toolStrip1 = new JToolBar();
        this.tsbOpenPlayList = new JButton();
        this.tsbSavePlayList = new JButton();
        this.tsbAddMusic = new JButton();
        this.tsbAddFolder = new JButton();
        this.tsbUp = new JButton();
        this.tsbDown = new JButton();
        this.tsbAll = new JToggleButton();
        this.tsbEnglish = new JToggleButton();
        this.tsbJapanese = new JToggleButton();
        ButtonGroup langGroup = new ButtonGroup();
        langGroup.add(tsbAll);
        langGroup.add(tsbEnglish);
        langGroup.add(tsbJapanese);
        this.tsbTextExt = new JButton();
        this.tsbMMLExt = new JButton();
        this.tsbImgExt = new JButton();
        this.tstSearch = new JTextField(14);
        this.timer1 = new Timer(1000, null);

        //
        // toolStripContainer1
        //
        // a ToolStripContainer is a panel with the tool strip along its top and the content filling
        // the rest, so that is what it is here — the table needs a scroll pane of its own, or its
        // header does not show and a long list cannot be reached
        this.toolStripContainer1.setName("toolStripContainer1");
        this.toolStripContainer1.setLayout(new BorderLayout());
        this.toolStripContainer1.add(this.toolStrip1, BorderLayout.NORTH);
        JScrollPane scrollPane = new JScrollPane(this.dgvList);
        scrollPane.getViewport().setBackground(Color.BLACK);
        this.toolStripContainer1.add(scrollPane, BorderLayout.CENTER);
        //
        // dgvList
        //
        this.dgvList.setName("dgvList");
        this.dgvList.setBackground(Color.BLACK);
        this.dgvList.setForeground(foreground);
        this.dgvList.setSelectionBackground(Color.DARK_GRAY);
        this.dgvList.setSelectionForeground(Color.WHITE);
        this.dgvList.setGridColor(new Color(32, 32, 32));
        this.dgvList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        this.dgvList.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        this.dgvList.setFillsViewportHeight(true); // so that a drop below the last row lands on it
        this.dgvList.setDefaultRenderer(Object.class, renderer);
        this.dgvList.setDefaultRenderer(Integer.class, renderer);
        this.dgvList.getTableHeader().setReorderingAllowed(false); // a column's index is its cols ordinal
        this.dgvList.getTableHeader().setToolTipText(text("dgvList.Header.ToolTipText", "Click to sort by this column"));
        for (cols column : cols.values()) {
            baseWidths[column.ordinal()] = designWidth(column);
        }
        // the width a column is dragged to is kept, so that it survives hiding it
        this.dgvList.getColumnModel().addColumnModelListener(new javax.swing.event.TableColumnModelListener() {
            @Override public void columnMarginChanged(javax.swing.event.ChangeEvent e) {
                TableColumn resizing = dgvList.getTableHeader().getResizingColumn();
                if (resizing != null && resizing.getWidth() > 0) {
                    baseWidths[resizing.getModelIndex()] = Math.max(1, resizing.getWidth());
                }
            }
            @Override public void columnAdded(javax.swing.event.TableColumnModelEvent e) {}
            @Override public void columnRemoved(javax.swing.event.TableColumnModelEvent e) {}
            @Override public void columnMoved(javax.swing.event.TableColumnModelEvent e) {}
            @Override public void columnSelectionChanged(javax.swing.event.ListSelectionEvent e) {}
        });
        this.dgvList.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() != MouseEvent.BUTTON1 || dgvList.getTableHeader().getResizingColumn() != null) return;
                // a click on the edge between two columns is the end of a resize, not a sort
                if (dgvList.getTableHeader().getCursor().getType() == Cursor.E_RESIZE_CURSOR) return;
                sortBy(dgvList.convertColumnIndexToModel(dgvList.columnAtPoint(e.getPoint())));
            }
        });
        this.dgvList.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                showPlayListPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                showPlayListPopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                int row = dgvList.rowAtPoint(e.getPoint());
                if (row >= 0 && SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    playRow(row);
                }
            }
        });
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "play", () -> {
            if (dgvList.getSelectedRowCount() > 0) playRow(dgvList.getSelectedRow());
        });
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "remove", () -> tsmiDelThis_Click(null));
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "remove", () -> tsmiDelThis_Click(null));
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK), "moveUp", () -> move(-1));
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK), "moveDown", () -> move(1));
        Droppable.makeComponentSinglePathDroppable(this.dgvList, this::dropped);
        //
        // cmsPlayList
        //
        this.cmsPlayList.setName("cmsPlayList");
        this.cmsPlayList.add(this.typeSettingsToolStripMenuItem);
        this.cmsPlayList.addSeparator();
        this.cmsPlayList.add(this.tsmiPlayThis);
        this.cmsPlayList.add(this.tsmiJumpToPlaying);
        this.cmsPlayList.add(this.tsmiDelThis);
        this.cmsPlayList.addSeparator();
        this.cmsPlayList.add(this.tsmiDelDuplicated);
        this.cmsPlayList.add(this.tsmiDelDuplicatedByHash);
        this.cmsPlayList.add(this.tsmiDelAllMusic);
        this.cmsPlayList.add(this.tsmiOpenFolder);
        this.cmsPlayList.addSeparator();
        this.cmsPlayList.add(this.tsmiUndo);
        this.cmsPlayList.add(this.tsmiRedo);
        //
        // typeSettingsToolStripMenuItem
        //
        menuItem(this.typeSettingsToolStripMenuItem, "typeSettingsToolStripMenuItem", "Set type");
        JMenuItem none = new JMenuItem();
        menuItem(none, "tsmiNone", "None");
        none.setActionCommand("-");
        none.addActionListener(this::tsmiA_Click);
        this.typeSettingsToolStripMenuItem.add(none);
        for (char c = 'A'; c <= 'J'; c++) {
            JMenuItem item = new JMenuItem();
            menuItem(item, "tsmi" + c, String.valueOf(c));
            item.setActionCommand(String.valueOf(c));
            item.addActionListener(this::tsmiA_Click);
            this.typeSettingsToolStripMenuItem.add(item);
        }
        //
        // tsmiPlayThis
        //
        menuItem(this.tsmiPlayThis, "tsmiPlayThis", "Play this song");
        this.tsmiPlayThis.addActionListener(e -> {
            if (dgvList.getSelectedRowCount() > 0) playRow(dgvList.getSelectedRow());
        });
        //
        // tsmiJumpToPlaying
        //
        menuItem(this.tsmiJumpToPlaying, "tsmiJumpToPlaying", "Jump to the playing song");
        this.tsmiJumpToPlaying.addActionListener(e -> jumpToPlaying());
        //
        // tsmiDelThis
        //
        menuItem(this.tsmiDelThis, "tsmiDelThis", "Remove this song");
        this.tsmiDelThis.addActionListener(this::tsmiDelThis_Click);
        //
        // tsmiDelAllMusic
        //
        menuItem(this.tsmiDelAllMusic, "tsmiDelAllMusic", "Remove all songs");
        this.tsmiDelAllMusic.addActionListener(this::tsmiDelAllMusic_Click);
        //
        // tsmiDelDuplicated
        //
        menuItem(this.tsmiDelDuplicated, "tsmiDelDuplicated", "Remove duplicated songs");
        this.tsmiDelDuplicated.addActionListener(this::tsmiDelDuplicated_Click);
        //
        // tsmiDelDuplicatedByHash
        //
        menuItem(this.tsmiDelDuplicatedByHash, "tsmiDelDuplicatedByHash", "Remove duplicated songs by contents");
        this.tsmiDelDuplicatedByHash.addActionListener(this::tsmiDelDuplicatedByHash_Click);
        //
        // tsmiOpenFolder
        //
        menuItem(this.tsmiOpenFolder, "tsmiOpenFolder", "Open the folder");
        this.tsmiOpenFolder.addActionListener(this::tsmiOpenFolder_Click);
        //
        // tsmiUndo, tsmiRedo
        //
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        KeyStroke undoKey = KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask);
        KeyStroke redoKey = KeyStroke.getKeyStroke(KeyEvent.VK_Z, menuMask | InputEvent.SHIFT_DOWN_MASK);
        menuItem(this.tsmiUndo, "tsmiUndo", "Undo");
        this.tsmiUndo.setAccelerator(undoKey);
        this.tsmiUndo.addActionListener(e -> undo());
        menuItem(this.tsmiRedo, "tsmiRedo", "Redo");
        this.tsmiRedo.setAccelerator(redoKey);
        this.tsmiRedo.addActionListener(e -> redo());
        bindKey(undoKey, "undo", this::undo);
        bindKey(redoKey, "redo", this::redo);
        bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_Y, menuMask), "redo", this::redo);
        //
        // toolStrip1
        //
        this.toolStrip1.setName("toolStrip1");
        this.toolStrip1.setFloatable(false);
        this.toolStrip1.add(this.tsbOpenPlayList);
        this.toolStrip1.add(this.tsbSavePlayList);
        this.toolStrip1.addSeparator();
        this.toolStrip1.add(this.tsbAddMusic);
        this.toolStrip1.add(this.tsbAddFolder);
        this.toolStrip1.addSeparator();
        this.toolStrip1.add(this.tsbUp);
        this.toolStrip1.add(this.tsbDown);
        this.toolStrip1.addSeparator();
        this.toolStrip1.add(this.tsbAll);
        this.toolStrip1.add(this.tsbEnglish);
        this.toolStrip1.add(this.tsbJapanese);
        this.toolStrip1.addSeparator();
        this.toolStrip1.add(this.tsbTextExt);
        this.toolStrip1.add(this.tsbMMLExt);
        this.toolStrip1.add(this.tsbImgExt);
        this.toolStrip1.add(Box.createHorizontalGlue());
        this.toolStrip1.add(this.tstSearch);

        button(this.tsbOpenPlayList, "tsbOpenPlayList", "openPL", "Open a playlist file");
        this.tsbOpenPlayList.addActionListener(this::tsbOpenPlayList_Click);
        button(this.tsbSavePlayList, "tsbSavePlayList", "savePL", "Save the playlist file");
        this.tsbSavePlayList.addActionListener(this::tsbSavePlayList_Click);
        button(this.tsbAddMusic, "tsbAddMusic", "addPL", "Add songs");
        this.tsbAddMusic.addActionListener(this::tsbAddMusic_Click);
        button(this.tsbAddFolder, "tsbAddFolder", "addFolderPL", "Add the songs in a folder");
        this.tsbAddFolder.addActionListener(this::tsbAddFolder_Click);
        button(this.tsbUp, "tsbUp", "upPL", "Move the selected songs up (Alt+Up)");
        this.tsbUp.addActionListener(this::tsbUp_Click);
        button(this.tsbDown, "tsbDown", "downPL", "Move the selected songs down (Alt+Down)");
        this.tsbDown.addActionListener(this::tsbDown_Click);
        button(this.tsbAll, "tsbAll", "allPL", "Show both English and Japanese titles");
        this.tsbAll.addActionListener(e -> updateColumnVisibility());
        this.tsbAll.setSelected(true);
        button(this.tsbEnglish, "tsbEnglish", "engPL", "Show English titles");
        this.tsbEnglish.addActionListener(e -> updateColumnVisibility());
        button(this.tsbJapanese, "tsbJapanese", "japPL", "Show Japanese titles");
        this.tsbJapanese.addActionListener(e -> updateColumnVisibility());
        button(this.tsbTextExt, "tsbTextExt", "txtPL", "Open the text that goes with the song");
        this.tsbTextExt.addActionListener(this::tsbTextExt_Click);
        this.tsbTextExt.setEnabled(false);
        button(this.tsbMMLExt, "tsbMMLExt", "mmlPL", "Open the MML that goes with the song");
        this.tsbMMLExt.addActionListener(this::tsbMMLExt_Click);
        this.tsbMMLExt.setEnabled(false);
        button(this.tsbImgExt, "tsbImgExt", "imgPL", "Open the image that goes with the song");
        this.tsbImgExt.addActionListener(this::tsbImgExt_Click);
        this.tsbImgExt.setEnabled(false);
        //
        // tstSearch
        //
        this.tstSearch.setName("tstSearch");
        this.tstSearch.setToolTipText(text("tstSearch.ToolTipText",
                "<html>Search titles, games, composers and file names<br>"
                        + "Enter: next, Shift+Enter: previous, Esc: back to the list</html>"));
        this.tstSearch.putClientProperty("JTextField.variant", "search"); // aqua draws it as a search field
        this.tstSearch.setMaximumSize(this.tstSearch.getPreferredSize()); // a tool bar would stretch it
        this.tstSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { search(false, 1); }
            @Override public void removeUpdate(DocumentEvent e) { search(false, 1); }
            @Override public void changedUpdate(DocumentEvent e) {}
        });
        bindSearchKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "searchNext", () -> search(true, 1));
        bindSearchKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), "searchPrevious", () -> search(true, -1));
        bindSearchKey(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "searchEnd", () -> {
            tstSearch.setText("");
            dgvList.requestFocusInWindow();
        });
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()), "search");
        getRootPane().getActionMap().put("search", new AbstractAction("search") {
            @Override
            public void actionPerformed(ActionEvent e) {
                tstSearch.requestFocusInWindow();
                tstSearch.selectAll();
            }
        });
        //
        // timer1
        //
        this.timer1.addActionListener(this::timer1_Tick);
        this.timer1.start();
        //
        // frmPlayList
        //
        // the container fills the window, so BorderLayout is what is wanted here
        this.getContentPane().add(this.toolStripContainer1, BorderLayout.CENTER);
        this.setName("frmPlayList");
        this.setTitle(text("$this.Text", "play list"));
        this.setDefaultCloseOperation(HIDE_ON_CLOSE);
        this.setSize(585, 270);
        this.setPreferredSize(new Dimension(585, 270));
        this.setMinimumSize(new Dimension(400, 120));
        this.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                storeBounds();
                isClosed = true;
            }
        });
        // FormMain#checkAndSetForm packs the window when it shows it: keep what the user sized it to
        this.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                setPreferredSize(getSize());
            }
        });

        setZoom(setting.getOther().getZoom());
        updateHeaders();
    }

    private void bindKey(KeyStroke key, String name, Runnable action) {
        dgvList.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        dgvList.getActionMap().put(name, new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void bindSearchKey(KeyStroke key, String name, Runnable action) {
        tstSearch.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        tstSearch.getActionMap().put(name, new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    private void showPlayListPopup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;

        int row = dgvList.rowAtPoint(e.getPoint());
        boolean onRow = row >= 0;
        if (onRow && !dgvList.isRowSelected(row)) {
            dgvList.setRowSelectionInterval(row, row);
        }

        typeSettingsToolStripMenuItem.setEnabled(onRow);
        tsmiPlayThis.setEnabled(onRow);
        tsmiJumpToPlaying.setEnabled(indexOf(playingMusic) >= 0);
        tsmiDelThis.setEnabled(onRow);
        tsmiOpenFolder.setEnabled(onRow);
        tsmiDelAllMusic.setEnabled(!playList.getMusics().isEmpty());
        tsmiDelDuplicated.setEnabled(playList.getMusics().size() > 1);
        tsmiDelDuplicatedByHash.setEnabled(playList.getMusics().size() > 1);
        tsmiUndo.setEnabled(canUndo());
        tsmiRedo.setEnabled(canRedo());
        tsmiDelThis.setText(dgvList.getSelectedRowCount() > 1
                ? text("tsmiDelThis.Text.plural", "Remove the selected songs")
                : text("tsmiDelThis.Text", "Remove this song"));
        cmsPlayList.show(dgvList, e.getX(), e.getY());
    }

    /** Selects the song being played and scrolls the list to it. */
    private void jumpToPlaying() {
        int row = indexOf(playingMusic);
        if (row < 0 || row >= dgvList.getRowCount()) return;
        dgvList.setRowSelectionInterval(row, row);
        dgvList.scrollRectToVisible(dgvList.getCellRect(row, 0, true));
    }

    private JTable dgvList;
    private JPopupMenu cmsPlayList;
    private JMenuItem tsmiPlayThis;
    private JMenuItem tsmiJumpToPlaying;
    private JMenuItem tsmiDelThis;
    private JPanel toolStripContainer1;
    private JToolBar toolStrip1;
    private JTextField tstSearch;
    private JButton tsbOpenPlayList;
    private JButton tsbSavePlayList;
    private JButton tsbAddMusic;
    private JButton tsbUp;
    private JButton tsbDown;
    private JMenuItem tsmiDelAllMusic;
    private JMenuItem tsmiDelDuplicated;
    private JMenuItem tsmiDelDuplicatedByHash;
    private JButton tsbAddFolder;
    private JToggleButton tsbJapanese;
    private JToggleButton tsbEnglish;
    private JToggleButton tsbAll;
    private JMenu typeSettingsToolStripMenuItem;
    private JButton tsbTextExt;
    private JButton tsbMMLExt;
    private JButton tsbImgExt;
    private Timer timer1;
    private JMenuItem tsmiOpenFolder;
    private JMenuItem tsmiUndo;
    private JMenuItem tsmiRedo;
}
