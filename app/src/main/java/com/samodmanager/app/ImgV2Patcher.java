package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Rebuilds a private IMG VER2 copy and replaces only explicitly matched entries. */
final class ImgV2Patcher {
    static final class Replacement {
        final String name;
        final File file;
        Replacement(String name,File file){this.name=name;this.file=file;}
    }
    private static final long SECTOR=2048L;
    private static final long MAX_IMG_BYTES=2L*1024L*1024L*1024L;
    private static final long MAX_ENTRIES=100000L;

    private static final class Entry {
        String name;
        byte[] nameBytes;
        long oldOffsetBytes;
        long oldDataBytes;
        int oldStreaming,oldArchive;
        File replacement;
        long newOffsetSectors,newDataBytes,newSectors;
        int newStreaming,newArchive;
    }
    private ImgV2Patcher(){}

    static File patchFromObb(File obbRoot,String container,List<Replacement> replacements,File output)throws IOException{
        if(obbRoot==null||!obbRoot.isDirectory())throw new IOException("No se encontró la carpeta OBB de GTA SA.");
        if(!isAllowedContainer(container))throw new IOException("Contenedor IMG no autorizado: "+container);
        File[] obbs=obbRoot.listFiles((dir,name)->name.toLowerCase(Locale.ROOT).endsWith(".obb"));
        if(obbs==null||obbs.length==0)throw new IOException("No hay archivos OBB legibles en "+obbRoot);
        Arrays.sort(obbs,Comparator.comparing(File::getName));
        File selectedObb=null;String selectedEntryName=null;long selectedEntrySize=-1;
        for(File obb:obbs){
            if(!obb.isFile()||!obb.canRead())continue;
            try(ZipFile zip=new ZipFile(obb)){
                ZipEntry entry=findContainerEntry(zip,container);
                if(entry!=null){
                    if(selectedObb!=null)throw new IOException("Más de un OBB contiene "+container+"; no se elegirá una base ambigua.");
                    selectedObb=obb;selectedEntryName=entry.getName();selectedEntrySize=entry.getSize();
                }
            }catch(ZipException e){
                // Ignore unrelated files that are not readable ZIP-based OBBs.
            }
        }
        if(selectedObb==null)throw new IOException("No se encontró "+container+" dentro de los OBB del juego.");
        if(output.getParentFile()==null||!output.getParentFile().isDirectory())
            throw new IOException("La carpeta temporal para reconstruir IMG no existe.");
        long sourceSize=selectedEntrySize;
        if(sourceSize>0){
            long addedBytes=0;
            for(Replacement replacement:replacements){
                if(replacement==null||replacement.file==null)continue;
                long size=replacement.file.length();
                if(addedBytes>Long.MAX_VALUE-size)throw new IOException("Tamaño total de recursos IMG fuera de rango.");
                addedBytes+=size;
            }
            long required=Long.MAX_VALUE;
            if(sourceSize<=(Long.MAX_VALUE-33554432L-addedBytes)/2)
                required=sourceSize*2+addedBytes+33554432L;
            if(output.getParentFile().getUsableSpace()<required)
                throw new IOException("Espacio libre insuficiente para reconstruir "+container+
                    ". Se necesitan aproximadamente "+required+" bytes temporales, incluidos los recursos nuevos.");
        }
        File base=File.createTempFile("samm-base-img-",".img",output.getParentFile());
        try{
            try(ZipFile zip=new ZipFile(selectedObb)){
                ZipEntry entry=zip.getEntry(selectedEntryName);
                if(entry==null)throw new IOException("El contenedor IMG desapareció del OBB seleccionado.");
                try(InputStream in=zip.getInputStream(entry);
                    OutputStream out=new BufferedOutputStream(new FileOutputStream(base))){
                    copyBounded(in,out,MAX_IMG_BYTES);
                }
            }
            patchFile(base,replacements,output);
            return output;
        }finally{
            if(base.exists()&&!base.delete())base.deleteOnExit();
        }
    }

