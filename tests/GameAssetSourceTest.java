package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

public class GameAssetSourceTest {
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("game-assets").toFile();
        try{
            File base=new File(root,"base.apk"),split=new File(root,"split_data_main.apk");
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(base))){
                TexdbTxdImporterTest.zipEntry(zip,"AndroidManifest.xml",new byte[]{1});
            }
            File img=new File(root,"original.img");
            ImgV2PatcherTest.createImg(img);
            byte[] data=TexdbTxdImporterTest.baseListing("base_tex");
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(split))){
                TexdbTxdImporterTest.zipEntry(zip,"assets/texdb/gta3.img",Files.readAllBytes(img.toPath()));
                String prefix="assets/texdb/gta3/";
                TexdbTxdImporterTest.zipEntry(zip,prefix+"gta3.txt",
                    "\"base_tex\" width=1 height=1 png=00000000 img=00000000 streammode=1\n".getBytes(StandardCharsets.UTF_8));
                TexdbTxdImporterTest.zipEntry(zip,prefix+"gta3.dxt.dat",data);
                TexdbTxdImporterTest.zipEntry(zip,prefix+"gta3.dxt.toc",TexdbTxdImporterTest.toc(data.length,0));
                TexdbTxdImporterTest.zipEntry(zip,prefix+"gta3.dxt.tmb",data);
            }
            GameAssetSource assets=GameAssetSource.fromArchives("2.11 test",true,Arrays.asList(base,split));
            check(assets.apkBased&&assets.hasMain(),"split APK with no OBB is recognized");
            check(assets.inventory().contains("texdb/gta3.img|model.dff"),"IMG is inventoried inside split APK");
            check(assets.cachePrefix("gta3").equals("texdb/gta3/"),"original nested TEXDB path is retained");
            File replacement=ImgV2PatcherTest.resource(root,"new.dff",ImgV2PatcherTest.rw(0x10));
            File output=new File(root,"modified.img");
            ImgV2Patcher.patchFromAssets(assets,"texdb/gta3.img",Collections.singletonList(
                new ImgV2Patcher.Replacement("new.dff",replacement)),output);
            try(InputStream in=new FileInputStream(output)){
                check(ImgV2Inspector.readResourceNames(in,output.length()).contains("new.dff"),
                    "IMG is rebuilt directly from split APK");
            }
            File stage=new File(root,"stage");check(stage.mkdirs(),"stage created");
            File source=ImgV2PatcherTest.resource(root,"mod.txd",TexdbTxdImporterTest.txd("new_tex"));
            check(TexdbTxdImporter.readBaseTextureNamesFromAssets(assets,"gta3",stage).contains("base_tex"),
                "base manifest is read from split APK");
            List<TexdbTxdImporter.Output> converted=TexdbTxdImporter.patchFromAssets(assets,"gta3",
                Collections.singletonList(new TexdbTxdImporter.Source("mod.txd",source)),stage,Collections.emptySet());
            check(TexdbTxdImporterTest.find(converted,"texdb/gta3/gta3.txt")!=null,
                "new manifest preserves nested destination");
            check(TexdbTxdImporterTest.find(converted,"texdb/gta3/gta3.dxt.dat")!=null,
                "matching GPU cache is rebuilt");
            File duplicate=new File(root,"duplicate.apk");
            Files.copy(split.toPath(),duplicate.toPath());
            GameAssetSource ambiguous=GameAssetSource.fromArchives("ambiguous",true,Arrays.asList(split,duplicate));
            boolean rejected=false;
            try{ambiguous.hasMain();}catch(IOException expected){rejected=true;}
            check(rejected,"duplicate original resources are rejected");
            File loose=new File(root,"loose");File texdb=new File(loose,"texdb");check(texdb.mkdirs(),"loose root");
            Files.copy(img.toPath(),new File(texdb,"gta3.img").toPath());
            check(GameAssetSource.fromLoose(loose).hasMain(),"loose resource index can be read");
            System.out.println("GameAssetSource split APK / IMG / nested TEXDB checks passed");
        }finally{TexdbTxdImporterTest.deleteTree(root);}
    }
}
