package com.samodmanager.app;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class TextureReferenceResolverTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static File writeDff(File root, String fileName, String reference) throws Exception {
        byte[] original = DffTextureReferenceAnalyzerTest.fixture(false);
        Map<String, String> rename = new HashMap<>();
        rename.put("face_old", reference);
        File file = new File(root, fileName);
        Files.write(file.toPath(), DffTextureReferenceAnalyzer.rewrite(original, rename));
        return file;
    }

    static File writeTxd(File root, String fileName, String textureName) throws Exception {
        File file = new File(root, fileName);
        Files.write(file.toPath(), TexdbTxdImporterTest.txd(textureName));
        return file;
    }

    static ModPackInstaller.StagedItem dff(String path, File file) {
        ModPackInstallPlan.InstallItem item = new ModPackInstallPlan.InstallItem(
            path, ModPackInstallPlan.IMG_RESOURCE_PREFIX + "texdb/gta3.img",
            "main", "IMG_RESOURCE", file.length());
        return new ModPackInstaller.StagedItem(item, file);
    }

    static ModPackInstaller.StagedItem txd(String path, File file) {
        ModPackInstallPlan.InstallItem item = new ModPackInstallPlan.InstallItem(
            path, ModPackInstallPlan.TEXDB_IMPORT_PREFIX + "gta3",
            "main", "TEXDB_IMPORT", file.length());
        return new ModPackInstaller.StagedItem(item, file);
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
        File root = Files.createTempDirectory("texture-reference-resolver").toFile();
        try {
            File shared = writeTxd(root, "shared.txd", "shared_tex");
            File mom = writeTxd(root, "mom.txd", "mom_face_CA");
            File cop1 = writeTxd(root, "copgrl1.txd", "Mai_face_base");
            File cop2 = writeTxd(root, "copgrl2.txd", "Mai_face_base");

            File modelA = writeDff(root, "modelA.dff", "shared_tex");
            File modelB = writeDff(root, "modelB.dff", "MOM_FACE");
            File modelC = writeDff(root, "copgrl3.dff", "Mai_face_base");
            File modelBase = writeDff(root, "modelBase.dff", "base_texture");
            File modelMissing = writeDff(root, "vwfypro.dff", "FIO_FACE");

            List<ModPackInstaller.StagedItem> staged = new ArrayList<>();
            staged.add(dff("Skins/Replace In Gta3.img/modelA.dff", modelA));
            staged.add(dff("Skins/Replace In Gta3.img/modelB.dff", modelB));
            staged.add(dff("Skins/Replace In Gta3.img/copgrl3.dff", modelC));
            staged.add(dff("Skins/Replace In Gta3.img/modelBase.dff", modelBase));
            staged.add(dff("Skins/Replace In Gta3.img/vwfypro.dff", modelMissing));
            staged.add(txd("Skins/Import To Gta3.txt/shared.txd", shared));
            staged.add(txd("Skins/Import To Gta3.txt/mom.txd", mom));
            staged.add(txd("Skins/Import To Gta3.txt/copgrl1.txd", cop1));
            staged.add(txd("Skins/Import To Gta3.txt/copgrl2.txd", cop2));

            Map<String, Set<String>> base = new HashMap<>();
            base.put("gta3", Collections.singleton("base_texture"));
            TextureReferenceResolver.Result result = TextureReferenceResolver.resolve(staged, base);

            check(!result.shouldSkipDff("Skins/Replace In Gta3.img/modelA.dff"),
                "a DFF resolves an exact texture from a different TXD in the same TEXDB");
            check(!result.shouldSkipDff("Skins/Replace In Gta3.img/modelB.dff"),
                "a unique long texture-name prefix resolves a legacy DFF reference");
            check(!result.shouldSkipDff("Skins/Replace In Gta3.img/copgrl3.dff"),
                "same-family TXDs resolve a shared texture when their decoded pixels are identical");
            check(!result.shouldSkipDff("Skins/Replace In Gta3.img/modelBase.dff"),
                "a texture already present in the base cache is retained as a valid reference");
            check(result.shouldSkipDff("Skins/Replace In Gta3.img/vwfypro.dff"),
                "a model with a genuinely missing texture is marked to be omitted");

            Map<String, String> sharedRename = result.renameMapFor("Skins/Import To Gta3.txt/shared.txd");
            check(sharedRename.containsKey("shared_tex"),
                "a cross-TXD source is renamed in its actual source dictionary");
            Map<String, String> momRename = result.renameMapFor("Skins/Import To Gta3.txt/mom.txd");
            check(momRename.containsKey("mom_face_ca"),
                "prefix aliasing renames the actual source texture, not a nonexistent reference key");
            check(result.prefixAliases == 1, "one unique prefix alias is recorded");

            String sharedAlias = sharedRename.get("shared_tex");
            check(DffTextureReferenceAnalyzer.read(modelA).textureNames.contains(sharedAlias),
                "the DFF reference is rewritten to the same alias as its TXD source");
            String momAlias = momRename.get("mom_face_ca");
            check(DffTextureReferenceAnalyzer.read(modelB).textureNames.contains(momAlias),
                "the legacy MOM_FACE reference is rewritten to its actual source alias");

            Map<String, String> copRename = result.renameMapFor("Skins/Import To Gta3.txt/copgrl1.txd");
            check(copRename.containsKey("mai_face_base"),
                "a model can borrow a matching texture from a sibling model TXD");
            check(result.requiredNamesFor("gta3").contains("base_texture"),
                "base-cache references remain in the required-name validation set");
            check(!result.requiredNamesFor("gta3").contains("fio_face"),
                "a skipped DFF does not leave an impossible texture requirement behind");
            check(result.skippedDffReasons.get("Skins/Replace In Gta3.img/vwfypro.dff").contains("FIO_FACE"),
                "the skip report retains the exact missing texture name");

            System.out.println("Texture reference resolver checks passed");
        } finally {
            deleteTree(root);
        }
    }
}
