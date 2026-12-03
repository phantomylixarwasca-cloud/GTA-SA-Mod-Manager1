package com.samodmanager.app;

import java.io.IOException;
import java.util.*;

/** Maps only known, loader-compatible modpack resources to fixed CLEO file-swap destinations. */
final class ModPackInstallPlan {
    static final class ArchiveEntry {
        final String path;
        final long size;
        ArchiveEntry(String path,long size){this.path=path;this.size=size;}
    }
    static final class InstallItem {
        final String archivePath,targetPath,moduleId,kind;
        final long size;
        InstallItem(String archivePath,String targetPath,String moduleId,String kind,long size){
            this.archivePath=archivePath;this.targetPath=targetPath;this.moduleId=moduleId;this.kind=kind;this.size=size;
        }
    }
    static final class Result {
        final List<InstallItem> files;
        final int skippedSelected;
        final long totalBytes;
        final int scriptFiles,fileSwapFiles;
        Result(List<InstallItem> files,int skipped,long bytes,int scripts,int swaps){
            this.files=Collections.unmodifiableList(new ArrayList<>(files));
            skippedSelected=skipped;totalBytes=bytes;scriptFiles=scripts;fileSwapFiles=swaps;
        }
        String summary(){
            return "Archivos preparados: "+files.size()+
                "\nScripts CLEO: "+scriptFiles+
                "\nSustituciones de archivos: "+fileSwapFiles+
                "\nOtros archivos seleccionados omitidos: "+skippedSelected+
                "\nTamaño total: "+totalBytes+" bytes";
        }
    }

    private ModPackInstallPlan(){}

    static Result build(Collection<ArchiveEntry> archiveEntries,Set<String> selectedModules)throws IOException{
        if(archiveEntries==null||archiveEntries.isEmpty())throw new IOException("El paquete no contiene archivos.");
        Set<String> selected=selectedModules==null?Collections.emptySet():selectedModules;
        List<String> paths=new ArrayList<>();
        for(ArchiveEntry entry:archiveEntries)if(entry!=null&&entry.path!=null)paths.add(entry.path);
        Set<String> scriptBases=new HashSet<>();
        for(ArchiveEntry entry:archiveEntries){
            if(entry==null||entry.path==null)continue;
            String normalized=ModPackStructureAnalyzer.normalizedPath(entry.path,paths);
            String module=ModPackStructureAnalyzer.moduleIdForPath(entry.path,paths);
            if(!selected.contains(module)||!isCleoModsPath(normalized))continue;
            String lower=normalized.toLowerCase(Locale.ROOT);
            if(lower.endsWith(".csa")||lower.endsWith(".csi"))scriptBases.add(stem(ModClassifier.leaf(lower)));
        }

        List<InstallItem> result=new ArrayList<>();
        Set<String> targets=new HashSet<>(),sourcePaths=new HashSet<>();
        int skipped=0,scripts=0,swaps=0;
        long total=0;
        for(ArchiveEntry entry:archiveEntries){
            if(entry==null||entry.path==null)continue;
            String original=ModClassifier.normalize(entry.path);
            if(ModClassifier.unsafe(original))continue;
            String normalized=ModPackStructureAnalyzer.normalizedPath(original,paths);
            String module=ModPackStructureAnalyzer.moduleIdForPath(original,paths);
            if(module.isEmpty()||!selected.contains(module)||"save-games".equals(module))continue;
            String target=targetFor(normalized,module,scriptBases);
            if(target==null){skipped++;continue;}
            if(entry.size<=0)throw new IOException("Archivo vacío o tamaño desconocido: "+original);
            if(entry.size>134217728L)throw new IOException("Una entrada supera el límite de 128 MiB: "+original);
            String targetKey=target.toLowerCase(Locale.ROOT);
            String sourceKey=original.toLowerCase(Locale.ROOT);
            if(!targets.add(targetKey))throw new IOException("Dos archivos intentan ocupar el mismo destino: "+target);
            if(!sourcePaths.add(sourceKey))throw new IOException("El archivo está duplicado dentro del paquete: "+original);
            String kind=target.startsWith("texdb/")?"FILE_SWAP":"CLEO_SCRIPT";
            if("CLEO_SCRIPT".equals(kind))scripts++;else swaps++;
            total+=entry.size;
            if(total>536870912L)throw new IOException("La instalación supera el límite de 512 MiB.");
            result.add(new InstallItem(original,target,module,kind,entry.size));
        }
        validateTextureGroups(result);
        return new Result(result,skipped,total,scripts,swaps);
    }

