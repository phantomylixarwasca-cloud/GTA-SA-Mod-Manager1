package com.samodmanager.app;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipOutputStream;

public class TexdbPngImportTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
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
        File root = Files.createTempDirectory("texdb-png-import-test").toFile();
        try {
            File obbRoot = new File(root, "obb");
            check(obbRoot.mkdirs(), "OBB directory created");
            byte[] base = TexdbTxdImporterTest.baseListing("des_powerlines");
            try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(new File(obbRoot, "main.test.obb")))) {
                TexdbTxdImporterTest.zipEntry(zip, "assets/texdb/gta3.txt",
                    "\"des_powerlines\" width=1 height=1 png=00000000 img=00000000 streammode=1\n".getBytes(StandardCharsets.UTF_8));
                for (String variant : Arrays.asList("dxt", "etc", "pvr")) {
                    TexdbTxdImporterTest.zipEntry(zip, "assets/texdb/gta3." + variant + ".dat", base);
                    TexdbTxdImporterTest.zipEntry(zip, "assets/texdb/gta3." + variant + ".toc",
                        TexdbTxdImporterTest.toc(base.length, 0));
                    TexdbTxdImporterTest.zipEntry(zip, "assets/texdb/gta3." + variant + ".tmb",
                        TexdbTxdImporterTest.thumbnail("des_powerlines"));
                }
            }

            File png = new File(root, "new_png_texture.png");
            Files.write(png.toPath(), PngTextureDecoderTest.rgbaPng());
            File stage = new File(root, "stage-png");
            check(stage.mkdirs(), "PNG stage directory created");
            List<TexdbTxdImporter.Output> pngOutputs = TexdbTxdImporter.patchFromObb(
                obbRoot, "gta3",
                Collections.singletonList(new TexdbTxdImporter.Source("Import To Gta3/new_png_texture.png", png)),
                stage);
            File manifest = find(pngOutputs, "texdb/gta3.txt");
            File dat = find(pngOutputs, "texdb/gta3.dxt.dat");
            File toc = find(pngOutputs, "texdb/gta3.dxt.toc");
            check(manifest != null && dat != null && toc != null, "PNG import rebuilds TEXDB manifest and cache files");
            String text = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
            check(text.contains("\"new_png_texture\""), "PNG filename becomes the TEXDB texture name");

            File stageAlias = new File(root, "stage-alias");
            check(stageAlias.mkdirs(), "case-alias stage directory created");
            List<TexdbTxdImporter.Output> aliasOutputs = TexdbTxdImporter.patchFromObb(
                obbRoot, "gta3", Collections.emptyList(), stageAlias,
                Collections.singleton("DES_POWERLINES"));
            File aliasManifest = find(aliasOutputs, "texdb/gta3.txt");
            File aliasDat = find(aliasOutputs, "texdb/gta3.dxt.dat");
            File aliasToc = find(aliasOutputs, "texdb/gta3.dxt.toc");
            String aliasText = new String(Files.readAllBytes(aliasManifest.toPath()), StandardCharsets.UTF_8);
            check(aliasText.contains("\"des_powerlines\"") && aliasText.contains("\"DES_POWERLINES\""),
                "case-only DFF references receive a separate manifest alias without renaming the base entry");
            byte[] tocBytes = Files.readAllBytes(aliasToc.toPath());
            check(tocBytes.length == 12, "TOC size contains one offset per manifest entry plus length header");
            check(aliasDat.length() > base.length, "case alias copies the original texture record under its new hash");
            System.out.println("TEXDB PNG import and case-alias checks passed");
        } finally {
            deleteTree(root);
        }
    }
}
