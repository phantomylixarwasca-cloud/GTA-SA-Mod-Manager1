package com.samodmanager.app;

import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class SaveGameManager {
    static final long MAX_SAVE_BYTES = 16L * 1024L * 1024L;
    private static final Pattern SAVE_NAME = Pattern.compile("(?i)^GTASAsf([0-9]+)\\.b$");

    static final class SaveEntry {
        final Path path; final String name; final long size;
        SaveEntry(Path path,long size){this.path=path;this.name=path.getFileName().toString();this.size=size;}
        String label(){return name+" · "+size+" bytes";}
    }
    static final class BackupBatch {
        final List<File> backups=new ArrayList<>();
        final List<String> errors=new ArrayList<>();
    }
    static final class RestoreResult {
        final Path target; final File backup; final long bytes;
        RestoreResult(Path target,File backup,long bytes){this.target=target;this.backup=backup;this.bytes=bytes;}
    }
    private SaveGameManager(){}

    static String canonicalSaveName(String name){
        if(name==null||name.length()>64)return null;
        Matcher m=SAVE_NAME.matcher(name);
        return m.matches()?"GTASAsf"+m.group(1)+".b":null;
    }

    static List<SaveEntry> find(Path gameDataRoot)throws IOException{
        Path root=requireDirectory(gameDataRoot,"La carpeta de datos del juego no está disponible.");
        Path dir=root.resolve("files").normalize();
        if(!dir.getParent().equals(root)||Files.isSymbolicLink(dir)||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La carpeta existente files/ no está disponible; no se creará una ruta nueva.");
        List<SaveEntry> out=new ArrayList<>();
        try(Stream<Path> paths=Files.list(dir)){
            Iterator<Path> it=paths.iterator();
            while(it.hasNext()){
                Path p=it.next();
                if(Files.isSymbolicLink(p)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                String canonical=canonicalSaveName(p.getFileName().toString());
                if(canonical==null||!canonical.equals(p.getFileName().toString()))continue;
                out.add(new SaveEntry(p,Files.size(p)));
            }
        }
        out.sort(Comparator.comparing(e->e.name,String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    static BackupBatch backupAll(List<SaveEntry> entries,File backupDir){
        BackupBatch batch=new BackupBatch();
        for(SaveEntry e:entries){
            try{batch.backups.add(backupOne(e.path.toFile(),backupDir));}
            catch(Exception ex){batch.errors.add(e.name+": "+shortError(ex));}
        }
        return batch;
    }

    static List<File> listBackups(File dir)throws IOException{
        List<File> out=new ArrayList<>();
        if(!dir.exists())return out;
        if(Files.isSymbolicLink(dir.toPath())||!Files.isDirectory(dir.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La carpeta de copias de seguridad no es válida.");
        try(Stream<Path> paths=Files.list(dir.toPath())){
            Iterator<Path> it=paths.iterator();
            while(it.hasNext()){
                Path p=it.next();
                if(Files.isSymbolicLink(p)||!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                if(originalNameFromBackup(p.getFileName().toString())!=null)out.add(p.toFile());
            }
        }
        out.sort(Comparator.comparingLong(File::lastModified).reversed());
        return out;
    }

    static RestoreResult restoreBackup(File backup,Path root,File backupDir)throws IOException{
        if(backup==null||Files.isSymbolicLink(backup.toPath())||!Files.isRegularFile(backup.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La copia seleccionada no es un archivo regular.");
        String name=originalNameFromBackup(backup.getName());
        if(name==null)throw new IOException("El nombre de la copia no identifica una partida válida.");
        try(InputStream in=new BufferedInputStream(new FileInputStream(backup))){
            return restore(in,name,root,backupDir);
        }
    }

    static RestoreResult restore(InputStream source,String suppliedName,Path gameDataRoot,File backupDir)throws IOException{
        if(source==null)throw new IOException("El archivo de origen no está disponible.");
        String name=canonicalSaveName(suppliedName);
        if(name==null)throw new IOException("Nombre no compatible. Se requiere GTASAsfN.b.");
        Path root=requireDirectory(gameDataRoot,"La carpeta de datos del juego no está disponible.");
        Path dir=root.resolve("files").normalize();
        if(!dir.getParent().equals(root)||Files.isSymbolicLink(dir)||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La carpeta existente files/ no está disponible; no se creará una ruta nueva.");
        Path target=dir.resolve(name).normalize();
        if(!target.getParent().equals(dir))throw new IOException("Destino de partida no válido.");
        if(Files.isSymbolicLink(target))throw new IOException("El destino es un enlace simbólico; se cancela por seguridad.");
        boolean replacing=Files.exists(target,LinkOption.NOFOLLOW_LINKS);
        if(replacing&&!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("El destino existe, pero no es un archivo regular.");
        Path temp=Files.createTempFile(dir,".samm-import-",".tmp");
        boolean moved=false;
        try{
            long copied;
            try(OutputStream out=new BufferedOutputStream(Files.newOutputStream(temp,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING))){
                copied=copyBounded(source,out);
            }
            if(copied<=0)throw new IOException("La partida de origen está vacía.");
            File backup=replacing?backupOne(target.toFile(),backupDir):null;
            try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
            moved=true;
            if(Files.size(target)!=copied)throw new IOException("La verificación de tamaño posterior a la copia no coincide.");
            return new RestoreResult(target,backup,copied);
        }finally{if(!moved)Files.deleteIfExists(temp);}
    }

    static long copyToOutput(File source,OutputStream out)throws IOException{
        if(source==null||Files.isSymbolicLink(source.toPath())||!Files.isRegularFile(source.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La partida de origen no es un archivo regular.");
        long expected=Files.size(source.toPath());
        if(expected<=0||expected>MAX_SAVE_BYTES)throw new IOException("Tamaño de partida no válido (límite 16 MiB).");
        long copied;
        try(InputStream in=new BufferedInputStream(new FileInputStream(source))){copied=copyBounded(in,out);}
        out.flush();
        if(copied!=expected)throw new IOException("La verificación de tamaño de exportación no coincide.");
        return copied;
    }

    private static File backupOne(File source,File dir)throws IOException{
        Path src=source.toPath();
        if(Files.isSymbolicLink(src)||!Files.isRegularFile(src,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("El origen no es un archivo regular.");
        long expected=Files.size(src);
        if(expected<=0||expected>MAX_SAVE_BYTES)throw new IOException("Tamaño de partida no válido (límite 16 MiB).");
        if(dir==null)throw new IOException("No se indicó una carpeta privada de copias.");
        Files.createDirectories(dir.toPath());
        if(Files.isSymbolicLink(dir.toPath())||!Files.isDirectory(dir.toPath(),LinkOption.NOFOLLOW_LINKS))
            throw new IOException("La carpeta privada de copias no es válida.");
        String stamp=new SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.ROOT).format(new Date());
        File dest=null;
        for(int i=0;i<1000;i++){
            File candidate=new File(dir,source.getName()+"__"+stamp+"-"+i+".bak");
            if(candidate.createNewFile()){dest=candidate;break;}
        }
        if(dest==null)throw new IOException("No se pudo crear un nombre único para la copia.");
        boolean complete=false;
        try{
            Files.copy(src,dest.toPath(),StandardCopyOption.REPLACE_EXISTING);
            if(Files.size(dest.toPath())!=expected)throw new IOException("La copia de seguridad no coincide en tamaño.");
            complete=true;return dest;
        }finally{if(!complete)Files.deleteIfExists(dest.toPath());}
    }

    private static long copyBounded(InputStream in,OutputStream out)throws IOException{
        byte[] buffer=new byte[32768];long total=0;int n;
        while((n=in.read(buffer))!=-1){
            if(total>MAX_SAVE_BYTES-n)throw new IOException("La partida supera el límite de 16 MiB.");
            out.write(buffer,0,n);total+=n;
        }
        out.flush();return total;
    }
    private static Path requireDirectory(Path path,String message)throws IOException{
        if(path==null)throw new IOException(message);
        Path root=path.toAbsolutePath().normalize();
        if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException(message);
        return root;
    }
    private static String originalNameFromBackup(String name){
        if(name==null)return null;
        int marker=name.indexOf("__");
        if(marker<=0||!name.endsWith(".bak"))return null;
        return canonicalSaveName(name.substring(0,marker));
    }
    private static String shortError(Exception e){
        String m=e.getMessage();
        if(m==null||m.trim().isEmpty())return e.getClass().getSimpleName();
        return m.length()>160?m.substring(0,160):m;
    }
}
