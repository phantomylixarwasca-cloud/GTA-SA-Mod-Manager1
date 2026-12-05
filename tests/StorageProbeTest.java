package com.samodmanager.app;

import java.io.IOException;
import java.util.Set;

public class StorageProbeTest {
    static void check(boolean ok,String message){
        if(!ok)throw new AssertionError(message);
    }

    public static void main(String[] args)throws Exception{
        String report="OBB scan\\n"+
            "@@SAMM_INV_COUNT@@2\\n"+
            "@@SAMM_INV@@texdb/gta3.img|bfori.dff\\n"+
            "@@SAMM_INV@@texdb/gta3.img|bfybe.dff\\n";
        Set<String> inventory=StorageProbe.parseInventoryReport(report);
        check(inventory.size()==2,"both IMG resource records are parsed");
        check(StorageProbe.hasContainerEntries(inventory,"texdb/gta3.img"),
            "the required gta3 IMG container is recognized");
        check(!StorageProbe.hasContainerEntries(inventory,"texdb/player.img"),
            "a missing container is not reported as available");

        boolean mismatch=false;
        try{
            StorageProbe.parseInventoryReport("@@SAMM_INV_COUNT@@2\\n"+
                "@@SAMM_INV@@texdb/gta3.img|bfori.dff\\n");
        }catch(IOException expected){mismatch=true;}
        check(mismatch,"truncated inventory is rejected");

        boolean missingCount=false;
        try{
            StorageProbe.parseInventoryReport("@@SAMM_INV@@texdb/gta3.img|bfori.dff\\n");
        }catch(IOException expected){missingCount=true;}
        check(missingCount,"reports without a declared inventory count are rejected");

        System.out.println("StorageProbe inventory checks passed");
    }
}
