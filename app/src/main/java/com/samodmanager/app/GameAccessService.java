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
                "\nEspacio libre: "+(game.toFile().getUsableSpace()/1048576L)+" MiB\n"+recoveryReport(game)+
                "\n"+cleoReport(game)+"\nConfirma que el menú Mod Loader aparece dentro de GTA SA 2.11.";
        }catch(Exception e){return "Mod Loader no confirmado: "+e.getMessage();}
    }
    @Override public String auditCleoPack(int userId){
        check(userId);
        try{
            Path dir=root(userId).resolve("files/modloader/samm-cleo-test");
            safeDirectory(dir);
            Map<String,byte[]> pack=new TreeMap<>();
            long total=0;
            try(DirectoryStream<Path> files=Files.newDirectoryStream(dir,"pack-*.samm")){
                for(Path p:files){
                    String stored=p.getFileName().toString();
                    String name=stored.substring(5,stored.length()-5);
                    if(!CleoPack.nameOk(name))continue;
                    if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))throw new IOException("Archivo no regular: "+name);
                    if(pack.size()>=CleoPack.MAX_FILES)throw new IOException("Demasiados archivos");
                    if(Files.size(p)>CleoPack.MAX_FILE)throw new IOException("Archivo demasiado grande: "+name);
                    byte[] bytes;
                    try(InputStream in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){bytes=CleoPack.bounded(in,CleoPack.MAX_FILE);}
                    if((total+=bytes.length)>CleoPack.MAX_TOTAL)throw new IOException("Limite total excedido");
                    pack.put(name,bytes);
                }
            }
            if(pack.isEmpty())return "No se encontraron archivos del paquete CLEO instalado.";
            return CleoOfflineAudit.report(pack);
        }catch(Exception e){return "Diagnostico no completado: "+e.getMessage();}
    }
    private static String cleoReport(Path game){
        try{
            Path dir=game.resolve("files/modloader/samm-cleo-test");
            if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))return "Prueba CLEO: no instalada.";
            safeDirectory(dir);
            Path log=dir.resolve("samm-cleo-test.log");
            String installed=Files.isRegularFile(dir.resolve("libsamcleo_test.so"),LinkOption.NOFOLLOW_LINKS)?"plugin presente":"plugin retirado";
            if(!Files.isRegularFile(log,LinkOption.NOFOLLOW_LINKS)||Files.size(log)>65536)return "Prueba CLEO: "+installed+" · sin informe de ejecución.";
            return "Prueba CLEO: "+installed+"\n"+new String(Files.readAllBytes(log),java.nio.charset.StandardCharsets.UTF_8);
        }catch(Exception e){return "Informe CLEO no disponible: "+e.getMessage();}
    }
    private static String recoveryReport(Path game){
        StringBuilder out=new StringBuilder("Revisión de instalaciones anteriores (solo lectura):");
        for(String directory:new String[]{"files/texdb","files/anim",".samm-backups"}){
            Path root=game.resolve(directory);
            try{
                if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)){out.append("\n").append(directory).append(": no existe");continue;}
                long bytes=0;int files=0;
                try(java.util.stream.Stream<Path> paths=Files.walk(root,6)){
                    Iterator<Path> it=paths.iterator();
                    while(it.hasNext()){
                        Path f=it.next();if(Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS)){bytes=Math.addExact(bytes,Files.size(f));files++;}
                    }
                }
                out.append("\n").append(directory).append(": ").append(files).append(" archivos · ").append(bytes/1048576L).append(" MiB");
                if(directory.equals(".samm-backups")){
                    try(java.util.stream.Stream<Path> dirs=Files.list(root)){
                        Iterator<Path> it=dirs.iterator();
                        while(it.hasNext()){
                            Path d=it.next();if(!Files.isDirectory(d,LinkOption.NOFOLLOW_LINKS))continue;
                            out.append("\n  ").append(d.getFileName()).append(Files.isRegularFile(d.resolve("record.json"),LinkOption.NOFOLLOW_LINKS)?" · registro presente":" · sin registro final; conservar");
                        }
                    }
                }
            }catch(Exception e){out.append("\n").append(directory).append(": ").append(e.getMessage());}
        }
        return out.toString();
    }
    private static boolean allowed(String name){
        return CleoTestPlugin.TARGET.equals(name)||CleoFileAudit.isTarget(name)||CleoPack.targetOk(name)||name.matches("modloader/samm-[0-9a-f-]{36}/(models/[a-z0-9_\\-]{1,19}\\.dff|textures/[a-z0-9_]{1,32}\\.png)")||
            name.matches("anim/(anim|cuts)\\.img")||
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
            if(count<1||count>4096)throw new IOException("Cantidad de archivos gráficos no válida.");
            long declared=input.readLong();
            if(declared<=0||declared>12L*1024*1024*1024)throw new IOException("Tamaño total no válido.");
            long needed=Math.addExact(Math.multiplyExact(declared,2),64L*1024*1024);
            long free=stage.toFile().getUsableSpace();
            if(free<needed)throw new IOException("Espacio insuficiente antes de instalar. Libre: "+free+" bytes; requerido temporal: "+needed+" bytes.");
            long received=0;boolean packTransfer=false;Set<String> packNames=new HashSet<>();
            Set<String> seen=new HashSet<>();List<ModPackInstaller.StagedItem> items=new ArrayList<>();
            byte[] buffer=new byte[262144];
            for(int i=0;i<count;i++){
                String name=input.readUTF();long size=input.readLong();
                if(!allowed(name)||!seen.add(name)||size<=0||size>MAX_DAT)
                    throw new IOException("Recurso no permitido: "+name);
                boolean packItem=CleoPack.targetOk(name);
                if(i==0)packTransfer=packItem;
                if(packTransfer!=packItem)throw new IOException("No mezclar paquete CLEO y otros recursos");
                if(packItem){
                    if(count>CleoPack.MAX_FILES||declared>CleoPack.MAX_TOTAL||size>CleoPack.MAX_FILE||!packNames.add(name.toLowerCase(java.util.Locale.ROOT)))
                        throw new IOException("Paquete CLEO fuera de limites");
                    Path plugin=game.resolve("files").resolve(CleoTestPlugin.TARGET);
                    safeDirectory(plugin.getParent());
                    if(!Files.isRegularFile(plugin,LinkOption.NOFOLLOW_LINKS)||!CleoTestPlugin.isArm64(plugin.toFile()))
                        throw new IOException("Instala primero el plugin CLEO");
                    if(Files.exists(game.resolve("files").resolve(name),LinkOption.NOFOLLOW_LINKS))throw new IOException("Archivo del paquete existente; no se sobrescribe");
                }
                if(CleoFileAudit.isTarget(name)&&size>CleoFileAudit.targetLimit(name))throw new IOException("CLEO demasiado grande.");
                received=Math.addExact(received,size);if(received>declared)throw new IOException("Transferencia supera tamaño declarado.");
                if(stage.toFile().getUsableSpace()<size)throw new IOException("Almacenamiento insuficiente.");
                File output=stage.resolve(i+".bin").toFile();
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){
                    long remaining=size;
                    while(remaining>0){int n=input.read(buffer,0,(int)Math.min(buffer.length,remaining));if(n<0)throw new EOFException("Transferencia incompleta: "+name);out.write(buffer,0,n);remaining-=n;}
                }
                if(CleoTestPlugin.TARGET.equals(name)){
                    if(!CleoTestPlugin.isArm64(output))throw new IOException("Plugin de prueba no es ARM64.");
                    if(Files.exists(game.resolve("files").resolve(name),LinkOption.NOFOLLOW_LINKS))throw new IOException("Retira primero la prueba CLEO existente.");
                }
                if(CleoFileAudit.isTarget(name)){
                    if(count!=1||size>CleoFileAudit.targetLimit(name))throw new IOException("CLEO fuera de límites.");
                    try(InputStream in=new FileInputStream(output)){
                        byte[] data=CleoFileAudit.read(in);
                        if(CleoFileAudit.FXT_TARGET.equals(name)){
                            if(!java.util.Arrays.equals(data,CleoFileAudit.normalizeFxt(data)))throw new IOException("FXT no normalizado.");
                        }else if(!CleoFileAudit.inspect(data,CleoFileAudit.CSI_TARGET.equals(name)).valid)throw new IOException("CLEO incompatible; no instalado.");
                    }
                    Path plugin=game.resolve("files").resolve(CleoTestPlugin.TARGET);
                    safeDirectory(plugin.getParent());
                    if(!Files.isRegularFile(plugin,LinkOption.NOFOLLOW_LINKS)||!CleoTestPlugin.isArm64(plugin.toFile()))
                        throw new IOException("Instala el plugin CLEO antes de importar el script.");
                    if(Files.exists(game.resolve("files").resolve(name),LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("Retira el script anterior; no se sobrescribirá.");
                }
                ModPackInstallPlan.InstallItem item=new ModPackInstallPlan.InstallItem(name,name,"main","GRAPHICS",size);
                items.add(new ModPackInstaller.StagedItem(item,output));
            }
            if(received!=declared||input.read()!=-1)throw new IOException("Transferencia incompleta o con datos adicionales.");
            long backupsBytes=0;
            for(ModPackInstaller.StagedItem item:items){
                Path target=game.resolve("files").resolve(item.item.targetPath).normalize();
                if(Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS))backupsBytes=Math.addExact(backupsBytes,Files.size(target));
            }
            long applySpace=Math.addExact(Math.addExact(received,backupsBytes),32L*1024*1024);
            if(stage.toFile().getUsableSpace()<applySpace)throw new IOException("Espacio insuficiente para instalar con respaldos. No se modificó el juego. Requerido: "+applySpace+" bytes.");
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
            if("cleo-test-recover".equals(token))return recoverCleoTest(userId,progress);
            if(token==null||!token.matches("[0-9a-f-]{36}"))throw new IOException("Identificador de instalación inválido.");
            Path game=root(userId),transaction=game.resolve(".samm-backups").resolve(token);
            safeDirectory(game.resolve("files"));safeDirectory(transaction);
            Path manifest=transaction.resolve("record.json");
            if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(manifest)||Files.size(manifest)>2097152)throw new IOException("Registro no disponible.");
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
    // Scope recovery to the exact SAMM test plugin, regardless of local app preferences.
    private String recoverCleoTest(int userId,IOperationProgress progress)throws Exception{
        Path game=root(userId),files=game.resolve("files"),target=files.resolve(CleoTestPlugin.TARGET);
        safeDirectory(files);
        if(!Files.exists(target.getParent(),LinkOption.NOFOLLOW_LINKS))
            return new JSONObject().put("restored",0).put("removed",0).put("conflicts",new JSONArray()).put("message","No hay plugin de prueba instalado.").toString();
        safeDirectory(target.getParent());
        if(!Files.exists(target,LinkOption.NOFOLLOW_LINKS))
            return new JSONObject().put("restored",0).put("removed",0).put("conflicts",new JSONArray()).put("message","No hay plugin de prueba instalado.").toString();
        if(!Files.isRegularFile(target,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(target)||!CleoTestPlugin.isArm64(target.toFile()))
            throw new IOException("El archivo de prueba no es una biblioteca ARM64 regular; se conserva.");
        Path backups=game.resolve(".samm-backups");
        if(!Files.exists(backups,LinkOption.NOFOLLOW_LINKS))Files.createDirectory(backups);
        safeDirectory(backups);
        long size=Files.size(target);String hash=ModPackInstaller.sha256(target);
        List<String> matches=new ArrayList<>();
        sendProgress(progress,"Buscando registro real de CLEO",0,0);
        try(java.util.stream.Stream<Path> dirs=Files.list(backups)){
            Iterator<Path> it=dirs.iterator();
            while(it.hasNext()){
                Path dir=it.next();String id=dir.getFileName().toString();
                if(!id.matches("[0-9a-f-]{36}")||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))continue;
                Path manifest=dir.resolve("record.json");
                try{
                    safeDirectory(dir);
                    if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(manifest)||Files.size(manifest)>2097152)continue;
                    JSONObject record=new JSONObject(new String(Files.readAllBytes(manifest),java.nio.charset.StandardCharsets.UTF_8));
                    JSONArray entries=record.getJSONArray("files");
                    if(entries.length()!=1||!id.equals(record.optString("token")))continue;
                    JSONObject entry=entries.getJSONObject(0);
                    if(CleoTestPlugin.TARGET.equals(entry.optString("targetRelative"))&&entry.isNull("backupRelative")&&
                        entry.optLong("size",-1)==size&&hash.equals(entry.optString("sha256")))matches.add(id);
                }catch(Exception ignored){/* Preserve unreadable or unrelated records. */}
            }
        }
        if(matches.size()==1)return rollbackGraphics(userId,matches.get(0),progress);
        // No reliable manifest: move the exact plugin outside the scanned mod folder, never delete it.
        sendProgress(progress,"Conservando plugin en cuarentena",0,0);
        Path quarantine=Files.createDirectory(backups.resolve("cleo-quarantine-"+UUID.randomUUID()));
        Path saved=quarantine.resolve("libsamcleo_test.so");
        if(!hash.equals(ModPackInstaller.sha256(target)))throw new IOException("El plugin cambió durante la recuperación; se conserva.");
        try{Files.move(target,saved,StandardCopyOption.ATOMIC_MOVE);}
        catch(AtomicMoveNotSupportedException e){Files.move(target,saved);}
        if(!Files.isRegularFile(saved,LinkOption.NOFOLLOW_LINKS)||!hash.equals(ModPackInstaller.sha256(saved)))
            throw new IOException("No se pudo verificar la cuarentena: "+saved);
        return new JSONObject().put("restored",0).put("removed",1).put("conflicts",new JSONArray())
            .put("message","Plugin desactivado sin borrar sus datos; registro original ausente o ambiguo.")
            .put("quarantine",saved.toString()).put("sha256",hash).toString();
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
