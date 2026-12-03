package com.samodmanager.app;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

public class SaveGameManagerTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void expectFailure(IOAction action,String message)throws Exception{
        boolean failed=false;try{action.run();}catch(IOException expected){failed=true;}
        check(failed,message);
    }
    interface IOAction{void run()throws Exception;}

    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("samm-save-manager");
        Path files=root.resolve("files");Files.createDirectories(files);
        Path target=files.resolve("GTASAsf10.b");
        byte[] oldData=new byte[]{1,2,3,4},newData=new byte[]{9,8,7,6,5};
        Files.write(target,oldData);
        File backupDir=root.resolve("private-backups").toFile();
        try{
            List<SaveGameManager.SaveEntry> found=SaveGameManager.find(root);
            check(found.size()==1,"find one standard save");
            check(found.get(0).name.equals("GTASAsf10.b"),"preserve detected slot name");
            SaveGameManager.BackupBatch batch=SaveGameManager.backupAll(found,backupDir);
            check(batch.backups.size()==1&&batch.errors.isEmpty(),"create local backup");
            List<File> backups=SaveGameManager.listBackups(backupDir);
            check(backups.size()==1,"list local backup");
            SaveGameManager.RestoreResult restored=SaveGameManager.restore(
                new ByteArrayInputStream(newData),"GTASAsf10.b",root,backupDir);
            check(Arrays.equals(Files.readAllBytes(target),newData),"replace selected slot");
            check(restored.backup!=null&&Arrays.equals(Files.readAllBytes(restored.backup.toPath()),oldData),
                "automatically back up overwritten slot");
            SaveGameManager.restoreBackup(backups.get(0),root,backupDir);
            check(Arrays.equals(Files.readAllBytes(target),oldData),"restore local backup");
            SaveGameManager.RestoreResult newSlot=SaveGameManager.restore(
                new ByteArrayInputStream(newData),"GTASAsf2.b",root,backupDir);
            check(Files.exists(files.resolve("GTASAsf2.b"))&&newSlot.backup==null,"import new slot without overwriting");
            ByteArrayOutputStream exported=new ByteArrayOutputStream();
            SaveGameManager.copyToOutput(target.toFile(),exported);
            check(Arrays.equals(exported.toByteArray(),oldData),"export exact save bytes");
            check(SaveGameManager.canonicalSaveName("gtasasf12.B").equals("GTASAsf12.b"),"canonicalize case safely");
            check(SaveGameManager.canonicalSaveName("../GTASAsf1.b")==null,"reject path traversal");
            expectFailure(()->SaveGameManager.restore(new ByteArrayInputStream(new byte[0]),"GTASAsf3.b",root,backupDir),"reject empty save");
            expectFailure(()->SaveGameManager.restore(new ByteArrayInputStream(new byte[1]),"../GTASAsf3.b",root,backupDir),"reject invalid name");
            byte[] oversized=new byte[(int)SaveGameManager.MAX_SAVE_BYTES+1];
            expectFailure(()->SaveGameManager.restore(new ByteArrayInputStream(oversized),"GTASAsf3.b",root,backupDir),"reject oversized save");
            System.out.println("11 save-game manager checks passed");
        }finally{
            try(Stream<Path> walk=Files.walk(root)){
                walk.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});
            }
        }
    }
}
