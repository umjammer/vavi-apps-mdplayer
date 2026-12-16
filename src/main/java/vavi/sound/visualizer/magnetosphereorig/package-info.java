/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

/**
 * The original 2007 iTunes visualizer plugin "Magnetosphere" v0.2b, drawn by
 * {@code libMagnetosphereOrig.dylib} (~/src/macos/MagnetosphereOrig, OpenGL, macOS only) through
 * JNA.
 * <p>
 * {@link vavi.sound.visualizer.magnetosphereorig.MagnetosphereOrigVisualizer} is the component:
 * push it samples and it draws. {@link vavi.sound.visualizer.magnetosphereorig.SpectrumAnalyzer}
 * turns the samples into the stereo 512 bins the library takes,
 * {@link vavi.sound.visualizer.magnetosphereorig.OffscreenGL} is the windowless OpenGL context it
 * draws in, and {@link vavi.sound.visualizer.magnetosphereorig.Magnetosphere} is the library's C
 * API.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
package vavi.sound.visualizer.magnetosphereorig;
