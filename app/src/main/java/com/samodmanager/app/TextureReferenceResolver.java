package com.samodmanager.app;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

/**
 * Resolves each DFF texture reference against every TXD/PNG imported into the same
 * mobile TEXDB cache. A model is omitted, rather than installed white, only when
 * neither the modpack nor the original cache contains one of its required textures.
 */
final class TextureReferenceResolver {
    static final class Result {
        final Map<String, Map<String, String>> sourceRenames;
        final Map<String, Set<String>> requiredNames;
        final Set<String> skippedDffPaths;
        final Map<String, Set<String>> skippedDffReasons;
        final List<String> aliasNotes;
        final int dffFiles;
        final int matchedReferences;
        final int rewrittenDffs;
        final int referencesChecked;
        final int prefixAliases;

        Result(Map<String, Map<String, String>> renames, Map<String, Set<String>> required,
                Set<String> skipped, Map<String, Set<String>> skippedReasons, List<String> aliases,
                int dffs, int matched, int rewritten, int checked, int prefixes) {
            Map<String, Map<String, String>> renameCopy = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, String>> entry : renames.entrySet())
                renameCopy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            sourceRenames = Collections.unmodifiableMap(renameCopy);

            Map<String, Set<String>> requiredCopy = new LinkedHashMap<>();
            for (Map.Entry<String, Set<String>> entry : required.entrySet())
                requiredCopy.put(entry.getKey(), Collections.unmodifiableSet(new LinkedHashSet<>(entry.getValue())));
            requiredNames = Collections.unmodifiableMap(requiredCopy);

            skippedDffPaths = Collections.unmodifiableSet(new LinkedHashSet<>(skipped));
            Map<String, Set<String>> reasonCopy = new LinkedHashMap<>();
            for (Map.Entry<String, Set<String>> entry : skippedReasons.entrySet())
                reasonCopy.put(entry.getKey(), Collections.unmodifiableSet(new LinkedHashSet<>(entry.getValue())));
            skippedDffReasons = Collections.unmodifiableMap(reasonCopy);
            aliasNotes = Collections.unmodifiableList(new ArrayList<>(aliases));
            dffFiles = dffs;
            matchedReferences = matched;
            rewrittenDffs = rewritten;
            referencesChecked = checked;
            prefixAliases = prefixes;
        }

        Map<String, String> renameMapFor(String archivePath) {
            if (archivePath == null) return Collections.emptyMap();
            Map<String, String> map = sourceRenames.get(pathKey(archivePath));
            return map == null ? Collections.emptyMap() : map;
        }

        Set<String> requiredNamesFor(String cacheName) {
            if (cacheName == null) return Collections.emptySet();
            Set<String> names = requiredNames.get(cacheName.toLowerCase(Locale.ROOT));
            return names == null ? Collections.emptySet() : names;
        }

        boolean shouldSkipDff(String archivePath) {
            return archivePath != null && skippedDffPaths.contains(pathKey(archivePath));
        }

