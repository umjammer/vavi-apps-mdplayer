/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphere;

import java.io.File;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;


/**
 * {@code include/MusicVisualizer.h} of libMusicVisualizer.dylib.
 * <p>
 * The library is found at {@code -Dvavi.sound.visualizer.magnetosphere.lib}, else by JNA's search
 * ({@code jna.library.path}), else at {@code ~/src/macos/Magnetosphere/build}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
public interface MusicVisualizer extends Library {

    /** the system property naming the dylib */
    String LIB_PROPERTY = "vavi.sound.visualizer.magnetosphere.lib";

    Pointer mv_create();
    /** assetDir: the folder holding Neb0.png etc., null for the library's own search */
    Pointer mv_create_with_assets(String assetDir);
    void mv_destroy(Pointer handle);
    void mv_render_texture(Pointer handle, Pointer mtlTexture, int width, int height, float[] spectrum256, int spectrumLen);
    /** renders a frame into {@code width * height * 4} bytes of RGBA, 1 on success */
    int mv_render_rgba(Pointer handle, Pointer outRGBA, int width, int height, float[] spectrum256, int spectrumLen);
    void mv_cycle_palette(Pointer handle);
    void mv_cycle_mode(Pointer handle);
    void mv_set_mode(Pointer handle, int modeIndex);
    int mv_get_mode(Pointer handle);
    void mv_toggle_nebula(Pointer handle);
    void mv_adjust_sensitivity(Pointer handle, float factor);
    void mv_burst_particles(Pointer handle);
    void mv_randomize_orbs(Pointer handle);

    /** loads once, throws {@link UnsatisfiedLinkError} when the library is nowhere */
    static MusicVisualizer getInstance() {
        return Holder.get();
    }

    /** the lazily loaded library */
    final class Holder {

        private Holder() {
        }

        private static MusicVisualizer lib;

        private static synchronized MusicVisualizer get() {
            if (lib == null) {
                String path = System.getProperty(LIB_PROPERTY);
                if (path == null) {
                    try {
                        lib = Native.load("MusicVisualizer", MusicVisualizer.class);
                        return lib;
                    } catch (UnsatisfiedLinkError e) {
                        path = System.getProperty("user.home") + "/src/macos/Magnetosphere/build/libMusicVisualizer.dylib";
                        if (!new File(path).exists()) throw e;
                    }
                }
                lib = Native.load(path, MusicVisualizer.class);
            }
            return lib;
        }
    }
}