    static File patchFile(File base,List<Replacement> replacements,File output)throws IOException{
        if(base==null||!base.isFile()||base.length()<8||base.length()>MAX_IMG_BYTES)
            throw new IOException("IMG base ausente o fuera del límite de 2 GiB.");
        if(replacements==null||replacements.isEmpty())throw new IOException("No hay recursos para insertar en IMG.");
        if(output==null)throw new IOException("No hay destino temporal para IMG.");
        Map<String,Replacement> replacementMap=new LinkedHashMap<>();
        for(Replacement replacement:replacements){
            if(replacement==null||replacement.file==null||!replacement.file.isFile()||replacement.file.length()<=0)
                throw new IOException("Recurso de reemplazo vacío o no disponible.");
            String name=normalizeName(replacement.name);
            if(name.isEmpty()||name.getBytes(StandardCharsets.ISO_8859_1).length>24)
                throw new IOException("Nombre de recurso IMG inválido o mayor de 24 bytes: "+replacement.name);
            String key=name.toLowerCase(Locale.ROOT);
            if(replacementMap.put(key,new Replacement(name,replacement.file))!=null)
                throw new IOException("El paquete contiene más de un recurso para "+name);
            validateResource(name,replacement.file);
        }

        List<Entry> entries=new ArrayList<>();
        Set<String> names=new HashSet<>();
        try(RandomAccessFile in=new RandomAccessFile(base,"r")){
            byte[] header=new byte[8];in.readFully(header);
            if(header[0]!='V'||header[1]!='E'||header[2]!='R'||header[3]!='2')
                throw new IOException("El IMG original no tiene firma VER2.");
            long count=u32(header,4);
            long tableBytes=8L+count*32L;
            long minimumDataOffset=((tableBytes+SECTOR-1)/SECTOR)*SECTOR;
            if(count<=0||count>MAX_ENTRIES||tableBytes>base.length()||minimumDataOffset>base.length())
                throw new IOException("La tabla IMG original está fuera de límites.");
            for(long i=0;i<count;i++){
                byte[] row=new byte[32];in.readFully(row);
                Entry entry=new Entry();
                long oldOffsetSectors=u32(row,0);
                entry.oldStreaming=u16(row,4);entry.oldArchive=u16(row,6);
                int sectors=entry.oldStreaming!=0?entry.oldStreaming:entry.oldArchive;
                int end=8;while(end<32&&row[end]!=0)end++;
                if(end==8)throw new IOException("El IMG original contiene una entrada sin nombre (índice "+i+").");
                entry.nameBytes=Arrays.copyOfRange(row,8,32);
                entry.name=new String(row,8,end-8,StandardCharsets.ISO_8859_1);
                String key=entry.name.toLowerCase(Locale.ROOT);
                if(!names.add(key))throw new IOException("El IMG original contiene nombres duplicados: "+entry.name);
                entry.oldOffsetBytes=oldOffsetSectors*SECTOR;
                entry.oldDataBytes=(long)sectors*SECTOR;
                if(sectors<=0||entry.oldOffsetBytes<minimumDataOffset||entry.oldOffsetBytes>base.length()||
                    entry.oldDataBytes>base.length()-entry.oldOffsetBytes)
                    throw new IOException("Rango inválido en IMG original para "+entry.name);
                Replacement replacement=replacementMap.remove(key);
                entry.replacement=replacement==null?null:replacement.file;
                entries.add(entry);
            }
            List<Entry> byOffset=new ArrayList<>(entries);
            byOffset.sort(Comparator.comparingLong(e->e.oldOffsetBytes));
            long previousEnd=minimumDataOffset;
            for(Entry entry:byOffset){
                if(entry.oldOffsetBytes<previousEnd)
                    throw new IOException("Las entradas IMG originales se solapan cerca de "+entry.name);
                previousEnd=entry.oldOffsetBytes+entry.oldDataBytes;
            }
            if(!replacementMap.isEmpty()){
                if(entries.size()+replacementMap.size()>MAX_ENTRIES)
                    throw new IOException("El IMG superaría el máximo de "+MAX_ENTRIES+" entradas.");
                for(Replacement addition:replacementMap.values()){
                    byte[] encoded=addition.name.getBytes(StandardCharsets.ISO_8859_1);
                    if(encoded.length>24||!new String(encoded,StandardCharsets.ISO_8859_1).equals(addition.name))
                        throw new IOException("Nombre nuevo incompatible con IMG VER2 (máximo 24 bytes de un solo byte): "+addition.name);
                    Entry entry=new Entry();
                    entry.name=addition.name;
                    entry.nameBytes=encoded;
                    entry.replacement=addition.file;
                    entries.add(entry);
                }
                replacementMap.clear();
            }
            long tableSize=8L+(long)entries.size()*32L;
            long nextSector=(tableSize+SECTOR-1)/SECTOR;
            for(Entry entry:entries){
                if(entry.replacement!=null){
                    entry.newDataBytes=entry.replacement.length();
                    entry.newSectors=(entry.newDataBytes+SECTOR-1)/SECTOR;
                    if(entry.newSectors<=0||entry.newSectors>65535)
                        throw new IOException("El recurso supera el máximo de sectores IMG: "+entry.name);
                    entry.newStreaming=(int)entry.newSectors;
                    entry.newArchive=(int)entry.newSectors;
                }else{
                    entry.newDataBytes=entry.oldDataBytes;
                    entry.newSectors=entry.oldDataBytes/SECTOR;
                    entry.newStreaming=entry.oldStreaming;
                    entry.newArchive=entry.oldArchive;
                }
                entry.newOffsetSectors=nextSector;
                if(nextSector>0xffffffffL||entry.newSectors>0xffffffffL-nextSector)
                    throw new IOException("El IMG reconstruido supera el rango de offsets VER2.");
                nextSector+=entry.newSectors;
            }
            long finalBytes=nextSector*SECTOR;
            if(finalBytes>MAX_IMG_BYTES)throw new IOException("El IMG reconstruido supera el límite de 2 GiB.");
            File parent=output.getParentFile();if(parent!=null&&!parent.isDirectory()&&!parent.mkdirs())
                throw new IOException("No se pudo crear la carpeta temporal de IMG.");
            try(RandomAccessFile out=new RandomAccessFile(output,"rw")){
                out.setLength(0);
                out.write(new byte[]{'V','E','R','2'});
                writeU32(out,entries.size());
                for(Entry entry:entries){
                    writeU32(out,entry.newOffsetSectors);
                    writeU16(out,entry.newStreaming);writeU16(out,entry.newArchive);
                    byte[] name=new byte[24];
                    System.arraycopy(entry.nameBytes,0,name,0,Math.min(24,entry.nameBytes.length));
                    out.write(name);
                }
                long dataStart=((8L+(long)entries.size()*32L+SECTOR-1)/SECTOR)*SECTOR;
                writeZeros(out,dataStart-out.getFilePointer());
                byte[] buffer=new byte[65536];
                for(Entry entry:entries){
                    long start=entry.newOffsetSectors*SECTOR;
                    if(out.getFilePointer()!=start)out.seek(start);
                    if(entry.replacement!=null){
                        try(InputStream resource=new BufferedInputStream(new FileInputStream(entry.replacement))){
                            copyBounded(resource,new RandomAccessFileOutputStream(out),entry.newDataBytes);
                        }
                    }else{
                        in.seek(entry.oldOffsetBytes);
                        long remaining=entry.oldDataBytes;
                        while(remaining>0){
                            int n=in.read(buffer,0,(int)Math.min(buffer.length,remaining));
                            if(n<0)throw new EOFException("IMG original truncado al copiar "+entry.name);
                            out.write(buffer,0,n);remaining-=n;
                        }
                    }
                    long written=out.getFilePointer()-start;
                    if(entry.replacement!=null&&written!=entry.newDataBytes)
                        throw new IOException("Tamaño cambió durante la reconstrucción de "+entry.name);
                    if(written>entry.newSectors*SECTOR)
                        throw new IOException("El recurso excede los sectores reservados: "+entry.name);
                    writeZeros(out,entry.newSectors*SECTOR-written);
                }
                out.setLength(finalBytes);
            }
        }catch(IOException e){
            if(output.exists())output.delete();
            throw e;
        }
        String report;
        try(InputStream in=new FileInputStream(output)){
            report=ImgV2Inspector.inspect(in,output.length(),0);
        }
        if(!report.contains("IMG VER2 válido")||!report.contains("Entradas sin nombre: 0")||
            !report.contains("rangos inválidos: 0")){
            output.delete();
            throw new IOException("El IMG reconstruido no superó la validación: "+report);
        }
        return output;
    }

