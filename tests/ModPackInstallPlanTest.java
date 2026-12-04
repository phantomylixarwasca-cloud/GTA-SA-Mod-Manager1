package com.samodmanager.app;

import java.util.*;

public class ModPackInstallPlanTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static ModPackInstallPlan.ArchiveEntry e(String path,long size){return new ModPackInstallPlan.ArchiveEntry(path,size);}
    static ModPackInstallPlan.InstallItem find(ModPackInstallPlan.Result result,String target){
        for(ModPackInstallPlan.InstallItem item:result.files)if(item.targetPath.equals(target))return item;
        return null;
    }
    static List<ModPackInstallPlan.ArchiveEntry> sample(){
        return Arrays.asList(
            e("GTA SA Modpack/Cleo Mods/Cheats.csi",100),
            e("GTA SA Modpack/Cleo Mods/Cheats.fxt",50),
            e("GTA SA Modpack/Cleo Mods/Unpaired.fxt",20),
            e("GTA SA Modpack/Photos/Screenshot.jpg",500),
            e("GTA SA Modpack/Save Games/GTASAsf1.b",200),
            e("GTA SA Modpack/Cars/infernus.dff",300),
            e("GTA SA Modpack/Cars/infernus.txd",400),
            e("GTA SA Modpack/Nude CJ/CJ BD/player.img",1000),
            e("GTA SA Modpack/Nude CJ/CJ BD/player/player.pvr.dat",1100),
            e("GTA SA Modpack/Nude CJ/CJ BD/player/player.pvr.tmb",1200),
            e("GTA SA Modpack/Nude CJ/CJ BD/player/player.pvr.toc",1300),
            e("GTA SA Modpack/Nude CJ/CJ HD/player.img",2000),
            e("GTA SA Modpack/Nude CJ/CJ HD/player/player.pvr.dat",2100),
            e("GTA SA Modpack/Nude CJ/CJ HD/player/player.pvr.tmb",2200),
            e("GTA SA Modpack/Nude CJ/CJ HD/player/player.pvr.toc",2300),
            e("GTA SA Modpack/Optional/HD Texture For CJ House/import to gta3.txt/wall.png",300)
        );
    }
    public static void main(String[] args)throws Exception{
        ModPackInstallPlan.Result main=ModPackInstallPlan.build(sample(),new HashSet<>(Arrays.asList("main")));
        check(main.scriptFiles==2,"paired CLEO script and FXT included");
        check(main.fileSwapFiles==0,"optional player module not selected");
        check(find(main,"Cheats.csi")!=null&&find(main,"Cheats.fxt")!=null,"CLEO scripts map to CLEO root");
        check(find(main,"Unpaired.fxt")==null,"unpaired FXT excluded");
        check(find(main,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")!=null,
            "Cars DFF and TXD are staged for IMG integration rather than copied loose into AML/CLEO");
        check(main.imgResourceFiles==1,"vehicle DFF is assigned to gta3.img");
        check(main.txdFiles==1&&main.pngFiles==0&&main.texdbImportFiles==1&&find(main,ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3")!=null,
            "vehicle TXD is routed to the gta3 TEXDB importer instead of IMG");
        ModPackInstallPlan.Result withPng=ModPackInstallPlan.build(sample(),
            new HashSet<>(Arrays.asList("main","optional:hd-texture-for-cj-house")));
        check(withPng.txdFiles==1&&withPng.pngFiles==1&&withPng.texdbImportFiles==2,
            "optional HD CJ-house PNG source is routed to TEXDB when its optional module is selected");
        check(main.skippedSelected>=1,"unsupported main resources counted");

        Set<String> selected=new HashSet<>(Arrays.asList("main","variant:nude-cj:bd"));
        ModPackInstallPlan.Result bd=ModPackInstallPlan.build(sample(),selected);
        check(bd.scriptFiles==2&&bd.fileSwapFiles==4,"BD variant adds IMG and complete PVR group");
        check(find(bd,"texdb/player.img")!=null,"player IMG mapped to CLEO file swap");
        check(find(bd,"texdb/player/player.pvr.dat")!=null,"player PVR data mapped");
        check(find(bd,"texdb/player/player.pvr.tmb")!=null,"player PVR TMB mapped");
        check(find(bd,"texdb/player/player.pvr.toc")!=null,"player PVR TOC mapped");
        check(find(bd,"texdb/playerhi/playerhi.pvr.dat")==null,"unselected HD variant excluded");

        boolean conflict=false;
        try{
            ModPackInstallPlan.build(sample(),new HashSet<>(Arrays.asList("main","variant:nude-cj:bd","variant:nude-cj:hd")));
        }catch(java.io.IOException expected){conflict=true;}
        check(conflict,"mutually exclusive variants cannot target the same file");

        List<ModPackInstallPlan.ArchiveEntry> incomplete=Arrays.asList(
            e("Pack/Nude CJ/CJ BD/player.img",100),
            e("Pack/Nude CJ/CJ BD/player/player.pvr.dat",100),
            e("Pack/Nude CJ/CJ BD/player/player.pvr.toc",100)
        );
        boolean rejected=false;
        try{ModPackInstallPlan.build(incomplete,Collections.singleton("variant:nude-cj:bd"));}
        catch(java.io.IOException expected){rejected=true;}
        check(rejected,"incomplete TEXDB group rejected");

        List<ModPackInstallPlan.ArchiveEntry> resources=Arrays.asList(
            e("Pack/Cars/infernus.dff",300),
            e("Pack/Cars/infernus.txd",400),
            e("Pack/Animations/ped.ifp",500),
            e("Pack/Cars/unknown.dff",600)
        );
        Set<String> inventory=new HashSet<>(Arrays.asList(
            "texdb/gta3.img|infernus.dff",
            "texdb/gta3.img|infernus.txd",
            "anim/anim.img|ped.ifp"
        ));
        ModPackInstallPlan.Result resourcePlan=ModPackInstallPlan.build(resources,Collections.singleton("main"),inventory);
        check(resourcePlan.imgResourceFiles==3&&resourcePlan.txdFiles==1,
            "DFF and IFP assets are assigned to IMG while TXD is assigned to TEXDB");
        check(find(resourcePlan,ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3")!=null,
            "TXD gets a dedicated TEXDB import target");
        check(resourcePlan.imgContainerCount==2,"resources are grouped into two IMG containers");
        check(find(resourcePlan,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")!=null,"vehicle model and texture target gta3.img");
        check(find(resourcePlan,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"anim/anim.img")!=null,"animation targets anim.img");
        check(resourcePlan.inventoryEntries==3,"inventory entry count is reported");
        check(resourcePlan.knownReplacements==2&&resourcePlan.plannedNewEntries==1,
            "known IMG replacements and new IMG entries are distinguished without counting TXD as IMG");
        check(resourcePlan.dffCandidates==2&&resourcePlan.txdCandidates==1&&resourcePlan.ifpCandidates==1,
            "detected DFF TXD and IFP candidates are counted separately");
        check(resourcePlan.skippedSelected==0,"vehicle DFF without a base name is planned as a new IMG entry");

        List<ModPackInstallPlan.ArchiveEntry> authorDirectedSkins=Arrays.asList(
            e("GtasaMobile18+ModPack/Skins/Replace In Gta3.img/bfori.dff",300),
            e("GtasaMobile18+ModPack/Skins/Import To Gta3.txt/bfori.txd",400),
            e("GtasaMobile18+ModPack/Import To Gta_Int.txt/interior.dff",250)
        );
        Set<String> authorDirectedInventory=new HashSet<>(Arrays.asList(
            "texdb/gta3.img|bfori.dff",
            "texdb/gta3.img|bfori.txd",
            "texdb/gta_int.img|interior.dff"
        ));
        ModPackInstallPlan.Result directed=ModPackInstallPlan.build(
            authorDirectedSkins,Collections.singleton("main"),authorDirectedInventory);
        check(directed.imgResourceFiles==2&&directed.txdFiles==1&&directed.knownReplacements==2,
            "author folder instructions route DFF to IMG and TXD to TEXDB");
        check(directed.imgContainerCount==2,"explicit GTA3 and GTA_INT hints produce two IMG targets");
        check(find(directed,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")!=null,
            "Replace In Gta3.img maps the DFF to gta3.img");
        check(find(directed,ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3")!=null,
            "Import To Gta3.txt maps the TXD to the gta3 TEXDB cache");
        check(find(directed,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta_int.img")!=null,
            "Import To Gta_Int.txt maps to gta_int.img");

        ModPackInstallPlan.Result directedWithoutInventory=ModPackInstallPlan.build(
            authorDirectedSkins,Collections.singleton("main"),Collections.emptySet());
        check(directedWithoutInventory.imgResourceFiles==2&&directedWithoutInventory.txdFiles==1,
            "explicit IMG and TEXDB folder names work even when the saved OBB inventory is empty");
        check(find(directedWithoutInventory,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")!=null,
            "explicit GTA3 hint wins over generic Skins-to-player inference");
        check(find(directedWithoutInventory,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta_int.img")!=null,
            "explicit GTA_INT hint works without inventory");

        List<ModPackInstallPlan.ArchiveEntry> diagnosticEntries=Arrays.asList(
            e("Pack/18+ Bills/bill01.png",10),
            e("Pack/18+ Paintings/painting01.png",10),
            e("Pack/data/mainV1.scm",100),
            e("Pack/data/script/mainV1.scm",100),
            e("Pack/data/scriptv1.img",100),
            e("Pack/data/script/scriptv1.img",100)
        );
        ModPackInstallPlan.Result diagnostic=ModPackInstallPlan.build(
            diagnosticEntries,Collections.singleton("main"));
        check(diagnostic.textureSourceCandidates==2&&diagnostic.pngFiles==2&&diagnostic.texdbImportFiles==2,
            "source PNG assets are classified and routed to TEXDB instead of being skipped");
        check(find(diagnostic,ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta3")!=null&&
            find(diagnostic,ModPackInstallPlan.TEXDB_IMPORT_PREFIX+"gta_int")!=null,
            "bills and paintings folder hints select their intended GTA mobile texture caches");
        check(diagnostic.missionScriptFiles==4,"SCM and mission IMG replacements are identified but not installed");

        Set<String> ambiguousInventory=new HashSet<>(Arrays.asList(
            "texdb/gta3.img|same.dff","texdb/gta_int.img|same.dff"
        ));
        ModPackInstallPlan.Result ambiguous=ModPackInstallPlan.build(
            Collections.singletonList(e("Pack/same.dff",300)),Collections.singleton("main"),ambiguousInventory);
        check(ambiguous.imgResourceFiles==0&&ambiguous.skippedSelected==1,
            "duplicate names in multiple IMG containers are not guessed");

        List<ModPackInstallPlan.ArchiveEntry> inferred=Arrays.asList(
            e("Pack/Cars/newcar.dff",300),e("Pack/Cars/newcar.txd",400),
            e("Pack/Animations/run.ifp",500),e("Pack/Unknown/fx.dff",200),
            e("Pack/texdb/gta_int.img/interior.dff",250)
        );
        ModPackInstallPlan.Result inferredPlan=ModPackInstallPlan.build(inferred,Collections.singleton("main"));
        check(inferredPlan.imgResourceFiles==3&&inferredPlan.txdFiles==1,
            "DFF/IFP use IMG hints while TXD uses the matching TEXDB cache");
        check(find(inferredPlan,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta3.img")!=null,
            "Cars folder infers gta3.img for new vehicle assets");
        check(find(inferredPlan,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"anim/anim.img")!=null,
            "Animations folder infers anim.img for new IFP assets");
        check(find(inferredPlan,ModPackInstallPlan.IMG_RESOURCE_PREFIX+"texdb/gta_int.img")!=null,
            "explicit gta_int IMG path takes precedence");
        check(inferredPlan.unmappedImgResources==1,"unknown folder remains excluded instead of guessed");

        System.out.println("28 modpack install-plan checks passed");
    }
}
