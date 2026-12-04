package com.samodmanager.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

/** Pairs DFFs with their TXD/PNG sources and isolates model-specific texture names in mobile TEXDB. */
final class TextureReferenceResolver {
    static final class Result {
        final Map<String, Map<String, String>> sourceRenames;
        final Map<String, Set<String>> requiredNames;
        final int dffFiles;
        final int matchedReferences;
        final int rewrittenDffs;
        final int referencesChecked;

        Result(Map<String, Map<String, String>> renames, Map<String, Set<String>> required,
                int dffs, int matched, int rewritten, int checked) {
            Map<String, Map<String, String>> renameCopy = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, String>> entry : renames.entrySet())
                renameCopy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            sourceRenames = Collections.unmodifiableMap(renameCopy);
            Map<String, Set<String>> requiredCopy = new LinkedHashMap<>();
            for (Map.Entry<String, Set<String>> entry : required.entrySet())
                requiredCopy.put(entry.getKey(), Collections.unmodifiableSet(new LinkedHashSet<>(entry.getValue())));
            requiredNames = Collections.unmodifiableMap(requiredCopy);
            dffFiles = dffs;
            matchedReferences = matched;
            rewrittenDffs = rewritten;
            referencesChecked = checked;
        }

        Map<String, String> renameMapFor(String archivePath) {
            if (archivePath == null) return Collections.emptyMap();
            Map<String, String> map = sourceRenames.get(archivePath.toLowerCase(Locale.ROOT));
            return map == null ? Collections.emptyMap() : map;
        }

        Set<String> requiredNamesFor(String cacheName) {
            if (cacheName == null) return Collections.emptySet();
            Set<String> names = requiredNames.get(cacheName.toLowerCase(Locale.ROOT));
            return names == null ? Collections.emptySet() : names;
        }

