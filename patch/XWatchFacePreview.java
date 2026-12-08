/*  Infinix XWatch N5 Pro support for Gadgetbridge (experimental).

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.infinix;

/**
 * Reads the preview picture out of a watch-face (.wf) file. Image 0 of the file is the 280x280 preview slot; it is
 * stored as RLE-compressed RGB565 (format 0x1012) or RGB565 plus alpha (0x1013). The layout follows the WF-Studio-Pro
 * tool, which was checked against real MyHealth faces. Pure Java, no Android classes, so it can be tested on a PC.
 */
public final class XWatchFacePreview {
    private static final int HEADER_SIZE = 0xc0;
    private static final int FORMAT_RGB565 = 0x1012;
    private static final int FORMAT_RGB565_ALPHA = 0x1013;
    private static final int MAX_SIDE = 1024;

    public final int width;
    public final int height;
    /** Pixels as 0xAARRGGBB, row by row. */
    public final int[] argb;

    private XWatchFacePreview(final int width, final int height, final int[] argb) {
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    /** Returns the preview, or null when the file has none or it is in a format that is not handled. */
    public static XWatchFacePreview decode(final byte[] d) {
        try {
            return decodeOrThrow(d);
        } catch (final RuntimeException e) {
            // truncated or damaged file: no preview
            return null;
        }
    }

    private static XWatchFacePreview decodeOrThrow(final byte[] d) {
        if (d == null || d.length < HEADER_SIZE + 32 || d[0] != 'W' || d[1] != 'F' || d[2] != 'B') {
            return null;
        }
        final long imageCount = u32(d, 0x10);
        if (imageCount < 1 || imageCount > 1000) {
            return null;
        }
        final int n = (int) imageCount;

        // Find the image table: it follows the widget records (64 bytes each) and its first record points at the
        // end of the table (offset field of record 0 = table start + 32 * count).
        int widgets = -1;
        final int hinted = (d[0x0f] & 0xff) - 2;
        if (hinted >= 0) {
            final long start = HEADER_SIZE + 64L * hinted;
            if (start + 32L * n <= d.length && u32(d, (int) start + 4) == start + 32L * n) {
                widgets = hinted;
            }
        }
        for (int i = 0; widgets < 0 && i < 64; i++) {
            final long start = HEADER_SIZE + 64L * i;
            if (start + 32 <= d.length && u32(d, (int) start + 4) == start + 32L * n) {
                widgets = i;
            }
        }
        if (widgets < 0) {
            return null;
        }

        final int record = HEADER_SIZE + 64 * widgets; // image 0 = the preview slot
        final long offset = u32(d, record + 4);
        final long format = u32(d, record + 8);
        final int w = u16(d, record + 12);
        final int h = u16(d, record + 14);
        if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE || offset >= d.length) {
            return null;
        }
        if (format != FORMAT_RGB565 && format != FORMAT_RGB565_ALPHA) {
            return null;
        }
        final int[] pixels = decodeRle(d, (int) offset, w, h, format == FORMAT_RGB565 ? 2 : 3);
        return pixels == null ? null : new XWatchFacePreview(w, h, pixels);
    }

    /** Pictures are cut into 8x8 tiles; a table of one 32-bit entry per tile points at each tile's run-length data. */
    private static int[] decodeRle(final byte[] d, final int off, final int w, final int h, final int bytesPerPixel) {
        final int tilesX = (w + 7) >> 3;
        final int tilesY = (h + 7) >> 3;
        final int[] out = new int[w * h];
        final int[] px = new int[256];
        int goodTiles = 0;
        for (int t = 0; t < tilesX * tilesY; t++) {
            final long v = u32(d, off + 4 * t);
            final int o = off + (int) (v & 0x3fffff);
            final int nraw = (int) ((v >>> 22) & 0x3ff);
            final boolean raw = (nraw & 0x200) != 0;
            final int n = nraw & 0x1ff;
            int count = 0;
            int i = 0;
            if (raw) {
                for (int j = 0; j < 64; j++) {
                    px[count++] = o + j * bytesPerPixel;
                }
            } else {
                while (i < n && count < 64) {
                    final int c = d[o + i] & 0xff;
                    i++;
                    if ((c & 0x80) != 0) {
                        final int run = c & 0x7f;
                        for (int k = 0; k < run; k++) {
                            px[count++] = o + i;
                        }
                        i += bytesPerPixel;
                    } else {
                        for (int k = 0; k < c; k++) {
                            px[count++] = o + i;
                            i += bytesPerPixel;
                        }
                    }
                }
            }
            if (count < 64) {
                continue; // damaged tile: left transparent
            }
            goodTiles++;
            final int ox = (t % tilesX) * 8;
            final int oy = (t / tilesX) * 8;
            for (int k = 0; k < 64; k++) {
                final int yy = k >> 3;
                int xx = k & 7;
                if ((yy & 1) != 0) {
                    xx = 7 - xx; // every second row runs right to left
                }
                final int x = ox + xx;
                final int y = oy + yy;
                if (x >= w || y >= h) {
                    continue;
                }
                final int q = px[k];
                final int lo = d[q] & 0xff;
                final int hi = d[q + 1] & 0xff;
                final int value = lo | (hi << 8);
                final int r5 = (value >> 11) & 31;
                final int g6 = (value >> 5) & 63;
                final int b5 = value & 31;
                final int r = (r5 << 3) | (r5 >> 2);
                final int g = (g6 << 2) | (g6 >> 4);
                final int b = (b5 << 3) | (b5 >> 2);
                final int a = bytesPerPixel == 3 ? d[q + 2] & 0xff : 255;
                out[y * w + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return goodTiles == 0 ? null : out;
    }

    private static int u16(final byte[] b, final int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8);
    }

    private static long u32(final byte[] b, final int o) {
        return (b[o] & 0xffL) | ((b[o + 1] & 0xffL) << 8) | ((b[o + 2] & 0xffL) << 16) | ((b[o + 3] & 0xffL) << 24);
    }
}
