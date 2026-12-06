package com.samodmanager.app;

import com.github.junrar.Archive;
import com.github.junrar.rarfile.BaseBlock;
import com.github.junrar.rarfile.FileHeader;
import com.github.junrar.rarfile.rar5.Rar5MainHeader;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Bounded staging, backup, install and rollback for the supported CLEO file-swap subset. */
final class ModPackInstaller {
    interface StreamSource { InputStream open() throws IOException; }

    static final class StagedItem {
        final ModPackInstallPlan.InstallItem item;
        final File stagedFile;
        StagedItem(ModPackInstallPlan.InstallItem item,File stagedFile){this.item=item;this.stagedFile=stagedFile;}
    }
    static final class Prepared {
        final ModPackInstallPlan.Result plan;
        final File stageDirectory;
        final List<StagedItem> staged;
        final String textureAuditSummary;
        Prepared(ModPackInstallPlan.Result plan,File stageDirectory,List<StagedItem> staged,String textureAuditSummary){
            this.plan=plan;this.stageDirectory=stageDirectory;
            this.staged=Collections.unmodifiableList(new ArrayList<>(staged));
            this.textureAuditSummary=textureAuditSummary==null?"":textureAuditSummary;
        }
        void cleanup(){deleteTree(stageDirectory.toPath());}
    }
    static final class InstalledFile {
        final String targetRelative,backupRelative,sha256;
        final long size;
        InstalledFile(String targetRelative,String backupRelative,String sha256,long size){
            this.targetRelative=targetRelative;this.backupRelative=backupRelative;this.sha256=sha256;this.size=size;
        }
    }
    static final class InstallResult {
        final Path targetRoot;
        final File backupDirectory;
        final List<InstalledFile> files;
        final int backupCount;
        InstallResult(Path root,File backup,List<InstalledFile> files,int backups){
            targetRoot=root;backupDirectory=backup;
            this.files=Collections.unmodifiableList(new ArrayList<>(files));backupCount=backups;
        }
    }
    static final class RollbackResult {
        final int restored,removed;
        final List<String> conflicts;
        RollbackResult(int restored,int removed,List<String> conflicts){
            this.restored=restored;this.removed=removed;
            this.conflicts=Collections.unmodifiableList(new ArrayList<>(conflicts));
        }
    }

    private static final int MAX_ENTRIES=10000;
    private static final long MAX_ENTRY_BYTES=134217728L;
    private static final long MAX_TOTAL_BYTES=536870912L;
    private ModPackInstaller(){}

    static Prepared prepareZip(StreamSource source,File cacheRoot,Set<String> selectedModules)throws Exception{
        return prepareZip(source,cacheRoot,selectedModules,Collections.emptySet(),null);
    }

