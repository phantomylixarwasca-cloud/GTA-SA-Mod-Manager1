package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Produces loose model files and PNGs with the exact texture aliases written into their DFFs. */
final class LooseModPreparer {
    static boolean supportedModel(ModPackInstaller.StagedItem item,Set<String> inventory){
        String target=item.item.targetPath;
        if(!target.equals(ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")&&
            !target.equals(ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta_int.img"))return false;
        String leaf=ModClassifier.leaf(item.item.archivePath).toLowerCase(Locale.ROOT);
        return leaf.matches("[a-z0-9_\\-]{1,19}\\.dff")&&inventory.contains(target.substring(ModPackInstallPlan.IMG_RESOURCE_PREFIX.length())+"|"+leaf);
    }

    static List<ModPackInstaller.StagedItem> candidates(List<ModPackInstaller.StagedItem> staged,Set<String> inventory){
        List<ModPackInstaller.StagedItem> result=new ArrayList<>();
        for(ModPackInstaller.StagedItem item:staged){
            String target=item.item.targetPath;
            if(supportedModel(item,inventory)||target.equals(ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3")||
                target.equals(ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta_int"))result.add(item);
        }
        return result;
    }

    static List<ModPackInstaller.StagedItem> build(List<ModPackInstaller.StagedItem> staged,
            TextureReferenceResolver.Result resolution,File stage,Set<String> inventory)throws IOException{
        String root="modloader/samm-"+UUID.randomUUID().toString()+"/";
        List<ModPackInstaller.StagedItem> result=new ArrayList<>();
        Set<String> targets=new HashSet<>();
        Set<String> needed=new HashSet<>();
        for(Map<String,String> map:resolution.sourceRenames.values())for(String name:map.values())
            needed.add(name.toLowerCase(Locale.ROOT));
        int index=0;
        for(ModPackInstaller.StagedItem item:staged){
            OperationProgress.report("Preparando archivos individuales",index++,staged.size());
            String leaf=ModClassifier.leaf(item.item.archivePath).toLowerCase(Locale.ROOT);
            if(supportedModel(item,inventory)&&!resolution.shouldSkipDff(item.item.archivePath)){
                add(result,targets,item,root+"models/"+leaf,item.stagedFile);
            }else if(item.item.targetPath.startsWith(ModPackInstallPlan.TEXDB_IMPORT_PREFIX)){
                Map<String,String> renames=resolution.renameMapFor(item.item.archivePath);
                if(renames.isEmpty())continue; // only textures actually referenced by retained models
                List<RenderWareTxdDecoder.Texture> textures;
                if(leaf.endsWith(".txd"))textures=RenderWareTxdDecoder.read(item.stagedFile);
                else if(leaf.endsWith(".png"))textures=Collections.singletonList(PngTextureDecoder.read(item.stagedFile,leaf.substring(0,leaf.length()-4)));
                else continue;
                for(RenderWareTxdDecoder.Texture texture:textures){
                    String alias=renames.get(texture.name.toLowerCase(Locale.ROOT));
                    if(alias==null)continue;
                    alias=alias.toLowerCase(Locale.ROOT);
                    if(!alias.matches("[a-z0-9_]{1,32}"))throw new IOException("Alias inválido.");
                    File png=new File(stage,"loose-"+alias+".png");
                    if(png.exists())throw new IOException("Alias de textura duplicado: "+alias);
                    if(leaf.endsWith(".png"))java.nio.file.Files.copy(item.stagedFile.toPath(),png.toPath());
                    else writePng(texture,png);
                    add(result,targets,item,root+"textures/"+alias+".png",png);
                    needed.remove(alias);
                }
            }
        }
        if(!needed.isEmpty())throw new IOException("No se pudieron preparar todas las texturas requeridas: "+needed);
        return result;
    }

    private static void add(List<ModPackInstaller.StagedItem> items,Set<String> targets,
        ModPackInstaller.StagedItem source,String path,File file)throws IOException{
        if(!targets.add(path)||file.length()<=0)throw new IOException("Recurso individual duplicado o vacío: "+path);
        items.add(new ModPackInstaller.StagedItem(new ModPackInstallPlan.InstallItem(
            source.item.archivePath,path,source.item.moduleId,"LOOSE_GRAPHICS",file.length()),file));
    }

    static void writePng(RenderWareTxdDecoder.Texture tex,File output)throws IOException{
        // Stream compressed rows to a temporary file; no full uncompressed image buffer.
        File compressed=File.createTempFile("samm-png-",".z",output.getParentFile());
        try{
            try(DeflaterOutputStream out=new DeflaterOutputStream(new BufferedOutputStream(new FileOutputStream(compressed)))){
                byte[] row=new byte[1+4*tex.width];
                for(int y=0;y<tex.height;y++){
                    int pos=1;
                    for(int x=0;x<tex.width;x++){
                        int pixel=tex.argb[y*tex.width+x];
                        row[pos++]=(byte)(pixel>>>16);row[pos++]=(byte)(pixel>>>8);
                        row[pos++]=(byte)pixel;row[pos++]=(byte)(pixel>>>24);
                    }
                    out.write(row);
                }
            }
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(output)))){
                out.write(new byte[]{(byte)137,80,78,71,13,10,26,10});
                ByteArrayOutputStream header=new ByteArrayOutputStream();
                DataOutputStream h=new DataOutputStream(header);
                h.writeInt(tex.width);h.writeInt(tex.height);h.write(new byte[]{8,6,0,0,0});
                chunk(out,"IHDR",header.toByteArray(),13);
                try(InputStream in=new BufferedInputStream(new FileInputStream(compressed))){
                    byte[] data=new byte[65536];int n;
                    while((n=in.read(data))!=-1)chunk(out,"IDAT",data,n);
                }
                chunk(out,"IEND",new byte[0],0);
            }
        }finally{compressed.delete();}
    }
    private static void chunk(DataOutputStream out,String name,byte[] bytes,int size)throws IOException{
        byte[] type=name.getBytes(StandardCharsets.US_ASCII);CRC32 crc=new CRC32();
        crc.update(type);crc.update(bytes,0,size);
        out.writeInt(size);out.write(type);out.write(bytes,0,size);out.writeInt((int)crc.getValue());
    }
}
