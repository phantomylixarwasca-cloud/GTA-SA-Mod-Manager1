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
        check(find(main,"Cars/infernus.dff")==null,"loose DFF not copied into AML/CLEO");
        check(main.skippedSelected>=2,"unsupported main resources counted");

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

        System.out.println("13 modpack install-plan checks passed");
    }
}
