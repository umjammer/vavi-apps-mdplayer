/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.sound.visualizer.magnetosphereorig;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;


/**
 * A legacy (2.1) OpenGL context of no window, drawing into a framebuffer object, as the
 * library's own app makes for {@code --snapshot}.
 * <p>
 * A CGL context is current on one thread: make, use and {@link #close} this on the same one.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-16 nsano initial version <br>
 */
public class OffscreenGL implements AutoCloseable {

    /** the parts of OpenGL.framework used here */
    interface GL extends Library {

        GL INSTANCE = Native.load("OpenGL", GL.class);

        int kCGLPFAColorSize = 8;
        int kCGLPFAAlphaSize = 11;
        int kCGLPFADepthSize = 12;
        int kCGLPFAAccelerated = 73;

        int GL_TEXTURE_2D = 0x0DE1;
        int GL_PACK_ALIGNMENT = 0x0D05;
        int GL_UNSIGNED_BYTE = 0x1401;
        int GL_RGBA = 0x1908;
        int GL_LINEAR = 0x2601;
        int GL_TEXTURE_MAG_FILTER = 0x2800;
        int GL_TEXTURE_MIN_FILTER = 0x2801;
        int GL_RGBA8 = 0x8058;
        int GL_BGRA = 0x80E1;
        int GL_DEPTH_COMPONENT24 = 0x81A6;
        int GL_UNSIGNED_INT_8_8_8_8_REV = 0x8367;
        int GL_FRAMEBUFFER_COMPLETE = 0x8CD5;
        int GL_COLOR_ATTACHMENT0 = 0x8CE0;
        int GL_DEPTH_ATTACHMENT = 0x8D00;
        int GL_FRAMEBUFFER = 0x8D40;
        int GL_RENDERBUFFER = 0x8D41;

        int CGLChoosePixelFormat(int[] attribs, PointerByReference pix, IntByReference npix);
        int CGLCreateContext(Pointer pix, Pointer share, PointerByReference ctx);
        int CGLDestroyPixelFormat(Pointer pix);
        int CGLSetCurrentContext(Pointer ctx);
        int CGLDestroyContext(Pointer ctx);

        void glGenFramebuffers(int n, int[] ids);
        void glDeleteFramebuffers(int n, int[] ids);
        void glBindFramebuffer(int target, int id);
        void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level);
        void glFramebufferRenderbuffer(int target, int attachment, int rbTarget, int rb);
        int glCheckFramebufferStatus(int target);
        void glGenRenderbuffers(int n, int[] ids);
        void glDeleteRenderbuffers(int n, int[] ids);
        void glBindRenderbuffer(int target, int id);
        void glRenderbufferStorage(int target, int format, int width, int height);
        void glGenTextures(int n, int[] ids);
        void glDeleteTextures(int n, int[] ids);
        void glBindTexture(int target, int id);
        void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, Pointer data);
        void glTexParameteri(int target, int name, int param);
        void glPixelStorei(int name, int param);
        void glReadPixels(int x, int y, int width, int height, int format, int type, Pointer data);
    }

    private final GL gl = GL.INSTANCE;

    private Pointer context;
    private final int[] fbo = new int[1];
    private final int[] color = new int[1];
    private final int[] depth = new int[1];
    private int width, height;
    private Memory pixels;

    /**
     * Makes the context current on this thread with a framebuffer of the size bound.
     *
     * @throws IllegalStateException when there is no context or framebuffer to be had
     */
    public OffscreenGL(int width, int height) {
        PointerByReference pix = new PointerByReference();
        IntByReference npix = new IntByReference();
        int[] attrs = {
                GL.kCGLPFAAccelerated,
                GL.kCGLPFAColorSize, 24, GL.kCGLPFAAlphaSize, 8, GL.kCGLPFADepthSize, 24, 0
        };
        if (gl.CGLChoosePixelFormat(attrs, pix, npix) != 0 || pix.getValue() == null) {
            // a software renderer then
            int[] sw = {GL.kCGLPFAColorSize, 24, GL.kCGLPFAAlphaSize, 8, GL.kCGLPFADepthSize, 24, 0};
            if (gl.CGLChoosePixelFormat(sw, pix, npix) != 0 || pix.getValue() == null) {
                throw new IllegalStateException("no CGL pixel format");
            }
        }
        PointerByReference ctx = new PointerByReference();
        int r = gl.CGLCreateContext(pix.getValue(), null, ctx);
        gl.CGLDestroyPixelFormat(pix.getValue());
        if (r != 0 || ctx.getValue() == null) throw new IllegalStateException("CGLCreateContext: " + r);
        context = ctx.getValue();
        gl.CGLSetCurrentContext(context);

        gl.glGenFramebuffers(1, fbo);
        gl.glGenTextures(1, color);
        gl.glGenRenderbuffers(1, depth);
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, fbo[0]);
        resize(width, height);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    /** sizes the framebuffer anew; what was drawn is lost */
    public void resize(int width, int height) {
        if (width == this.width && height == this.height) return;
        gl.glBindTexture(GL.GL_TEXTURE_2D, color[0]);
        gl.glTexImage2D(GL.GL_TEXTURE_2D, 0, GL.GL_RGBA8, width, height, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, null);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR);
        gl.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR);
        gl.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_COLOR_ATTACHMENT0, GL.GL_TEXTURE_2D, color[0], 0);
        gl.glBindTexture(GL.GL_TEXTURE_2D, 0);

        gl.glBindRenderbuffer(GL.GL_RENDERBUFFER, depth[0]);
        gl.glRenderbufferStorage(GL.GL_RENDERBUFFER, GL.GL_DEPTH_COMPONENT24, width, height);
        gl.glFramebufferRenderbuffer(GL.GL_FRAMEBUFFER, GL.GL_DEPTH_ATTACHMENT, GL.GL_RENDERBUFFER, depth[0]);

        int status = gl.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER);
        if (status != GL.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("incomplete framebuffer: 0x" + Integer.toHexString(status));
        }
        this.width = width;
        this.height = height;
        pixels = new Memory((long) width * height * 4);
    }

    /**
     * Reads what was drawn as {@link java.awt.image.BufferedImage#TYPE_INT_RGB} pixels, top row
     * first.
     *
     * @param dst {@code width * height} long
     */
    public void read(int[] dst) {
        gl.glPixelStorei(GL.GL_PACK_ALIGNMENT, 4);
        // BGRA as 8_8_8_8_REV is an int of 0xAARRGGBB
        gl.glReadPixels(0, 0, width, height, GL.GL_BGRA, GL.GL_UNSIGNED_INT_8_8_8_8_REV, pixels);
        // OpenGL starts at the bottom row
        for (int y = 0; y < height; y++) {
            pixels.read((long) y * width * 4, dst, (height - 1 - y) * width, width);
        }
    }

    @Override
    public void close() {
        if (context == null) return;
        gl.glBindFramebuffer(GL.GL_FRAMEBUFFER, 0);
        gl.glDeleteRenderbuffers(1, depth);
        gl.glDeleteTextures(1, color);
        gl.glDeleteFramebuffers(1, fbo);
        gl.CGLSetCurrentContext(null);
        gl.CGLDestroyContext(context);
        context = null;
        pixels = null;
    }
}
