package com.samodmanager.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.InflaterInputStream;

/** Small Android/JVM-independent PNG decoder for source textures imported into TEXDB. */
final class PngTextureDecoder {
    private static final byte[] SIGNATURE = new byte[]{
        (byte)137, 80, 78, 71, 13, 10, 26, 10
    };
    private static final int MAX_DIMENSION = 8192;
    private static final long MAX_PIXELS = 16777216L;
    private static final long MAX_FILE_BYTES = 134217728L;

    private PngTextureDecoder() {}

    static RenderWareTxdDecoder.Texture read(File file) throws IOException {
        String name = file == null ? "" : file.getName();
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return read(file, name);
    }

    static RenderWareTxdDecoder.Texture read(File file, String textureName) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("PNG temporal no disponible.");
        long size = file.length();
        if (size < 33 || size > MAX_FILE_BYTES) throw new IOException("PNG vacío o fuera del límite de 128 MiB.");
        return parse(Files.readAllBytes(file.toPath()), textureName);
    }

    static RenderWareTxdDecoder.Texture parse(byte[] bytes, String textureName) throws IOException {
        if (bytes == null || bytes.length < 33 || bytes.length > MAX_FILE_BYTES)
            throw new IOException("PNG vacío, truncado o demasiado grande.");
        for (int i = 0; i < SIGNATURE.length; i++)
            if (bytes[i] != SIGNATURE[i]) throw new IOException("La firma del archivo no corresponde a PNG.");

        int width = 0, height = 0, bitDepth = 0, colorType = -1, interlace = -1;
        byte[] palette = null, transparency = null;
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        int cursor = 8;
        boolean hasHeader = false, hasEnd = false;
        while (cursor + 12 <= bytes.length) {
            long lengthLong = u32be(bytes, cursor);
            if (lengthLong > Integer.MAX_VALUE || lengthLong > bytes.length - cursor - 12L)
                throw new IOException("Chunk PNG fuera de rango.");
            int length = (int)lengthLong;
            int typeOffset = cursor + 4;
            int dataOffset = cursor + 8;
            int crcOffset = dataOffset + length;
            String type = new String(bytes, typeOffset, 4, StandardCharsets.US_ASCII);
            CRC32 crc = new CRC32();
            crc.update(bytes, typeOffset, 4 + length);
            if (crc.getValue() != u32be(bytes, crcOffset))
                throw new IOException("CRC inválido en el chunk PNG " + type + ".");
            if ("IHDR".equals(type)) {
                if (hasHeader || length != 13) throw new IOException("Cabecera IHDR PNG inválida.");
                width = (int)u32be(bytes, dataOffset);
                height = (int)u32be(bytes, dataOffset + 4);
                bitDepth = bytes[dataOffset + 8] & 255;
                colorType = bytes[dataOffset + 9] & 255;
                int compression = bytes[dataOffset + 10] & 255;
                int filter = bytes[dataOffset + 11] & 255;
                interlace = bytes[dataOffset + 12] & 255;
                if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION ||
                        (long)width * height > MAX_PIXELS)
                    throw new IOException("Dimensiones PNG fuera del rango seguro: " + width + "x" + height);
                if (bitDepth != 8)
                    throw new IOException("PNG no compatible: se requiere profundidad de 8 bits (recibida " + bitDepth + ").");
                if (colorType != 0 && colorType != 2 && colorType != 3 && colorType != 4 && colorType != 6)
                    throw new IOException("Tipo de color PNG no compatible: " + colorType + ".");
                if (compression != 0 || filter != 0 || interlace != 0)
                    throw new IOException("PNG no compatible: compresión, filtro o entrelazado no estándar.");
                hasHeader = true;
            } else if ("PLTE".equals(type)) {
                if (length == 0 || length % 3 != 0 || length > 768)
                    throw new IOException("Paleta PNG inválida.");
                palette = new byte[length];
                System.arraycopy(bytes, dataOffset, palette, 0, length);
            } else if ("tRNS".equals(type)) {
                transparency = new byte[length];
                System.arraycopy(bytes, dataOffset, transparency, 0, length);
            } else if ("IDAT".equals(type)) {
                if (!hasHeader) throw new IOException("PNG contiene IDAT antes de IHDR.");
                compressed.write(bytes, dataOffset, length);
            } else if ("IEND".equals(type)) {
                hasEnd = true;
                cursor = crcOffset + 4;
                break;
            }
            cursor = crcOffset + 4;
        }
        if (!hasHeader || !hasEnd || compressed.size() == 0)
            throw new IOException("PNG incompleto: faltan IHDR, IDAT o IEND.");
        if (colorType == 3 && palette == null)
            throw new IOException("PNG indexado sin paleta PLTE.");

        int channels = channels(colorType);
        int rowBytes = width * channels;
        long expectedLong = (long)(rowBytes + 1) * height;
        if (expectedLong > Integer.MAX_VALUE) throw new IOException("Datos PNG demasiado grandes.");
        byte[] raw = inflate(compressed.toByteArray(), (int)expectedLong);
        byte[] previous = new byte[rowBytes];
        byte[] current = new byte[rowBytes];
        int[] pixels = new int[width * height];
        int rawOffset = 0;
        for (int y = 0; y < height; y++) {
            int filter = raw[rawOffset++] & 255;
            System.arraycopy(raw, rawOffset, current, 0, rowBytes);
            rawOffset += rowBytes;
            unfilter(current, previous, channels, filter);
            for (int x = 0; x < width; x++) {
                int p = x * channels;
                int r, g, b, a = 255;
                if (colorType == 0) {
                    r = g = b = current[p] & 255;
                    if (transparency != null && transparency.length >= 2 &&
                            (((transparency[0] & 255) << 8) | (transparency[1] & 255)) == r) a = 0;
                } else if (colorType == 2) {
                    r = current[p] & 255;
                    g = current[p + 1] & 255;
                    b = current[p + 2] & 255;
                    if (transparency != null && transparency.length >= 6 &&
                            readU16(transparency, 0) == r &&
                            readU16(transparency, 2) == g &&
                            readU16(transparency, 4) == b) a = 0;
                } else if (colorType == 3) {
                    int index = current[p] & 255;
                    int paletteOffset = index * 3;
                    if (paletteOffset + 2 >= palette.length)
                        throw new IOException("Índice fuera de rango en la paleta PNG.");
                    r = palette[paletteOffset] & 255;
                    g = palette[paletteOffset + 1] & 255;
                    b = palette[paletteOffset + 2] & 255;
                    if (transparency != null && index < transparency.length)
                        a = transparency[index] & 255;
                } else if (colorType == 4) {
                    r = g = b = current[p] & 255;
                    a = current[p + 1] & 255;
                } else {
                    r = current[p] & 255;
                    g = current[p + 1] & 255;
                    b = current[p + 2] & 255;
                    a = current[p + 3] & 255;
                }
                pixels[y * width + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
            byte[] swap = previous;
            previous = current;
            current = swap;
        }
        String safeName = textureName == null ? "" : textureName.trim();
        if (safeName.isEmpty()) throw new IOException("PNG sin nombre de textura.");
        return new RenderWareTxdDecoder.Texture(safeName, width, height, pixels);
    }

    private static int channels(int colorType) throws IOException {
        switch (colorType) {
            case 0: return 1;
            case 2: return 3;
            case 3: return 1;
            case 4: return 2;
            case 6: return 4;
            default: throw new IOException("Tipo de color PNG no compatible.");
        }
    }

    private static byte[] inflate(byte[] compressed, int expected) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(expected);
        try (InputStream in = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() > expected - n) throw new IOException("PNG descomprimido supera el tamaño declarado.");
                out.write(buffer, 0, n);
            }
        } catch (IOException e) {
            throw new IOException("No se pudieron descomprimir los píxeles PNG: " + e.getMessage(), e);
        }
        if (out.size() != expected) throw new IOException("Datos PNG incompletos: se esperaban " + expected + " bytes y llegaron " + out.size() + ".");
        return out.toByteArray();
    }

    private static void unfilter(byte[] row, byte[] previous, int bpp, int filter) throws IOException {
        if (filter < 0 || filter > 4) throw new IOException("Filtro PNG no compatible: " + filter + ".");
        for (int i = 0; i < row.length; i++) {
            int raw = row[i] & 255;
            int left = i >= bpp ? row[i - bpp] & 255 : 0;
            int up = previous[i] & 255;
            int upLeft = i >= bpp ? previous[i - bpp] & 255 : 0;
            int value;
            switch (filter) {
                case 0: value = raw; break;
                case 1: value = raw + left; break;
                case 2: value = raw + up; break;
                case 3: value = raw + ((left + up) >>> 1); break;
                default: value = raw + paeth(left, up, upLeft); break;
            }
            row[i] = (byte)value;
        }
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) return a;
        if (pb <= pc) return b;
        return c;
    }

    private static int readU16(byte[] b, int p) {
        return ((b[p] & 255) << 8) | (b[p + 1] & 255);
    }

    private static long u32be(byte[] b, int p) {
        return ((long)(b[p] & 255) << 24) | ((long)(b[p + 1] & 255) << 16) |
            ((long)(b[p + 2] & 255) << 8) | (long)(b[p + 3] & 255);
    }
}
