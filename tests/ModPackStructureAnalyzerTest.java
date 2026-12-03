package com.samodmanager.app;

import java.util.*;

public class ModPackStructureAnalyzerTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static ModPackStructureAnalyzer.Module find(ModPackStructureAnalyzer.Result result,String id){
        for(ModPackStructureAnalyzer.Module module:result.modules)if(module.id.equals(id))return module;
        return null;
    }
    public static void main(String[] args){
        List<String> paths=Arrays.asList(
            "GtasaMobile18+ModPack/Controls.txt",
            "GtasaMobile18+ModPack/Cleo Mods/First person.csa",
            "GtasaMobile18+ModPack/18+ Bills/bill01.png",
            "GtasaMobile18+ModPack/Photos/Screenshot.jpg",
            "GtasaMobile18+ModPack/Photos/notes.txt",
            "GtasaMobile18+ModPack/Optional/HD Texture For CJ House/import to gta3.txt/road.png",
            "GtasaMobile18+ModPack/Optional/Retexture For The Big Spread Ranch/desn2_stud.txd",
            "GtasaMobile18+ModPack/Nude CJ/CJ BD/player.img",
            "GtasaMobile18+ModPack/Nude CJ/CJ HD/player.img",
            "GtasaMobile18+ModPack/Save Games/GTASAsf1.b",
            "GtasaMobile18+ModPack/GTASAsf2.b",
            "GtasaMobile18+ModPack/ReadMe.txt"
        );
        ModPackStructureAnalyzer.Result result=ModPackStructureAnalyzer.analyze(paths);
        check(result.photosIgnored==2,"all files under Photos are excluded");
        check(result.saveGameFiles==2,"save files detected by folder and GTA filename");
        check(result.optionalModuleCount()==4,"two Optional children plus BD/HD variants");
        check(result.coreFiles==3,"main module excludes photos, saves and documentation");
        ModPackStructureAnalyzer.Module main=find(result,"main");
        check(main!=null&&main.defaultSelected,"main content selected by default");
        ModPackStructureAnalyzer.Module optional=find(result,"optional:hd-texture-for-cj-house");
        check(optional!=null&&!optional.defaultSelected,"optional texture module off by default");
        ModPackStructureAnalyzer.Module bd=find(result,"variant:nude-cj:bd");
        ModPackStructureAnalyzer.Module hd=find(result,"variant:nude-cj:hd");
        check(bd!=null&&hd!=null,"Nude CJ variants separated");
        check(bd.conflictGroup.equals("nude-cj")&&hd.conflictGroup.equals("nude-cj"),"BD and HD are mutually exclusive");
        check(!bd.defaultSelected&&!hd.defaultSelected,"variants are not selected automatically");
        ModPackStructureAnalyzer.Module saves=find(result,"save-games");
        check(saves!=null&&saves.fileCount==2&&!saves.defaultSelected,"save games are independent");
        check(result.report().contains("Photos: 2 archivos excluidos automáticamente"),"Photos exclusion reported");
        check(!result.report().contains("Screenshot.jpg"),"photo paths are not exposed in report");
        System.out.println("15 modpack structure checks passed");
    }
}
