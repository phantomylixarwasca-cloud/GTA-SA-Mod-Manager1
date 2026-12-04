package com.samodmanager.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads and rewrites the RenderWare material texture names stored in GTA SA DFF clumps. */
final class DffTextureReferenceAnalyzer {
    private static final int STRUCT = 0x01;
    private static final int STRING = 0x02;
    private static final int EXTENSION = 0x03;
    private static final int TEXTURE = 0x06;
    private static final int MATERIAL = 0x07;
    private static final int MATERIAL_LIST = 0x08;
    private static final int GEOMETRY = 0x0F;
    private static final int CLUMP = 0x10;
    private static final int GEOMETRY_LIST = 0x1A;
    private static final int FRAME_LIST = 0x0E;
    private static final long MAX_FILE_BYTES = 134217728L;
    private static final int MAX_CHILDREN = 100000;

    static final class Analysis {
        final List<String> textureNames;
        final int references;

        Analysis(Set<String> names, int references) {
            this.textureNames = Collections.unmodifiableList(new ArrayList<>(names));
            this.references = references;
        }
    }

    private static final class Chunk {
        final int type;
        final int start;
        final int payload;
        final int end;
        final long version;
        final long declaredSize;
        final boolean repaired;

        Chunk(int type, int start, int payload, int end, long version, long declaredSize, boolean repaired) {
            this.type = type;
            this.start = start;
            this.payload = payload;
            this.end = end;
            this.version = version;
            this.declaredSize = declaredSize;
            this.repaired = repaired;
        }
    }

    private static final class RewriteResult {
        final byte[] bytes;
        final int end;
        RewriteResult(byte[] bytes, int end) {
            this.bytes = bytes;
            this.end = end;
        }
    }

    private DffTextureReferenceAnalyzer() {}

