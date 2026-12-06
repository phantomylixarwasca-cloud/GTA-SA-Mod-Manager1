package com.samodmanager.app;

import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Only accesses this Android user's GTA SA standard external data directory. */
public final class GameAccessService extends IGameAccess.Stub {
    private static final String GAME="com.rockstargames.gtasa";
    private static final long MAX_DAT=2147483648L;
    public GameAccessService(){}
    private static void check(int user){
        if(user<0||user!=Binder.getCallingUid()/100000)throw new SecurityException("Perfil de Android no autorizado");
    }
    private static Path root(int user){
        return Paths.get("/storage/emulated/"+user+"/Android/data/"+GAME).toAbsolutePath().normalize();
    }
    private static void safeDirectory(Path path)throws IOException{
        Path current=path.getRoot();
        for(Path part:path){current=current.resolve(part);if(Files.isSymbolicLink(current))throw new IOException("Enlace simbólico no permitido: "+current);}
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("No se puede acceder a "+path);
    }
    private static void requireLoader(Path game)throws IOException{
        Path files=game.resolve("files"),loader=files.resolve("modloader");
        safeDirectory(files);safeDirectory(loader);
        Path log=loader.resolve("modloader.log");
        if(!Files.isRegularFile(log,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(log)||Files.size(log)==0)
            throw new IOException("Mod Loader no confirmado: no hay un modloader.log válido. Abre el juego con un cargador compatible primero.");
    }
    @Override public String diagnose(int userId,boolean writeTest){
        check(userId);
        return StorageProbe.diagnose(userId,writeTest,"Shizuku UID "+Process.myUid())+
            "\n"+ModLoaderProbe.inspect(root(userId))+"\n"+loaderStatus(userId);
    }
    @Override public String scanObb(int userId){check(userId);return StorageProbe.scanObb(userId);}
    @Override public String loaderStatus(int userId){
        check(userId);
        try{Path game=root(userId);requireLoader(game);
            return "Mod Loader: carpeta y registro detectados en "+game.resolve("files/modloader")+
                "\nEscritura aparente en files/: "+Files.isWritable(game.resolve("files"))+
                "\nConfirma que el menú Mod Loader aparece dentro de GTA SA 2.11.";
        }catch(Exception e){return "Mod Loader no confirmado: "+e.getMessage();}
    }
    private static boolean allowed(String name){
        return name.matches("anim/(anim|cuts)\\.img")||
            name.matches("texdb/(gta3|gta_int|player|cutscene)\\.img")||
            name.matches("texdb/(gta3|gta_int|player|cutscene|txd)(/(gta3|gta_int|player|cutscene|txd))?\\.(txt|(dxt|etc|pvr)\\.(dat|toc|tmb))");
    }
    @Override public synchronized String installGraphics(int userId,ParcelFileDescriptor descriptor,IOperationProgress progress){
        check(userId);
        Path transaction=null,stage=null;
        try(DataInputStream input=new DataInputStream(new BufferedInputStream(new ParcelFileDescriptor.AutoCloseInputStream(descriptor)))){
            Path game=root(userId);requireLoader(game);
            Path backups=game.resolve(".samm-backups");
            if(Files.exists(backups,LinkOption.NOFOLLOW_LINKS))safeDirectory(backups);else Files.createDirectory(backups);
            String token=UUID.randomUUID().toString();
            transaction=Files.createDirectory(backups.resolve(token));
            stage=Files.createDirectory(transaction.resolve("stage"));
            int count=input.readInt();
            if(count<1||count>128)throw new IOException("Cantidad de archivos gráficos no válida.");
            Set<String> seen=new HashSet<>();List<ModPackInstaller.StagedItem> items=new ArrayList<>();
            byte[] buffer=new byte[262144];
            for(int i=0;i<count;i++){
                String name=input.readUTF();long size=input.readLong();
                if(!allowed(name)||!seen.add(name)||size<=0||size>MAX_DAT)
                    throw new IOException("Recurso no permitido: "+name);
                if(stage.toFile().getUsableSpace()<size)throw new IOException("Almacenamiento insuficiente.");
                File output=stage.resolve(i+".bin").toFile();
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){
                    long remaining=size;
                    while(remaining>0){int n=input.read(buffer,0,(int)Math.min(buffer.length,remaining));if(n<0)throw new EOFException("Transferencia incompleta: "+name);out.write(buffer,0,n);remaining-=n;}
                }
                ModPackInstallPlan.InstallItem item=new ModPackInstallPlan.InstallItem(name,name,"main","GRAPHICS",size);
                items.add(new ModPackInstaller.StagedItem(item,output));
            }
            if(input.read()!=-1)throw new IOException("Datos adicionales en la transferencia.");
            ModPackInstaller.Prepared prepared=new ModPackInstaller.Prepared(null,stage.toFile(),items,"");
            File backup=transaction.resolve("originals").toFile();
            ModPackInstaller.InstallResult result;
            OperationProgress.attach((phase,done,total)->sendProgress(progress,phase,done,total));
            try{result=ModPackInstaller.install(prepared,game.resolve("files"),backup);}finally{OperationProgress.clear();}
            JSONObject record=new JSONObject();
            record.put("remote",true).put("token",token).put("targetRoot",result.targetRoot.toString())
                .put("backupDirectory",backup.toString()).put("installedAt",System.currentTimeMillis());
            JSONArray files=new JSONArray();
            for(ModPackInstaller.InstalledFile item:result.files){
                files.put(new JSONObject().put("targetRelative",item.targetRelative)
                    .put("backupRelative",item.backupRelative==null?JSONObject.NULL:item.backupRelative)
                    .put("sha256",item.sha256).put("size",item.size));
            }
            record.put("files",files).put("backupCount",result.backupCount);
            // Persist recovery information even when the client disconnects.
            try{Files.write(transaction.resolve("record.json"),record.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);}
            catch(IOException e){
                try{ModPackInstaller.rollback(result.targetRoot,backup,result.files);}catch(Exception rollback){e.addSuppressed(rollback);}
                throw new IOException("No se pudo guardar la recuperación; se intentó revertir. Carpeta: "+transaction,e);
            }
            return record.toString();
        }catch(Exception e){return error(e,transaction);}
        finally{if(stage!=null)deleteStage(stage);}
    }
    @Override public synchronized String rollbackGraphics(int userId,String token,IOperationProgress progress){
        check(userId);
        try{
            if(token==null||!token.matches("[0-9a-f-]{36}"))throw new IOException("Identificador de instalación inválido.");
            Path game=root(userId),transaction=game.resolve(".samm-backups").resolve(token);
            safeDirectory(game.resolve("files"));safeDirectory(transaction);
            Path manifest=transaction.resolve("record.json");
            if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(manifest)||Files.size(manifest)>262144)throw new IOException("Registro no disponible.");
            JSONObject record=new JSONObject(new String(Files.readAllBytes(manifest),java.nio.charset.StandardCharsets.UTF_8));
            JSONArray files=record.getJSONArray("files");List<ModPackInstaller.InstalledFile> entries=new ArrayList<>();
            for(int i=0;i<files.length();i++){
                JSONObject f=files.getJSONObject(i);String relative=f.getString("targetRelative");
                if(!allowed(relative))throw new IOException("Registro no permitido.");
                String backup=f.isNull("backupRelative")?null:f.getString("backupRelative");
                if(backup!=null&&!backup.equals(relative))throw new IOException("Copia inválida.");
                entries.add(new ModPackInstaller.InstalledFile(relative,backup,f.getString("sha256"),f.getLong("size")));
            }
            ModPackInstaller.RollbackResult result;
            OperationProgress.attach((phase,done,total)->sendProgress(progress,phase,done,total));
            try{result=ModPackInstaller.rollback(game.resolve("files"),transaction.resolve("originals").toFile(),entries);}finally{OperationProgress.clear();}
            JSONArray remaining=new JSONArray();
            Set<String> conflicts=new HashSet<>();
            for(String item:result.conflicts){int split=item.indexOf(" (");conflicts.add(split<0?item:item.substring(0,split));}
            for(int j=0;j<files.length();j++){JSONObject f=files.getJSONObject(j);if(conflicts.contains(f.getString("targetRelative")))remaining.put(f);}
            record.put("files",remaining);
            Path temp=transaction.resolve("record-"+UUID.randomUUID()+".tmp");
            Files.write(temp,record.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
            try{Files.move(temp,manifest,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temp,manifest,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(temp);}
            return new JSONObject().put("restored",result.restored).put("removed",result.removed)
                .put("conflicts",new JSONArray(result.conflicts)).toString();
        }catch(Exception e){return error(e,null);}
    }
    private static void sendProgress(IOperationProgress progress,String phase,long done,long total){
        if(progress!=null)try{progress.update(phase,done,total);}catch(android.os.RemoteException ignored){}
    }
    private static String error(Exception e,Path transaction){
        try{return new JSONObject().put("error",String.valueOf(e.getMessage())+
            (transaction==null?"":"\nRecuperación: "+transaction)).toString();}
        catch(JSONException ignored){return "{\"error\":\"Error de almacenamiento\"}";}
    }
    private static void deleteStage(Path stage){
        try(java.util.stream.Stream<Path> paths=Files.walk(stage)){
            paths.sorted(Comparator.reverseOrder()).forEach(path->{try{Files.deleteIfExists(path);}catch(IOException ignored){}});
        }catch(IOException ignored){}
    }
    @Override public void destroy(){System.exit(0);}
}
