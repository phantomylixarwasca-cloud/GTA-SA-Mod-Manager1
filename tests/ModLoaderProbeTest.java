package com.samodmanager.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public class ModLoaderProbeTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("samm-modloader-test");
        try{
            Path config=root.resolve("configs/ModLoaderCore.ini");
            Files.createDirectories(config.getParent());
            Files.write(config,"[General]\nenabled=true\n".getBytes(StandardCharsets.UTF_8));
            Files.createDirectories(root.resolve("files/ModLoader/mods"));
            String report=ModLoaderProbe.inspect(root);
            check(report.contains("ModLoaderCore.ini: ENCONTRADO"),"find ModLoader config");
            check(report.contains("enabled=true"),"read config contents");
            check(report.contains("files/ModLoader"),"discover likely loader directory");
            check(report.contains("no son destinos confirmados"),"do not claim guessed folders as install targets");
            check(report.contains("No se creó, modificó ni eliminó"),"read-only probe");

            Path missing=Files.createTempDirectory("samm-modloader-missing");
            String absent=ModLoaderProbe.inspect(missing);
            check(absent.contains("ModLoaderCore.ini: NO ENCONTRADO"),"report missing config");
            check(absent.contains("no se asigna una carpeta de instalación"),"do not invent install path");
            System.out.println("7 ModLoader probe checks passed");
        }finally{
            try(java.util.stream.Stream<Path> walk=Files.walk(root)){
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});
            }
        }
    }
}