    private static String targetFor(String path,String module,Set<String> scriptBases){
        if(path==null||path.isEmpty())return null;
        if(isCleoModsPath(path)){
            String leaf=ModClassifier.leaf(path);
            String lowerLeaf=leaf.toLowerCase(Locale.ROOT);
            if(lowerLeaf.endsWith(".csa")||lowerLeaf.endsWith(".csi"))return safeLeaf(leaf)?leaf:null;
            if(lowerLeaf.endsWith(".fxt")&&scriptBases.contains(stem(lowerLeaf)))return safeLeaf(leaf)?leaf:null;
            return null;
        }
        String lower=path.toLowerCase(Locale.ROOT);
        if(!module.startsWith("variant:nude-cj:"))return null;
        String[] parts=path.split("/");
        int nude=-1;
        for(int i=0;i<parts.length;i++)if(compact(parts[i]).equals("nudecj")){nude=i;break;}
        if(nude<0||nude+2>=parts.length)return null;
        StringBuilder tail=new StringBuilder();
        for(int i=nude+2;i<parts.length;i++){
            if(tail.length()>0)tail.append('/');
            tail.append(parts[i]);
        }
        String relative=tail.toString().replace('\\','/');
        String relLower=relative.toLowerCase(Locale.ROOT);
        if(relLower.equals("player.img"))return "texdb/player.img";
        if(relLower.startsWith("player/")&&supportedTextureMember(relLower.substring("player/".length()),"player"))
            return "texdb/"+relative;
        if(relLower.startsWith("playerhi/")&&supportedTextureMember(relLower.substring("playerhi/".length()),"playerhi"))
            return "texdb/"+relative;
        return null;
    }

    private static boolean supportedTextureMember(String member,String group){
        String file=member.substring(member.lastIndexOf('/')+1);
        if(member.contains("/")||!file.startsWith(group+"."))return false;
        String rest=file.substring(group.length()+1);
        if(rest.equals("txt"))return true;
        String[] parts=rest.split("\\.");
        if(parts.length!=2)return false;
        String format=parts[0],extension=parts[1];
        return (format.equals("pvr")||format.equals("dxt")||format.equals("etc"))&&
            (extension.equals("dat")||extension.equals("tmb")||extension.equals("toc"));
    }

    private static void validateTextureGroups(List<InstallItem> files)throws IOException{
        boolean hasPlayerImg=false;
        Map<String,Set<String>> groups=new LinkedHashMap<>();
        for(InstallItem item:files){
            String target=item.targetPath.toLowerCase(Locale.ROOT);
            if(target.equals("texdb/player.img"))hasPlayerImg=true;
            if(!target.startsWith("texdb/player/")&&!target.startsWith("texdb/playerhi/"))continue;
            String[] parts=target.split("/");
            if(parts.length!=3)continue;
            String group=parts[1],file=parts[2];
            if(file.equals(group+".txt"))continue;
            String prefix=group+".";
            if(!file.startsWith(prefix))continue;
            String[] bits=file.substring(prefix.length()).split("\\.");
            if(bits.length!=2)continue;
            String format=bits[0],extension=bits[1];
            if(!(format.equals("pvr")||format.equals("dxt")||format.equals("etc")))continue;
            groups.computeIfAbsent(group+"/"+format,k->new HashSet<>()).add(extension);
        }
        if(!groups.isEmpty()&&!hasPlayerImg)
            throw new IOException("La variante contiene caché TEXDB, pero falta player.img; se cancela para evitar una instalación incompleta.");
        for(Map.Entry<String,Set<String>> entry:groups.entrySet()){
            Set<String> extensions=entry.getValue();
            if(!extensions.contains("dat")||!extensions.contains("tmb")||!extensions.contains("toc"))
                throw new IOException("Grupo TEXDB incompleto ("+entry.getKey()+"). Se requieren .dat, .tmb y .toc.");
        }
    }

    private static boolean isCleoModsPath(String path){
        if(path==null)return false;
        for(String part:path.split("/"))if(compact(part).equals("cleomods"))return true;
        return false;
    }
    private static boolean safeLeaf(String leaf){
        return leaf!=null&&!leaf.isEmpty()&&!leaf.equals(".")&&!leaf.equals("..")&&
            leaf.indexOf('/')<0&&leaf.indexOf('\\')<0&&leaf.indexOf(':')<0;
    }
    private static String stem(String name){
        int dot=name.lastIndexOf('.');
        return dot>0?name.substring(0,dot):name;
    }
    private static String compact(String value){
        return value==null?"":value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");
    }
}
