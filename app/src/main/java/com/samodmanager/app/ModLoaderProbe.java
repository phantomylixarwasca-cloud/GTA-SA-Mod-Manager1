package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Read-only discovery of the installed Android ModLoader configuration and likely folders. */
final class ModLoaderProbe {
    private static final long MAX_CONFIG_BYTES=131072L;
    private static final int MAX_CONFIG_LINES=200;
    private static final int MAX_WALK_NODES=5000;

    private ModLoaderProbe(){}

    static String inspect(Path gameDataRoot){
        StringBuilder out=new StringBuilder("Detección de ModLoader · solo lectura\n");
        if(gameDataRoot==null){
            return out.append("Ruta de datos no disponible.\n").toString();
        }
        Path root=gameDataRoot.toAbsolutePath().normalize();
        out.append("Carpeta de datos: ").append(root).append("\n");
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(root)){
            return out.append("La carpeta de datos del juego no está disponible.\n")
                .append("No se infieren destinos de instalación.\n").toString();
        }

        Path config=root.resolve("configs").resolve("ModLoaderCore.ini");
        if(Files.isRegularFile(config,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(config)){
            out.append("\nModLoaderCore.ini: ENCONTRADO\n");
            try{
                long size=Files.size(config);
                out.append("Tamaño de configuración: ").append(size).append(" bytes\n");
                if(size>MAX_CONFIG_BYTES){
                    out.append("Contenido omitido: supera el límite de lectura de 128 KiB.\n");
                }else{
                    out.append("Contenido de configuración (solo lectura):\n");
                    int lines=0;
                    try(BufferedReader reader=Files.newBufferedReader(config,StandardCharsets.UTF_8)){
                        String line;
                        while(lines<MAX_CONFIG_LINES&&(line=reader.readLine())!=null){
                            out.append(String.format(Locale.ROOT,"%03d",lines+1)).append(" | ")
                                .append(line.length()>500?line.substring(0,500)+"…":line).append("\n");
                            lines++;
                        }
                        if(lines==MAX_CONFIG_LINES&&reader.readLine()!=null)
                            out.append("… contenido truncado tras ").append(MAX_CONFIG_LINES).append(" líneas.\n");
                    }
                }
            }catch(Exception e){
                out.append("No se pudo leer ModLoaderCore.ini: ").append(error(e)).append("\n");
            }
        }else{
            out.append("\nModLoaderCore.ini: NO ENCONTRADO en configs/.\n");
        }

        out.append("\nDirectorios candidatos encontrados (no son destinos confirmados):\n");
        LinkedHashSet<Path> candidates=new LinkedHashSet<>();
        int visited=0;
        try(java.util.stream.Stream<Path> paths=Files.walk(root,5)){
            Iterator<Path> iterator=paths.iterator();
            while(iterator.hasNext()&&visited<MAX_WALK_NODES){
                Path path=iterator.next();visited++;
                if(path.equals(root)||Files.isSymbolicLink(path)||
                    !Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))continue;
                String name=path.getFileName()==null?"":path.getFileName().toString().toLowerCase(Locale.ROOT);
                if(name.equals("mods")||name.equals("modloader")||name.equals("modloaderandroid")||
                    name.equals("cleo")||name.equals("aml")||name.equals("modloader_mods")){
                    candidates.add(path);
                }
            }
        }catch(Exception e){
            out.append("No se pudo completar la búsqueda de carpetas: ").append(error(e)).append("\n");
        }
        if(candidates.isEmpty()){
            out.append("No se encontraron carpetas con nombres conocidos de cargadores/mods.\n");
        }else{
            for(Path path:candidates){
                out.append("• ").append(path).append(" · escritura: ")
                    .append(Files.isWritable(path)?"sí":"no/no comprobable").append("\n");
            }
        }
        out.append("\nEstado: ");
        if(Files.isRegularFile(config,LinkOption.NOFOLLOW_LINKS)){
            out.append("configuración detectada; hay que validar su contenido y el destino que realmente consume el cargador.");
        }else{
            out.append("ModLoader no confirmado; no se asigna una carpeta de instalación.");
        }
        out.append("\nNo se creó, modificó ni eliminó ningún archivo.\n");
        return out.toString();
    }

    private static String error(Exception e){
        String message=e.getMessage();
        return e.getClass().getSimpleName()+(message==null?"":": "+(message.length()>180?message.substring(0,180):message));
    }
}
