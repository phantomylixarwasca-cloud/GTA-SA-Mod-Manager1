package com.samodmanager.app;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Converts RenderWare TXD dictionaries into GTA SA Mobile TEXDB cache entries.
 *
 * The game stores mobile textures in a shared .txt manifest plus per-GPU
 * .dat/.toc listings. TXD files are not runtime texture-cache files and must
 * never be inserted into gta3.img.
 *
 * Imported pixels are written as the TEXDB RGBA32 encoding (GL_UNSIGNED_BYTE)
 * with a complete mip chain. Existing cache records are preserved; replaced
 * names point to appended records, and new names receive new manifest slots.
 */
final class TexdbTxdImporter {
    static final class Source {
        final String archivePath;
        final File file;
        final Map<String, String> renameMap;
        Source(String archivePath, File file) {
            this(archivePath, file, Collections.emptyMap());
        }
        Source(String archivePath, File file, Map<String, String> renameMap) {
            this.archivePath = archivePath == null ? "" : archivePath;
            this.file = file;
            Map<String, String> copy = new LinkedHashMap<>();
            if (renameMap != null) for (Map.Entry<String, String> entry : renameMap.entrySet())
                if (entry.getKey() != null && entry.getValue() != null)
                    copy.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
            this.renameMap = Collections.unmodifiableMap(copy);
        }
    }

    static final class Output {
        final String targetPath;
        final File file;
        Output(String targetPath, File file) {
            this.targetPath = targetPath;
            this.file = file;
        }
    }

    private static final long MAX_CACHE_FILE_BYTES = 2147483647L;
    private static final int MAX_TEXTURE_DIMENSION = 2048;
    private static final int TEX_RGBA32 = 0x1401;
    private static final int MAX_TEXTURES = 100000;

    private TexdbTxdImporter() {}

    static List<Output> patchFromObb(File obbRoot, String cacheName,
            List<Source> sources, File stageRoot) throws IOException {
        return patchFromObb(obbRoot, cacheName, sources, stageRoot, Collections.emptySet());
    }

