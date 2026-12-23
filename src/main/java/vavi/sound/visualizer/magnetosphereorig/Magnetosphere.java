/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphereorig;

import java.io.File;
import java.lang.reflect.Proxy;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;


/**
 * {@code include/Magnetosphere.h} of libMagnetosphereOrig.dylib.
 * <p>
 * The engine keeps its state in globals, so there is one engine at a time, and every call but
 * {@link #magnetosphere_create} wants the OpenGL context it was set up in current.
 * <p>
 * The library is found at {@code -Dvavi.sound.visualizer.magnetosphereorig.lib}, else by JNA's
 * search ({@code jna.library.path}), else at {@code ~/src/macos/MagnetosphereOrig/build}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public interface Magnetosphere extends Library {

    /** the system property naming the dylib */
    String LIB_PROPERTY = "vavi.sound.visualizer.magnetosphereorig.lib";

    /** {@code MAGNETOSPHERE_DEFAULT_WIDTH} */
    int DEFAULT_WIDTH = 1120;
    /** {@code MAGNETOSPHERE_DEFAULT_HEIGHT} */
    int DEFAULT_HEIGHT = 700;
    /** bins a channel {@link #magnetosphere_update_spectrum} takes */
    int BINS = 512;

    Pointer magnetosphere_create(int width, int height);
    void magnetosphere_destroy(Pointer engine);
    void magnetosphere_setup_gl(Pointer engine, boolean widescreen);
    void magnetosphere_resize(Pointer engine, int width, int height, boolean widescreen);
    /** @param spectrum {@code uint8_t[2][512]}: left then right, 0..255 */
    void magnetosphere_update_spectrum(Pointer engine, byte[] spectrum);
    void magnetosphere_render_frame(Pointer engine, boolean forceStep);
    /** m mode, h palette, a/s particles, +/- sensitivity, p slow-mo, c auto-cycle, r reset, / info, i track info */
    void magnetosphere_key_pressed(Pointer engine, byte key);
    void magnetosphere_track_changed(Pointer engine);
    void magnetosphere_set_mode(Pointer engine, int modeIndex);
    int magnetosphere_get_mode(Pointer engine);
    int magnetosphere_get_mode_count(Pointer engine);
    int magnetosphere_get_particle_count(Pointer engine);
    int magnetosphere_get_gravity_count(Pointer engine);
    float magnetosphere_get_sound_multi(Pointer engine);
    boolean magnetosphere_get_info_panel_visible(Pointer engine);

    /**
     * Whether slow-mo is on. The header has no getter for it and the engine throws dice for it at
     * every mode change, so this reads the first member of the exported {@code gMode}.
     */
    static boolean isSlowMo() {
        Library.Handler handler = (Library.Handler) Proxy.getInvocationHandler(getInstance());
        return handler.getNativeLibrary().getGlobalVariableAddress("gMode").getByte(0) != 0;
    }

    /** loads once, throws {@link UnsatisfiedLinkError} when the library is nowhere */
    static Magnetosphere getInstance() {
        return Holder.get();
    }

    /** the lazily loaded library */
    final class Holder {

        private Holder() {
        }

        private static Magnetosphere lib;

        private static synchronized Magnetosphere get() {
            if (lib == null) {
                String path = System.getProperty(LIB_PROPERTY);
                if (path == null) {
                    try {
                        lib = Native.load("MagnetosphereOrig", Magnetosphere.class);
                        return lib;
                    } catch (UnsatisfiedLinkError e) {
                        path = System.getProperty("user.home") + "/src/macos/MagnetosphereOrig/build/libMagnetosphereOrig.dylib";
                        if (!new File(path).exists()) throw e;
                    }
                }
                lib = Native.load(path, Magnetosphere.class);
            }
            return lib;
        }
    }
}
