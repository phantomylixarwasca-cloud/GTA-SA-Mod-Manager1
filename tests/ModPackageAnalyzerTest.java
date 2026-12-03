package com.samodmanager.app;

import java.util.*;

public class ModPackageAnalyzerTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static byte[] rw(int type,int payload){
        byte[] h=new byte[24];
        h[0]=(byte)type;
        h[4]=(byte)payload;
        h[8]=3;h[9]=0x18;
        return h;
    }
    static ModPackageAnalyzer.Asset asset(String path,int type){
        return new ModPackageAnalyzer.Asset(path,64,rw(type,52));
    }
    public static void main(String[] args){
        List<ModPackageAnalyzer.Asset> vehicle=new ArrayList<>();
        vehicle.add(asset("Mitsubishi Evo/sentinel.dff",0x10));
        vehicle.add(asset("Mitsubishi Evo/Paint Jobs/sentinel.txd",0x16));
        for(int i=1;i<=6;i++)vehicle.add(asset("Mitsubishi Evo/Paint Jobs/sentinel"+i+".txd",0x16));
        Set<String> inventory=new HashSet<>();
        inventory.add("texdb/gta3.img|sentinel.dff");
        String report=ModPackageAnalyzer.analyze(vehicle,inventory);
        check(report.contains("PAQUETE «sentinel»"),"vehicle group");
        check(report.contains("Variantes numeradas: 6"),"six numbered TXD variants");
        check(report.contains("posibles paintjobs"),"paintjob inference is explicitly tentative");
        check(report.contains("existe en texdb/gta3.img"),"match against OBB inventory");
        check(report.contains("no se copiarán como si fueran cachés TEXDB")||report.contains("no equivalen directamente"),"no direct TXD-to-TEXDB copy");
        check(ModPackageAnalyzer.validDff(vehicle.get(0)),"valid DFF chunk header");
        check(ModPackageAnalyzer.validTxd(vehicle.get(1)),"valid TXD chunk header");

        ModPackageAnalyzer.Asset invalid=new ModPackageAnalyzer.Asset("bad.dff",16,rw(0x10,1000));
        check(!ModPackageAnalyzer.validDff(invalid),"reject declared chunk longer than file");
        String noInventory=ModPackageAnalyzer.analyze(vehicle,Collections.emptySet());
        check(noInventory.contains("Inventario OBB: no disponible"),"request OBB inventory when missing");
        check(noInventory.contains("Destino del DFF: pendiente de comparar"),"no guessed destination");

        List<ModPackageAnalyzer.Asset> orphan=Collections.singletonList(asset("standalone.txd",0x16));
        String orphanReport=ModPackageAnalyzer.analyze(orphan,inventory);
        check(orphanReport.contains("TXD independiente"),"standalone TXD");
        check(orphanReport.contains("No se encontró un DFF"),"no false DFF pairing");
        System.out.println("10 DFF/TXD package analysis cases passed");
    }
}