    static Analysis read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("DFF temporal no disponible.");
        long size = file.length();
        if (size < 24 || size > MAX_FILE_BYTES) throw new IOException("DFF fuera del límite de 128 MiB.");
        return parse(Files.readAllBytes(file.toPath()));
    }

    static Analysis parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 24 || bytes.length > MAX_FILE_BYTES)
            throw new IOException("DFF vacío, truncado o demasiado grande.");
        int cursor = 0;
        while (cursor + 12 <= bytes.length) {
            Chunk top = readChunk(bytes, cursor, bytes.length, false);
            if (top.type == CLUMP) {
                LinkedHashSet<String> names = new LinkedHashSet<>();
                int[] count = new int[]{0};
                parseClump(bytes, top, names, count);
                return new Analysis(names, count[0]);
            }
            cursor = top.end;
        }
        throw new IOException("No se encontró un clump RenderWare (0x10) válido en el DFF.");
    }

    /** Rewrites diffuse and mask names and recalculates every affected RenderWare chunk size. */
    static byte[] rewrite(byte[] bytes, Map<String, String> renameMap) throws IOException {
        if (renameMap == null || renameMap.isEmpty()) return bytes;
        if (bytes == null || bytes.length < 24 || bytes.length > MAX_FILE_BYTES)
            throw new IOException("DFF vacío, truncado o demasiado grande para reparar.");
        int cursor = 0;
        ByteArrayOutputStream output = new ByteArrayOutputStream(bytes.length + 1024);
        while (cursor + 12 <= bytes.length) {
            Chunk top = readChunk(bytes, cursor, bytes.length, false);
            if (top.type == CLUMP) {
                byte[] clump = rewriteClump(bytes, top, renameMap);
                output.write(clump, 0, clump.length);
                output.write(bytes, top.end, bytes.length - top.end);
                return output.toByteArray();
            }
            output.write(bytes, cursor, top.end - cursor);
            cursor = top.end;
        }
        throw new IOException("No se encontró un clump RenderWare (0x10) válido para reparar.");
    }

    private static void parseClump(byte[] b, Chunk clump, Set<String> names, int[] count) throws IOException {
        int p = clump.payload;
        boolean first = true;
        int children = 0;
        while (p + 12 <= clump.end) {
            if (++children > MAX_CHILDREN) throw new IOException("El DFF contiene demasiados subchunks.");
            Chunk child = readChunk(b, p, clump.end, first);
            first = false;
            if (child.type == GEOMETRY_LIST) parseGeometryList(b, child, names, count);
            p = child.end;
        }
    }

    private static void parseGeometryList(byte[] b, Chunk list, Set<String> names, int[] count) throws IOException {
        Chunk struct = readChunk(b, list.payload, list.end, false);
        if (struct.type != STRUCT || struct.end - struct.payload < 4)
            throw new IOException("Geometry list sin STRUCT válido.");
        long geometryCount = u32(b, struct.payload);
        if (geometryCount > 10000) throw new IOException("El DFF declara demasiadas geometrías.");
        int p = struct.end;
        for (int i = 0; i < (int)geometryCount; i++) {
            Chunk geometry = readChunk(b, p, list.end, false);
            if (geometry.type != GEOMETRY) throw new IOException("Geometría RenderWare inesperada en el DFF.");
            parseGeometry(b, geometry, names, count);
            p = geometry.end;
        }
    }

    private static void parseGeometry(byte[] b, Chunk geometry, Set<String> names, int[] count) throws IOException {
        int p = geometry.payload;
        int children = 0;
        while (p + 12 <= geometry.end) {
            if (++children > MAX_CHILDREN) throw new IOException("Geometría con demasiados subchunks.");
            Chunk child = readChunk(b, p, geometry.end, false);
            if (child.type == MATERIAL_LIST) parseMaterialList(b, child, names, count);
            p = child.end;
        }
    }

    private static void parseMaterialList(byte[] b, Chunk list, Set<String> names, int[] count) throws IOException {
        Chunk struct = readChunk(b, list.payload, list.end, false);
        if (struct.type != STRUCT || struct.end - struct.payload < 4)
            throw new IOException("Material list sin STRUCT válido.");
        long materialCount = u32(b, struct.payload);
        if (materialCount > 10000) throw new IOException("El DFF declara demasiados materiales.");
        int p = struct.end;
        for (int i = 0; i < (int)materialCount; i++) {
            int[] next = new int[1];
            parseMaterial(b, p, list.end, names, count, next);
            p = next[0];
        }
    }

    /**
     * Material chunk sizes in some released GTA mods overstate their child data.
     * The material's actual end is determined from STRUCT, optional TEXTURE and EXTENSION children.
     */
    private static void parseMaterial(byte[] b, int start, int parentEnd,
            Set<String> names, int[] count, int[] next) throws IOException {
        Chunk header = readChunk(b, start, parentEnd, false);
        if (header.type != MATERIAL) throw new IOException("Se esperaba un chunk MATERIAL (0x07).");
        Chunk struct = readChunk(b, header.payload, parentEnd, false);
        if (struct.type != STRUCT) throw new IOException("Material sin STRUCT válido.");
        int p = struct.end;
        int children = 0;
        while (p + 12 <= parentEnd) {
            if (++children > 64) throw new IOException("Material con demasiados subchunks.");
            Chunk child = readChunk(b, p, parentEnd, false);
            if (child.type == TEXTURE) {
                parseTexture(b, child, names, count);
                p = child.end;
            } else if (child.type == EXTENSION) {
                p = child.end;
                break;
            } else {
                break;
            }
        }
        next[0] = p;
    }

    private static void parseTexture(byte[] b, Chunk texture, Set<String> names, int[] count) throws IOException {
        int p = texture.payload;
        while (p + 12 <= texture.end) {
            Chunk child = readChunk(b, p, texture.end, false);
            if (child.type == STRING) {
                String name = readString(b, child.payload, child.end);
                if (!name.isEmpty()) {
                    names.add(name);
                    count[0]++;
                }
            }
            p = child.end;
        }
    }

    private static byte[] rewriteClump(byte[] b, Chunk clump, Map<String, String> renameMap) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        int p = clump.payload;
        boolean first = true;
        int children = 0;
        while (p + 12 <= clump.end) {
            if (++children > MAX_CHILDREN) throw new IOException("El DFF contiene demasiados subchunks.");
            Chunk child = readChunk(b, p, clump.end, first);
            first = false;
            if (child.type == GEOMETRY_LIST) {
                byte[] rewritten = rewriteGeometryList(b, child, renameMap);
                payload.write(rewritten, 0, rewritten.length);
            } else if (child.repaired) {
                byte[] corrected = buildChunk(child.type, child.version,
                    slice(b, child.payload, child.end));
                payload.write(corrected, 0, corrected.length);
            } else {
                payload.write(b, child.start, child.end - child.start);
            }
            p = child.end;
        }
        if (p < clump.end) payload.write(b, p, clump.end - p);
        return buildChunk(CLUMP, clump.version, payload.toByteArray());
    }

    private static byte[] rewriteGeometryList(byte[] b, Chunk list, Map<String, String> renameMap) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        Chunk struct = readChunk(b, list.payload, list.end, false);
        if (struct.type != STRUCT || struct.end - struct.payload < 4)
            throw new IOException("Geometry list sin STRUCT válido al reparar el DFF.");
        payload.write(b, struct.start, struct.end - struct.start);
        long count = u32(b, struct.payload);
        if (count > 10000) throw new IOException("El DFF declara demasiadas geometrías.");
        int p = struct.end;
        for (int i = 0; i < (int)count; i++) {
            RewriteResult geometry = rewriteGeometry(b, p, list.end, renameMap);
            payload.write(geometry.bytes, 0, geometry.bytes.length);
            p = geometry.end;
        }
        if (p < list.end) payload.write(b, p, list.end - p);
        return buildChunk(GEOMETRY_LIST, list.version, payload.toByteArray());
    }

    private static RewriteResult rewriteGeometry(byte[] b, int start, int parentEnd,
            Map<String, String> renameMap) throws IOException {
        Chunk geometry = readChunk(b, start, parentEnd, false);
        if (geometry.type != GEOMETRY) throw new IOException("Geometría RenderWare inesperada al reparar el DFF.");
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        int p = geometry.payload;
        while (p + 12 <= geometry.end) {
            Chunk child = readChunk(b, p, geometry.end, false);
            if (child.type == MATERIAL_LIST) {
                byte[] rewritten = rewriteMaterialList(b, child, renameMap);
                payload.write(rewritten, 0, rewritten.length);
            } else {
                payload.write(b, child.start, child.end - child.start);
            }
            p = child.end;
        }
        if (p < geometry.end) payload.write(b, p, geometry.end - p);
        return new RewriteResult(buildChunk(GEOMETRY, geometry.version, payload.toByteArray()), geometry.end);
    }

    private static byte[] rewriteMaterialList(byte[] b, Chunk list, Map<String, String> renameMap) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        Chunk struct = readChunk(b, list.payload, list.end, false);
        if (struct.type != STRUCT || struct.end - struct.payload < 4)
            throw new IOException("Material list sin STRUCT válido al reparar el DFF.");
        payload.write(b, struct.start, struct.end - struct.start);
        long count = u32(b, struct.payload);
        if (count > 10000) throw new IOException("El DFF declara demasiados materiales.");
        int p = struct.end;
        for (int i = 0; i < (int)count; i++) {
            RewriteResult material = rewriteMaterial(b, p, list.end, renameMap);
            payload.write(material.bytes, 0, material.bytes.length);
            p = material.end;
        }
        if (p < list.end) payload.write(b, p, list.end - p);
        return buildChunk(MATERIAL_LIST, list.version, payload.toByteArray());
    }

    private static RewriteResult rewriteMaterial(byte[] b, int start, int parentEnd,
            Map<String, String> renameMap) throws IOException {
        Chunk material = readChunk(b, start, parentEnd, false);
        if (material.type != MATERIAL) throw new IOException("Se esperaba MATERIAL al reparar el DFF.");
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        Chunk struct = readChunk(b, material.payload, parentEnd, false);
        if (struct.type != STRUCT) throw new IOException("Material sin STRUCT al reparar el DFF.");
        payload.write(b, struct.start, struct.end - struct.start);
        int p = struct.end;
        while (p + 12 <= parentEnd) {
            Chunk child = readChunk(b, p, parentEnd, false);
            if (child.type == TEXTURE) {
                byte[] texture = rewriteTexture(b, child, renameMap);
                payload.write(texture, 0, texture.length);
                p = child.end;
            } else if (child.type == EXTENSION) {
                payload.write(b, child.start, child.end - child.start);
                p = child.end;
                break;
            } else {
                break;
            }
        }
        return new RewriteResult(buildChunk(MATERIAL, material.version, payload.toByteArray()), p);
    }

    private static byte[] rewriteTexture(byte[] b, Chunk texture, Map<String, String> renameMap) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        int p = texture.payload;
        while (p + 12 <= texture.end) {
            Chunk child = readChunk(b, p, texture.end, false);
            if (child.type == STRING) {
                String oldName = readString(b, child.payload, child.end);
                String replacement = renameMap.get(oldName.toLowerCase(Locale.ROOT));
                if (replacement != null && !replacement.equals(oldName)) {
                    byte[] value = (replacement + "\0").getBytes(StandardCharsets.ISO_8859_1);
                    byte[] rebuilt = buildChunk(STRING, child.version, value);
                    payload.write(rebuilt, 0, rebuilt.length);
                } else {
                    payload.write(b, child.start, child.end - child.start);
                }
            } else {
                payload.write(b, child.start, child.end - child.start);
            }
            p = child.end;
        }
        if (p < texture.end) payload.write(b, p, texture.end - p);
        return buildChunk(TEXTURE, texture.version, payload.toByteArray());
    }

    private static Chunk readChunk(byte[] b, int start, int limit, boolean repairClumpStruct) throws IOException {
        if (start < 0 || limit < start || start + 12 > limit)
            throw new IOException("Cabecera RenderWare truncada en offset " + start + ".");
        int type = (int)u32(b, start);
        long size = u32(b, start + 4);
        long version = u32(b, start + 8);
        long endLong = (long)start + 12L + size;
        boolean repaired = false;
        if (endLong > limit && repairClumpStruct && type == STRUCT && size == 0x0100000cL &&
                start + 24 <= limit && u32(b, start + 24) == FRAME_LIST) {
            size = 12;
            endLong = (long)start + 24L;
            repaired = true;
        }
        if (endLong > limit || endLong < start + 12L)
            throw new IOException("Chunk RenderWare 0x" + Integer.toHexString(type) +
                " fuera de rango en offset " + start + ".");
        return new Chunk(type, start, start + 12, (int)endLong, version, size, repaired);
    }

    private static String readString(byte[] b, int start, int end) {
        int stop = start;
        while (stop < end && b[stop] != 0) stop++;
        return new String(b, start, stop - start, StandardCharsets.ISO_8859_1).trim();
    }

    private static byte[] buildChunk(int type, long version, byte[] payload) throws IOException {
        if (payload.length > Integer.MAX_VALUE - 12)
            throw new IOException("Chunk RenderWare demasiado grande al reconstruir el DFF.");
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 12);
        writeU32(out, type);
        writeU32(out, payload.length);
        writeU32(out, version);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    private static byte[] slice(byte[] b, int start, int end) {
        byte[] out = new byte[end - start];
        System.arraycopy(b, start, out, 0, out.length);
        return out;
    }

    private static void writeU32(ByteArrayOutputStream out, long value) {
        out.write((int)value & 255);
        out.write((int)(value >>> 8) & 255);
        out.write((int)(value >>> 16) & 255);
        out.write((int)(value >>> 24) & 255);
    }

    private static long u32(byte[] b, int p) {
        return ((long)b[p] & 255L) | (((long)b[p + 1] & 255L) << 8) |
            (((long)b[p + 2] & 255L) << 16) | (((long)b[p + 3] & 255L) << 24);
    }
}
