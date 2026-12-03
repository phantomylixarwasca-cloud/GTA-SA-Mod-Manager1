package com.samodmanager.app;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Read-only search for GTA SA save files under the user-visible game data directory. */
final class SaveGameProbe {
    private static final int MAX_NODES=5000;
    private static final int MAX_RESULTS=50;
    private static final int MAX_DEPTH=8;

    private SaveGameProbe(){}

    static String inspect(Path gameDataRoot){
        StringBuilder out=new StringBuilder("Búsqueda de partidas guardadas · solo lectura\n");
        if(gameDataRoot==null)return out.append("Ruta de datos no disponible.\n").toString();
        Path root=gameDataRoot.toAbsolutePath().normalize();
        out.append("Carpeta examinada: ").append(root).append("\n");
        if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)){
            return out.append("La carpeta de datos no existe o no es accesible.\n")
                .append("No se infiere una ruta de instalación.\n").toString();
        }

        int visited=0,found=0,shown=0;
        boolean partial=false;
        try(Stream<Path> stream=Files.walk(root,MAX_DEPTH)){
            Iterator<Path> iterator=stream.iterator();
            while(iterator.hasNext()){
                Path path=iterator.next();
                if(++visited>MAX_NODES){partial=true;break;}
                if(path.equals(root)||Files.isSymbolicLink(path)||
                    !Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))continue;
                String relative=root.relativize(path).toString();
                if(ModClassifier.isPhotoFolderPath(relative))continue;
                if(!ModClassifier.isSaveGamePath(relative))continue;
                found++;
                if(shown<MAX_RESULTS){
                    shown++;
                    long size;
                    try{size=Files.size(path);}catch(IOException e){size=-1;}
                    out.append("• ").append(relative).append(" · ")
                        .append(size>=0?size+" bytes":"tamaño no disponible").append("\n");
                }
            }
        }catch(Exception e){
            out.append("No se pudo completar la búsqueda: ").append(error(e)).append("\n");
        }
        out.append("\nArchivos examinados: ").append(Math.min(visited,MAX_NODES)).append("\n");
        out.append("Partidas encontradas: ").append(found).append("\n");
        if(found==0)out.append("No se detectaron partidas en esta carpeta. Esto no confirma que no existan en otra ubicación.\n");
        if(found>MAX_RESULTS)out.append("Listado limitado a ").append(MAX_RESULTS).append(" partidas.\n");
        if(partial)out.append("Búsqueda parcial: se alcanzó el límite de ").append(MAX_NODES).append(" elementos.\n");
        out.append("\nSolo se consultaron nombres y tamaños; no se leyó ni modificó el contenido de las partidas.\n");
        out.append("No se creó, copió, reemplazó ni eliminó ningún archivo.\n");
        return out.toString();
    }

    private static String error(Exception e){
        String message=e.getMessage();
        return e.getClass().getSimpleName()+(message==null?"":": "+(message.length()>180?message.substring(0,180):message));
    }
}
