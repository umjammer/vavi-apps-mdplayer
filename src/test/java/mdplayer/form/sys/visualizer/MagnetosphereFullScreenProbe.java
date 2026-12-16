package mdplayer.form.sys.visualizer;

import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;

import mdplayer.Audio;
import mdplayer.Setting;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

/** manual GUI probe: -Dprobe=true; takes the screen for a few seconds */
@EnabledIfSystemProperty(named = "probe", matches = "true")
class MagnetosphereFullScreenProbe {

    static Object get(Object o, String name) throws Exception {
        Field f = FormMagnetosphere.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    static boolean call(Object o, String name) throws Exception {
        Method m = FormMagnetosphere.class.getDeclaredMethod(name);
        m.setAccessible(true);
        Object[] r = new Object[1];
        SwingUtilities.invokeAndWait(() -> { try { r[0] = m.invoke(o); } catch (Exception e) { throw new RuntimeException(e); } });
        return r[0] instanceof Boolean b && b;
    }

    static void esc(FormMagnetosphere f) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            java.awt.Component v = f.getContentPane().getComponent(0);
            KeyEvent e = new KeyEvent(v, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED);
            for (var l : v.getKeyListeners()) l.keyPressed(e);
        });
    }

    @Test
    void probe() throws Exception {
        FormMagnetosphere f = new FormMagnetosphere();
        SwingUtilities.invokeAndWait(() -> f.open(Audio.getInstance(), () -> {}, new Point(100, 120), new Dimension(700, 400)));
        Thread.sleep(1500);
        System.err.println("normal bounds " + f.getBounds() + " fs=" + call(f, "isFullScreen"));
        call(f, "toggleFullScreen");
        Thread.sleep(3000);
        BufferedImage img = f.view.getFrame();
        System.err.println("fs bounds " + f.getBounds() + " fs=" + call(f, "isFullScreen") + " frame " + img.getWidth() + "x" + img.getHeight()
                + " view " + f.getContentPane().getWidth() + "x" + f.getContentPane().getHeight());
        assertTrue(call(f, "isFullScreen"));
        double ra = (double) img.getWidth() / img.getHeight(), rv = (double) f.getContentPane().getWidth() / f.getContentPane().getHeight();
        assertEquals(rv, ra, 0.01);
        esc(f);
        Thread.sleep(3000);
        System.err.println("after esc " + f.getBounds() + " fs=" + call(f, "isFullScreen") + " open=" + f.isOpen());
        assertFalse(call(f, "isFullScreen"));
        assertTrue(f.isOpen());
        esc(f);
        Thread.sleep(500);
        Setting.Location loc = Setting.getInstance().getLocation();
        System.err.println("closed open=" + f.isOpen() + " saved pos " + loc.pos(FormMagnetosphere.KEY, 0) + " size " + loc.size(FormMagnetosphere.KEY));
        assertFalse(f.isOpen());
        assertEquals(new Dimension(700, 400), loc.size(FormMagnetosphere.KEY));
    }

    static boolean onEdt(java.util.concurrent.Callable<Boolean> c) throws Exception {
        boolean[] r = new boolean[1];
        SwingUtilities.invokeAndWait(() -> { try { r[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        return r[0];
    }

    static void key(java.awt.Component v, int id, int code, char c) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            KeyEvent e = new KeyEvent(v, id, System.currentTimeMillis(), 0, code, c);
            for (var l : v.getKeyListeners()) {
                if (id == KeyEvent.KEY_PRESSED) l.keyPressed(e); else l.keyTyped(e);
            }
        });
    }

    @Test
    void probeOrig() throws Exception {
        FormMagnetosphereOrig f = new FormMagnetosphereOrig();
        SwingUtilities.invokeAndWait(() -> f.open(Audio.getInstance(), () -> {}, new Point(100, 120), new Dimension(700, 400)));
        Thread.sleep(1500);
        BufferedImage img = f.view.getFrame();
        System.err.println("orig normal bounds " + f.getBounds() + " frame " + img.getWidth() + "x" + img.getHeight());
        assertEquals(f.view.getWidth(), img.getWidth());
        key(f.view, KeyEvent.KEY_TYPED, KeyEvent.VK_UNDEFINED, '/'); // the plugin's help panel
        Thread.sleep(500);
        f.toggleFullScreen();
        Thread.sleep(3000);
        img = f.view.getFrame();
        System.err.println("orig fs bounds " + f.getBounds() + " fs=" + onEdt(f::isFullScreen) + " frame " + img.getWidth() + "x" + img.getHeight());
        javax.imageio.ImageIO.write(img, "png", new java.io.File("tmp/magnetosphereorig-fs.png"));
        assertTrue(onEdt(f::isFullScreen));
        double ra = (double) img.getWidth() / img.getHeight(), rv = (double) f.view.getWidth() / f.view.getHeight();
        assertEquals(rv, ra, 0.01);
        key(f.view, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED);
        Thread.sleep(3000);
        assertFalse(onEdt(f::isFullScreen));
        assertTrue(f.isOpen());
        key(f.view, KeyEvent.KEY_PRESSED, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED);
        Thread.sleep(500);
        Setting.Location loc = Setting.getInstance().getLocation();
        System.err.println("orig closed open=" + f.isOpen() + " saved pos " + loc.pos(FormMagnetosphereOrig.KEY, 0) + " size " + loc.size(FormMagnetosphereOrig.KEY));
        assertFalse(f.isOpen());
        assertEquals(new Dimension(700, 400), loc.size(FormMagnetosphereOrig.KEY));
    }
}