    static List<Output> patchFromObb(File obbRoot, String cacheName,
            List<Source> sources, File stageRoot, java.util.Set<String> requiredNames) throws IOException {
        if (sources == null) sources = Collections.emptyList();
        if (requiredNames == null) requiredNames = Collections.emptySet();
        if (obbRoot == null || !obbRoot.isDirectory())
            throw new IOException("No se encontró la carpeta OBB para leer la caché TEXDB.");
        if (!isSafeCacheName(cacheName)) throw new IOException("Nombre de caché TEXDB no autorizado: " + cacheName);
        if (sources.isEmpty() && requiredNames.isEmpty())
            throw new IOException("No hay TXD/PNG ni referencias DFF para validar en TEXDB.");

        File baseDir = new File(stageRoot, "texdb-base-" + cacheName);
        File outputDir = new File(stageRoot, "texdb-output-" + cacheName);
        if (!baseDir.mkdirs() && !baseDir.isDirectory()) throw new IOException("No se pudo crear la carpeta temporal TEXDB.");
        if (!outputDir.mkdirs() && !outputDir.isDirectory()) throw new IOException("No se pudo crear la salida temporal TEXDB.");

        File manifestFile = new File(baseDir, cacheName + ".txt");
        if (!manifestFile.isFile()) extractCacheFromObb(obbRoot, cacheName, baseDir);
        if (!manifestFile.isFile()) throw new IOException("El OBB no contiene " + cacheName + ".txt dentro de texdb.");

        List<String> originalLines = Files.readAllLines(manifestFile.toPath(), StandardCharsets.UTF_8);
        List<ManifestEntry> manifest = parseManifest(originalLines);
        if (manifest.isEmpty() || manifest.size() > MAX_TEXTURES)
            throw new IOException("El manifiesto TEXDB " + cacheName + " está vacío o supera el límite de entradas.");

        Map<String, Integer> nameIndex = new LinkedHashMap<>();
        for (int i = 0; i < manifest.size(); i++) {
            ManifestEntry entry = manifest.get(i);
            String key = entry.name;
            if (!entry.affiliate) nameIndex.putIfAbsent(key, i);
        }
        // TEXDB stores a 16-bit name hash but indexes payloads by manifest/TOC
        // position. Different names can legitimately share a hash (the shipped
        // game cache contains such pairs), so never reject an import on hash
        // collision. Keep each name's own manifest slot and TOC offset.

        List<VariantState> variants = loadVariants(baseDir, outputDir, cacheName, manifest);
        if (variants.isEmpty()) throw new IOException("No se encontró una pareja .dat/.toc válida para " + cacheName + ".");
        boolean hasDxt = false;
        for (VariantState variant : variants) if ("dxt".equalsIgnoreCase(variant.variant)) hasDxt = true;

        int importedTextures = 0;
        try {
            for (Source source : sources) {
                if (source == null || source.file == null || !source.file.isFile())
                    throw new IOException("TXD temporal no disponible: " + (source == null ? "" : source.archivePath));
                List<RenderWareTxdDecoder.Texture> textures = decodeSource(source);
                for (RenderWareTxdDecoder.Texture raw : textures) {
                    String overrideName = source.renameMap.get(raw.name.toLowerCase(Locale.ROOT));
                    PreparedTexture texture = prepareTexture(raw, overrideName);
                    String key = texture.name;
                    Integer existingIndex = nameIndex.get(key);
                    int index;
                    String canonicalName;
                    if (existingIndex == null) {
                        if (manifest.size() >= MAX_TEXTURES) throw new IOException("La caché TEXDB superaría " + MAX_TEXTURES + " entradas.");
                        canonicalName = texture.name;
                        index = manifest.size();
                        ManifestEntry added = new ManifestEntry(canonicalName, makeManifestLine(canonicalName, texture), -1, false);
                        manifest.add(added);
                        nameIndex.put(key, index);
                        for (VariantState variant : variants) variant.offsets.add(-1);
                    } else {
                        index = existingIndex;
                        canonicalName = texture.name;
                    }

                    byte[] listing = buildListing(canonicalName, texture);
                    // There is no arbitrary 1 GiB import budget. Capacity is governed
                    // by actual free storage and the signed 32-bit offsets in the
                    // mobile TEXDB TOC (maximum DAT size: 2 GiB per GPU variant).
                    for (VariantState variant : variants) {
                        long offset = variant.dat.length();
                        if (offset > Integer.MAX_VALUE || offset + listing.length > MAX_CACHE_FILE_BYTES)
                            throw new IOException("La caché " + cacheName + "." + variant.variant +
                                ".dat alcanzaría el límite del formato TEXDB: 2 GiB por variante.");
                    }
                    long dataBytes = multiplyBytes(listing.length, variants.size(),
                        "calcular el espacio para las variantes TEXDB");
                    ensureAvailableSpace(stageRoot, dataBytes, cacheName);
                    manifest.set(index, new ManifestEntry(canonicalName,
                        updateManifestLine(manifest.get(index).line, canonicalName, texture),
                        manifest.get(index).lineIndex, false));
                    for (VariantState variant : variants) {
                        long offset = variant.dat.length();
                        variant.dat.seek(offset);
                        variant.dat.write(listing);
                        variant.offsets.set(index, (int)offset);
                        if (variant.tmbRecords != null)
                            updateThumbnail(variant, canonicalName, texture, manifest, index);
                    }
                    importedTextures++;
                }
            }
            if (importedTextures == 0 && requiredNames.isEmpty())
                throw new IOException("Los TXD/PNG seleccionados no contienen texturas importables.");
            ensureRequiredTextures(requiredNames, manifest, variants, stageRoot, cacheName);
            if (!hasDxt) {
                // Keep the import usable on other devices, but make the limitation explicit.
                // A DXT cache is preferred by Adreno devices such as the user's S23 Ultra.
            }

            // Reserve space for the final manifest, TOCs and optional thumbnails.
            // Their sizes are known now; DAT payloads were checked incrementally above.
            ensureAvailableSpace(stageRoot,
                estimateMetadataBytes(originalLines, manifest, variants), cacheName);
            File outputManifest = new File(outputDir, cacheName + ".txt");
            writeManifest(outputManifest, originalLines, manifest);
            List<Output> outputs = new ArrayList<>();
            outputs.add(new Output("texdb/" + outputManifest.getName(), outputManifest));

            for (VariantState variant : variants) {
                variant.dat.getFD().sync();
                variant.dat.close();
                File outputToc = new File(outputDir, cacheName + "." + variant.variant + ".toc");
                writeToc(outputToc, variant.datFile.length(), variant.offsets);
                validateVariant(variant.datFile, outputToc, manifest);
                outputs.add(new Output("texdb/" + variant.datFile.getName(), variant.datFile));
                outputs.add(new Output("texdb/" + outputToc.getName(), outputToc));
                if (variant.tmbRecords != null) {
                    File outputTmb = new File(outputDir, cacheName + "." + variant.variant + ".tmb");
                    writeTmb(outputTmb, variant.tmbRecords);
                    outputs.add(new Output("texdb/" + outputTmb.getName(), outputTmb));
                }
            }
            return outputs;
        } catch (Exception failure) {
            for (VariantState variant : variants) {
                try { if (variant.dat != null && variant.dat.getChannel().isOpen()) variant.dat.close(); }
                catch (Exception ignored) {}
            }
            if (failure instanceof IOException) throw (IOException)failure;
            throw new IOException("Falló la conversión TXD a TEXDB: " + failure.getMessage(), failure);
        }
    }

    /**
     * Reads the original TEXDB manifest once so the DFF resolver can distinguish
     * a missing modpack texture from a texture already supplied by the game.
     * The extracted cache directory is reused by patchFromObb later in the same stage.
     */
    static java.util.Set<String> readBaseTextureNames(File obbRoot, String cacheName,
            File stageRoot) throws IOException {
        if (obbRoot == null || !obbRoot.isDirectory())
            throw new IOException("No se encontró la carpeta OBB para leer la caché TEXDB.");
        if (!isSafeCacheName(cacheName))
            throw new IOException("Nombre de caché TEXDB no autorizado: " + cacheName);
        if (stageRoot == null)
            throw new IOException("No está disponible la carpeta temporal para revisar TEXDB.");
        File baseDir = new File(stageRoot, "texdb-base-" + cacheName);
        if (!baseDir.mkdirs() && !baseDir.isDirectory())
            throw new IOException("No se pudo crear la carpeta temporal TEXDB.");
        File manifestFile = new File(baseDir, cacheName + ".txt");
        if (!manifestFile.isFile()) extractCacheFromObb(obbRoot, cacheName, baseDir);
        if (!manifestFile.isFile())
            throw new IOException("El OBB no contiene " + cacheName + ".txt dentro de texdb.");
        List<ManifestEntry> manifest = parseManifest(
            Files.readAllLines(manifestFile.toPath(), StandardCharsets.UTF_8));
        if (manifest.isEmpty() || manifest.size() > MAX_TEXTURES)
            throw new IOException("El manifiesto TEXDB " + cacheName + " está vacío o supera el límite de entradas.");
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (ManifestEntry entry : manifest)
            if (entry.name != null && !entry.name.trim().isEmpty())
                names.add(entry.name.toLowerCase(Locale.ROOT));
        return java.util.Collections.unmodifiableSet(names);
    }

