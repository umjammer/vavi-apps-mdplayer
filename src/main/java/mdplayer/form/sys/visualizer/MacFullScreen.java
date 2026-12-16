/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdplayer.form.sys.visualizer;

import java.awt.GraphicsConfiguration;
import java.awt.Window;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;


/**
 * The macOS native fullscreen (the green button) of a window. Toggling goes through
 * {@code com.apple.eawt}, so it needs {@code --add-exports java.desktop/com.apple.eawt=ALL-UNNAMED}.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
final class MacFullScreen {

    private static final Logger logger = System.getLogger(MacFullScreen.class.getName());

    private MacFullScreen() {
    }

    /** the native fullscreen gives the window the whole screen, menu bar too */
    static boolean isFullScreen(Window window) {
        GraphicsConfiguration gc = window.getGraphicsConfiguration();
        return gc != null && window.getBounds().equals(gc.getBounds());
    }

    /** enters or leaves the native fullscreen, as the green button does */
    static void toggle(Window window) {
        try {
            Class<?> c = Class.forName("com.apple.eawt.Application");
            Object app = c.getMethod("getApplication").invoke(null);
            c.getMethod("requestToggleFullScreen", Window.class).invoke(app, window);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logger.log(Level.WARNING, "cannot toggle fullscreen, add --add-exports java.desktop/com.apple.eawt=ALL-UNNAMED: " + e);
        }
    }
}
