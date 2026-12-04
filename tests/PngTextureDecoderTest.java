package com.samodmanager.app;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

public class PngTextureDecoderTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void u32be(ByteArrayOutputStream out, long value) {
        out.write((int)(value >>> 24) & 255);
        out.write((int)(value >>> 16) & 255);
        out.write((int)(value >>> 8) & 255);
        out.write((int)value & 255);
    }

    static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws Exception {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        u32be(out, data.length);
        out.write(name);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        u32be(out, crc.getValue());
    }

    static byte[] rgbaPng() throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        raw.write(0);
        raw.write(new byte[]{
            (byte)255, 0, 0, (byte)255,
            0, (byte)128, (byte)255, (byte)128
        });
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(compressed)) {
            raw.writeTo(deflater);
        }

        ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[]{(byte)137, 80, 78, 71, 13, 10, 26, 10});
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        u32be(header, 2);
        u32be(header, 1);
        header.write(8);
        header.write(6);
        header.write(0); header.write(0); header.write(0);
        chunk(png, "IHDR", header.toByteArray());
        chunk(png, "IDAT", compressed.toByteArray());
        chunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        RenderWareTxdDecoder.Texture texture = PngTextureDecoder.parse(rgbaPng(), "test_skin");
        check(texture.name.equals("test_skin"), "PNG file name becomes the TEXDB texture name");
        check(texture.width == 2 && texture.height == 1, "PNG dimensions are preserved");
        check(texture.argb[0] == 0xFFFF0000, "RGBA pixels decode to ARGB without channel swaps");
        check(texture.argb[1] == 0x800080FF, "PNG alpha channel is preserved");
        check(texture.hasAlpha, "transparent PNG is marked as alpha-bearing");
        System.out.println("PNG texture decoder checks passed");
    }
}