    private static ZipEntry findContainerEntry(ZipFile zip,String container)throws IOException{
        ZipEntry found=null;
        Enumeration<? extends ZipEntry> entries=zip.entries();
        while(entries.hasMoreElements()){
            ZipEntry entry=entries.nextElement();
            if(entry.isDirectory())continue;
            String name=entry.getName().replace('\\','/').toLowerCase(Locale.ROOT);
            if(name.equals(container)||name.endsWith("/"+container)){
                if(found!=null)throw new IOException("El OBB contiene más de una ruta para "+container+".");
                found=entry;
            }
        }
        return found;
    }

    private static void validateResource(String name,File file)throws IOException{
        String lower=name.toLowerCase(Locale.ROOT);
        byte[] prefix=new byte[24];int count;
        try(InputStream in=new FileInputStream(file)){count=in.read(prefix);}
        if(lower.endsWith(".txd"))
            throw new IOException("Un TXD no se inserta en IMG: debe convertirse a la caché TEXDB móvil.");
        if(lower.endsWith(".dff")){
            if(!ModPackageAnalyzer.validDff(new ModPackageAnalyzer.Asset(name,file.length(),prefix)))
                throw new IOException("DFF inválido o cabecera RenderWare no reconocida: "+name);
        }else if(lower.endsWith(".txd")){
            if(!ModPackageAnalyzer.validTxd(new ModPackageAnalyzer.Asset(name,file.length(),prefix)))
                throw new IOException("TXD inválido o cabecera RenderWare no reconocida: "+name);
        }else if(lower.endsWith(".ifp")){
            if(count<4||!starts(prefix,"ANPK")&&!starts(prefix,"ANP3"))
                throw new IOException("IFP sin cabecera ANPK/ANP3 reconocida: "+name);
        }else{
            throw new IOException("Tipo de recurso IMG no habilitado: "+name);
        }
    }
    private static boolean starts(byte[] b,String value){
        byte[] expected=value.getBytes(StandardCharsets.US_ASCII);
        if(b.length<expected.length)return false;
        for(int i=0;i<expected.length;i++)if(b[i]!=expected[i])return false;
        return true;
    }
    private static String normalizeName(String name){
        if(name==null)return "";
        String value=name.replace('\\','/').trim();
        if(value.contains("/")||value.contains(":")||value.equals(".")||value.equals(".."))return "";
        return value;
    }
    private static boolean isAllowedContainer(String container){
        return "anim/anim.img".equals(container)||"anim/cuts.img".equals(container)||
            "texdb/cutscene.img".equals(container)||"texdb/gta3.img".equals(container)||
            "texdb/gta_int.img".equals(container)||"texdb/player.img".equals(container);
    }
    private static long u32(byte[] b,int p){
        return ((long)b[p]&255L)|(((long)b[p+1]&255L)<<8)|(((long)b[p+2]&255L)<<16)|(((long)b[p+3]&255L)<<24);
    }
    private static int u16(byte[] b,int p){return (b[p]&255)|((b[p+1]&255)<<8);}
    private static void writeU32(RandomAccessFile out,long value)throws IOException{
        out.write((int)value&255);out.write((int)(value>>>8)&255);out.write((int)(value>>>16)&255);out.write((int)(value>>>24)&255);
    }
    private static void writeU16(RandomAccessFile out,int value)throws IOException{
        out.write(value&255);out.write((value>>>8)&255);
    }
    private static void writeZeros(RandomAccessFile out,long count)throws IOException{
        byte[] zeros=new byte[8192];
        while(count>0){int n=(int)Math.min(zeros.length,count);out.write(zeros,0,n);count-=n;}
    }
    private static void copyBounded(InputStream in,OutputStream out,long max)throws IOException{
        byte[] buffer=new byte[65536];long total=0;int n;
        while((n=in.read(buffer))!=-1){
            if(total>max-n)throw new IOException("El recurso IMG supera el tamaño esperado.");
            out.write(buffer,0,n);total+=n;
        }
    }
    private static final class RandomAccessFileOutputStream extends OutputStream{
        private final RandomAccessFile file;
        RandomAccessFileOutputStream(RandomAccessFile file){this.file=file;}
        @Override public void write(int b)throws IOException{file.write(b);}
        @Override public void write(byte[] b,int off,int len)throws IOException{file.write(b,off,len);}
    }
}
