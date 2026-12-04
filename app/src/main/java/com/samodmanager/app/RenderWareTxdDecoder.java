package com.samodmanager.app;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads D3D8/D3D9 RenderWare TXD dictionaries and decodes their first mip level
 * to ARGB pixels. This is deliberately independent of Android Bitmap APIs so
 * the parser can be covered by the repository's JVM tests.
 */
final class RenderWareTxdDecoder {
    static final class Texture {
        final String name;
        final int width;
        final int height;
        final int[] argb;
        final boolean hasAlpha;

        Texture(String name, int width, int height, int[] argb) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.argb = argb;
            boolean alpha = false;
            for (int pixel : argb) {
                if ((pixel >>> 24) != 255) {
                    alpha = true;
                    break;
                }
            }
            this.hasAlpha = alpha;
        }
    }

    private static final int CHUNK_STRUCT = 0x01;
    private static final int CHUNK_TEXTURE_NATIVE = 0x15;
    private static final int CHUNK_TEXTURE_DICTIONARY = 0x16;
    private static final int PLATFORM_D3D8 = 8;
    private static final int PLATFORM_D3D9 = 9;
    private static final long DXT1 = 0x31545844L;
    private static final long DXT3 = 0x33545844L;
    private static final long DXT5 = 0x35545844L;
    private static final int RASTER_1555 = 0x0100;
    private static final int RASTER_565 = 0x0200;
    private static final int RASTER_4444 = 0x0300;
    private static final int RASTER_8888 = 0x0500;
    private static final int RASTER_888 = 0x0600;
    private static final int RASTER_PAL8 = 0x2000;
    private static final int RASTER_PAL4 = 0x4000;
    private static final int MAX_DIMENSION = 8192;

    private RenderWareTxdDecoder() {}

    static List<Texture> read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("TXD temporal no disponible.");
        long size = file.length();
        if (size < 24 || size > 134217728L) throw new IOException("TXD fuera del límite de 128 MiB.");
        return parse(Files.readAllBytes(file.toPath()));
    }

    /** Reads dictionary names without decoding pixel payloads; used by the DFF/TXD pairing pass. */
    static List<String> textureNames(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("TXD temporal no disponible.");
        long size = file.length();
        if (size < 24 || size > 134217728L) throw new IOException("TXD fuera del límite de 128 MiB.");
        return textureNames(Files.readAllBytes(file.toPath()));
    }

    static List<String> textureNames(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 24) throw new IOException("TXD vacío o truncado.");
        Chunk root = chunk(bytes, 0, bytes.length);
        if (root.type != CHUNK_TEXTURE_DICTIONARY)
            throw new IOException("La firma RenderWare no es una Texture Dictionary (TXD).");
        Chunk rootStruct = chunk(bytes, root.payload, root.end);
        if (rootStruct.type != CHUNK_STRUCT || rootStruct.payload + 4 > rootStruct.end)
            throw new IOException("TXD sin bloque STRUCT válido.");
        int declared = u16(bytes, rootStruct.payload);
        if (declared <= 0 || declared > 10000)
            throw new IOException("Cantidad de texturas TXD fuera de rango: " + declared);
        int cursor = rootStruct.end;
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (int i = 0; i < declared; i++) {
            if (cursor + 12 > root.end) throw new IOException("TXD truncado antes de la textura " + i + ".");
            Chunk nativeChunk = chunk(bytes, cursor, root.end);
            cursor = nativeChunk.end;
            if (nativeChunk.type != CHUNK_TEXTURE_NATIVE) continue;
            Chunk inner = chunk(bytes, nativeChunk.payload, nativeChunk.end);
            if (inner.type != CHUNK_STRUCT) throw new IOException("TEXTURE_NATIVE sin STRUCT.");
            int p = inner.payload;
            require(p, 40, inner.end, "Cabecera de textura incompleta.");
            long platform = u32(bytes, p);
            if (platform != PLATFORM_D3D8 && platform != PLATFORM_D3D9) continue;
            p += 8; // platform and filter flags
            String name = fixedString(bytes, p, 32);
            if (!name.isEmpty()) names.add(name);
        }
        if (names.isEmpty()) throw new IOException("El TXD no contiene nombres D3D8/D3D9 compatibles.");
        return new ArrayList<>(names);
    }

    static List<Texture> parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 24) throw new IOException("TXD vacío o truncado.");
        Chunk root = chunk(bytes, 0, bytes.length);
        if (root.type != CHUNK_TEXTURE_DICTIONARY) throw new IOException("La firma RenderWare no es una Texture Dictionary (TXD).");
        Chunk rootStruct = chunk(bytes, root.payload, root.end);
        if (rootStruct.type != CHUNK_STRUCT || rootStruct.payload + 4 > rootStruct.end)
            throw new IOException("TXD sin bloque STRUCT válido.");
        int declared = u16(bytes, rootStruct.payload);
        if (declared <= 0 || declared > 10000) throw new IOException("Cantidad de texturas TXD fuera de rango: " + declared);
        int cursor = rootStruct.end;
        List<Texture> result = new ArrayList<>();
        for (int i = 0; i < declared; i++) {
            if (cursor + 12 > root.end) throw new IOException("TXD truncado antes de la textura " + i + ".");
            Chunk nativeChunk = chunk(bytes, cursor, root.end);
            cursor = nativeChunk.end;
            if (nativeChunk.type != CHUNK_TEXTURE_NATIVE) continue;
            Texture texture = parseNative(bytes, nativeChunk);
            if (texture != null) result.add(texture);
        }
        if (result.isEmpty()) throw new IOException("El TXD no contiene texturas D3D8/D3D9 compatibles.");
        return result;
    }

    private static Texture parseNative(byte[] b, Chunk nativeChunk) throws IOException {
        Chunk inner = chunk(b, nativeChunk.payload, nativeChunk.end);
        if (inner.type != CHUNK_STRUCT) throw new IOException("TEXTURE_NATIVE sin STRUCT.");
        int p = inner.payload;
        require(p, 92, inner.end, "Cabecera de textura incompleta.");
        long platform = u32(b, p); p += 4;
        if (platform != PLATFORM_D3D8 && platform != PLATFORM_D3D9) {
            return null;
        }
        p += 4; // filter flags
        String name = fixedString(b, p, 32); p += 32;
        p += 32; // mask name
        int rasterFormat = (int)u32(b, p); p += 4;
        long d3dFormat = 0;
        int d3d8Alpha = 0;
        if (platform == PLATFORM_D3D9) {
            d3dFormat = u32(b, p); p += 4;
        } else {
            d3d8Alpha = (int)u32(b, p); p += 4;
        }
        int width = u16(b, p); p += 2;
        int height = u16(b, p); p += 2;
        int depth = b[p++] & 255;
        int mipCount = b[p++] & 255;
        p += 1; // raster type
        int compressionFlags = b[p++] & 255;
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION)
            throw new IOException("Dimensiones TXD inválidas en " + name + ": " + width + "x" + height);
        if (name.isEmpty()) throw new IOException("El TXD contiene una textura sin nombre.");

        int paletteEntries = (rasterFormat & RASTER_PAL8) != 0 ? 256 :
            ((rasterFormat & RASTER_PAL4) != 0 ? 16 : 0);
        byte[] palette = null;
        if (paletteEntries > 0) {
            int paletteBytes = paletteEntries * 4;
            require(p, paletteBytes + 4, inner.end, "Paleta TXD truncada en " + name + ".");
            palette = new byte[paletteBytes];
            System.arraycopy(b, p, palette, 0, paletteBytes);
            p += paletteBytes;
        }
        long dataSizeLong = u32(b, p); p += 4;
        if (dataSizeLong <= 0 || dataSizeLong > Integer.MAX_VALUE || dataSizeLong > inner.end - p)
            throw new IOException("Datos de textura fuera de rango en " + name + ".");
        int dataSize = (int)dataSizeLong;
        byte[] pixels = new byte[dataSize];
        System.arraycopy(b, p, pixels, 0, dataSize);

        int compression;
        if (platform == PLATFORM_D3D9) {
            if ((compressionFlags & 0x08) != 0) {
                compression = (int)((d3dFormat >>> 24) & 255L) - '0';
            } else if (d3dFormat == DXT1) compression = 1;
            else if (d3dFormat == DXT3) compression = 3;
            else if (d3dFormat == DXT5) compression = 5;
            else compression = 0;
        } else {
            compression = compressionFlags & 0x0F;
        }

        int[] argb;
        if (compression == 1 || d3dFormat == DXT1) {
            argb = decodeDxt(pixels, width, height, 1);
        } else if (compression == 3 || d3dFormat == DXT3) {
            argb = decodeDxt(pixels, width, height, 3);
        } else if (compression == 5 || d3dFormat == DXT5) {
            argb = decodeDxt(pixels, width, height, 5);
        } else if (palette != null) {
            argb = decodePalette(pixels, palette, paletteEntries, width, height,
                (rasterFormat & RASTER_PAL4) != 0);
        } else if (depth == 32 || (rasterFormat & RASTER_8888) == RASTER_8888) {
            argb = decodeBgra32(pixels, width, height);
        } else if (depth == 24 || (rasterFormat & RASTER_888) == RASTER_888) {
            argb = decodeBgr24(pixels, width, height);
        } else if (depth == 16 || (rasterFormat & 0x0F00) == RASTER_565 ||
                (rasterFormat & 0x0F00) == RASTER_1555 || (rasterFormat & 0x0F00) == RASTER_4444) {
            argb = decode16(pixels, width, height, rasterFormat & 0x0F00);
        } else {
            throw new IOException("Formato TXD no compatible en " + name +
                " (platform=" + platform + ", depth=" + depth + ", compression=" + compression + ").");
        }
        return new Texture(name, width, height, argb);
    }

    private static int[] decodeDxt(byte[] data, int width, int height, int mode) throws IOException {
        int blockBytes = mode == 1 ? 8 : 16;
        int blocksX = (width + 3) / 4;
        int blocksY = (height + 3) / 4;
        long required = (long)blocksX * blocksY * blockBytes;
        if (required > data.length) throw new IOException("Bloques DXT truncados.");
        int[] out = new int[width * height];
        for (int by = 0; by < blocksY; by++) {
            for (int bx = 0; bx < blocksX; bx++) {
                int offset = (by * blocksX + bx) * blockBytes;
                int colorOffset = offset + (mode == 1 ? 0 : 8);
                int[] colors = colorTable(data, colorOffset, mode != 1);
                long alphaBits = 0;
                int[] alphaTable = null;
                if (mode == 3) {
                    alphaBits = readU64(data, offset);
                } else if (mode == 5) {
                    alphaTable = dxt5AlphaTable(data, offset);
                    alphaBits = readU48(data, offset + 2);
                }
                long colorBits = u32(data, colorOffset + 4);
                for (int py = 0; py < 4; py++) {
                    int y = by * 4 + py;
                    if (y >= height) continue;
                    for (int px = 0; px < 4; px++) {
                        int x = bx * 4 + px;
                        if (x >= width) continue;
                        int local = py * 4 + px;
                        int colorIndex = (int)((colorBits >>> (local * 2)) & 3L);
                        int color = colors[colorIndex];
                        if (mode == 3) {
                            int alpha = (int)((alphaBits >>> (local * 4)) & 15L) * 17;
                            color = (color & 0x00FFFFFF) | (alpha << 24);
                        } else if (mode == 5) {
                            int alphaIndex = (int)((alphaBits >>> (local * 3)) & 7L);
                            color = (color & 0x00FFFFFF) | (alphaTable[alphaIndex] << 24);
                        }
                        out[y * width + x] = color;
                    }
                }
            }
        }
        return out;
    }

    private static int[] colorTable(byte[] b, int p, boolean forceFour) {
        int c0 = u16(b, p), c1 = u16(b, p + 2);
        int[] c = new int[4];
        c[0] = rgb565(c0);
        c[1] = rgb565(c1);
        if (forceFour || c0 > c1) {
            c[2] = mix(c[0], c[1], 2, 1, 3);
            c[3] = mix(c[0], c[1], 1, 2, 3);
        } else {
            c[2] = mix(c[0], c[1], 1, 1, 2);
            c[3] = 0;
        }
        return c;
    }

    private static int[] dxt5AlphaTable(byte[] b, int p) {
        int a0 = b[p] & 255, a1 = b[p + 1] & 255;
        int[] a = new int[8];
        a[0] = a0; a[1] = a1;
        if (a0 > a1) {
            for (int i = 1; i <= 6; i++) a[i + 1] = ((7 - i) * a0 + i * a1) / 7;
        } else {
            for (int i = 1; i <= 4; i++) a[i + 1] = ((5 - i) * a0 + i * a1) / 5;
            a[6] = 0; a[7] = 255;
        }
        return a;
    }

    private static int[] decodeBgra32(byte[] data, int width, int height) throws IOException {
        requirePixels(data, width, height, 4);
        int[] out = new int[width * height];
        for (int i = 0, p = 0; i < out.length; i++, p += 4) {
            int b = data[p] & 255, g = data[p + 1] & 255;
            int r = data[p + 2] & 255, a = data[p + 3] & 255;
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static int[] decodeBgr24(byte[] data, int width, int height) throws IOException {
        requirePixels(data, width, height, 3);
        int[] out = new int[width * height];
        for (int i = 0, p = 0; i < out.length; i++, p += 3) {
            int b = data[p] & 255, g = data[p + 1] & 255, r = data[p + 2] & 255;
            out[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static int[] decode16(byte[] data, int width, int height, int format) throws IOException {
        requirePixels(data, width, height, 2);
        int[] out = new int[width * height];
        for (int i = 0, p = 0; i < out.length; i++, p += 2) {
            int v = (data[p] & 255) | ((data[p + 1] & 255) << 8);
            int a = 255, r, g, b;
            if (format == RASTER_565) {
                b = expand(v & 31, 31);
                g = expand((v >>> 5) & 63, 63);
                r = expand((v >>> 11) & 31, 31);
            } else if (format == RASTER_1555) {
                b = expand(v & 31, 31);
                g = expand((v >>> 5) & 31, 31);
                r = expand((v >>> 10) & 31, 31);
                a = (v & 0x8000) != 0 ? 255 : 0;
            } else if (format == RASTER_4444) {
                b = (v & 15) * 17;
                g = ((v >>> 4) & 15) * 17;
                r = ((v >>> 8) & 15) * 17;
                a = ((v >>> 12) & 15) * 17;
            } else {
                throw new IOException("Formato de píxel de 16 bits no reconocido.");
            }
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static int[] decodePalette(byte[] data, byte[] palette, int entries,
            int width, int height, boolean pal4) throws IOException {
        int count = width * height;
        int required = pal4 ? (count + 1) / 2 : count;
        if (data.length < required) throw new IOException("Índices de paleta truncados.");
        int[] out = new int[count];
        for (int i = 0; i < count; i++) {
            int index = pal4 ? (((data[i / 2] & 255) >>> ((i & 1) * 4)) & 15) : (data[i] & 255);
            if (index >= entries) throw new IOException("Índice de paleta fuera de rango.");
            int p = index * 4;
            int b = palette[p] & 255, g = palette[p + 1] & 255;
            int r = palette[p + 2] & 255, a = palette[p + 3] & 255;
            out[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    private static void requirePixels(byte[] data, int width, int height, int bpp) throws IOException {
        long required = (long)width * height * bpp;
        if (required > data.length) throw new IOException("Datos de píxel truncados.");
    }

    private static int rgb565(int value) {
        int r = expand((value >>> 11) & 31, 31);
        int g = expand((value >>> 5) & 63, 63);
        int b = expand(value & 31, 31);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int expand(int value, int max) {
        return (value * 255 + max / 2) / max;
    }

    private static int mix(int a, int b, int wa, int wb, int divisor) {
        int aa = ((a >>> 24) * wa + (b >>> 24) * wb) / divisor;
        int r = (((a >>> 16) & 255) * wa + ((b >>> 16) & 255) * wb) / divisor;
        int g = (((a >>> 8) & 255) * wa + ((b >>> 8) & 255) * wb) / divisor;
        int bl = ((a & 255) * wa + (b & 255) * wb) / divisor;
        return (aa << 24) | (r << 16) | (g << 8) | bl;
    }

    private static long readU48(byte[] b, int p) {
        long value = 0;
        for (int i = 0; i < 6; i++) value |= ((long)b[p + i] & 255L) << (8 * i);
        return value;
    }

    private static long readU64(byte[] b, int p) {
        long value = 0;
        for (int i = 0; i < 8; i++) value |= ((long)b[p + i] & 255L) << (8 * i);
        return value;
    }

    private static String fixedString(byte[] b, int p, int len) {
        int end = p;
        while (end < p + len && b[end] != 0) end++;
        return new String(b, p, end - p, java.nio.charset.StandardCharsets.ISO_8859_1).trim();
    }

    private static Chunk chunk(byte[] b, int offset, int limit) throws IOException {
        require(offset, 12, limit, "Cabecera de chunk RenderWare truncada.");
        long type = u32(b, offset);
        long size = u32(b, offset + 4);
        long endLong = (long)offset + 12L + size;
        if (endLong > limit || endLong > b.length) throw new IOException("Chunk RenderWare fuera de límites.");
        return new Chunk((int)type, offset + 12, (int)endLong);
    }

    private static void require(int offset, int length, int limit, String message) throws IOException {
        if (offset < 0 || length < 0 || (long)offset + length > limit) throw new IOException(message);
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8);
    }

    private static long u32(byte[] b, int p) {
        return ((long)b[p] & 255L) | (((long)b[p + 1] & 255L) << 8) |
            (((long)b[p + 2] & 255L) << 16) | (((long)b[p + 3] & 255L) << 24);
    }

    private static final class Chunk {
        final int type, payload, end;
        Chunk(int type, int payload, int end) {
            this.type = type;
            this.payload = payload;
            this.end = end;
        }
    }
}
