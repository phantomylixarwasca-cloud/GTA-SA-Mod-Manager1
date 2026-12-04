package com.samodmanager.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class TexdbTxdImporterTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void u16(ByteArrayOutputStream out, int value) {
        out.write(value & 255);
        out.write((value >>> 8) & 255);
    }

    static void u32(ByteArrayOutputStream out, long value) {
        out.write((int)value & 255);
        out.write((int)(value >>> 8) & 255);
        out.write((int)(value >>> 16) & 255);
        out.write((int)(value >>> 24) & 255);
    }

    static byte[] chunk(int type, byte[] payload) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        u32(out, type);
        u32(out, payload.length);
        u32(out, 0x1803FFFFL);
        out.write(payload);
        return out.toByteArray();
    }

    static void fixedName(ByteArrayOutputStream out, String value, int size) {
        byte[] bytes = value.getBytes(StandardCharsets.ISO_8859_1);
        out.write(bytes, 0, Math.min(bytes.length, size));
        for (int i = bytes.length; i < size; i++) out.write(0);
    }

    static byte[] txd(String name) throws Exception {
        ByteArrayOutputStream nativeStruct = new ByteArrayOutputStream();
        u32(nativeStruct, 9);          // D3D9 platform
        u32(nativeStruct, 0x1102);     // filter flags
        fixedName(nativeStruct, name, 32);
        fixedName(nativeStruct, "", 32);
        u32(nativeStruct, 0x0500);     // RGBA8888 raster
        u32(nativeStruct, 0);          // uncompressed D3D format
        u16(nativeStruct, 2);
        u16(nativeStruct, 2);
        nativeStruct.write(32);        // depth
        nativeStruct.write(1);         // mip count
        nativeStruct.write(4);         // raster type
        nativeStruct.write(0);         // compression
        u32(nativeStruct, 16);         // level-zero data size
        // BGRA: red, green, blue, white
        nativeStruct.write(new byte[]{
            3, 2, 1, (byte)255,
            6, 5, 4, (byte)255,
            9, 8, 7, (byte)255,
            12, 11, 10, (byte)255
        });

        ByteArrayOutputStream nativePayload = new ByteArrayOutputStream();
        nativePayload.write(chunk(1, nativeStruct.toByteArray()));
        nativePayload.write(chunk(3, new byte[0]));

        ByteArrayOutputStream rootStruct = new ByteArrayOutputStream();
        u16(rootStruct, 1);
        u16(rootStruct, 0);

        ByteArrayOutputStream rootPayload = new ByteArrayOutputStream();
        rootPayload.write(chunk(1, rootStruct.toByteArray()));
        rootPayload.write(chunk(0x15, nativePayload.toByteArray()));
        rootPayload.write(chunk(3, new byte[0]));
        return chunk(0x16, rootPayload.toByteArray());
    }

    static byte[] dxtTxd(String name, long fourcc, byte[] data) throws Exception {
        ByteArrayOutputStream nativeStruct = new ByteArrayOutputStream();
        u32(nativeStruct, 9);
        u32(nativeStruct, 0x1102);
        fixedName(nativeStruct, name, 32);
        fixedName(nativeStruct, "", 32);
        u32(nativeStruct, 0x0500);
        u32(nativeStruct, fourcc);
        u16(nativeStruct, 4);
        u16(nativeStruct, 4);
        nativeStruct.write(32);
        nativeStruct.write(1);
        nativeStruct.write(4);
        nativeStruct.write(8); // D3D9 DXT flag
        u32(nativeStruct, data.length);
        nativeStruct.write(data);

        ByteArrayOutputStream nativePayload = new ByteArrayOutputStream();
        nativePayload.write(chunk(1, nativeStruct.toByteArray()));
        nativePayload.write(chunk(3, new byte[0]));
        ByteArrayOutputStream rootStruct = new ByteArrayOutputStream();
        u16(rootStruct, 1);
        u16(rootStruct, 0);
        ByteArrayOutputStream rootPayload = new ByteArrayOutputStream();
        rootPayload.write(chunk(1, rootStruct.toByteArray()));
        rootPayload.write(chunk(0x15, nativePayload.toByteArray()));
        rootPayload.write(chunk(3, new byte[0]));
        return chunk(0x16, rootPayload.toByteArray());
    }

    static int hashName(String name) {
        long hash = 0;
        for (byte value : name.getBytes(StandardCharsets.UTF_8)) {
            long b = value & 255L;
            hash = (hash + ((hash << 5) + b)) & 0xFFFFFFFFL;
        }
        hash = (hash + (hash >>> 5)) & 0xFFFFFFFFL;
        return (int)(hash & 0xFFFF);
    }

    static byte[] baseListing(String name) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        u16(out, hashName(name));
        u16(out, 0x1401);
        u16(out, 1);
        u16(out, 1);
        u32(out, 8);
        u32(out, 0);
        out.write(new byte[]{1, 2, 3, (byte)255});
        return out.toByteArray();
    }

    static byte[] toc(long datLength, int... offsets) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        u32(out, datLength);
        for (int offset : offsets) u32(out, offset);
        return out.toByteArray();
    }

    static byte[] thumbnail(String name) throws Exception {
        return baseListing(name);
    }

    static void zipEntry(ZipOutputStream zip, String name, byte[] data) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    static int u16(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8);
    }

    static long u32(byte[] b, int p) {
        return ((long)b[p] & 255L) | (((long)b[p + 1] & 255L) << 8) |
            (((long)b[p + 2] & 255L) << 16) | (((long)b[p + 3] & 255L) << 24);
    }

    static int i32(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8) |
            ((b[p + 2] & 255) << 16) | (b[p + 3] << 24);
    }

    static byte[] read(File file) throws Exception {
        return Files.readAllBytes(file.toPath());
    }

    static File find(List<TexdbTxdImporter.Output> outputs, String target) {
        for (TexdbTxdImporter.Output output : outputs)
            if (target.equals(output.targetPath)) return output.file;
        return null;
    }

    static void deleteTree(File root) throws Exception {
        if (!root.exists()) return;
        try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (Exception ignored) {}
            });
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] txdBytes = txd("SERGIO_&_YUKI_4");
        File root = Files.createTempDirectory("texdb-import-test").toFile();
        try {
            List<RenderWareTxdDecoder.Texture> decoded = RenderWareTxdDecoder.parse(txdBytes);
            check(decoded.size() == 1, "one native texture is decoded");
            RenderWareTxdDecoder.Texture texture = decoded.get(0);
            check(texture.name.equals("SERGIO_&_YUKI_4") && texture.width == 2 && texture.height == 2,
                "TXD name and dimensions are preserved");
            check(texture.argb[0] == 0xFF010203, "BGRA source pixels are converted to ARGB correctly");

            byte[] colorBlock = new byte[]{0, (byte)0xF8, (byte)0xE0, 0x07, 0, 0, 0, 0};
            RenderWareTxdDecoder.Texture dxt1 = RenderWareTxdDecoder.parse(
                dxtTxd("dxt_one", 0x31545844L, colorBlock)).get(0);
            check(dxt1.argb[0] == 0xFFFF0000, "DXT1 blocks decode to the correct red pixel");
            byte[] dxt3Data = new byte[16];
            Arrays.fill(dxt3Data, 0, 8, (byte)0xFF);
            System.arraycopy(colorBlock, 0, dxt3Data, 8, 8);
            RenderWareTxdDecoder.Texture dxt3 = RenderWareTxdDecoder.parse(
                dxtTxd("dxt_three", 0x33545844L, dxt3Data)).get(0);
            check(dxt3.argb[0] == 0xFFFF0000, "DXT3 color and alpha blocks decode");
            byte[] dxt5Data = new byte[16];
            dxt5Data[0] = (byte)255;
            dxt5Data[1] = 0;
            System.arraycopy(colorBlock, 0, dxt5Data, 8, 8);
            RenderWareTxdDecoder.Texture dxt5 = RenderWareTxdDecoder.parse(
                dxtTxd("dxt_five", 0x35545844L, dxt5Data)).get(0);
            check(dxt5.argb[0] == 0xFFFF0000, "DXT5 color and interpolated alpha blocks decode");

            File obbRoot = new File(root, "obb");
            check(obbRoot.mkdirs(), "OBB temp folder created");
            byte[] baseDat = baseListing("des_powerlines");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(obbRoot, "main.test.obb")))) {
                zipEntry(zip, "assets/texdb/gta3.txt",
                    "\"des_powerlines\" width=1 height=1 png=00000000 img=00000000 streammode=1\n".getBytes(StandardCharsets.UTF_8));
                // A normal Android OBB can carry three independent GPU variants.
                // Each receives the same manifest-indexed texture update.
                for (String variant : Arrays.asList("dxt", "etc", "pvr")) {
                    zipEntry(zip, "assets/texdb/gta3." + variant + ".dat", baseDat);
                    zipEntry(zip, "assets/texdb/gta3." + variant + ".toc", toc(baseDat.length, 0));
                    zipEntry(zip, "assets/texdb/gta3." + variant + ".tmb", thumbnail("des_powerlines"));
                }
            }

            File source = new File(root, "new.txd");
            Files.write(source.toPath(), txdBytes);
            File stage = new File(root, "stage");
            check(stage.mkdirs(), "stage folder created");
            java.util.Set<String> baseNames = TexdbTxdImporter.readBaseTextureNames(obbRoot, "gta3", stage);
            check(baseNames.contains("des_powerlines"),
                "base TEXDB manifest names are available to the DFF texture resolver");
            TexdbTxdImporter.ensureAvailableSpace(stage, 1L, "gta3");
            boolean rejectsImpossibleCapacity = false;
            try {
                TexdbTxdImporter.ensureAvailableSpace(stage, Long.MAX_VALUE, "gta3");
            } catch (java.io.IOException expected) {
                rejectsImpossibleCapacity = expected.getMessage().contains("Espacio de almacenamiento insuficiente");
            }
            check(rejectsImpossibleCapacity,
                "TEXDB import capacity follows real free storage instead of a fixed 1 GiB budget");
            List<TexdbTxdImporter.Output> outputs = TexdbTxdImporter.patchFromObb(
                obbRoot, "gta3", Arrays.asList(new TexdbTxdImporter.Source("Cars/new.txd", source)), stage);

            File manifest = find(outputs, "texdb/gta3.txt");
            File dat = find(outputs, "texdb/gta3.dxt.dat");
            File index = find(outputs, "texdb/gta3.dxt.toc");
            File tmb = find(outputs, "texdb/gta3.dxt.tmb");
            check(manifest != null && dat != null && index != null && tmb != null,
                "TEXDB manifest, DAT, TOC and thumbnail outputs are produced");
            for (String variant : Arrays.asList("dxt", "etc", "pvr")) {
                check(find(outputs, "texdb/gta3." + variant + ".dat") != null &&
                    find(outputs, "texdb/gta3." + variant + ".toc") != null &&
                    find(outputs, "texdb/gta3." + variant + ".tmb") != null,
                    variant + " GPU cache variant is preserved and updated");
            }
            String text = new String(read(manifest), StandardCharsets.UTF_8);
            check(hashName("des_powerlines") == hashName("SERGIO_&_YUKI_4"),
                "fixture names intentionally collide at 16 bits");
            check(text.contains("\"des_powerlines\"") && text.contains("\"SERGIO_&_YUKI_4\""),
                "existing manifest entries are preserved and new TXD texture is appended");

            byte[] tocBytes = read(index);
            check(tocBytes.length == 12, "TOC contains one offset per manifest entry");
            check(u32(tocBytes, 0) == dat.length(), "TOC DAT length header is synchronized");
            int newOffset = i32(tocBytes, 8);
            check(newOffset == baseDat.length, "new listing is appended after the original DAT");
            byte[] datBytes = read(dat);
            check(u16(datBytes, newOffset) == hashName("SERGIO_&_YUKI_4"), "new listing uses the TEXDB name hash");
            check(u16(datBytes, newOffset + 2) == 0x1401, "new listing uses RGBA32 mobile texture encoding");
            check(u16(datBytes, newOffset + 4) == 2, "new listing preserves width");
            check((u16(datBytes, newOffset + 6) & 0x7FFF) == 2, "new listing preserves height");
            check((u16(datBytes, newOffset + 6) & 0x8000) != 0, "new listing marks its mip chain");
            check((datBytes[newOffset + 16] & 255) == 1 &&
                (datBytes[newOffset + 17] & 255) == 2 &&
                (datBytes[newOffset + 18] & 255) == 3 &&
                (datBytes[newOffset + 19] & 255) == 255,
                "RGBA bytes are written in the expected channel order");

            byte[] tmbBytes = read(tmb);
            check(tmbBytes.length == 40, "thumbnail file contains two framed records");
            check(u16(tmbBytes, 20) == hashName("SERGIO_&_YUKI_4"), "new thumbnail is aligned to the manifest entry");
            System.out.println("TXD decoder and TEXDB importer checks passed");
        } finally {
            deleteTree(root);
        }
    }
}
