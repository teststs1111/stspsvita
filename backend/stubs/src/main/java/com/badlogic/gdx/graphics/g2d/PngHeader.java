package com.badlogic.gdx.graphics.g2d;

public final class PngHeader {
    public static final int MAX_DIMENSION = 8192;
    public static final int MAX_FALLBACK_RGBA_BYTES = 16 * 1024 * 1024;

    public final int width;
    public final int height;
    public final int rgbaBytes;

    private PngHeader(int width, int height, int rgbaBytes) {
        this.width = width;
        this.height = height;
        this.rgbaBytes = rgbaBytes;
    }

    public static boolean validRange(byte[] data, int offset, int length) {
        return data != null && offset >= 0 && length > 0
                && offset <= data.length && length <= data.length - offset;
    }

    /** RGBA8888 byte count with overflow-safe dimension validation. */
    public static int checkedRgbaBytes(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Pixmap dimensions must be positive");
        }
        long pixels = (long) width * (long) height;
        if (pixels <= 0 || pixels > Integer.MAX_VALUE / 4L) {
            throw new IllegalArgumentException("Pixmap area overflows RGBA byte count");
        }
        long bytes = pixels * 4L;
        if (bytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Pixmap byte count exceeds Java buffer limit");
        }
        return (int) bytes;
    }

    /**
     * RGBA byte count for an in-memory Pixmap. Unlike decoded PNGs, empty
     * FreeType glyph bitmaps are valid and may have a zero width or height.
     */
    public static int checkedPixmapBytes(int width, int height) {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Pixmap dimensions cannot be negative");
        }
        if (width == 0 || height == 0) {
            return 0;
        }
        return checkedRgbaBytes(width, height);
    }

    /** Parses a complete PNG signature/IHDR prefix; null means unsafe fallback. */
    public static PngHeader parse(byte[] data, int offset, int length) {
        if (!validRange(data, offset, length) || length < 33) {
            return null;
        }
        int p = offset;
        if ((data[p] & 0xff) != 0x89 || data[p + 1] != 0x50
                || data[p + 2] != 0x4e || data[p + 3] != 0x47
                || data[p + 4] != 0x0d || data[p + 5] != 0x0a
                || data[p + 6] != 0x1a || data[p + 7] != 0x0a) {
            return null;
        }
        if (readU32(data, p + 8) != 13L
                || data[p + 12] != 0x49 || data[p + 13] != 0x48
                || data[p + 14] != 0x44 || data[p + 15] != 0x52) {
            return null;
        }

        long w = readU32(data, p + 16);
        long h = readU32(data, p + 20);
        if (w <= 0 || h <= 0 || w > MAX_DIMENSION || h > MAX_DIMENSION) {
            return null;
        }
        int bytes;
        try {
            bytes = checkedRgbaBytes((int) w, (int) h);
        } catch (IllegalArgumentException invalidArea) {
            return null;
        }
        if (bytes > MAX_FALLBACK_RGBA_BYTES) {
            return null;
        }
        return new PngHeader((int) w, (int) h, bytes);
    }

    private static long readU32(byte[] data, int offset) {
        return ((long) (data[offset] & 0xff) << 24)
                | ((long) (data[offset + 1] & 0xff) << 16)
                | ((long) (data[offset + 2] & 0xff) << 8)
                | (long) (data[offset + 3] & 0xff);
    }
}