    private static void extractCacheFromObb(File obbRoot, String cacheName, File destination) throws IOException {
        File[] obbs = obbRoot.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".obb"));
        if (obbs == null || obbs.length == 0) throw new IOException("No hay archivos OBB legibles.");
        Arrays.sort(obbs, Comparator.comparing(File::getName));
        ZipFile selected = null;
        Map<String, ZipEntry> selectedEntries = null;
        String txtName = cacheName + ".txt";
        for (File obb : obbs) {
            if (!obb.isFile() || !obb.canRead()) continue;
            try (ZipFile zip = new ZipFile(obb)) {
                Map<String, ZipEntry> matches = new LinkedHashMap<>();
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String path = entry.getName().replace('\\', '/');
                    String lower = path.toLowerCase(Locale.ROOT);
                    String leaf = path.substring(path.lastIndexOf('/') + 1);
                    String lowerLeaf = leaf.toLowerCase(Locale.ROOT);
                    boolean inTexdb = lower.contains("/texdb/") || lower.startsWith("texdb/");
                    if (!inTexdb) continue;
                    if (lowerLeaf.equals(txtName.toLowerCase(Locale.ROOT)) || isCacheSidecar(lowerLeaf, cacheName)) {
                        if (matches.put(lowerLeaf, entry) != null)
                            throw new IOException("El OBB contiene rutas duplicadas para " + leaf + ".");
                    }
                }
                if (matches.containsKey(txtName.toLowerCase(Locale.ROOT))) {
                    if (selectedEntries != null) throw new IOException("Más de un OBB contiene la caché " + cacheName + "; no se elegirá una base ambigua.");
                    selectedEntries = new LinkedHashMap<>(matches);
                    selected = new ZipFile(obb);
                }
            } catch (java.util.zip.ZipException ignored) {
                // Ignore non-ZIP OBB files.
            }
        }
        if (selected == null || selectedEntries == null) throw new IOException("No se encontró " + txtName + " dentro de los OBB.");
        try (ZipFile zip = selected) {
            for (Map.Entry<String, ZipEntry> item : selectedEntries.entrySet()) {
                ZipEntry entry = zip.getEntry(item.getValue().getName());
                if (entry == null) throw new IOException("Desapareció un archivo TEXDB del OBB: " + item.getValue().getName());
                File output = new File(destination, item.getKey());
                try (InputStream in = new BufferedInputStream(zip.getInputStream(entry));
                     java.io.OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
                    copyBounded(in, out, MAX_CACHE_FILE_BYTES);
                }
            }
        }
        if (!new File(destination, txtName).isFile()) throw new IOException("No se pudo extraer " + txtName + ".");
    }

    static void ensureAvailableSpace(File directory, long requiredBytes, String cacheName) throws IOException {
        if (directory == null || !directory.isDirectory())
            throw new IOException("No está disponible la carpeta temporal para preparar " + cacheName + ".");
        if (requiredBytes < 0)
            throw new IOException("El tamaño requerido para " + cacheName + " no es válido.");
        long availableBytes = directory.getUsableSpace();
        if (availableBytes < requiredBytes)
            throw new IOException("Espacio de almacenamiento insuficiente para preparar " + cacheName +
                ". Se necesitan " + formatBytes(requiredBytes) + " y quedan " +
                formatBytes(availableBytes) + ". Libera espacio y vuelve a intentarlo. GTA SA no se modificó.");
    }

    private static long multiplyBytes(long a, long b, String operation) throws IOException {
        if (a < 0 || b < 0 || (a != 0 && b > Long.MAX_VALUE / a))
            throw new IOException("El tamaño es demasiado grande al " + operation + ".");
        return a * b;
    }

    private static long addBytes(long a, long b) throws IOException {
        if (a < 0 || b < 0 || a > Long.MAX_VALUE - b)
            throw new IOException("El tamaño total de la caché TEXDB no es representable.");
        return a + b;
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1073741824L)
            return String.format(Locale.ROOT, "%.2f GiB", bytes / 1073741824.0);
        if (bytes >= 1048576L)
            return String.format(Locale.ROOT, "%.2f MiB", bytes / 1048576.0);
        if (bytes >= 1024L)
            return String.format(Locale.ROOT, "%.2f KiB", bytes / 1024.0);
        return bytes + " bytes";
    }

    private static long estimateMetadataBytes(List<String> originalLines,
            List<ManifestEntry> manifest, List<VariantState> variants) throws IOException {
        Map<Integer, String> replacements = new HashMap<>();
        long total = 0;
        for (ManifestEntry entry : manifest)
            if (entry.lineIndex >= 0) replacements.put(entry.lineIndex, entry.line);
        for (int i = 0; i < originalLines.size(); i++) {
            String line = replacements.containsKey(i) ? replacements.get(i) : originalLines.get(i);
            total = addBytes(total, line.getBytes(StandardCharsets.UTF_8).length + 1L);
        }
        for (ManifestEntry entry : manifest)
            if (entry.lineIndex < 0)
                total = addBytes(total, entry.line.getBytes(StandardCharsets.UTF_8).length + 1L);
        for (VariantState variant : variants) {
            total = addBytes(total, 4L + (long)variant.offsets.size() * 4L);
            if (variant.tmbRecords != null)
                for (byte[] record : variant.tmbRecords)
                    total = addBytes(total, record.length);
        }
        return total;
    }

    private static boolean isCacheSidecar(String leaf, String cacheName) {
        String prefix = cacheName.toLowerCase(Locale.ROOT) + ".";
        if (!leaf.startsWith(prefix)) return false;
        return leaf.endsWith(".dat") || leaf.endsWith(".toc") || leaf.endsWith(".tmb");
    }

    private static List<VariantState> loadVariants(File baseDir, File outputDir,
            String cacheName, List<ManifestEntry> manifest) throws IOException {
        File[] tocFiles = baseDir.listFiles((dir, name) ->
            name.toLowerCase(Locale.ROOT).startsWith(cacheName.toLowerCase(Locale.ROOT) + ".") &&
            name.toLowerCase(Locale.ROOT).endsWith(".toc"));
        if (tocFiles == null || tocFiles.length == 0) return Collections.emptyList();
        Arrays.sort(tocFiles, Comparator.comparing(File::getName));
        List<VariantState> variants = new ArrayList<>();
        for (File tocFile : tocFiles) {
            String name = tocFile.getName();
            String variant = name.substring(cacheName.length() + 1, name.length() - 4);
            if (variant.isEmpty()) continue;
            File datFile = new File(baseDir, cacheName + "." + variant + ".dat");
            if (!datFile.isFile()) throw new IOException("Falta " + datFile.getName() + " para la variante TEXDB " + variant + ".");
            if (datFile.length() > MAX_CACHE_FILE_BYTES) throw new IOException(datFile.getName() + " supera el límite de 2 GiB.");
            byte[] toc = Files.readAllBytes(tocFile.toPath());
            if (toc.length < 4 + manifest.size() * 4)
                throw new IOException("TOC demasiado corto en " + tocFile.getName() + ".");
            long statedLength = u32(toc, 0);
            if (statedLength != datFile.length())
                throw new IOException("El tamaño declarado por " + tocFile.getName() + " no coincide con " + datFile.getName() + ".");
            List<Integer> offsets = new ArrayList<>(manifest.size());
            try (RandomAccessFile input = new RandomAccessFile(datFile, "r")) {
                for (int i = 0; i < manifest.size(); i++) {
                    int offset = i32(toc, 4 + i * 4);
                    ManifestEntry entry = manifest.get(i);
                    if (offset < 0) {
                        offsets.add(-1);
                        continue;
                    }
                    if (offset > datFile.length() - 16)
                        throw new IOException("Offset fuera de rango en " + tocFile.getName() + " para " + entry.name + ".");
                    input.seek(offset);
                    byte[] header = new byte[16];
                    input.readFully(header);
                    int hash = u16(header, 0);
                    long compressedSize = u32(header, 8);
                    long end = (long)offset + compressedSize + 12L;
                    if (end > datFile.length() || end < offset + 16L)
                        throw new IOException("Registro fuera de rango en " + datFile.getName() + " para " + entry.name + ".");
                    if (hash != hashName(entry.name))
                        throw new IOException("Hash TEXDB no coincide para '" + entry.name + "' en " + tocFile.getName() + ".");
                    offsets.add(offset);
                }
            }
            File outputDat = new File(outputDir, datFile.getName());
            ensureAvailableSpace(outputDir, datFile.length(), cacheName);
            Files.copy(datFile.toPath(), outputDat.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            RandomAccessFile outputRandom = new RandomAccessFile(outputDat, "rw");
            VariantState state = new VariantState(variant, outputDat, outputRandom, offsets);
            File tmb = new File(baseDir, cacheName + "." + variant + ".tmb");
            if (tmb.isFile()) {
                List<byte[]> records = parseTmb(tmb);
                if (records != null) {
                    int nonAffiliates = 0;
                    for (ManifestEntry entry : manifest) if (!entry.affiliate) nonAffiliates++;
                    if (records.size() == nonAffiliates) {
                        state.tmbRecords = records;
                        state.tmbIndex = new HashMap<>();
                        int thumbIndex = 0;
                        boolean validThumbOrder = true;
                        for (ManifestEntry manifestEntry : manifest) {
                            if (manifestEntry.affiliate) continue;
                            if (thumbIndex >= records.size() ||
                                u16(records.get(thumbIndex), 0) != hashName(manifestEntry.name)) {
                                validThumbOrder = false;
                                break;
                            }
                            state.tmbIndex.put(manifestEntry.name, thumbIndex++);
                        }
                        if (!validThumbOrder) {
                            state.tmbRecords = null;
                            state.tmbIndex = null;
                        }
                    }
                }
            }
            variants.add(state);
        }
        return variants;
    }

    private static List<ManifestEntry> parseManifest(List<String> lines) {
        List<ManifestEntry> entries = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (!line.startsWith("\"")) continue;
            int end = line.indexOf('"', 1);
            if (end <= 1) continue;
            String name = line.substring(1, end);
            boolean affiliate = line.contains("affiliate=");
            entries.add(new ManifestEntry(name, line, i, affiliate));
        }
        return entries;
    }

    private static void writeManifest(File output, List<String> originalLines,
            List<ManifestEntry> manifest) throws IOException {
        Map<Integer, String> replacements = new HashMap<>();
        List<String> appended = new ArrayList<>();
        for (ManifestEntry entry : manifest) {
            if (entry.lineIndex >= 0) replacements.put(entry.lineIndex, entry.line);
            else appended.add(entry.line);
        }
        List<String> lines = new ArrayList<>(originalLines.size() + appended.size());
        for (int i = 0; i < originalLines.size(); i++)
            lines.add(replacements.containsKey(i) ? replacements.get(i) : originalLines.get(i));
        lines.addAll(appended);
        StringBuilder text = new StringBuilder();
        for (String line : lines) text.append(line).append('\n');
        Files.write(output.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String makeManifestLine(String name, PreparedTexture texture) {
        long crc = crc32(texture.levelZeroRgba);
        return "\"" + name + "\" width=" + texture.width + " height=" + texture.height +
            " png=" + hex8(crc) + " img=" + hex8(crc) +
            (texture.hasAlpha ? " alphamode=2" : "") + " streammode=1";
    }

    private static String updateManifestLine(String original, String name, PreparedTexture texture) {
        String line = original;
        long crc = crc32(texture.levelZeroRgba);
        line = setProperty(line, "width", Integer.toString(texture.width));
        line = setProperty(line, "height", Integer.toString(texture.height));
        line = setProperty(line, "png", hex8(crc));
        line = setProperty(line, "img", hex8(crc));
        line = removeProperty(line, "format");
        line = removeProperty(line, "affiliate");
        line = removeProperty(line, "alphamode");
        if (texture.hasAlpha) line = appendProperty(line, "alphamode=2");
        if (!hasProperty(line, "streammode")) line = appendProperty(line, "streammode=1");
        return "\"" + name + "\"" + line.substring(line.indexOf('"', 1) + 1);
    }

    private static String setProperty(String line, String key, String value) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("(?i)(\\b" + key + "=)\\S+");
        java.util.regex.Matcher matcher = pattern.matcher(line);
        if (matcher.find()) return matcher.replaceFirst(java.util.regex.Matcher.quoteReplacement(matcher.group(1) + value));
        return appendProperty(line, key + "=" + value);
    }

    private static String removeProperty(String line, String key) {
        return line.replaceAll("(?i)\\s+" + key + "=\\S+", "");
    }

    private static boolean hasProperty(String line, String key) {
        return java.util.regex.Pattern.compile("(?i)(?:^|\\s)" + key + "=").matcher(line).find();
    }

    private static String appendProperty(String line, String property) {
        return line.trim() + " " + property;
    }

    private static List<RenderWareTxdDecoder.Texture> decodeSource(Source source) throws IOException {
        String lower = source.archivePath.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".txd")) return RenderWareTxdDecoder.read(source.file);
        if (lower.endsWith(".png")) {
            String path = source.archivePath.replace('\\', '/');
            int slash = path.lastIndexOf('/');
            String leaf = slash < 0 ? path : path.substring(slash + 1);
            int dot = leaf.lastIndexOf('.');
            String name = dot > 0 ? leaf.substring(0, dot) : leaf;
            return Collections.singletonList(PngTextureDecoder.read(source.file, name));
        }
        throw new IOException("Formato de textura TEXDB no compatible: " + source.archivePath);
    }

    private static PreparedTexture prepareTexture(RenderWareTxdDecoder.Texture source) throws IOException {
        return prepareTexture(source, null);
    }

    private static void ensureRequiredTextures(java.util.Set<String> requiredNames,
            List<ManifestEntry> manifest, List<VariantState> variants,
            File stageRoot, String cacheName) throws IOException {
        if (requiredNames == null || requiredNames.isEmpty()) return;
        Map<String, Integer> exact = new LinkedHashMap<>();
        Map<String, List<Integer>> folded = new LinkedHashMap<>();
        for (int i = 0; i < manifest.size(); i++) {
            ManifestEntry entry = manifest.get(i);
            exact.putIfAbsent(entry.name, i);
            folded.computeIfAbsent(entry.name.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(i);
        }
        List<String> missing = new ArrayList<>();
        for (String required : requiredNames) {
            if (required == null || required.trim().isEmpty()) continue;
            Integer exactIndex = exact.get(required);
            if (exactIndex != null) {
                if (!manifest.get(exactIndex).affiliate && !hasRecordInEveryVariant(variants, exactIndex))
                    missing.add(required + " (registro incompleto en TEXDB)");
                continue;
            }
            List<Integer> candidates = folded.get(required.toLowerCase(Locale.ROOT));
            if (candidates == null || candidates.isEmpty()) {
                missing.add(required);
                continue;
            }
            if (candidates.size() != 1) {
                missing.add(required + " (varias coincidencias sin distinción de mayúsculas)");
                continue;
            }
            int sourceIndex = candidates.get(0);
            ManifestEntry sourceEntry = manifest.get(sourceIndex);
            if (sourceEntry.affiliate) {
                int newIndex = manifest.size();
                manifest.add(new ManifestEntry(required, renameManifestLine(sourceEntry.line, required), -1, true));
                exact.put(required, newIndex);
                folded.computeIfAbsent(required.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(newIndex);
                for (VariantState variant : variants) variant.offsets.add(-1);
                continue;
            }
            if (!hasRecordInEveryVariant(variants, sourceIndex)) {
                missing.add(required + " (la textura equivalente no está completa en todas las variantes GPU)");
                continue;
            }
            String line = renameManifestLine(sourceEntry.line, required);
            int newIndex = manifest.size();
            manifest.add(new ManifestEntry(required, line, -1, false));
            exact.put(required, newIndex);
            folded.computeIfAbsent(required.toLowerCase(Locale.ROOT), key -> new ArrayList<>()).add(newIndex);
            for (VariantState variant : variants) {
                int newOffset = appendAliasRecord(variant, sourceIndex, required, stageRoot, cacheName);
                variant.offsets.add(newOffset);
                if (variant.tmbRecords != null) {
                    Integer thumbIndex = variant.tmbIndex == null ? null : variant.tmbIndex.get(sourceEntry.name);
                    if (thumbIndex == null || thumbIndex < 0 || thumbIndex >= variant.tmbRecords.size())
                        throw new IOException("No se pudo duplicar la miniatura TEXDB para corregir el nombre " + required + ".");
                    byte[] copy = Arrays.copyOf(variant.tmbRecords.get(thumbIndex), variant.tmbRecords.get(thumbIndex).length);
                    int hash = hashName(required);
                    copy[0] = (byte)(hash & 255);
                    copy[1] = (byte)((hash >>> 8) & 255);
                    variant.tmbRecords.add(copy);
                    if (variant.tmbIndex != null) variant.tmbIndex.put(required, variant.tmbRecords.size() - 1);
                }
            }
        }
        if (!missing.isEmpty()) {
            int limit = Math.min(16, missing.size());
            List<String> sample = missing.subList(0, limit);
            throw new IOException("Hay " + missing.size() + " texturas requeridas por los DFF que no se pueden resolver en " +
                cacheName + " (ni en los TXD/PNG del modpack ni en la caché base): " +
                String.join(", ", sample) + (missing.size() > limit ? " …" : "") +
                ". Se cancela la instalación para evitar modelos blancos.");
        }
    }

    private static boolean hasRecordInEveryVariant(List<VariantState> variants, int index) {
        for (VariantState variant : variants)
            if (index < 0 || index >= variant.offsets.size() || variant.offsets.get(index) < 0) return false;
        return true;
    }

    private static String renameManifestLine(String original, String name) throws IOException {
        int end = original == null ? -1 : original.indexOf('"', 1);
        if (end <= 1) throw new IOException("No se pudo conservar la línea del manifiesto TEXDB al corregir " + name + ".");
        return "\"" + name + "\"" + original.substring(end + 1);
    }

    private static int appendAliasRecord(VariantState variant, int sourceIndex, String name,
            File stageRoot, String cacheName) throws IOException {
        int sourceOffset = variant.offsets.get(sourceIndex);
        if (sourceOffset < 0) throw new IOException("La textura base no tiene datos para crear el alias " + name + ".");
        variant.dat.seek(sourceOffset);
        byte[] header = new byte[16];
        variant.dat.readFully(header);
        long recordSize = u32(header, 8) + 12L;
        if (recordSize < 16L || recordSize > Integer.MAX_VALUE)
            throw new IOException("Registro TEXDB inválido al crear el alias " + name + ".");
        byte[] record = new byte[(int)recordSize];
        variant.dat.seek(sourceOffset);
        variant.dat.readFully(record);
        int hash = hashName(name);
        record[0] = (byte)(hash & 255);
        record[1] = (byte)((hash >>> 8) & 255);
        long offset = variant.dat.length();
        if (offset > Integer.MAX_VALUE || offset + record.length > MAX_CACHE_FILE_BYTES)
            throw new IOException("La caché " + cacheName + "." + variant.variant + ".dat alcanzaría el límite de 2 GiB al crear " + name + ".");
        ensureAvailableSpace(stageRoot, record.length, cacheName);
        variant.dat.seek(offset);
        variant.dat.write(record);
        return (int)offset;
    }

    private static PreparedTexture prepareTexture(RenderWareTxdDecoder.Texture source, String overrideName) throws IOException {
        String name = sanitizeName(overrideName == null || overrideName.isEmpty() ? source.name : overrideName);
        if (name.isEmpty()) throw new IOException("Una textura TXD tiene un nombre vacío.");
        int width = source.width, height = source.height;
        int[] pixels = source.argb;
        if (pixels.length != width * height) throw new IOException("Píxeles incompletos en " + name + ".");
        if (Math.max(width, height) > MAX_TEXTURE_DIMENSION) {
            double scale = (double)MAX_TEXTURE_DIMENSION / Math.max(width, height);
            int newWidth = Math.max(1, (int)Math.round(width * scale));
            int newHeight = Math.max(1, (int)Math.round(height * scale));
            pixels = resizeBox(pixels, width, height, newWidth, newHeight);
            width = newWidth;
            height = newHeight;
        }
        byte[] rgba = argbToRgba(pixels);
        boolean alpha = false;
        for (int pixel : pixels) if ((pixel >>> 24) != 255) { alpha = true; break; }
        return new PreparedTexture(name, width, height, pixels, rgba, alpha);
    }

    private static byte[] buildListing(String name, PreparedTexture texture) throws IOException {
        List<int[]> levels = new ArrayList<>();
        List<int[]> dims = new ArrayList<>();
        int[] pixels = texture.argb;
        int width = texture.width, height = texture.height;
        levels.add(pixels);
        dims.add(new int[]{width, height});
        while (width > 1 || height > 1) {
            int nextWidth = Math.max(1, width / 2);
            int nextHeight = Math.max(1, height / 2);
            pixels = resizeBox(pixels, width, height, nextWidth, nextHeight);
            width = nextWidth;
            height = nextHeight;
            levels.add(pixels);
            dims.add(new int[]{width, height});
        }
        long payloadSize = 0;
        for (int[] level : levels) payloadSize += (long)level.length * 4L;
        if (payloadSize > Integer.MAX_VALUE - 20L) throw new IOException("Mipmap demasiado grande para " + name + ".");
        ByteArrayOutputStream payload = new ByteArrayOutputStream((int)payloadSize);
        for (int[] level : levels) payload.write(argbToRgba(level));
        ByteArrayOutputStream listing = new ByteArrayOutputStream((int)payloadSize + 16);
        writeU16(listing, hashName(name));
        writeU16(listing, TEX_RGBA32);
        writeU16(listing, texture.width);
        writeU16(listing, texture.height | (levels.size() > 1 ? 0x8000 : 0));
        writeU32(listing, payloadSize + 4L);
        writeU32(listing, 0);
        payload.writeTo(listing);
        return listing.toByteArray();
    }

    private static byte[] buildThumbnail(String name, PreparedTexture texture) {
        long a = 0, r = 0, g = 0, b = 0;
        for (int pixel : texture.argb) {
            a += (pixel >>> 24) & 255;
            r += (pixel >>> 16) & 255;
            g += (pixel >>> 8) & 255;
            b += pixel & 255;
        }
        long count = Math.max(1, texture.argb.length);
        byte[] rgba = new byte[]{
            (byte)(r / count), (byte)(g / count), (byte)(b / count), (byte)(a / count)
        };
        ByteArrayOutputStream record = new ByteArrayOutputStream(20);
        writeU16(record, hashName(name));
        writeU16(record, TEX_RGBA32);
        writeU16(record, 1);
        writeU16(record, 1);
        writeU32(record, 8);
        writeU32(record, 0);
        record.write(rgba, 0, rgba.length);
        return record.toByteArray();
    }

    private static void updateThumbnail(VariantState variant, String name, PreparedTexture texture,
            List<ManifestEntry> manifest, int manifestIndex) {
        if (variant.tmbRecords == null || variant.tmbIndex == null) return;
        String key = name;
        byte[] record = buildThumbnail(name, texture);
        Integer existing = variant.tmbIndex.get(key);
        if (existing != null) {
            variant.tmbRecords.set(existing, record);
            return;
        }
        int insertAt = 0;
        for (int i = 0; i < manifestIndex; i++)
            if (!manifest.get(i).affiliate) insertAt++;
        variant.tmbRecords.add(insertAt, record);
        variant.tmbIndex.clear();
        int thumbIndex = 0;
        for (ManifestEntry entry : manifest) {
            if (!entry.affiliate)
                variant.tmbIndex.putIfAbsent(entry.name, thumbIndex++);
        }
    }

    private static List<byte[]> parseTmb(File file) {
        try {
            if (file.length() > 134217728L) return null;
            byte[] bytes = Files.readAllBytes(file.toPath());
            List<byte[]> records = new ArrayList<>();
            int offset = 0;
            while (offset < bytes.length) {
                if (offset + 16 > bytes.length) return null;
                long size = u32(bytes, offset + 8);
                long span = size + 12L;
                if (span < 16 || span > bytes.length - offset) return null;
                records.add(Arrays.copyOfRange(bytes, offset, (int)(offset + span)));
                offset += (int)span;
            }
            return records;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeTmb(File output, List<byte[]> records) throws IOException {
        try (java.io.OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
            for (byte[] record : records) out.write(record);
        }
    }

    private static void writeToc(File output, long datLength, List<Integer> offsets) throws IOException {
        if (datLength > MAX_CACHE_FILE_BYTES) throw new IOException("La caché DAT supera el límite de 2 GiB.");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4 + offsets.size() * 4);
        writeU32(bytes, datLength);
        for (Integer offset : offsets) writeU32(bytes, offset == null ? -1 : offset);
        Files.write(output.toPath(), bytes.toByteArray());
    }

    private static void validateVariant(File datFile, File tocFile,
            List<ManifestEntry> manifest) throws IOException {
        byte[] toc = Files.readAllBytes(tocFile.toPath());
        if (toc.length != 4 + manifest.size() * 4 || u32(toc, 0) != datFile.length())
            throw new IOException("La caché reconstruida no superó la validación TOC/DAT.");
        try (RandomAccessFile dat = new RandomAccessFile(datFile, "r")) {
            for (int i = 0; i < manifest.size(); i++) {
                int offset = i32(toc, 4 + i * 4);
                if (offset < 0) continue;
                if (offset > datFile.length() - 16) throw new IOException("Offset inválido tras reconstruir TEXDB.");
                dat.seek(offset);
                byte[] header = new byte[16];
                dat.readFully(header);
                if (u16(header, 0) != hashName(manifest.get(i).name))
                    throw new IOException("Hash inválido tras reconstruir TEXDB para " + manifest.get(i).name + ".");
                long end = (long)offset + u32(header, 8) + 12L;
                if (end > datFile.length()) throw new IOException("Registro truncado tras reconstruir TEXDB.");
            }
        }
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            out.append(c == '"' || Character.isISOControl(c) ? '_' : c);
        }
        String value = out.toString().trim();
        return value.length() > 128 ? value.substring(0, 128) : value;
    }

    private static boolean isSafeCacheName(String name) {
        return "gta3".equals(name) || "gta_int".equals(name) ||
            "player".equals(name) || "cutscene".equals(name);
    }

    private static int hashName(String name) {
        long hash = 0;
        byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
        for (byte value : bytes) {
            long b = value & 255L;
            hash = (hash + ((hash << 5) + b)) & 0xFFFFFFFFL;
        }
        hash = (hash + (hash >>> 5)) & 0xFFFFFFFFL;
        return (int)(hash & 0xFFFF);
    }

    private static long crc32(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return crc.getValue();
    }

    private static String hex8(long value) {
        return String.format(Locale.ROOT, "%08x", value & 0xFFFFFFFFL);
    }

    private static byte[] argbToRgba(int[] pixels) {
        byte[] out = new byte[pixels.length * 4];
        for (int i = 0, p = 0; i < pixels.length; i++, p += 4) {
            int color = pixels[i];
            out[p] = (byte)(color >>> 16);
            out[p + 1] = (byte)(color >>> 8);
            out[p + 2] = (byte)color;
            out[p + 3] = (byte)(color >>> 24);
        }
        return out;
    }

    private static int[] resizeBox(int[] src, int width, int height, int newWidth, int newHeight) {
        int[] out = new int[newWidth * newHeight];
        for (int y = 0; y < newHeight; y++) {
            int y0 = y * height / newHeight;
            int y1 = Math.max(y0 + 1, (y + 1) * height / newHeight);
            y1 = Math.min(height, y1);
            for (int x = 0; x < newWidth; x++) {
                int x0 = x * width / newWidth;
                int x1 = Math.max(x0 + 1, (x + 1) * width / newWidth);
                x1 = Math.min(width, x1);
                long a = 0, r = 0, g = 0, b = 0, n = 0;
                for (int sy = y0; sy < y1; sy++) {
                    for (int sx = x0; sx < x1; sx++) {
                        int c = src[sy * width + sx];
                        a += (c >>> 24) & 255;
                        r += (c >>> 16) & 255;
                        g += (c >>> 8) & 255;
                        b += c & 255;
                        n++;
                    }
                }
                out[y * newWidth + x] = ((int)(a / n) << 24) |
                    ((int)(r / n) << 16) | ((int)(g / n) << 8) | (int)(b / n);
            }
        }
        return out;
    }

    private static void copyBounded(InputStream in, java.io.OutputStream out, long max) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (total > max - n) throw new IOException("Archivo TEXDB del OBB supera el tamaño permitido.");
            out.write(buffer, 0, n);
            total += n;
        }
    }

    private static void writeU16(ByteArrayOutputStream out, int value) {
        out.write(value & 255);
        out.write((value >>> 8) & 255);
    }

    private static void writeU32(ByteArrayOutputStream out, long value) {
        out.write((int)value & 255);
        out.write((int)(value >>> 8) & 255);
        out.write((int)(value >>> 16) & 255);
        out.write((int)(value >>> 24) & 255);
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8);
    }

    private static int i32(byte[] b, int p) {
        return (b[p] & 255) | ((b[p + 1] & 255) << 8) |
            ((b[p + 2] & 255) << 16) | (b[p + 3] << 24);
    }

    private static long u32(byte[] b, int p) {
        return ((long)b[p] & 255L) | (((long)b[p + 1] & 255L) << 8) |
            (((long)b[p + 2] & 255L) << 16) | (((long)b[p + 3] & 255L) << 24);
    }

    private static final class ManifestEntry {
        final String name;
        final String line;
        final int lineIndex;
        final boolean affiliate;
        ManifestEntry(String name, String line, int lineIndex, boolean affiliate) {
            this.name = name;
            this.line = line;
            this.lineIndex = lineIndex;
            this.affiliate = affiliate;
        }
    }

    private static final class PreparedTexture {
        final String name;
        final int width, height;
        final int[] argb;
        final byte[] levelZeroRgba;
        final boolean hasAlpha;
        PreparedTexture(String name, int width, int height, int[] argb, byte[] rgba, boolean hasAlpha) {
            this.name = name;
            this.width = width;
            this.height = height;
            this.argb = argb;
            this.levelZeroRgba = rgba;
            this.hasAlpha = hasAlpha;
        }
    }

    private static final class VariantState {
        final String variant;
        final File datFile;
        final RandomAccessFile dat;
        final List<Integer> offsets;
        List<byte[]> tmbRecords;
        Map<String, Integer> tmbIndex;
        VariantState(String variant, File datFile, RandomAccessFile dat, List<Integer> offsets) {
            this.variant = variant;
            this.datFile = datFile;
            this.dat = dat;
            this.offsets = offsets;
        }
    }
}