        String summary() {
            return "Auditoría de texturas DFF: " + dffFiles + " modelos analizados · " +
                referencesChecked + " referencias comprobadas · " + matchedReferences +
                " referencias vinculadas a TXD/PNG y aisladas por modelo · " +
                rewrittenDffs + " DFF actualizados. Las referencias restantes se validaron contra la caché base.";
        }
    }

    private TextureReferenceResolver() {}

    static Result resolve(List<ModPackInstaller.StagedItem> staged) throws IOException {
        if (staged == null || staged.isEmpty())
            return new Result(Collections.emptyMap(), Collections.emptyMap(), 0, 0, 0, 0);

        Map<String, List<ModPackInstaller.StagedItem>> textureSources = new LinkedHashMap<>();
        List<ModPackInstaller.StagedItem> dffs = new ArrayList<>();
        for (ModPackInstaller.StagedItem item : staged) {
            if (item == null || item.item == null || item.item.targetPath == null || item.stagedFile == null)
                continue;
            String target = item.item.targetPath;
            if (target.startsWith(ModPackInstallPlan.TEXDB_IMPORT_PREFIX)) {
                String cache = target.substring(ModPackInstallPlan.TEXDB_IMPORT_PREFIX.length()).toLowerCase(Locale.ROOT);
                textureSources.computeIfAbsent(cache, key -> new ArrayList<>()).add(item);
            } else if (target.startsWith(ModPackInstallPlan.IMG_RESOURCE_PREFIX) &&
                    leaf(item.item.archivePath).toLowerCase(Locale.ROOT).endsWith(".dff")) {
                String container = target.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length());
                String cache = cacheFromImgContainer(container);
                if (!cache.isEmpty()) dffs.add(item);
            }
        }

        Map<String, Map<String, String>> sourceRenames = new LinkedHashMap<>();
        Map<String, Set<String>> required = new LinkedHashMap<>();
        int analyzed = 0, matched = 0, rewritten = 0, checked = 0;

        for (ModPackInstaller.StagedItem dff : dffs) {
            String container = dff.item.targetPath.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length());
            String cache = cacheFromImgContainer(container);
            if (cache.isEmpty()) continue;
            String model = stem(leaf(dff.item.archivePath));
            List<ModPackInstaller.StagedItem> sources = textureSources.get(cache.toLowerCase(Locale.ROOT));
            if (sources == null) sources = Collections.emptyList();

            List<ModPackInstaller.StagedItem> pairedTxds = new ArrayList<>();
            List<ModPackInstaller.StagedItem> modelPngs = new ArrayList<>();
            for (ModPackInstaller.StagedItem source : sources) {
                String sourceLeaf = leaf(source.item.archivePath);
                String lowerLeaf = sourceLeaf.toLowerCase(Locale.ROOT);
                if (lowerLeaf.endsWith(".txd") && stem(sourceLeaf).equalsIgnoreCase(model)) {
                    pairedTxds.add(source);
                } else if (lowerLeaf.endsWith(".png") && belongsToModel(source.item.archivePath, model)) {
                    modelPngs.add(source);
                }
            }
            if (pairedTxds.size() > 1)
                throw new IOException("Hay más de un TXD asociado al modelo " + model + ". No se puede elegir una fuente segura.");

            Map<String, String> pairedNames = new HashMap<>();
            ModPackInstaller.StagedItem pairedTxd = pairedTxds.isEmpty() ? null : pairedTxds.get(0);
            if (pairedTxd != null) {
                for (String name : RenderWareTxdDecoder.textureNames(pairedTxd.stagedFile))
                    pairedNames.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
            }

            DffTextureReferenceAnalyzer.Analysis analysis;
            try {
                analysis = DffTextureReferenceAnalyzer.read(dff.stagedFile);
            } catch (IOException e) {
                throw new IOException("No se pudo auditar " + leaf(dff.item.archivePath) +
                    ". Se cancela la preparación para no instalar un modelo con texturas sin verificar: " + e.getMessage(), e);
            }
            analyzed++;
            Set<String> requiredForCache = required.computeIfAbsent(cache.toLowerCase(Locale.ROOT),
                key -> new LinkedHashSet<>());
            Map<String, String> dffRenames = new LinkedHashMap<>();

            for (String reference : analysis.textureNames) {
                String key = reference.toLowerCase(Locale.ROOT);
                checked++;
                ModPackInstaller.StagedItem source = null;
                if (pairedTxd != null && pairedNames.containsKey(key)) {
                    source = pairedTxd;
                } else {
                    for (ModPackInstaller.StagedItem png : modelPngs) {
                        if (stem(leaf(png.item.archivePath)).equalsIgnoreCase(reference)) {
                            if (source != null)
                                throw new IOException("Hay varias imágenes PNG llamadas " + reference +
                                    " para el modelo " + model + ". Renómbralas para eliminar la ambigüedad.");
                            source = png;
                        }
                    }
                }

                if (source == null) {
                    requiredForCache.add(reference);
                    continue;
                }

                String alias = aliasName(cache, model, source.item.archivePath, reference);
                Map<String, String> sourceMap = sourceRenames.computeIfAbsent(
                    source.item.archivePath.toLowerCase(Locale.ROOT), keyPath -> new LinkedHashMap<>());
                String previous = sourceMap.putIfAbsent(key, alias);
                if (previous != null && !previous.equals(alias))
                    throw new IOException("El mismo TXD/PNG se necesita con dos nombres distintos: " + source.item.archivePath);
                String old = dffRenames.putIfAbsent(key, alias);
                if (old != null && !old.equals(alias))
                    throw new IOException("El DFF " + model + " tiene referencias ambiguas para " + reference + ".");
                requiredForCache.add(alias);
                matched++;
            }

            if (!dffRenames.isEmpty()) {
                byte[] original = Files.readAllBytes(dff.stagedFile.toPath());
                byte[] patched = DffTextureReferenceAnalyzer.rewrite(original, dffRenames);
                Files.write(dff.stagedFile.toPath(), patched);
                rewritten++;
            }
        }

        return new Result(sourceRenames, required, analyzed, matched, rewritten, checked);
    }

    private static String cacheFromImgContainer(String container) {
        if (container == null) return "";
        String lower = container.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!lower.startsWith("texdb/") || !lower.endsWith(".img")) return "";
        String name = lower.substring("texdb/".length(), lower.length() - 4);
        return "gta3".equals(name) || "gta_int".equals(name) ||
            "player".equals(name) || "cutscene".equals(name) ? name : "";
    }

    private static boolean belongsToModel(String path, String model) {
        if (path == null || model == null || model.isEmpty()) return false;
        String[] parts = path.replace('\\', '/').split("/");
        for (int i = 0; i < parts.length - 1; i++)
            if (parts[i].equalsIgnoreCase(model)) return true;
        return false;
    }

    private static String aliasName(String cache, String model, String sourcePath, String textureName) {
        CRC32 crc = new CRC32();
        String seed = cache.toLowerCase(Locale.ROOT) + "|" + model.toLowerCase(Locale.ROOT) + "|" +
            sourcePath.toLowerCase(Locale.ROOT) + "|" + textureName.toLowerCase(Locale.ROOT);
        byte[] bytes = seed.getBytes(StandardCharsets.UTF_8);
        crc.update(bytes, 0, bytes.length);
        String hash = String.format(Locale.ROOT, "%08x", crc.getValue());
        String clean = textureName.replaceAll("[^A-Za-z0-9_]", "_");
        if (clean.isEmpty()) clean = "tex";
        if (clean.length() > 22) clean = clean.substring(0, 22);
        return "m" + hash + "_" + clean;
    }

    private static String leaf(String path) {
        if (path == null) return "";
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return slash < 0 ? normalized : normalized.substring(slash + 1);
    }

    private static String stem(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
