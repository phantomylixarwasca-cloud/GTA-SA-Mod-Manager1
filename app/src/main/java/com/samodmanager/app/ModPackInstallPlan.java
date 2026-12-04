package com.samodmanager.app;

import java.io.IOException;
import java.util.*;

/** Maps supported mod resources to CLEO file-swap files or entries inside verified IMG containers. */
final class ModPackInstallPlan {
    static final String IMG_RESOURCE_PREFIX="__img_patch__/";
    static final String TEXDB_IMPORT_PREFIX="__texdb_import__/";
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
        final int scriptFiles,fileSwapFiles,imgResourceFiles,texdbImportFiles,imgContainerCount,dffFiles,txdFiles,pngFiles,ifpFiles;
        final int inventoryEntries,knownReplacements,plannedNewEntries,unmappedImgResources;
        final int dffCandidates,txdCandidates,ifpCandidates;
        final int textureSourceCandidates,missionScriptFiles;
        final List<String> unmappedSamples;
        Result(List<InstallItem> files,int skipped,long bytes,int scripts,int swaps,int imgResources,int texdbImports,int imgContainers,
                int dffs,int txds,int pngs,int ifps,int inventoryCount,int replacements,int additions,int unmapped,
                int dffFound,int txdFound,int ifpFound,List<String> samples,
                int textureSources,int missionScripts){
            this.files=Collections.unmodifiableList(new ArrayList<>(files));
            skippedSelected=skipped;totalBytes=bytes;scriptFiles=scripts;fileSwapFiles=swaps;
            imgResourceFiles=imgResources;texdbImportFiles=texdbImports;imgContainerCount=imgContainers;
            dffFiles=dffs;txdFiles=txds;pngFiles=pngs;ifpFiles=ifps;
            inventoryEntries=inventoryCount;knownReplacements=replacements;
            plannedNewEntries=additions;unmappedImgResources=unmapped;
            dffCandidates=dffFound;txdCandidates=txdFound;ifpCandidates=ifpFound;
            textureSourceCandidates=textureSources;missionScriptFiles=missionScripts;
            unmappedSamples=Collections.unmodifiableList(new ArrayList<>(samples));
        }
        String summary(){
            return "Recursos seleccionados: "+files.size()+
                "\nScripts CLEO: "+scriptFiles+
                "\nModelos DFF detectados/asignados: "+dffCandidates+"/"+dffFiles+
                "\nTexturas TXD detectadas/asignadas: "+txdCandidates+"/"+txdFiles+
                "\nAnimaciones IFP detectadas/asignadas: "+ifpCandidates+"/"+ifpFiles+
                "\nImágenes PNG fuente detectadas: "+pngFiles+
                "\nTexturas fuente sin destino automático: "+Math.max(0,textureSourceCandidates-pngFiles)+
                "\nArchivos SCM/IMG de misión pendientes de compatibilidad: "+missionScriptFiles+
                "\nEntradas IMG en inventario: "+inventoryEntries+
                "\nRecursos DFF/IFP asignados a IMG: "+imgResourceFiles+
                "\nArchivos TXD asignados a TEXDB: "+txdFiles+
                "\nImágenes PNG asignadas a TEXDB: "+pngFiles+
                "\nCoincidencias para reemplazar: "+knownReplacements+
                "\nRecursos nuevos/no inventariados para añadir: "+plannedNewEntries+
                "\nRecursos gráficos sin destino seguro: "+unmappedImgResources+
                (unmappedSamples.isEmpty()?"":"\nEjemplos sin destino: "+String.join(" · ",unmappedSamples))+
                "\nContenedores IMG que se reconstruirán: "+imgContainerCount+
                "\nFuentes TEXDB (TXD/PNG) seleccionadas: "+texdbImportFiles+
                "\nSustituciones directas TEXDB: "+fileSwapFiles+
                "\nOtros archivos seleccionados omitidos: "+skippedSelected+
                "\nTamaño de recursos del modpack: "+totalBytes+" bytes";
        }
    }

    private ModPackInstallPlan(){}

    static Result build(Collection<ArchiveEntry> archiveEntries,Set<String> selectedModules)throws IOException{
        return build(archiveEntries,selectedModules,Collections.emptySet());
    }

    static Result build(Collection<ArchiveEntry> archiveEntries,Set<String> selectedModules,Set<String> obbInventory)throws IOException{
        if(archiveEntries==null||archiveEntries.isEmpty())throw new IOException("El paquete no contiene archivos.");
        Set<String> selected=selectedModules==null?Collections.emptySet():selectedModules;
        Set<String> inventory=obbInventory==null?Collections.emptySet():obbInventory;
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
        Set<String> targets=new HashSet<>(),sourcePaths=new HashSet<>(),imgContainers=new HashSet<>();
        int skipped=0,scripts=0,swaps=0,imgResources=0,texdbImports=0,dffs=0,txds=0,pngs=0,ifps=0;
        int replacements=0,additions=0,unmapped=0,dffFound=0,txdFound=0,ifpFound=0;
        int textureSourceCandidates=0,missionScriptFiles=0;
        List<String> unmappedSamples=new ArrayList<>();
        long total=0;
        for(ArchiveEntry entry:archiveEntries){
            if(entry==null||entry.path==null)continue;
            String original=ModClassifier.normalize(entry.path);
            if(ModClassifier.unsafe(original))continue;
            String normalized=ModPackStructureAnalyzer.normalizedPath(original,paths);
            String module=ModPackStructureAnalyzer.moduleIdForPath(original,paths);
            if(module.isEmpty()||!selected.contains(module)||"save-games".equals(module))continue;
            String candidateLeaf=ModClassifier.leaf(normalized).toLowerCase(Locale.ROOT);
            if(candidateLeaf.endsWith(".dff"))dffFound++;
            else if(candidateLeaf.endsWith(".txd"))txdFound++;
            else if(candidateLeaf.endsWith(".ifp"))ifpFound++;
            else{
                ModClassifier.Result classification=ModClassifier.classify(normalized,new byte[0]);
                if("Textura fuente".equals(classification.category))textureSourceCandidates++;
                if(candidateLeaf.endsWith(".scm")||candidateLeaf.equals("scriptv1.img"))missionScriptFiles++;
            }
            String target=targetFor(normalized,module,scriptBases,inventory);
            if(target==null){
                skipped++;
                if(isImgResourceExtension(ModClassifier.leaf(normalized).toLowerCase(Locale.ROOT)) ||
                    ModClassifier.leaf(normalized).toLowerCase(Locale.ROOT).endsWith(".txd") ||
                    ModClassifier.leaf(normalized).toLowerCase(Locale.ROOT).endsWith(".png")){
                    unmapped++;
                    if(unmappedSamples.size()<8)unmappedSamples.add(normalized);
                }
                continue;
            }
            if(entry.size<=0)throw new IOException("Archivo vacío o tamaño desconocido: "+original);
            if(entry.size>134217728L)throw new IOException("Una entrada supera el límite de 128 MiB: "+original);
            boolean imgResource=target.startsWith(IMG_RESOURCE_PREFIX);
            boolean texdbImport=target.startsWith(TEXDB_IMPORT_PREFIX);
            String targetKey=(imgResource||texdbImport)?(target+"/"+ModClassifier.leaf(normalized)).toLowerCase(Locale.ROOT):target.toLowerCase(Locale.ROOT);
            String sourceKey=original.toLowerCase(Locale.ROOT);
            if(!targets.add(targetKey))throw new IOException("Dos archivos intentan ocupar el mismo destino/recurso: "+targetKey);
            if(!sourcePaths.add(sourceKey))throw new IOException("El archivo está duplicado dentro del paquete: "+original);
            String kind;
            if(imgResource){
                kind="IMG_RESOURCE";imgResources++;imgContainers.add(target.substring(IMG_RESOURCE_PREFIX.length()));
                String lowerLeaf=ModClassifier.leaf(normalized).toLowerCase(Locale.ROOT);
                String container=target.substring(IMG_RESOURCE_PREFIX.length());
                if(lowerLeaf.endsWith(".dff"))dffs++;
                else if(lowerLeaf.endsWith(".ifp"))ifps++;
                if(inventoryContains(container,lowerLeaf,inventory))replacements++;
                else additions++;
            }
            else if(texdbImport){kind="TEXDB_IMPORT";texdbImports++;if(candidateLeaf.endsWith(".txd"))txds++;else if(candidateLeaf.endsWith(".png"))pngs++;}
            else if(target.startsWith("texdb/")){kind="FILE_SWAP";swaps++;}
            else{kind="CLEO_SCRIPT";scripts++;}
            total+=entry.size;
            if(total>536870912L)throw new IOException("Los recursos seleccionados superan el límite de 512 MiB.");
            result.add(new InstallItem(original,target,module,kind,entry.size));
        }
        validateTextureGroups(result);
        return new Result(result,skipped,total,scripts,swaps,imgResources,texdbImports,imgContainers.size(),
            dffs,txds,pngs,ifps,inventory.size(),replacements,additions,unmapped,dffFound,txdFound,ifpFound,
            unmappedSamples,textureSourceCandidates,missionScriptFiles);
    }

    private static String targetFor(String path,String module,Set<String> scriptBases,Set<String> inventory){
        if(path==null||path.isEmpty())return null;
        if(isCleoModsPath(path)){
            String leaf=ModClassifier.leaf(path);
            String lowerLeaf=leaf.toLowerCase(Locale.ROOT);
            if(lowerLeaf.endsWith(".csa")||lowerLeaf.endsWith(".csi"))return safeLeaf(leaf)?leaf:null;
            if(lowerLeaf.endsWith(".fxt")&&scriptBases.contains(stem(lowerLeaf)))return safeLeaf(leaf)?leaf:null;
            return null;
        }
        String leaf=ModClassifier.leaf(path);
        String lowerLeaf=leaf.toLowerCase(Locale.ROOT);
        if(lowerLeaf.endsWith(".png")){
            String cacheName=resolvePngCache(path);
            if(cacheName.isEmpty()||!safeTextureName(stem(leaf)))return null;
            return TEXDB_IMPORT_PREFIX+cacheName;
        }
        if(lowerLeaf.endsWith(".txd")){
            if(!safeTxdName(leaf))return null;
            String container=resolveImgContainer(path,leaf,inventory);
            if(!container.startsWith("texdb/")||!container.endsWith(".img"))return null;
            String cacheName=container.substring("texdb/".length(),container.length()-4);
            if(!isSupportedTexdbCache(cacheName))return null;
            return TEXDB_IMPORT_PREFIX+cacheName;
        }
        if(isImgResourceExtension(lowerLeaf)){
            if(!safeImgName(leaf))return null;
            String container=resolveImgContainer(path,leaf,inventory);
            if(container.isEmpty())return null;
            return IMG_RESOURCE_PREFIX+container;
        }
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

    private static String resolvePngCache(String path){
        String[] parts=path.split("/");
        Set<String> hints=new HashSet<>();
        for(String part:parts)hints.add(compact(part));
        boolean explicitGta3=false,explicitGtaInt=false;
        for(String hint:hints){
            if(hint.contains("importtogtaint"))explicitGtaInt=true;
            if(hint.contains("importtogta3"))explicitGta3=true;
        }
        if(explicitGta3&&explicitGtaInt)return "";
        if(explicitGtaInt)return "gta_int";
        if(explicitGta3)return "gta3";
        if(hasAny(hints,"newradar")&&hasAny(hints,"importtotxd"))return "gta3";
        if(hasAny(hints,"newradar","bills","18bills","magazines","18magazines","muralinthegrovestreet","18muralinthegrovestreet","grovestreet"))return "gta3";
        if(hasAny(hints,"paintings","18paintings","pokerscreen","18pokerscreen","realtextureforsexshop","sexshop","hdtextureforcjhouse"))return "gta_int";
        if(hasAny(hints,"bigspreadranch","retextureforthebigspreadranch"))return "gta3";
        return "";
    }

    private static String resolveImgContainer(String path,String filename,Set<String> inventory){
        String explicit=ModClassifier.container(path.split("/"));
        Set<String> found=matchingInventoryContainers(filename,inventory);
        if(!explicit.isEmpty()){
            if(found.isEmpty()||found.contains(explicit))return explicit;
            return "";
        }
        String inferred=inferImgContainer(path,filename);
        if(found.size()==1){
            String existing=found.iterator().next();
            return inferred.isEmpty()||inferred.equals(existing)?existing:"";
        }
        if(found.size()>1)return !inferred.isEmpty()&&found.contains(inferred)?inferred:"";
        return inferred;
    }

    private static Set<String> matchingInventoryContainers(String filename,Set<String> inventory){
        Set<String> found=new LinkedHashSet<>();
        if(inventory==null)return found;
        String wanted=filename.toLowerCase(Locale.ROOT);
        for(String record:inventory){
            int split=record.indexOf('|');
            if(split<=0||split>=record.length()-1)continue;
            String name=record.substring(split+1).replace('\\','/').toLowerCase(Locale.ROOT);
            if(name.equals(wanted))found.add(record.substring(0,split));
        }
        return found;
    }

    private static boolean inventoryContains(String container,String filename,Set<String> inventory){
        if(inventory==null)return false;
        String wanted=container+"|"+filename;
        for(String record:inventory)if(record.equalsIgnoreCase(wanted))return true;
        return false;
    }

    private static String inferImgContainer(String path,String filename){
        String[] parts=path.split("/");
        Set<String> hints=new HashSet<>();
        for(int i=0;i<parts.length-1;i++)hints.add(compact(parts[i]));
        String ext=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if(ext.equals("ifp")){
            if(hasAny(hints,"cut","cuts","cutscene","cutscenes","cinematic","cinematics"))return "anim/cuts.img";
            if(hasAny(hints,"anim","anims","animation","animations","moveset","movesets"))return "anim/anim.img";
            return "";
        }

        // Explicit author instructions outrank generic folders such as "Skins".
        // Examples: "Replace In Gta3.img" and "Import To Gta3.txt".
        String explicit=explicitImgContainerHint(parts);
        if(explicit!=null)return explicit;

        if(hasAny(hints,"cutscene","cutscenes","cinematic","cinematics"))return "texdb/cutscene.img";
        if(hasAny(hints,"gtaint","interior","interiors","buildinginterior","interiorobjects"))return "texdb/gta_int.img";
        if(hasAny(hints,"player","cj","skin","skins","nudecj","character","characters"))return "texdb/player.img";
        if(hasAny(hints,"bigspreadranch","retextureforthebigspreadranch","vehicle","vehicles","car","cars","auto","autos","bike","bikes","motorcycle","motorcycles","boat","boats","aircraft","planes","weapon","weapons","ped","peds","pedestrian","pedestrians","object","objects","world","map","maps"))return "texdb/gta3.img";
        return "";
    }

    /**
     * Returns null when no explicit container is named, an empty string when
     * folder names conflict, or the canonical Android IMG path when unambiguous.
     */
    private static String explicitImgContainerHint(String[] parts){
        Set<String> explicit=new LinkedHashSet<>();
        for(int i=0;i<parts.length-1;i++){
            String component=compact(parts[i]);
            if(component.contains("gtaint"))explicit.add("texdb/gta_int.img");
            if(component.contains("gta3"))explicit.add("texdb/gta3.img");
            if(component.contains("cutscene"))explicit.add("texdb/cutscene.img");
            if(component.equals("player")||component.contains("playertextures"))
                explicit.add("texdb/player.img");
        }
        if(explicit.size()==1)return explicit.iterator().next();
        if(explicit.size()>1)return "";
        return null;
    }

    private static boolean hasAny(Set<String> values,String... candidates){
        for(String candidate:candidates)if(values.contains(candidate))return true;
        return false;
    }

    private static boolean safeImgName(String name){
        if(name==null||name.isEmpty()||name.equals(".")||name.equals("..")||
            name.indexOf('/')>=0||name.indexOf('\\')>=0||name.indexOf(':')>=0)return false;
        byte[] encoded=name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        return encoded.length<=24&&new String(encoded,java.nio.charset.StandardCharsets.ISO_8859_1).equals(name);
    }

    private static boolean isImgResourceExtension(String name){
        return name.endsWith(".dff")||name.endsWith(".ifp");
    }

    private static boolean safeTextureName(String name){
        if(name==null||name.isEmpty()||name.equals(".")||name.equals("..")||
            name.indexOf('/')>=0||name.indexOf('\\')>=0||name.indexOf(':')>=0)return false;
        byte[] encoded=name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        return encoded.length>0&&encoded.length<=32&&
            new String(encoded,java.nio.charset.StandardCharsets.ISO_8859_1).equals(name);
    }

    private static boolean safeTxdName(String name){
        if(name==null||name.isEmpty()||name.equals(".")||name.equals("..")||
            name.indexOf('/')>=0||name.indexOf('\\')>=0||name.indexOf(':')>=0)return false;
        for(int i=0;i<name.length();i++)if(Character.isISOControl(name.charAt(i)))return false;
        return name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=255;
    }

    private static boolean isSupportedTexdbCache(String name){
        return "gta3".equals(name)||"gta_int".equals(name)||"player".equals(name)||"cutscene".equals(name);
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
