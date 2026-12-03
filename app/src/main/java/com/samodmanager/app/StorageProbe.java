package com.samodmanager.app;

import java.io.*;
import java.nio.file.*;
import java.util.*;

final class StorageProbe {
    private static final String GAME="com.rockstargames.gtasa";
    private static final int MAX_NODES=2500, MAX_SAMPLES=12, MAX_SHOW=30;
    private static final byte[] MARKER={83,65,77,77,3};
    static String diagnose(int userId,boolean write,String backend){
        String base="/storage/emulated/"+userId+"/Android/";
        StringBuilder out=new StringBuilder(backend+"\nPerfil: "+userId+"\n");
        for(String p:new String[]{"data/"+GAME,"obb/"+GAME}){
            Path root=Paths.get(base+p);
            out.append("\n").append(root).append("\n");
            probe(root,write,out);
            if(p.startsWith("data/")&&Files.isDirectory(root.resolve("files"),LinkOption.NOFOLLOW_LINKS)){
                Path sub=root.resolve("files");
                out.append("\n").append(sub).append("\n");
                if(write)writeProbe(sub,out);
            }
        }
        return out.toString();
    }
    static void probe(Path root,boolean write,StringBuilder out){
        try{
            if(Files.isSymbolicLink(root)){out.append("Ruta simbólica: omitida.\n");return;}
            try(DirectoryStream<Path> first=Files.newDirectoryStream(root)){
                out.append("Listar: OK\n");
            }
        }catch(Exception e){out.append("Listar: NO / ").append(error(e)).append("\n");return;}
        int nodes=0,samples=0,ok=0,fail=0,shown=0,errors=0,found=0;
        Deque<Path> queue=new ArrayDeque<>();queue.add(root);
        while(!queue.isEmpty()&&nodes<MAX_NODES){
            Path parent=queue.removeFirst();
            try(DirectoryStream<Path> stream=Files.newDirectoryStream(parent)){
                for(Path p:stream){
                    if(++nodes>MAX_NODES)break;
                    if(Files.isSymbolicLink(p))continue;
                    if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)){
                        if(root.relativize(p).getNameCount()<8)queue.addLast(p);
                        continue;
                    }
                    if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                    String n=p.getFileName().toString().toLowerCase(Locale.ROOT);
                    boolean candidate=n.endsWith(".img")||n.endsWith(".obb")||n.endsWith(".ifp")||n.endsWith(".toc")||n.endsWith(".tmb")||n.endsWith(".dat")||n.endsWith(".cfg")||n.endsWith(".txd");
                    if(candidate)found++;
                    if(candidate&&shown<MAX_SHOW){
                        shown++;
                        out.append("  ").append(root.relativize(p)).append("\n");
                    }
                    if(candidate&&samples<MAX_SAMPLES){
                        samples++;
                        try(InputStream in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){in.read();ok++;}
                        catch(Exception e){fail++;out.append("  Lectura fallida: ").append(root.relativize(p)).append(" / ").append(error(e)).append("\n");}
                    }
                }
            }catch(Exception e){errors++;if(errors<=3)out.append("  Subcarpeta inaccesible: ").append(error(e)).append("\n");}
        }
        out.append("Archivos candidatos: ").append(found).append("\n");
        out.append("Lectura real de candidatos: ").append(samples==0?"sin muestra":ok+" OK / "+fail+" fallidos").append("\n");
        if(nodes>=MAX_NODES||!queue.isEmpty()||errors>0)out.append("Inventario parcial (límite o permisos).\n");
        if(write)writeProbe(root,out);else out.append("Escritura: no probada (requiere confirmación).\n");
    }
    static void writeProbe(Path root,StringBuilder out){
        Path tmp=null;boolean verified=false;boolean deleted=false;
        try{
            if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("directorio no disponible");
            tmp=root.resolve(".samodmanager-probe-"+UUID.randomUUID()+".tmp");
            try(OutputStream os=Files.newOutputStream(tmp,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                os.write(MARKER);
            }catch(FileAlreadyExistsException e){tmp=null;throw e;}
            verified=Arrays.equals(MARKER,Files.readAllBytes(tmp));
            out.append("Escritura y relectura temporal: ").append(verified?"OK":"contenido inesperado").append("\n");
        }catch(Exception e){out.append("Escritura/relectura: NO / ").append(error(e)).append("\n");}
        finally{
            if(tmp!=null){
                try{Files.deleteIfExists(tmp);deleted=true;}catch(Exception e){out.append("ATENCIÓN: no se pudo borrar ").append(tmp.getFileName()).append(" / ").append(error(e)).append("\n");}
                if(deleted)out.append("Limpieza temporal: OK\n");
            }
        }
    }
    private static String error(Exception e){String s=e.getMessage();return e.getClass().getSimpleName()+(s==null?"":": "+(s.length()>200?s.substring(0,200):s));}
}
