package com.samodmanager.app;
public class ModClassifierTest {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static byte[] rw(int t){byte[] a=new byte[12];a[0]=(byte)t;return a;}
    static void destination(String path,byte[] header,String expected,String message){
        check(ModClassifier.classify(path,header).destination.equals(expected),message);
    }
    public static void main(String[] args){
        destination("pack/cars/gta3.img/infernus.dff",rw(16),"texdb/gta3.img / infernus.dff","gta3 Android container");
        check(ModClassifier.classify("cars/infernus.dff",rw(16)).confidence.equals("REVISAR"),"unknown IMG");
        destination("x/anim/ped.ifp","ANP3".getBytes(),"anim/ped.ifp","standalone ped animation");
        check(ModClassifier.classify("x/anim/run.ifp","ANP3".getBytes()).confidence.equals("REVISAR"),"ambiguous IFP in anim folder");
        destination("x/gta3.img/bomber.ifp","ANPK".getBytes(),"texdb/gta3.img / bomber.ifp","IFP inside gta3 IMG");
        destination("pack/anim.img/walk.dff",rw(16),"anim/anim.img / walk.dff","animation IMG path");
        destination("pack/cuts.img/scene.ifp","ANPK".getBytes(),"anim/cuts.img / scene.ifp","cutscene animation IMG path");
        destination("pack/texdb/gta_int.img/interior.dff",rw(16),"texdb/gta_int.img / interior.dff","interior IMG path");
        destination("pack/player.img/cj.dff",rw(16),"texdb/player.img / cj.dff","player IMG path");
        destination("pack/cutscene.img/prop.dff",rw(16),"texdb/cutscene.img / prop.dff","cutscene IMG path");
        check(ModClassifier.classify("texdb/gta3/gta3.dxt.dat",new byte[0]).category.equals("Caché texdb"),"mobile cache");
        check(ModClassifier.classify("data/handling.cfg",new byte[0]).destination.equals("data/handling.cfg"),"known config");
        check(ModClassifier.classify("x/../evil.dff",rw(16)).confidence.equals("BLOQUEADO"),"zip traversal");
        check(ModClassifier.classify("x\\..\\evil.dff",rw(16)).confidence.equals("BLOQUEADO"),"backslash traversal");
        check(ModClassifier.classify("fake.dff",new byte[0]).confidence.equals("REVISAR"),"bad header");
        check(ModClassifier.classify("x/mod.so",new byte[0]).confidence.equals("REVISAR"),"native plugin");
        check(ModClassifier.classify("pack/textures/road.png",new byte[0]).confidence.equals("REVISAR"),"ambiguous texture");
        check(ModClassifier.classify("Evo1.png",new byte[0]).confidence.equals("INFO"),"Evo1 preview image");
        check(ModClassifier.classify("Evo2.png",new byte[0]).confidence.equals("INFO"),"Evo2 preview image");
        check(ModClassifier.classify("screenshots/front_view.png",new byte[0]).confidence.equals("INFO"),"screenshot folder image");
        check(ModClassifier.classify("docs/overview.jpg",new byte[0]).confidence.equals("INFO"),"documentation image");
        check(ModClassifier.classify("sentinel.png",new byte[0]).confidence.equals("REVISAR"),"ambiguous root image stays review");
        check(ModClassifier.classify("license.txt",new byte[0]).confidence.equals("INFO"),"license document");
        check(ModClassifier.classify("changelog.md",new byte[0]).confidence.equals("INFO"),"changelog document");
        ModClassifier.Result sourceTexture=ModClassifier.classify(
            "GTA SA Modpack/Optional/HD Texture For CJ House/import to gta_int.txt/kitchen/wall1.png",new byte[0]);
        check(sourceTexture.category.equals("Textura fuente"),"classify texture source from mod texture folder");
        check(sourceTexture.confidence.equals("REVISAR"),"source PNG requires conversion review");
        check(sourceTexture.destination.contains("texdb/gta_int.img"),"infer gta_int TEXDB base from import folder");
        check(sourceTexture.reason.contains("No se instala como PNG"),"do not copy source PNG as game texture");
        check(ModClassifier.classify("Pack/18+ Bills/bill01.png",new byte[0]).category.equals("Textura fuente"),
            "bill artwork is recognized as a source texture");
        check(ModClassifier.classify("Pack/18+ Paintings/painting01.png",new byte[0]).category.equals("Textura fuente"),
            "painting artwork is recognized as a source texture");
        check(ModClassifier.classify("Pack/Optional/New Radar/Import To TXD.TXT (With Alpha)/radar01.png",new byte[0]).category.equals("Textura fuente"),
            "radar alpha PNGs are recognized as source textures");
        check(ModClassifier.classify("Pack/Optional/New Radar/Import To GTA3.TXT (Without Alpha)/radar02.png",new byte[0]).destination.contains("texdb/gta3.img"),
            "radar GTA3 import instructions provide the suggested base");
        ModClassifier.Result skinDff=ModClassifier.classify(
            "GtasaMobile18+ModPack/Skins/Replace In Gta3.img/fam1.dff",rw(16));
        check(skinDff.destination.equals("texdb/gta3.img / fam1.dff"),
            "Replace In Gta3.img author folder maps a skin DFF to gta3.img");
        check(skinDff.confidence.equals("PROBABLE"),
            "explicit skin DFF container is recognized without an OBB inventory");
        ModClassifier.Result skinTxd=ModClassifier.classify(
            "GtasaMobile18+ModPack/Skins/Import To Gta3.txt/fam1.txd",rw(22));
        check(skinTxd.destination.contains("texdb/gta3.img"),
            "Import To Gta3.txt author folder provides the TXD TEXDB target");
        check(skinTxd.confidence.equals("REVISAR"),
            "TXD remains review-only until TEXDB conversion and cache validation");
        ModClassifier.Result interiorDff=ModClassifier.classify(
            "GtasaMobile18+ModPack/Import To Gta_Int.txt/interior.dff",rw(16));
        check(interiorDff.destination.equals("texdb/gta_int.img / interior.dff"),
            "Import To Gta_Int.txt maps an interior DFF to gta_int.img");
        check(ModClassifier.classify("mod/preview/wall1.png",new byte[0]).confidence.equals("INFO"),"preview image excluded");
        check(ModClassifier.classify("mod/textures/normal.dds",new byte[0]).category.equals("Textura fuente"),"DDS source texture");
        check(ModClassifier.classify("pack/Photos/gameplay.jpg",new byte[0]).confidence.equals("SKIP"),"Photos images excluded completely");
        check(ModClassifier.classify("pack/Photos/notes.txt",new byte[0]).confidence.equals("SKIP"),"all file types under Photos excluded");
        check(ModClassifier.classify("pack/Save Games/GTASAsf1.b",new byte[0]).confidence.equals("SAVE"),"savegame detected in save folder");
        check(ModClassifier.classify("GTASAsf2.b",new byte[0]).confidence.equals("SAVE"),"standard GTA save filename detected");
        check(ModClassifier.classify("pack/saves/readme.txt",new byte[0]).confidence.equals("INFO"),"documentation in save folder is not a savegame");
        System.out.println("35 classifier cases passed");
    }
}
