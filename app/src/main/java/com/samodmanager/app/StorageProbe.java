package com.samodmanager.app;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

final class StorageProbe {
    private static final String GAME="com.rockstargames.gtasa";
    private static final int MAX_NODES=5000, MAX_SAMPLES=20, MAX_SHOW=60;
    private static final byte[] MARKER={83,65,77,77,4};
    static String diagnose(int userId,boolean write,String backend){
        String emulated="/storage/emulated/"+userId+"/";
        StringBuilder out=new StringBuilder(backend+"\nPerfil: "+userId+"\n");
        Path alternate=Paths.get(emulated+"Android_unprotected");
        out.append("\nCarpeta Android_unprotected: ");
        if(Files.isDirectory(alternate,LinkOption.NOFOLLOW_LINKS)){
            out.append("ENCONTRADA\n");
            try(DirectoryStream<Path> ds=Files.newDirectoryStream(alternate)){
                for(Path p:ds)if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isSymbolicLink(p))
                    out.append("  ").append(p.getFileName()).append("/\n");
            }catch(Exception e){out.append("  No se pudo listar: ").append(error(e)).append("\n");}
        }else out.append("no encontrada\n");

        String[][] candidates={
            {"Android/data/"+GAME,"Android/obb/"+GAME},
            {"Android_unprotected/data/"+GAME,"Android_unprotected/obb/"+GAME}
        };
        for(int group=0;group<candidates.length;group++){
            out.append("\n=== ").append(group==0?"RUTAS ANDROID ESTÁNDAR":"RUTAS ANDROID_UNPROTECTED").append(" ===\n");
            for(int i=0;i<candidates[group].length;i++){
                String relative=candidates[group][i];
                Path root=Paths.get(emulated+relative);
                out.append("\n").append(root).append("\n");
                boolean data=relative.contains("/data/");
                probe(root,write&&data&&group==1,out);
                if(data&&Files.isDirectory(root.resolve("files"),LinkOption.NOFOLLOW_LINKS)){
                    Path sub=root.resolve("files");
                    out.append("\n").append(sub).append("\n");
                    if(write&&group==1)writeProbe(sub,out);
                }
            }
        }
        return out.toString();
    }
    static void probe(Path root,boolean write,StringBuilder out){
        if(!Files.exists(root,LinkOption.NOFOLLOW_LINKS)){
            out.append("No existe esta ruta.\n");return;
        }
        try{
            if(Files.isSymbolicLink(root)){out.append("Ruta simbólica: omitida.\n");return;}
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)){out.append("Existe, pero no es una carpeta.\n");return;}
            try(DirectoryStream<Path> first=Files.newDirectoryStream(root)){out.append("Listar: OK\n");}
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
                        if(root.relativize(p).getNameCount()<10)queue.addLast(p);
                        continue;
                    }
                    if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))continue;
                    String n=p.getFileName().toString().toLowerCase(Locale.ROOT);
                    boolean candidate=n.endsWith(".img")||n.endsWith(".obb")||n.endsWith(".ifp")||
                        n.endsWith(".toc")||n.endsWith(".tmb")||n.endsWith(".dat")||n.endsWith(".cfg")||
                        n.endsWith(".txd")||n.endsWith(".dff")||n.endsWith(".pak")||n.endsWith(".bin")||
                        n.endsWith(".idx")||n.endsWith(".db")||n.endsWith(".meta")||n.endsWith(".ide")||
                        n.endsWith(".ipl")||n.endsWith(".col")||n.endsWith(".ini")||n.endsWith(".so");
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

    static String scanObb(int userId) {
        String emulated="/storage/emulated/"+userId+"/";
        String[] dirs={"Android_unprotected/obb/"+GAME,"Android/obb/"+GAME};
        StringBuilder out=new StringBuilder("Inspección de paquetes OBB · solo lectura\nPerfil: "+userId+"\n");
        int opened=0;
        Set<String> inventoryRecords=new LinkedHashSet<>();
        for(String rel:dirs){
            File folder=new File(emulated+rel);
            out.append("\n").append(folder.getAbsolutePath()).append("\n");
            if(!folder.isDirectory()){out.append("Carpeta no encontrada.\n");continue;}
            File[] files=folder.listFiles((d,n)->n.toLowerCase(Locale.ROOT).endsWith(".obb"));
            if(files==null){out.append("No se pudo listar la carpeta.\n");continue;}
            Arrays.sort(files,Comparator.comparing(File::getName));
            if(files.length==0){out.append("No hay archivos .obb.\n");continue;}
            for(File obb:files){
                out.append("\nOBB: ").append(obb.getName()).append("\n")
                    .append("Tamaño: ").append(obb.length()).append(" bytes\n");
                if(!obb.isFile()||!obb.canRead()){out.append("No es un archivo legible.\n");continue;}
                try(ZipFile zip=new ZipFile(obb)){
                    opened++;
                    out.append("ZIP: válido · entradas declaradas: ").append(zip.size()).append("\n");
                    int entries=0,regular=0,dirsCount=0,shown=0,fallback=0,imgInspected=0,txtInspected=0;
                    int img=0,txd=0,dff=0,ifp=0,texdb=0,config=0,other=0;
                    boolean partial=false;
                    Enumeration<? extends ZipEntry> all=zip.entries();
                    while(all.hasMoreElements()){
                        ZipEntry e=all.nextElement();
                        if(++entries>100000){partial=true;break;}
                        String name=e.getName();
                        String lower=name.toLowerCase(Locale.ROOT);
                        if(e.isDirectory()){dirsCount++;continue;}
                        regular++;
                        boolean isImg=lower.endsWith(".img");
                        boolean isTxd=lower.endsWith(".txd");
                        boolean isDff=lower.endsWith(".dff");
                        boolean isIfp=lower.endsWith(".ifp");
                        boolean isTexdb=lower.contains("texdb")||lower.endsWith(".dxt.dat")||
                            lower.endsWith(".etc.dat")||lower.endsWith(".pvr.dat")||
                            lower.endsWith(".dxt.toc")||lower.endsWith(".etc.toc");
                        boolean isConfig=lower.endsWith(".ide")||lower.endsWith(".ipl")||
                            lower.endsWith(".col")||lower.endsWith(".cfg")||lower.endsWith(".dat");
                        if(isImg)img++;
                        else if(isTxd)txd++;
                        else if(isDff)dff++;
                        else if(isIfp)ifp++;
                        else if(isTexdb)texdb++;
                        else if(isConfig)config++;
                        else other++;
                        String inventoryContainer=inventoryContainer(lower);
                        if(!inventoryContainer.isEmpty()&&inventoryRecords.size()<25000&&e.getSize()>0){
                            try(InputStream inv=zip.getInputStream(e)){
                                for(String resource:ImgV2Inspector.readResourceNames(inv,e.getSize())){
                                    if(inventoryRecords.size()>=25000)break;
                                    inventoryRecords.add(inventoryContainer+"|"+resource);
                                }
                            }catch(Exception inventoryError){
                                out.append("No se pudo generar inventario de ").append(name).append(": ").append(error(inventoryError)).append("\n");
                            }
                        }
                        boolean candidate=isImg||isTxd||isDff||isIfp||isTexdb||isConfig||
                            lower.contains("gta3")||lower.contains("gta_int")||lower.contains("player");
                        if(candidate&&shown<100){
                            shown++;
                            out.append("  ").append(name).append(" (").append(e.getSize()).append(" bytes)\n");
                            if(isImg&&imgInspected<12){
                                imgInspected++;
                                try(InputStream in=zip.getInputStream(e)){
                                    out.append("    ").append(ImgV2Inspector.inspect(in,e.getSize(),24)).append("\n");
                                }catch(Exception readError){out.append("    No se pudo analizar IMG: ").append(error(readError)).append("\n");}
                            }
                            if(lower.startsWith("texdb/")&&lower.endsWith(".txt")&&txtInspected<8&&e.getSize()>0&&e.getSize()<=1048576){
                                txtInspected++;
                                try(BufferedReader reader=new BufferedReader(new InputStreamReader(zip.getInputStream(e),java.nio.charset.StandardCharsets.UTF_8))){
                                    out.append("    Metadatos TEXDB (muestra):\n");
                                    String line;int lineNo=0;
                                    while(lineNo<5&&(line=reader.readLine())!=null){
                                        if(line.length()>180)line=line.substring(0,180)+"…";
                                        out.append("      ").append(line).append("\n");lineNo++;
                                    }
                                }catch(Exception readError){out.append("    No se pudieron leer metadatos: ").append(error(readError)).append("\n");}
                            }
                        } else if(fallback<20 && shown==0){
                            fallback++;
                            out.append("  Entrada: ").append(name).append(" (").append(e.getSize()).append(" bytes)\n");
                        }
                    }
                    out.append("Entradas examinadas: ").append(entries).append(partial?" (límite de 100000; parcial)":"").append("\n")
                        .append("Archivos: ").append(regular).append(" · carpetas: ").append(dirsCount).append("\n")
                        .append("Recursos detectados: IMG ").append(img).append(" · TXD ").append(txd)
                        .append(" · DFF ").append(dff).append(" · IFP ").append(ifp)
                        .append(" · TEXDB ").append(texdb).append(" · configuración ").append(config).append("\n");
                    if(shown==0&&fallback==0)out.append("No se encontraron entradas de recursos reconocibles.\n");
                    if(shown>=100)out.append("Listado limitado a 100 entradas relevantes.\n");
                }catch(Exception e){
                    out.append("No se pudo abrir como ZIP: ").append(error(e)).append("\n")
                        .append("No se extrajo ni modificó el OBB.\n");
                }
            }
        }
        if(opened==0)out.append("\nNo se pudo abrir ningún OBB como ZIP. Puede requerir otro formato de inspección.\n");
        out.append("\nOperación de solo lectura: los paquetes originales no se modificaron ni extrajeron.\n");
        out.append("@@SAMM_INV_COUNT@@").append(inventoryRecords.size()).append("\n");
        for(String record:inventoryRecords)out.append("@@SAMM_INV@@").append(record).append("\n");
        return out.toString();
    }

    static Set<String> parseInventoryReport(String report)throws IOException{
        if(report==null)throw new IOException("El análisis OBB no devolvió un informe.");
        Set<String> records=new LinkedHashSet<>();
        int declared=-1;
        for(String line:report.split("\\n")){
            if(line.startsWith("@@SAMM_INV_COUNT@@")){
                try{declared=Integer.parseInt(line.substring("@@SAMM_INV_COUNT@@".length()).trim());}
                catch(NumberFormatException e){throw new IOException("El contador del inventario OBB no es válido.",e);}
            }else if(line.startsWith("@@SAMM_INV@@")){
                String value=line.substring("@@SAMM_INV@@".length()).trim();
                int split=value.indexOf('|');
                if(split>0&&split<value.length()-1)records.add(value);
            }
        }
        if(declared<0)throw new IOException("El informe OBB no contiene el contador de inventario.");
        if(records.size()!=declared)
            throw new IOException("Inventario OBB incompleto: "+records.size()+" de "+declared+" entradas.");
        return records;
    }

    static boolean hasContainerEntries(Set<String> inventory,String container){
        if(inventory==null||container==null||container.isEmpty())return false;
        String prefix=container+"|";
        for(String record:inventory)if(record!=null&&record.startsWith(prefix))return true;
        return false;
    }

    private static String inventoryContainer(String path){
        if(path==null)return "";
        String normalized=path.replace('\\','/').toLowerCase(Locale.ROOT);
        String[] supported={"anim/anim.img","anim/cuts.img","texdb/gta3.img",
            "texdb/gta_int.img","texdb/player.img","texdb/cutscene.img"};
        for(String container:supported)
            if(normalized.equals(container)||normalized.endsWith("/"+container))return container;
        return "";
    }

    static void writeProbe(Path root,StringBuilder out){
        Path tmp=null;boolean deleted=false;
        try{
            if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("directorio no disponible");
            tmp=root.resolve(".samodmanager-probe-"+UUID.randomUUID()+".tmp");
            try(OutputStream os=Files.newOutputStream(tmp,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
                os.write(MARKER);
            }catch(FileAlreadyExistsException e){tmp=null;throw e;}
            boolean verified=Arrays.equals(MARKER,Files.readAllBytes(tmp));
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
