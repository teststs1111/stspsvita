package com.stsvita.backend;

import com.badlogic.gdx.graphics.g2d.PngHeader;

/** Standalone host regression tests for the bounded PNG fallback header. */
public final class PngHeaderTest {
    public static void main(String[] args) {
        byte[] valid = png(1024, 512);
        PngHeader header = PngHeader.parse(valid, 0, valid.length);
        check(header != null, "valid PNG header rejected");
        equal(1024, header.width, "width");
        equal(512, header.height, "height");
        equal(1024 * 512 * 4, header.rgbaBytes, "RGBA bytes");

        byte[] padded = new byte[valid.length + 9];
        System.arraycopy(valid, 0, padded, 9, valid.length);
        PngHeader offsetHeader = PngHeader.parse(padded, 9, valid.length);
        check(offsetHeader != null, "valid offset slice rejected");
        equal(header.rgbaBytes, offsetHeader.rgbaBytes, "offset RGBA bytes");

        byte[] badSignature = valid.clone();
        badSignature[0] = 0;
        check(PngHeader.parse(badSignature, 0, badSignature.length) == null,
                "bad PNG signature accepted");
        check(PngHeader.parse(valid, 0, 32) == null,
                "truncated IHDR accepted");

        byte[] badLength = valid.clone();
        putU32(badLength, 8, 12);
        check(PngHeader.parse(badLength, 0, badLength.length) == null,
                "non-13-byte IHDR accepted");
        byte[] badType = valid.clone();
        badType[12] = 'J';
        check(PngHeader.parse(badType, 0, badType.length) == null,
                "non-IHDR chunk accepted");

        byte[] zeroWidth = valid.clone();
        putU32(zeroWidth, 16, 0);
        check(PngHeader.parse(zeroWidth, 0, zeroWidth.length) == null,
                "zero width accepted");
        byte[] oversized = valid.clone();
        putU32(oversized, 16, PngHeader.MAX_DIMENSION + 1L);
        check(PngHeader.parse(oversized, 0, oversized.length) == null,
                "oversized dimension accepted");
        byte[] unsignedNegative = valid.clone();
        putU32(unsignedNegative, 16, 0xffffffffL);
        check(PngHeader.parse(unsignedNegative, 0, unsignedNegative.length) == null,
                "unsigned 32-bit overflow dimension accepted");

        byte[] tooLargeArea = png(2049, 2048);
        check(PngHeader.parse(tooLargeArea, 0, tooLargeArea.length) == null,
                "fallback above byte budget accepted");
        byte[] maxArea = png(2048, 2048);
        PngHeader max = PngHeader.parse(maxArea, 0, maxArea.length);
        check(max != null, "exact fallback byte budget rejected");
        equal(PngHeader.MAX_FALLBACK_RGBA_BYTES, max.rgbaBytes,
                "fallback byte budget");

        check(!PngHeader.validRange(null, 0, 33), "null data range accepted");
        check(!PngHeader.validRange(valid, -1, 33), "negative offset accepted");
        check(!PngHeader.validRange(valid, 0, -1), "negative length accepted");
        check(!PngHeader.validRange(valid, valid.length, 1), "past-end offset accepted");
        check(!PngHeader.validRange(valid, 1, valid.length), "past-end length accepted");
        check(!PngHeader.validRange(valid, 0, 0), "empty image range accepted");

        equal(4 * 1024 * 1024,
                PngHeader.checkedRgbaBytes(1024, 1024), "checked pixel bytes");

        // FreeType returns valid empty bitmaps for spaces and similar glyphs.
        // The general Pixmap path must preserve zero dimensions while PNG
        // decoder validation continues to reject zero-sized image headers.
        com.badlogic.gdx.graphics.g2d.Gdx2DPixmap emptyGlyph =
                new com.badlogic.gdx.graphics.g2d.Gdx2DPixmap(
                        0, 0, com.badlogic.gdx.graphics.g2d.Gdx2DPixmap.GDX2D_FORMAT_RGBA8888);
        equal(0, emptyGlyph.getWidth(), "empty glyph width");
        equal(0, emptyGlyph.getHeight(), "empty glyph height");
        equal(0, emptyGlyph.getPixels().capacity(), "empty glyph storage");
        emptyGlyph.dispose();

        com.badlogic.gdx.graphics.g2d.Gdx2DPixmap emptyRow =
                new com.badlogic.gdx.graphics.g2d.Gdx2DPixmap(
                        8, 0, com.badlogic.gdx.graphics.g2d.Gdx2DPixmap.GDX2D_FORMAT_RGBA8888);
        equal(8, emptyRow.getWidth(), "empty row width");
        equal(0, emptyRow.getHeight(), "empty row height");
        equal(0, emptyRow.getPixels().capacity(), "empty row storage");
        emptyRow.dispose();
        expectIllegalArgument(() -> PngHeader.checkedRgbaBytes(0, 1),
                "zero dimension");
        expectIllegalArgument(() -> PngHeader.checkedRgbaBytes(1, -1),
                "negative dimension");
        expectIllegalArgument(() -> PngHeader.checkedRgbaBytes(Integer.MAX_VALUE, 2),
                "integer area overflow");

        System.out.println("PngHeaderTest: PASS");
    }

    private static byte[] png(int width, int height) {
        byte[] data = new byte[33];
        data[0] = (byte) 0x89;
        data[1] = 0x50;
        data[2] = 0x4e;
        data[3] = 0x47;
        data[4] = 0x0d;
        data[5] = 0x0a;
        data[6] = 0x1a;
        data[7] = 0x0a;
        putU32(data, 8, 13);
        data[12] = 'I';
        data[13] = 'H';
        data[14] = 'D';
        data[15] = 'R';
        putU32(data, 16, width);
        putU32(data, 20, height);
        return data;
    }

    private static void putU32(byte[] data, int offset, long value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }

    private static void expectIllegalArgument(Runnable action, String label) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(label + " was accepted");
    }

    private static void equal(int expected, int actual, String label) {
        check(expected == actual,
                label + ": expected " + expected + " but got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