        String summary() {
            StringBuilder out = new StringBuilder("Auditoría de texturas DFF: ")
                .append(dffFiles).append(" modelos analizados · ")
                .append(referencesChecked).append(" referencias comprobadas · ")
                .append(matchedReferences).append(" referencias vinculadas a TXD/PNG · ")
                .append(rewrittenDffs).append(" DFF actualizados.");
            if (prefixAliases > 0) out.append("\nAlias únicos de nombre aplicados: ").append(prefixAliases).append(".");
            if (!aliasNotes.isEmpty()) {
                int limit = Math.min(8, aliasNotes.size());
                out.append("\nEjemplos de alias: ").append(String.join(" · ", aliasNotes.subList(0, limit)));
                if (aliasNotes.size() > limit) out.append(" · …");
            }
            if (!skippedDffReasons.isEmpty()) {
                out.append("\nDFF omitidos para evitar modelos blancos: ");
                List<String> descriptions = new ArrayList<>();
                for (Map.Entry<String, Set<String>> entry : skippedDffReasons.entrySet()) {
                    descriptions.add(leaf(entry.getKey()) + " [" + String.join(", ", entry.getValue()) + "]");
                }
                out.append(String.join(" · ", descriptions)).append(".");
            }
            out.append("\nLas referencias restantes se comprobaron contra la caché base del juego.");
            return out.toString();
        }
    }

    private static final class TextureCandidate {
        final ModPackInstaller.StagedItem item;
        final String textureName;
        TextureCandidate(ModPackInstaller.StagedItem item, String textureName) {
            this.item = item;
            this.textureName = textureName;
        }
    }

    private TextureReferenceResolver() {}

    static Result resolve(List<ModPackInstaller.StagedItem> staged,
            GameAssetSource assets, File stageRoot) throws IOException {
        Map<String, Set<String>> baseNames = new LinkedHashMap<>();
        if (staged != null && assets != null && stageRoot != null) {
            Set<String> caches = new LinkedHashSet<>();
            for (ModPackInstaller.StagedItem item : staged) {
                if (item == null || item.item == null || item.item.targetPath == null) continue;
                if (!item.item.targetPath.startsWith(ModPackInstallPlan.IMG_RESOURCE_PREFIX)) continue;
                String container = item.item.targetPath.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length());
                String cache = cacheFromImgContainer(container);
                if (!cache.isEmpty()) caches.add(cache);
            }
            for (String cache : caches)
                baseNames.put(cache, TexdbTxdImporter.readBaseTextureNamesFromAssets(assets, cache, stageRoot));
        }
        return resolve(staged, baseNames);
    }

    /** Testable core resolver; baseNames contains lower-case names from each original TEXDB manifest. */
    static Result resolve(List<ModPackInstaller.StagedItem> staged,
            Map<String, Set<String>> baseNames) throws IOException {
        if (staged == null || staged.isEmpty())
            return emptyResult();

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
                if (!cacheFromImgContainer(container).isEmpty()) dffs.add(item);
            }
        }

        Map<String, Map<String, List<TextureCandidate>>> candidateIndex = new LinkedHashMap<>();
        for (Map.Entry<String, List<ModPackInstaller.StagedItem>> group : textureSources.entrySet()) {
            Map<String, List<TextureCandidate>> byName = new LinkedHashMap<>();
            for (ModPackInstaller.StagedItem source : group.getValue()) {
                String lowerLeaf = leaf(source.item.archivePath).toLowerCase(Locale.ROOT);
                if (lowerLeaf.endsWith(".txd")) {
                    for (String name : RenderWareTxdDecoder.textureNames(source.stagedFile)) {
                        String key = name.toLowerCase(Locale.ROOT);
                        byName.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new TextureCandidate(source, name));
                    }
                } else if (lowerLeaf.endsWith(".png")) {
                    String name = stem(leaf(source.item.archivePath));
                    if (!name.isEmpty()) {
                        String key = name.toLowerCase(Locale.ROOT);
                        byName.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new TextureCandidate(source, name));
                    }
                }
            }
            for (List<TextureCandidate> candidates : byName.values())
                candidates.sort(Comparator.comparing(c -> pathKey(c.item.item.archivePath)));
            candidateIndex.put(group.getKey(), byName);
        }

        Map<String, Map<String, String>> sourceRenames = new LinkedHashMap<>();
        Map<String, Set<String>> required = new LinkedHashMap<>();
        Set<String> skippedPaths = new LinkedHashSet<>();
        Map<String, Set<String>> skippedReasons = new LinkedHashMap<>();
        List<String> aliasNotes = new ArrayList<>();
        Map<String, String> fingerprintCache = new HashMap<>();
        int analyzed = 0, matched = 0, rewritten = 0, checked = 0, prefixAliases = 0;

        int progressIndex=0;
        for (ModPackInstaller.StagedItem dff : dffs) {
            OperationProgress.report("Comprobando modelos DFF",progressIndex++,dffs.size());
            String container = dff.item.targetPath.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length());
            String cache = cacheFromImgContainer(container).toLowerCase(Locale.ROOT);
            if (cache.isEmpty()) continue;
            String model = stem(leaf(dff.item.archivePath));
            Map<String, List<TextureCandidate>> byName = candidateIndex.get(cache);
            if (byName == null) byName = Collections.emptyMap();

            ModPackInstaller.StagedItem pairedTxd = null;
            for (ModPackInstaller.StagedItem source : textureSources.getOrDefault(cache, Collections.emptyList())) {
                if (leaf(source.item.archivePath).toLowerCase(Locale.ROOT).endsWith(".txd") &&
                        stem(leaf(source.item.archivePath)).equalsIgnoreCase(model)) {
                    if (pairedTxd != null)
                        throw new IOException("Hay más de un TXD asociado al modelo " + model +
                            ". No se puede elegir una fuente segura.");
                    pairedTxd = source;
                }
            }

            DffTextureReferenceAnalyzer.Analysis analysis;
            try {
                analysis = DffTextureReferenceAnalyzer.read(dff.stagedFile);
            } catch (IOException e) {
                throw new IOException("No se pudo auditar " + leaf(dff.item.archivePath) +
                    ". Se cancela la preparación para no instalar un modelo con texturas sin verificar: " +
                    e.getMessage(), e);
            }
            analyzed++;
            Set<String> baseCacheNames = baseNames == null ? Collections.emptySet() :
                baseNames.getOrDefault(cache, Collections.emptySet());
            Map<String, String> localDffRenames = new LinkedHashMap<>();
            Map<String, Map<String, String>> localSourceRenames = new LinkedHashMap<>();
            Set<String> localRequired = new LinkedHashSet<>();
            Set<String> unresolved = new LinkedHashSet<>();
            List<String> localAliasNotes = new ArrayList<>();
            int localMatched = 0;
            int localPrefixAliases = 0;

            for (String reference : analysis.textureNames) {
                String key = reference.toLowerCase(Locale.ROOT);
                checked++;

                TextureCandidate chosen = chooseCandidate(byName.get(key), model, pairedTxd, fingerprintCache);
                boolean prefixMatch = false;
                if (chosen == null && baseCacheNames.contains(key)) {
                    localRequired.add(reference);
                    continue;
                }
                if (chosen == null) {
                    chosen = chooseUniquePrefixCandidate(byName, reference, model, pairedTxd, fingerprintCache);
                    prefixMatch = chosen != null;
                }
                if (chosen == null) {
                    unresolved.add(reference);
                    continue;
                }

                String alias = aliasName(cache, chosen.item.item.archivePath, chosen.textureName);
                String sourceKey = pathKey(chosen.item.item.archivePath);
                Map<String, String> sourceMap = localSourceRenames.computeIfAbsent(
                    sourceKey, ignored -> new LinkedHashMap<>());
                String previous = sourceMap.putIfAbsent(chosen.textureName.toLowerCase(Locale.ROOT), alias);
                if (previous != null && !previous.equals(alias))
                    throw new IOException("El mismo TXD/PNG se necesita con dos nombres distintos: " +
                        chosen.item.item.archivePath);
                String old = localDffRenames.putIfAbsent(key, alias);
                if (old != null && !old.equals(alias))
                    throw new IOException("El DFF " + model + " tiene referencias ambiguas para " + reference + ".");
                localRequired.add(alias);
                localMatched++;
                if (prefixMatch) {
                    localPrefixAliases++;
                    if (localAliasNotes.size() < 24)
                        localAliasNotes.add(reference + " → " + chosen.textureName);
                }
            }

            if (!unresolved.isEmpty()) {
                skippedPaths.add(pathKey(dff.item.archivePath));
                skippedReasons.put(dff.item.archivePath, unresolved);
                continue;
            }

            matched += localMatched;
            prefixAliases += localPrefixAliases;
            for (String note : localAliasNotes) {
                if (aliasNotes.size() >= 24) break;
                aliasNotes.add(note);
            }
            for (Map.Entry<String, Map<String, String>> sourceEntry : localSourceRenames.entrySet()) {
                Map<String, String> destination = sourceRenames.computeIfAbsent(
                    sourceEntry.getKey(), ignored -> new LinkedHashMap<>());
                for (Map.Entry<String, String> rename : sourceEntry.getValue().entrySet()) {
                    String previous = destination.putIfAbsent(rename.getKey(), rename.getValue());
                    if (previous != null && !previous.equals(rename.getValue()))
                        throw new IOException("Una textura compartida necesita alias incompatibles: " +
                            sourceEntry.getKey() + " / " + rename.getKey());
                }
            }
            required.computeIfAbsent(cache, ignored -> new LinkedHashSet<>()).addAll(localRequired);

            if (!localDffRenames.isEmpty()) {
                byte[] original = Files.readAllBytes(dff.stagedFile.toPath());
                byte[] patched = DffTextureReferenceAnalyzer.rewrite(original, localDffRenames);
                Files.write(dff.stagedFile.toPath(), patched);
                rewritten++;
            }
        }

        return new Result(sourceRenames, required, skippedPaths, skippedReasons, aliasNotes,
            analyzed, matched, rewritten, checked, prefixAliases);
    }

    private static Result emptyResult() {
        return new Result(Collections.emptyMap(), Collections.emptyMap(), Collections.emptySet(),
            Collections.emptyMap(), Collections.emptyList(), 0, 0, 0, 0, 0);
    }

    private static TextureCandidate chooseUniquePrefixCandidate(
            Map<String, List<TextureCandidate>> byName, String reference, String model,
            ModPackInstaller.StagedItem pairedTxd, Map<String, String> fingerprintCache) throws IOException {
        String normalizedReference = compactTextureName(reference);
        if (normalizedReference.length() < 7) return null;
        List<TextureCandidate> matches = new ArrayList<>();
        for (Map.Entry<String, List<TextureCandidate>> entry : byName.entrySet()) {
            String normalizedCandidate = compactTextureName(entry.getKey());
            if (normalizedCandidate.length() > normalizedReference.length() &&
                    normalizedCandidate.startsWith(normalizedReference))
                matches.addAll(entry.getValue());
        }
        if (matches.isEmpty()) return null;
        Set<String> candidateNames = new LinkedHashSet<>();
        for (TextureCandidate candidate : matches)
            candidateNames.add(candidate.textureName.toLowerCase(Locale.ROOT));
        if (candidateNames.size() != 1) return null;
        return chooseCandidate(matches, model, pairedTxd, fingerprintCache);
    }

    private static TextureCandidate chooseCandidate(List<TextureCandidate> candidates, String model,
            ModPackInstaller.StagedItem pairedTxd, Map<String, String> fingerprintCache) throws IOException {
        if (candidates == null || candidates.isEmpty()) return null;
        if (pairedTxd != null) {
            for (TextureCandidate candidate : candidates)
                if (candidate.item == pairedTxd) return candidate;
        }

        List<TextureCandidate> preferred = new ArrayList<>();
        for (TextureCandidate candidate : candidates) {
            if (sameModelFamily(candidate, model)) preferred.add(candidate);
        }
        List<TextureCandidate> pool = preferred.isEmpty() ? candidates : preferred;
        if (pool.size() == 1) return pool.get(0);

        String expected = null;
        for (TextureCandidate candidate : pool) {
            String fingerprint = textureFingerprint(candidate, fingerprintCache);
            if (expected == null) expected = fingerprint;
            else if (!expected.equals(fingerprint)) return null;
        }
        pool.sort(Comparator.comparing(c -> pathKey(c.item.item.archivePath)));
        return pool.get(0);
    }

    private static boolean sameModelFamily(TextureCandidate candidate, String model) {
        String lower = leaf(candidate.item.item.archivePath).toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txd"))
            return family(stem(lower)).equals(family(model));
        return belongsToModel(candidate.item.item.archivePath, model);
    }

    private static String textureFingerprint(TextureCandidate candidate,
            Map<String, String> cache) throws IOException {
        String key = pathKey(candidate.item.item.archivePath) + "|" +
            candidate.textureName.toLowerCase(Locale.ROOT);
        String cached = cache.get(key);
        if (cached != null) return cached;

        List<RenderWareTxdDecoder.Texture> textures;
        String lower = candidate.item.item.archivePath.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txd")) {
            textures = RenderWareTxdDecoder.read(candidate.item.stagedFile);
        } else if (lower.endsWith(".png")) {
            textures = Collections.singletonList(PngTextureDecoder.read(
                candidate.item.stagedFile, stem(leaf(candidate.item.item.archivePath))));
        } else {
            throw new IOException("Fuente de textura no compatible: " + candidate.item.item.archivePath);
        }

        for (RenderWareTxdDecoder.Texture texture : textures) {
            if (!texture.name.equalsIgnoreCase(candidate.textureName)) continue;
            CRC32 crc = new CRC32();
            updateInt(crc, texture.width);
            updateInt(crc, texture.height);
            for (int pixel : texture.argb) updateInt(crc, pixel);
            String fingerprint = Long.toHexString(crc.getValue());
            cache.put(key, fingerprint);
            return fingerprint;
        }
        throw new IOException("No se pudo decodificar la textura " + candidate.textureName +
            " desde " + candidate.item.item.archivePath + ".");
    }

    private static void updateInt(CRC32 crc, int value) {
        crc.update((value >>> 24) & 255);
        crc.update((value >>> 16) & 255);
        crc.update((value >>> 8) & 255);
        crc.update(value & 255);
    }

    private static String aliasName(String cache, String sourcePath, String textureName) {
        CRC32 crc = new CRC32();
        String seed = cache.toLowerCase(Locale.ROOT) + "|" + pathKey(sourcePath) + "|" +
            textureName.toLowerCase(Locale.ROOT);
        byte[] bytes = seed.getBytes(StandardCharsets.UTF_8);
        crc.update(bytes, 0, bytes.length);
        String hash = String.format(Locale.ROOT, "%08x", crc.getValue());
        String clean = textureName.replaceAll("[^A-Za-z0-9_]", "_");
        if (clean.isEmpty()) clean = "tex";
        if (clean.length() > 22) clean = clean.substring(0, 22);
        return "m" + hash + "_" + clean;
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

    private static String family(String model) {
        if (model == null) return "";
        return model.toLowerCase(Locale.ROOT).replaceFirst("[0-9]+$", "");
    }

    private static String compactTextureName(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String pathKey(String path) {
        return path == null ? "" : path.replace('\\', '/').toLowerCase(Locale.ROOT);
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
