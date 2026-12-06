package com.samodmanager.app;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class LooseModPreparerTest {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("loose-mod-test").toFile();
        try{
            File png=new File(dir,"texture.png");
            int[] pixels={0xffff0000,0x8000ff00,0x000000ff,0xffffffff};
            LooseModPreparer.writePng(new RenderWareTxdDecoder.Texture("source",2,2,pixels),png);
            RenderWareTxdDecoder.Texture decoded=PngTextureDecoder.read(png,"source");
            check(Arrays.equals(pixels,decoded.argb),"RGBA PNG roundtrip");
            File dff=new File(dir,"model.dff");Files.write(dff.toPath(),new byte[]{1,2,3});
            ModPackInstaller.StagedItem model=new ModPackInstaller.StagedItem(
                new ModPackInstallPlan.InstallItem("Skins/model.dff",ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img","main","IMG_RESOURCE",3),dff);
            ModPackInstaller.StagedItem source=new ModPackInstaller.StagedItem(
                new ModPackInstallPlan.InstallItem("Skins/source.png",ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3","main","TEXDB_IMPORT",png.length()),png);
            Set<String> inventory=Collections.singleton("texdb/gta3.img|model.dff");
            Map<String,Map<String,String>> aliases=new HashMap<>();aliases.put("skins/source.png",Collections.singletonMap("source","m12345678_source"));
            TextureReferenceResolver.Result audit=new TextureReferenceResolver.Result(aliases,Collections.emptyMap(),Collections.emptySet(),Collections.emptyMap(),Collections.emptyList(),1,1,1,1,0);
            List<ModPackInstaller.StagedItem> result=LooseModPreparer.build(Arrays.asList(model,source),audit,dir,inventory);
            check(result.size()==2,"one loose model and referenced PNG");
            check(result.get(0).item.targetPath.matches("modloader/samm-[0-9a-f-]{36}/models/model\\.dff"),"model destination");
            check(result.get(1).item.targetPath.endsWith("/textures/m12345678_source.png"),"alias preserved");
            check(Arrays.equals(pixels,PngTextureDecoder.read(result.get(1).stagedFile,"alias").argb),"pixels unchanged");
            check(!LooseModPreparer.supportedModel(model,Collections.emptySet()),"new model IDs not claimed supported");
            System.out.println("Loose Mod Loader PNG and destination checks passed");
        }finally{TexdbTxdImporterTest.deleteTree(dir);}
    }
}
