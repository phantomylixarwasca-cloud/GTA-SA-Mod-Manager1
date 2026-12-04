package com.samodmanager.app;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class DffTextureReferenceAnalyzerTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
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

    static byte[] concat(byte[]... parts) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part);
        return out.toByteArray();
    }

    static byte[] string(String value) throws Exception {
        byte[] text = (value + "\0").getBytes(StandardCharsets.ISO_8859_1);
        return chunk(2, text);
    }

    static byte[] fixture(boolean corruptClumpStructSize) throws Exception {
        byte[] texture = chunk(6, concat(
            chunk(1, new byte[]{0, 0, 0, 0}),
            string("face_old"),
            string(""),
            chunk(3, new byte[0])
        ));
        byte[] material = chunk(7, concat(
            chunk(1, new byte[28]),
            texture,
            chunk(3, new byte[0])
        ));
        byte[] materialListStruct = chunk(1, new byte[]{1, 0, 0, 0, 0, 0, 0, 0});
        byte[] materialList = chunk(8, concat(materialListStruct, material));
        byte[] geometry = chunk(0x0F, concat(chunk(1, new byte[16]), materialList));
        byte[] geometryList = chunk(0x1A, concat(
            chunk(1, new byte[]{1, 0, 0, 0}),
            geometry
        ));
        byte[] frameList = chunk(0x0E, chunk(1, new byte[4]));
        byte[] clumpStruct = chunk(1, new byte[12]);
        if (corruptClumpStructSize) {
            clumpStruct[4] = 12;
            clumpStruct[5] = 0;
            clumpStruct[6] = 0;
            clumpStruct[7] = 1;
        }
        return chunk(0x10, concat(clumpStruct, frameList, geometryList));
    }

    public static void main(String[] args) throws Exception {
        byte[] original = fixture(false);
        DffTextureReferenceAnalyzer.Analysis analysis = DffTextureReferenceAnalyzer.parse(original);
        check(analysis.textureNames.size() == 1 && analysis.textureNames.contains("face_old"),
            "DFF material texture names are extracted");

        Map<String, String> rename = new HashMap<>();
        rename.put("face_old", "m12345678_face_old");
        byte[] rewritten = DffTextureReferenceAnalyzer.rewrite(original, rename);
        DffTextureReferenceAnalyzer.Analysis after = DffTextureReferenceAnalyzer.parse(rewritten);
        check(after.textureNames.size() == 1 && after.textureNames.contains("m12345678_face_old"),
            "texture references can be renamed and the rebuilt DFF remains parseable");
        check(rewritten.length > original.length, "chunk sizes expand when replacement names are longer");

        byte[] corruptedHeader = fixture(true);
        DffTextureReferenceAnalyzer.Analysis repairedAnalysis = DffTextureReferenceAnalyzer.parse(corruptedHeader);
        check(repairedAnalysis.textureNames.contains("face_old"),
            "known GTA mod clump-STRUCT size corruption is recoverable");
        byte[] repaired = DffTextureReferenceAnalyzer.rewrite(corruptedHeader, rename);
        check((repaired[16] & 255) == 12 && repaired[17] == 0 && repaired[18] == 0 && repaired[19] == 0,
            "rewriting repairs the malformed clump STRUCT size");
        check(DffTextureReferenceAnalyzer.parse(repaired).textureNames.contains("m12345678_face_old"),
            "repaired clump remains valid after texture rename");

        check(DffTextureReferenceAnalyzer.rewrite(original, Collections.emptyMap()) == original,
            "empty rename map leaves the original byte array untouched");
        System.out.println("DFF texture reference analyzer checks passed");
    }
}
