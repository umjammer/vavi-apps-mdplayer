/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

/**
 * Music.app's "Magnetosphere" visualizer, drawn by {@code libMusicVisualizer.dylib}
 * (~/src/macos/Magnetosphere, Metal, macOS only) through JNA.
 * <p>
 * {@link vavi.sound.visualizer.magnetosphere.MagnetosphereVisualizer} is the component: push it
 * samples and it draws. {@link vavi.sound.visualizer.magnetosphere.SpectrumAnalyzer} turns the
 * samples into the 256 bins the library takes, and
 * {@link vavi.sound.visualizer.magnetosphere.MusicVisualizer} is the library's C API.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-15 nsano initial version <br>
 */
package vavi.sound.visualizer.magnetosphere;
