package com.samodmanager.app;
import java.io.*;
import java.util.*;
import java.util.zip.*;

// Original bytes are preserved; the storage suffix prevents other loaders
// from treating these unvalidated files as executable scripts.
public final class CleoPack {
    public static final String PREFIX="modloader/samm-cleo-test/pack-";
    public static final int MAX_FILE=1024*1024,MAX_TOTAL=8*1024*1024,MAX_FILES=64;
    public static boolean nameOk(String n){
        return n!=null&&n.matches("(?i)[a-z0-9][a-z0-9 _+.-]{0,95}\\.(csa|csi|fxt)")&&!n.contains("..");
    }
    public static boolean targetOk(String target){
        return target.startsWith(PREFIX)&&target.endsWith(".samm")&&nameOk(target.substring(PREFIX.length(),target.length()-5));
    }
    public static String target(String name){return PREFIX+name+".samm";}
    public static byte[] bounded(InputStream in,int limit)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            if(out.size()+n>limit)throw new IOException("Archivo excede el limite");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    public static Map<String,byte[]> readZip(InputStream in)throws IOException{
        if(in==null)throw new IOException("ZIP no disponible");
        Map<String,byte[]> out=new LinkedHashMap<>();
        Set<String> names=new HashSet<>();
        long total=0;int entries=0;
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(in))){
            for(ZipEntry e;(e=zip.getNextEntry())!=null;){
                if(++entries>128)throw new IOException("Demasiadas entradas ZIP");
                if(e.isDirectory()){zip.closeEntry();continue;}
                String name=e.getName();
                if(!nameOk(name)||!names.add(name.toLowerCase(Locale.ROOT)))throw new IOException("Nombre no admitido o duplicado: "+name);
                if(out.size()>=MAX_FILES)throw new IOException("Demasiados archivos CLEO");
                byte[] b=bounded(zip,MAX_FILE);
                if(b.length==0||(total+=b.length)>MAX_TOTAL)throw new IOException("Archivo vacio o limite total excedido");
                out.put(name,b);zip.closeEntry();
            }
        }
        if(out.isEmpty())throw new IOException("ZIP sin archivos CLEO");
        return out;
    }
    public static boolean executable(String name,byte[] b){
        return name.toLowerCase(Locale.ROOT).endsWith(".csi")&&b.length<=CleoFileAudit.MAX_BYTES&&CleoFileAudit.inspect(b,true).valid;
    }
    public static String status(String name,byte[] b){
        String lower=name.toLowerCase(Locale.ROOT);
        if(lower.endsWith(".fxt"))return "FXT · textos";
        if(b.length>CleoFileAudit.MAX_BYTES)return "Pendiente · tamaño";
        if(lower.endsWith(".csa"))return "CSA · arranque pendiente";
        return executable(name,b)?"Compatible · manual":"Pendiente · opcodes";
    }
    public static String report(String name,byte[] b){
        return name.toLowerCase(Locale.ROOT).endsWith(".fxt")?CleoFileAudit.inspectFxt(b):CleoFileAudit.inspect(b,true).report;
    }
    public static byte[] normalizedFxt(byte[] b)throws IOException{return CleoFileAudit.normalizeFxt(b);}
}