    static Prepared prepareZip(StreamSource source,File cacheRoot,Set<String> selectedModules,
            Set<String> obbInventory,GameAssetSource assets)throws Exception{
        return prepareZip(source,cacheRoot,selectedModules,obbInventory,assets,false);
    }
    static Prepared prepareZip(StreamSource source,File cacheRoot,Set<String> selectedModules,
            Set<String> obbInventory,GameAssetSource assets,boolean loose)throws Exception{
        File stage=createStageDirectory(cacheRoot);
        boolean success=false;
        try{
            OperationProgress.report("Analizando ZIP",0,0);
            List<ModPackInstallPlan.ArchiveEntry> entries=scanZip(source);
            ModPackInstallPlan.Result plan=ModPackInstallPlan.build(entries,selectedModules,obbInventory);
            OperationProgress.report("Extrayendo archivos ZIP",0,0);
            List<StagedItem> staged=extractZip(source,plan,stage);
            if(loose){
                List<StagedItem> candidates=LooseModPreparer.candidates(staged,obbInventory);
                Map<String,Set<String>> baseNames=new LinkedHashMap<>();
                for(String cache:new String[]{"gta3","gta_int"}){
                    boolean present=false;
                    for(StagedItem item:candidates)if(item.item.targetPath.equals(ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/"+cache+".img")){present=true;break;}
                    if(present)baseNames.put(cache,TexdbTxdImporter.readManifestOnly(assets,cache));
                }
                TextureReferenceResolver.Result audit=TextureReferenceResolver.resolve(candidates,baseNames);
                List<StagedItem> individual=LooseModPreparer.build(candidates,audit,stage,obbInventory);
                validateStaged(individual);
                long bytes=0;int models=0,pngs=0;
                for(StagedItem item:individual){bytes=Math.addExact(bytes,item.item.size);if(item.item.targetPath.endsWith(".dff"))models++;else pngs++;}
                success=true;
                return new Prepared(plan,stage,individual,audit.summary()+
                    "\nModo ligero: "+models+" DFF existentes y "+pngs+" PNG de referencias verificadas. Total: "+bytes+" bytes."+
                    "\nSin reconstruir IMG/TEXDB. No se incluyen CLEO, animaciones, ropa de player, modelos nuevos ni texturas sin referencias verificadas.");
            }
            OperationProgress.report("Comprobando referencias de texturas",0,0);
            TextureReferenceResolver.Result textureResolution=TextureReferenceResolver.resolve(staged,assets,stage);
            staged=omitDffsWithUnresolvedTextures(staged,textureResolution);
            OperationProgress.report("Reconstruyendo modelos IMG",0,0);
            staged=patchImgResources(staged,stage,assets);
            OperationProgress.report("Convirtiendo texturas TEXDB",0,0);
            staged=patchTexdbResources(staged,stage,assets,textureResolution);
            OperationProgress.report("Validando archivos preparados",0,0);
            validateStaged(staged);
            success=true;
            return new Prepared(plan,stage,staged,textureResolution.summary());
        }finally{
            if(!success)deleteTree(stage.toPath());
        }
    }

    static Prepared prepareRar(File rarFile,File cacheRoot,Set<String> selectedModules)throws Exception{
        return prepareRar(rarFile,cacheRoot,selectedModules,Collections.emptySet(),null);
    }

    static Prepared prepareRar(File rarFile,File cacheRoot,Set<String> selectedModules,
            Set<String> obbInventory,GameAssetSource assets)throws Exception{
        return prepareRar(rarFile,cacheRoot,selectedModules,obbInventory,assets,false);
    }
    static Prepared prepareRar(File rarFile,File cacheRoot,Set<String> selectedModules,
            Set<String> obbInventory,GameAssetSource assets,boolean loose)throws Exception{
        if(rarFile==null||!rarFile.isFile())throw new IOException("Archivo RAR temporal no disponible.");
        File stage=createStageDirectory(cacheRoot);
        boolean success=false;
        try(Archive archive=new Archive(rarFile)){
            if(archive.hasBrokenHeaders())throw new IOException("El RAR contiene cabeceras dañadas.");
            if(archive.isPasswordProtected())throw new IOException("RAR protegido con contraseña no compatible.");
            if(archive.getMainHeader()!=null&&archive.getMainHeader().isMultiVolume())
                throw new IOException("RAR multipartes no compatible.");
            for(BaseBlock block:archive.getHeaders())
                if(block instanceof Rar5MainHeader&&((Rar5MainHeader)block).isVolume())
                    throw new IOException("RAR5 multipartes no compatible.");

            List<FileHeader> headers=archive.getFileHeaders();
            if(headers.isEmpty()||headers.size()>MAX_ENTRIES)
                throw new IOException("Cantidad de entradas RAR no válida (máximo 10.000).");
            List<ModPackInstallPlan.ArchiveEntry> entries=new ArrayList<>();
            Map<String,FileHeader> byPath=new HashMap<>();
            long declaredTotal=0;
            for(FileHeader header:headers){
                if(header.isDirectory())continue;
                if(header.isSplitBefore()||header.isSplitAfter())throw new IOException("RAR multipartes no compatible.");
                if(header.isEncrypted())throw new IOException("El RAR contiene archivos cifrados.");
                if(header.isUnpSizeUnknown())throw new IOException("El RAR contiene tamaños desconocidos.");
                String path=ModClassifier.normalize(header.getFileName()==null?"":header.getFileName());
                long size=header.getFullUnpackSize();
                if(size<0||size>MAX_ENTRY_BYTES)throw new IOException("Una entrada RAR supera 128 MiB: "+path);
                if(declaredTotal>MAX_TOTAL_BYTES-size)throw new IOException("El RAR supera 512 MiB descomprimidos.");
                declaredTotal+=size;
                entries.add(new ModPackInstallPlan.ArchiveEntry(path,size));
                if(!ModClassifier.unsafe(path)){
                    String key=path.toLowerCase(Locale.ROOT);
                    if(byPath.put(key,header)!=null)throw new IOException("El RAR contiene rutas duplicadas: "+path);
                }
            }
            ModPackInstallPlan.Result plan=ModPackInstallPlan.build(entries,selectedModules,obbInventory);
            List<StagedItem> staged=new ArrayList<>();
            int index=0;
            long actualTotal=0;
            for(ModPackInstallPlan.InstallItem item:plan.files){
                OperationProgress.report("Extrayendo RAR · archivos",index,plan.files.size());
                FileHeader header=byPath.get(item.archivePath.toLowerCase(Locale.ROOT));
                if(header==null)throw new IOException("No se encontró una entrada RAR del plan: "+item.archivePath);
                File destination=new File(stage,String.format(Locale.ROOT,"%05d.bin",index++));
                long copied;
                try(OutputStream raw=new BufferedOutputStream(new FileOutputStream(destination))){
                    CountingBoundedOutputStream out=new CountingBoundedOutputStream(raw,MAX_ENTRY_BYTES);
                    archive.extractFile(header,out);
                    out.flush();copied=out.count;
                }
                if(copied!=item.size)throw new IOException("Tamaño extraído distinto al declarado: "+item.archivePath);
                actualTotal+=copied;
                if(actualTotal>MAX_TOTAL_BYTES)throw new IOException("El RAR supera 512 MiB extraídos.");
                staged.add(new StagedItem(item,destination));
            }
            if(loose){
                List<StagedItem> candidates=LooseModPreparer.candidates(staged,obbInventory);
                Map<String,Set<String>> baseNames=new LinkedHashMap<>();
                for(String cache:new String[]{"gta3","gta_int"}){
                    boolean present=false;
                    for(StagedItem item:candidates)if(item.item.targetPath.equals(ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/"+cache+".img")){present=true;break;}
                    if(present)baseNames.put(cache,TexdbTxdImporter.readManifestOnly(assets,cache));
                }
                TextureReferenceResolver.Result audit=TextureReferenceResolver.resolve(candidates,baseNames);
                List<StagedItem> individual=LooseModPreparer.build(candidates,audit,stage,obbInventory);
                validateStaged(individual);
                long bytes=0;int models=0,pngs=0;
                for(StagedItem item:individual){bytes=Math.addExact(bytes,item.item.size);if(item.item.targetPath.endsWith(".dff"))models++;else pngs++;}
                success=true;
                return new Prepared(plan,stage,individual,audit.summary()+
                    "\nModo ligero: "+models+" DFF existentes y "+pngs+" PNG de referencias verificadas. Total: "+bytes+" bytes."+
                    "\nSin reconstruir IMG/TEXDB. No se incluyen CLEO, animaciones, ropa de player, modelos nuevos ni texturas sin referencias verificadas.");
            }
            OperationProgress.report("Comprobando referencias de texturas",0,0);
            TextureReferenceResolver.Result textureResolution=TextureReferenceResolver.resolve(staged,assets,stage);
            staged=omitDffsWithUnresolvedTextures(staged,textureResolution);
            OperationProgress.report("Reconstruyendo modelos IMG",0,0);
            staged=patchImgResources(staged,stage,assets);
            OperationProgress.report("Convirtiendo texturas TEXDB",0,0);
            staged=patchTexdbResources(staged,stage,assets,textureResolution);
            OperationProgress.report("Validando archivos preparados",0,0);
            validateStaged(staged);
            success=true;
            return new Prepared(plan,stage,staged,textureResolution.summary());
        }finally{
            if(!success)deleteTree(stage.toPath());
        }
    }

    private static List<StagedItem> omitDffsWithUnresolvedTextures(List<StagedItem> staged,
            TextureReferenceResolver.Result textureResolution) {
        if (staged == null || staged.isEmpty() || textureResolution == null ||
                textureResolution.skippedDffPaths.isEmpty()) return staged;
        List<StagedItem> retained = new ArrayList<>(staged.size());
        for (StagedItem item : staged) {
            if (item != null && item.item != null && "IMG_RESOURCE".equals(item.item.kind) &&
                    ModClassifier.leaf(item.item.archivePath).toLowerCase(Locale.ROOT).endsWith(".dff") &&
                    textureResolution.shouldSkipDff(item.item.archivePath)) {
                continue;
            }
            retained.add(item);
        }
        return retained;
    }

    private static List<StagedItem> patchImgResources(List<StagedItem> staged,File stage,GameAssetSource assets)throws IOException{
        Map<String,List<ImgV2Patcher.Replacement>> grouped=new LinkedHashMap<>();
        List<StagedItem> result=new ArrayList<>();
        for(StagedItem item:staged){
            if(!"IMG_RESOURCE".equals(item.item.kind)){result.add(item);continue;}
            if(assets==null)throw new IOException("No se indicó el origen de recursos del juego para reconstruir los IMG.");
            String container=item.item.targetPath.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length());
            grouped.computeIfAbsent(container,k->new ArrayList<>()).add(
                new ImgV2Patcher.Replacement(ModClassifier.leaf(item.item.archivePath),item.stagedFile));
        }
        int index=0;
        for(Map.Entry<String,List<ImgV2Patcher.Replacement>> group:grouped.entrySet()){
            OperationProgress.report("Reconstruyendo IMG",index,grouped.size());
            File patched=new File(stage,String.format(Locale.ROOT,"patched-img-%02d.img",index++));
            ImgV2Patcher.patchFromAssets(assets,group.getKey(),group.getValue(),patched);
            ModPackInstallPlan.InstallItem output=new ModPackInstallPlan.InstallItem(
                "IMG reconstruido: "+group.getKey(),group.getKey(),"main","IMG_REPLACEMENT",patched.length());
            result.add(new StagedItem(output,patched));
        }
        return result;
    }

    private static List<StagedItem> patchTexdbResources(List<StagedItem> staged,File stage,GameAssetSource assets,
            TextureReferenceResolver.Result textureResolution)throws IOException{
        Map<String,List<TexdbTxdImporter.Source>> grouped=new LinkedHashMap<>();
        List<StagedItem> result=new ArrayList<>();
        for(StagedItem item:staged){
            if(!"TEXDB_IMPORT".equals(item.item.kind)){result.add(item);continue;}
            if(assets==null)throw new IOException("No se indicó el origen de recursos del juego para importar texturas a TEXDB.");
            String cacheName=item.item.targetPath.substring(ModPackInstallPlan.TEXDB_IMPORT_PREFIX.length());
            grouped.computeIfAbsent(cacheName,k->new ArrayList<>()).add(
                new TexdbTxdImporter.Source(item.item.archivePath,item.stagedFile,
                    textureResolution==null?Collections.emptyMap():textureResolution.renameMapFor(item.item.archivePath)));
        }
        if(textureResolution!=null)for(String cacheName:textureResolution.requiredNames.keySet())
            grouped.computeIfAbsent(cacheName,k->new ArrayList<>());
        for(Map.Entry<String,List<TexdbTxdImporter.Source>> group:grouped.entrySet()){
            Set<String> required=textureResolution==null?Collections.emptySet():
                textureResolution.requiredNamesFor(group.getKey());
            List<TexdbTxdImporter.Output> outputs=TexdbTxdImporter.patchFromAssets(
                assets,group.getKey(),group.getValue(),stage,required);
            for(TexdbTxdImporter.Output output:outputs){
                if(output==null||output.file==null||!output.file.isFile()||
                    output.targetPath==null||!output.targetPath.startsWith("texdb/"))
                    throw new IOException("La conversión TEXDB produjo una salida inválida.");
                ModPackInstallPlan.InstallItem generated=new ModPackInstallPlan.InstallItem(
                    "TEXDB reconstruido: "+output.targetPath,output.targetPath,"main","TEXDB_REPLACEMENT",output.file.length());
                result.add(new StagedItem(generated,output.file));
            }
        }
        return result;
    }
    private static List<ModPackInstallPlan.ArchiveEntry> scanZip(StreamSource source)throws IOException{
        List<ModPackInstallPlan.ArchiveEntry> entries=new ArrayList<>();
        Set<String> names=new HashSet<>();
        long total=0;int count=0;
        try(InputStream raw=source.open()){
            if(raw==null)throw new IOException("No se pudo abrir el ZIP.");
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
                ZipEntry entry;byte[] buffer=new byte[32768];
                while((entry=zip.getNextEntry())!=null){
                    if(++count>MAX_ENTRIES)throw new IOException("El ZIP supera 10.000 entradas.");
                    if(entry.isDirectory()){zip.closeEntry();continue;}
                    String path=ModClassifier.normalize(entry.getName()==null?"":entry.getName());
                    long size=0;int n;
                    while((n=zip.read(buffer))!=-1){
                        size+=n;total+=n;
                        if(size>MAX_ENTRY_BYTES)throw new IOException("Una entrada ZIP supera 128 MiB: "+path);
                        if(total>MAX_TOTAL_BYTES)throw new IOException("El ZIP supera 512 MiB descomprimidos.");
                    }
                    zip.closeEntry();
                    if(path.isEmpty())continue;
                    if(!names.add(path.toLowerCase(Locale.ROOT)))throw new IOException("El ZIP contiene rutas duplicadas: "+path);
                    entries.add(new ModPackInstallPlan.ArchiveEntry(path,size));
                }
            }
        }
        if(entries.isEmpty())throw new IOException("ZIP vacío o sin archivos.");
        return entries;
    }

    private static List<StagedItem> extractZip(StreamSource source,ModPackInstallPlan.Result plan,File stage)throws IOException{
        Map<String,ModPackInstallPlan.InstallItem> wanted=new HashMap<>();
        for(ModPackInstallPlan.InstallItem item:plan.files)wanted.put(item.archivePath.toLowerCase(Locale.ROOT),item);
        List<StagedItem> staged=new ArrayList<>();
        Set<String> done=new HashSet<>();
        long total=0;int index=0;long expected=0,lastUpdate=0;
        for(ModPackInstallPlan.InstallItem item:plan.files)expected=Math.addExact(expected,item.size);
        OperationProgress.report("Extrayendo ZIP · bytes",0,expected);
        try(InputStream raw=source.open()){
            if(raw==null)throw new IOException("No se pudo volver a abrir el ZIP.");
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
                ZipEntry entry;byte[] buffer=new byte[32768];
                while((entry=zip.getNextEntry())!=null){
                    if(entry.isDirectory()){zip.closeEntry();continue;}
                    String path=ModClassifier.normalize(entry.getName()==null?"":entry.getName());
                    ModPackInstallPlan.InstallItem item=wanted.get(path.toLowerCase(Locale.ROOT));
                    if(item==null){zip.closeEntry();continue;}
                    String key=item.archivePath.toLowerCase(Locale.ROOT);
                    if(!done.add(key))throw new IOException("Entrada repetida durante la extracción: "+path);
                    File destination=new File(stage,String.format(Locale.ROOT,"%05d.bin",index++));
                    long copied=0;
                    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(destination))){
                        int n;
                        while((n=zip.read(buffer))!=-1){
                            copied+=n;total+=n;
                            if(copied>MAX_ENTRY_BYTES||total>MAX_TOTAL_BYTES)
                                throw new IOException("El ZIP supera los límites de extracción.");
                            out.write(buffer,0,n);
                            long now=System.nanoTime();
                            if(now-lastUpdate>=350000000L){OperationProgress.report("Extrayendo ZIP · bytes",total,expected);lastUpdate=now;}
                        }
                    }
                    zip.closeEntry();
                    if(copied!=item.size)throw new IOException("Tamaño distinto al analizado: "+path);
                    staged.add(new StagedItem(item,destination));
                }
            }
        }
        OperationProgress.report("Extrayendo ZIP · bytes",total,expected);
        if(done.size()!=plan.files.size())throw new IOException("No se pudieron extraer todas las entradas seleccionadas.");
        return staged;
    }

    private static void validateStaged(List<StagedItem> staged)throws IOException{
        Set<String> targets=new HashSet<>();
        for(StagedItem item:staged){
            if(!item.stagedFile.isFile()||item.stagedFile.length()!=item.item.size||item.stagedFile.length()<=0)
                throw new IOException("Archivo temporal incompleto: "+item.item.archivePath);
            if(!targets.add(item.item.targetPath.toLowerCase(Locale.ROOT)))
                throw new IOException("Destino duplicado en el plan: "+item.item.targetPath);
            if(item.item.targetPath.toLowerCase(Locale.ROOT).endsWith(".img")){
                String report;
                try(InputStream in=new FileInputStream(item.stagedFile)){
                    report=ImgV2Inspector.inspect(in,item.stagedFile.length(),0);
                }
                if(!report.contains("IMG VER2 válido")||!report.contains("Entradas sin nombre: 0")||
                    !report.contains("rangos inválidos: 0"))
                    throw new IOException(item.item.targetPath+" no superó la validación IMG VER2: "+report);
            }
        }
    }

    static InstallResult install(Prepared prepared,Path targetRoot,File backupDirectory)throws IOException{
        if(prepared==null||prepared.staged.isEmpty())throw new IOException("No hay archivos compatibles para instalar.");
        Path root=targetRoot.toAbsolutePath().normalize();
        ensureNoSymlinkPath(root);
        Files.createDirectories(root);
        if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La carpeta CLEO de destino no es segura.");
        if(backupDirectory==null)throw new IOException("No hay carpeta de copias de seguridad.");
        Path backupRoot=backupDirectory.toPath().toAbsolutePath().normalize();
        Files.createDirectories(backupRoot);
        if(Files.isSymbolicLink(backupRoot))throw new IOException("La carpeta de copias de seguridad no es segura.");

        List<InstalledFile> applied=new ArrayList<>();
        int backups=0;
        try{
            long doneBytes=0,totalBytes=0;
            for(StagedItem item:prepared.staged)totalBytes=Math.addExact(totalBytes,item.item.size);
            for(StagedItem staged:prepared.staged){
                OperationProgress.report("Instalando y verificando · bytes",doneBytes,totalBytes);
                Path relative=Paths.get(staged.item.targetPath);
                if(relative.isAbsolute()||relative.getNameCount()==0||relative.normalize().startsWith(".."))
                    throw new IOException("Destino relativo no seguro: "+staged.item.targetPath);
                Path target=root.resolve(relative).normalize();
                if(!target.startsWith(root))throw new IOException("Destino fuera de la carpeta CLEO.");
                Path parent=target.getParent();
                ensureNoSymlinkPath(parent);
                Files.createDirectories(parent);
                if(Files.isSymbolicLink(target))throw new IOException("El destino es un enlace simbólico: "+target);
                if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("El destino existe y no es un archivo regular: "+target);

                String backupRelative=null;
                if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)){
                    Path backup=backupRoot.resolve(relative).normalize();
                    if(!backup.startsWith(backupRoot))throw new IOException("Ruta de copia no segura.");
                    Files.createDirectories(backup.getParent());
                    Files.copy(target,backup,StandardCopyOption.REPLACE_EXISTING);
                    if(Files.size(backup)!=Files.size(target))throw new IOException("La copia de seguridad no se verificó: "+relative);
                    backupRelative=staged.item.targetPath;backups++;
                }

                String hash=sha256(staged.stagedFile.toPath());
                Path temporary=parent.resolve(".samodmanager-"+UUID.randomUUID()+".tmp");
                try{
                    Files.copy(staged.stagedFile.toPath(),temporary,StandardCopyOption.REPLACE_EXISTING);
                    if(Files.size(temporary)!=staged.item.size||!hash.equals(sha256(temporary)))throw new IOException("La copia temporal no se verificó: "+relative);
                    moveReplace(temporary,target);
                }finally{Files.deleteIfExists(temporary);}
                applied.add(new InstalledFile(staged.item.targetPath,backupRelative,hash,staged.item.size));
                doneBytes+=staged.item.size;
                OperationProgress.report("Instalando y verificando · bytes",doneBytes,totalBytes);
            }
            return new InstallResult(root,backupDirectory,applied,backups);
        }catch(Exception failure){
            List<String> rollbackErrors=new ArrayList<>();
            rollbackApplied(root,backupRoot,applied,rollbackErrors);
            String message=failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage();
            if(!rollbackErrors.isEmpty())message+="\nLa reversión automática encontró problemas: "+String.join("; ",rollbackErrors);
            if(failure instanceof IOException)throw new IOException(message,failure);
            throw new IOException("Falló la instalación: "+message,failure);
        }
    }

    static RollbackResult rollback(Path targetRoot,File backupDirectory,List<InstalledFile> files)throws IOException{
        if(targetRoot==null||backupDirectory==null||files==null)throw new IOException("Manifiesto de reversión incompleto.");
        Path root=targetRoot.toAbsolutePath().normalize();
        Path backupRoot=backupDirectory.toPath().toAbsolutePath().normalize();
        List<String> conflicts=new ArrayList<>();
        int restored=0,removed=0;
        List<InstalledFile> reverse=new ArrayList<>(files);
        Collections.reverse(reverse);
        int processed=0;
        for(InstalledFile item:reverse){
            OperationProgress.report("Revirtiendo archivos",processed++,reverse.size());
            Path relative=Paths.get(item.targetRelative);
            Path target=root.resolve(relative).normalize();
            if(!target.startsWith(root))throw new IOException("Manifiesto contiene una ruta fuera del destino.");
            if(Files.isSymbolicLink(target))throw new IOException("Destino convertido en enlace simbólico: "+target);
            if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)){
                if(!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)||!sha256(target).equals(item.sha256)){
                    conflicts.add(item.targetRelative+" (cambió desde la instalación; se conserva)");
                    continue;
                }
            }
            if(item.backupRelative!=null){
                Path backup=backupRoot.resolve(item.backupRelative).normalize();
                if(!backup.startsWith(backupRoot)||!Files.isRegularFile(backup,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(backup))
                    throw new IOException("No se encuentra la copia anterior de "+item.targetRelative);
                Path parent=target.getParent();ensureNoSymlinkPath(parent);Files.createDirectories(parent);
                Path temp=parent.resolve(".samodmanager-rollback-"+UUID.randomUUID()+".tmp");
                try{
                    Files.copy(backup,temp,StandardCopyOption.REPLACE_EXISTING);
                    if(Files.size(temp)!=Files.size(backup))throw new IOException("Copia de restauración incompleta: "+item.targetRelative);
                    moveReplace(temp,target);
                }finally{Files.deleteIfExists(temp);}
                restored++;
            }else{
                Files.deleteIfExists(target);removed++;
            }
        }
        return new RollbackResult(restored,removed,conflicts);
    }

    private static void rollbackApplied(Path root,Path backupRoot,List<InstalledFile> applied,List<String> errors){
        List<InstalledFile> reverse=new ArrayList<>(applied);Collections.reverse(reverse);
        for(InstalledFile item:reverse){
            try{
                Path target=root.resolve(item.targetRelative).normalize();
                if(!target.startsWith(root))throw new IOException("ruta fuera del destino");
                if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&
                    Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)&&sha256(target).equals(item.sha256)){
                    if(item.backupRelative!=null){
                        Path backup=backupRoot.resolve(item.backupRelative).normalize();
                        if(!backup.startsWith(backupRoot)||!Files.isRegularFile(backup,LinkOption.NOFOLLOW_LINKS))
                            throw new IOException("copia anterior ausente");
                        Path temp=target.resolveSibling(".samodmanager-rollback-"+UUID.randomUUID()+".tmp");
                        try{Files.copy(backup,temp,StandardCopyOption.REPLACE_EXISTING);moveReplace(temp,target);}
                        finally{Files.deleteIfExists(temp);}
                    }else Files.deleteIfExists(target);
                }
            }catch(Exception e){errors.add(item.targetRelative+": "+e.getMessage());}
        }
    }

    private static File createStageDirectory(File cacheRoot)throws IOException{
        if(cacheRoot==null)throw new IOException("Caché temporal no disponible.");
        Files.createDirectories(cacheRoot.toPath());
        File marker=File.createTempFile("samm-install-","",cacheRoot);
        if(!marker.delete())throw new IOException("No se pudo preparar la carpeta temporal.");
        if(!marker.mkdir())throw new IOException("No se pudo crear la carpeta temporal.");
        return marker;
    }
    private static void ensureNoSymlinkPath(Path path)throws IOException{
        if(path==null)return;
        Path absolute=path.toAbsolutePath().normalize(),current=absolute.getRoot();
        for(Path part:absolute){
            current=current.resolve(part);
            if(Files.isSymbolicLink(current))throw new IOException("Se detectó un enlace simbólico en la ruta: "+current);
        }
    }
    private static void moveReplace(Path source,Path target)throws IOException{
        try{Files.move(source,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException e){Files.move(source,target,StandardCopyOption.REPLACE_EXISTING);}
    }
    private static String sha256(Path path)throws IOException{
        try(InputStream in=Files.newInputStream(path)){
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            byte[] buffer=new byte[32768];int n;
            while((n=in.read(buffer))!=-1)digest.update(buffer,0,n);
            StringBuilder out=new StringBuilder();
            for(byte b:digest.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));
            return out.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException("SHA-256 no disponible.",e);}
    }
    private static void deleteTree(Path root){
        if(root==null||!Files.exists(root,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(root))return;
        try(java.util.stream.Stream<Path> paths=Files.walk(root)){
            paths.sorted(Comparator.reverseOrder()).forEach(path->{try{Files.deleteIfExists(path);}catch(IOException ignored){}});
        }catch(IOException ignored){}
    }
    private static final class CountingBoundedOutputStream extends FilterOutputStream{
        final long max;long count;
        CountingBoundedOutputStream(OutputStream out,long max){super(out);this.max=max;}
        private void account(int n)throws IOException{
            if(n<0||count>max-n)throw new IOException("Entrada RAR supera el límite permitido.");
            count+=n;
        }
        @Override public void write(int value)throws IOException{account(1);out.write(value);}
        @Override public void write(byte[] bytes,int offset,int length)throws IOException{
            account(length);out.write(bytes,offset,length);
        }
    }
}
