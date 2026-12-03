package com.samodmanager.app;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.stream.Stream;

public class SaveGameProbeTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("samm-save-probe");
        try{
            Files.createDirectories(root.resolve("files"));
            Files.write(root.resolve("files/GTASAsf1.b"),new byte[]{1,2,3});
            Files.createDirectories(root.resolve("Save Games"));
            Files.write(root.resolve("Save Games/slot02.sav"),new byte[]{4,5});
            Files.createDirectories(root.resolve("Photos"));
            Files.write(root.resolve("Photos/GTASAsf3.b"),new byte[]{6});
            Files.createDirectories(root.resolve("saves"));
            Files.write(root.resolve("saves/ReadMe.txt"),"help".getBytes(StandardCharsets.UTF_8));

            String report=SaveGameProbe.inspect(root);
            check(report.contains("Partidas encontradas: 2"),"find two supported save files");
            check(report.contains("files/GTASAsf1.b"),"find GTA SA standard save filename");
            check(report.contains("Save Games/slot02.sav"),"find save extension in save folder");
            check(!report.contains("Photos/GTASAsf3.b"),"ignore files under Photos");
            check(report.contains("solo se consultaron nombres y tamaños"),"metadata-only inspection");
            check(report.contains("No se creó, copió, reemplazó ni eliminó"),"read-only behavior");

            String missing=SaveGameProbe.inspect(root.resolve("missing"));
            check(missing.contains("no existe o no es accesible"),"report missing game data directory");
            System.out.println("7 save-game probe checks passed");
        }finally{
            try(Stream<Path> walk=Files.walk(root)){
                walk.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});
            }
        }
    }
}
