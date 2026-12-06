package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Read-only ARM64 ELF inspection for planning a CLEO port; never loads or calls game code. */
final class CleoAbiProbe {
    static final long MAX_LIB=256L*1024*1024;
    static final String[] SYMBOLS={
        "_ZN11CTheScripts14StartNewScriptEPh","_ZN11CTheScripts14StartNewScriptEi",
        "_ZN11CTheScripts7ProcessEv", "_ZN11CTheScripts4InitEv","_ZN11CTheScripts4LoadEv","_ZN11CTheScripts4SaveEv",
        "_ZN11CTheScripts9SerializeER8FArchive","_ZN11CTheScripts11ScriptSpaceE",
        "_ZN11CTheScripts14pActiveScriptsE","_ZN11CTheScripts12pIdleScriptsE",
        "_ZN14CRunningScript17ProcessOneCommandEv","_ZN14CRunningScript7ProcessEv",
        "_ZN14CRunningScript17CollectParametersEs","_ZN14CRunningScript17CollectParametersEPjs",
        "_ZN14CRunningScript26GetPointerToScriptVariableEh","_ZN14CRunningScript26GetPointerToScriptVariableEPjh",
        "_ZN14CRunningScript17UpdateCompareFlagEh","_ZN14CRunningScript20RemoveScriptFromListEPPS_",
        "_ZN14CRunningScript15AddScriptToListEPPS_","_ZN14CRunningScript23ReadTextLabelFromScriptEPch",
        "_ZN14CRunningScript20ProcessCommands0To99Ei","_ZN14CRunningScript25ProcessCommands2200To2299Ei",
        "_ZN14CRunningScript25ProcessCommands2300To2399Ei","_ZN14CRunningScript25ProcessCommands2600To2699Ei",
        "ScriptParams","_ZN6CTimer22m_snTimeInMillisecondsE","_ZN5CText3GetEPKc",
        "_ZN4CHud4DrawEv","_ZN4CPad9GetPadEi","LIB_PointerGetCoordinates"
    };
    private CleoAbiProbe(){}

    static String inspectInstalled(List<File> apks,File cache,String version)throws IOException{
        File owner=null;
        long bytes=0;
        for(File apk:apks){
            try(ZipFile zip=new ZipFile(apk)){
                ZipEntry e=zip.getEntry("lib/arm64-v8a/libGame.so");
                if(e==null)continue;
                if(owner!=null)throw new IOException("libGame.so ARM64 aparece en más de un APK.");
                owner=apk;bytes=e.getSize();
            }
        }
        if(owner==null)throw new IOException("No se encontró lib/arm64-v8a/libGame.so en los APK instalados.");
        if(bytes<64||bytes>MAX_LIB)throw new IOException("Tamaño de libGame fuera del límite de diagnóstico.");
        if(cache.getUsableSpace()<bytes+8L*1024*1024)throw new IOException("Espacio temporal insuficiente para el diagnóstico.");
        File temp=File.createTempFile("cleo-abi-",".elf",cache);
        try{
            try(ZipFile zip=new ZipFile(owner);
                InputStream in=new BufferedInputStream(zip.getInputStream(zip.getEntry("lib/arm64-v8a/libGame.so")));
                OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))){
                byte[] buf=new byte[262144];long done=0,last=0;int n;
                while((n=in.read(buf))!=-1){
                    done+=n;if(done>bytes)throw new IOException("Tamaño ELF inconsistente.");
                    out.write(buf,0,n);
                    long now=System.nanoTime();
                    if(now-last>350000000L){OperationProgress.report("Leyendo libGame.so · bytes",done,bytes);last=now;}
                }
                if(done!=bytes)throw new IOException("Biblioteca incompleta.");
                OperationProgress.report("Leyendo libGame.so · bytes",done,bytes);
            }
            OperationProgress.report("Auditando símbolos del motor CLEO",0,0);
            return "GTA SA "+version+"\nOrigen: "+owner.getName()+" / lib/arm64-v8a/libGame.so\n"+
                inspectElf(temp);
        }finally{Files.deleteIfExists(temp.toPath());}
    }

    private static final class Section{
        long type,flags,addr,off,size,link,entsize;
    }
    private static final class Hit{
        long addr,size;int type,section;
        Hit(long a,long z,int t,int s){addr=a;size=z;type=t;section=s;}
    }
    private static void range(long off,long len,long file)throws IOException{
        if(off<0||len<0||off>file||len>file-off)throw new IOException("Estructura ELF fuera de rango.");
    }
    private static int u16(RandomAccessFile f)throws IOException{return f.readUnsignedByte()|(f.readUnsignedByte()<<8);}
    private static long u32(RandomAccessFile f)throws IOException{return Integer.toUnsignedLong(Integer.reverseBytes(f.readInt()));}
    private static long u64(RandomAccessFile f)throws IOException{return Long.reverseBytes(f.readLong());}
    private static String hex(long n){return "0x"+Long.toUnsignedString(n,16);}
    private static String str(byte[] table,long off)throws IOException{
        if(off<0||off>=table.length)throw new IOException("Nombre ELF fuera de rango.");
        int p=(int)off,end=p;while(end<table.length&&table[end]!=0)end++;
        if(end==table.length)throw new IOException("Nombre ELF no terminado.");
        return new String(table,p,end-p,StandardCharsets.UTF_8);
    }
    private static String digest(File lib)throws IOException{
        try(InputStream in=new BufferedInputStream(new FileInputStream(lib))){
            java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf=new byte[262144];int n;while((n=in.read(buf))!=-1)md.update(buf,0,n);
            StringBuilder s=new StringBuilder();for(byte b:md.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
    }
    static String inspectElf(File lib)throws IOException{
        long len=lib.length();Map<String,Hit> found=new LinkedHashMap<>();
        Set<String> wanted=new HashSet<>(Arrays.asList(SYMBOLS));
        StringBuilder extra=new StringBuilder();
        try(RandomAccessFile f=new RandomAccessFile(lib,"r")){
            range(0,64,len);byte[] id=new byte[16];f.readFully(id);
            if(id[0]!=0x7f||id[1]!='E'||id[2]!='L'||id[3]!='F'||id[4]!=2||id[5]!=1)
                throw new IOException("Se requiere ELF64 little-endian.");
            if(u16(f)!=3||u16(f)!=183)throw new IOException("No es una biblioteca ARM64 ET_DYN.");
            f.seek(40);long shoff=u64(f);
            f.seek(58);int entsize=u16(f),count=u16(f);
            if(shoff==0||count==0||entsize<64||count>8192)
                throw new IOException("ELF sin tabla de secciones estándar; no se asumirán símbolos.");
            range(shoff,(long)entsize*count,len);
            Section[] sections=new Section[count];
            for(int i=0;i<count;i++){
                f.seek(shoff+(long)i*entsize+4);Section s=new Section();
                s.type=u32(f);s.flags=u64(f);s.addr=u64(f);s.off=u64(f);s.size=u64(f);
                s.link=u32(f);f.skipBytes(12);s.entsize=u64(f);
                if(s.type!=8)range(s.off,s.size,len);
                sections[i]=s;
            }
            int tables=0;
            for(Section s:sections){
                if(s.type!=11)continue; // SHT_DYNSYM: symbols usable by the dynamic linker
                tables++;
                if(s.entsize<24||s.entsize>256||s.size%s.entsize!=0||s.size/s.entsize>1000000||
                    s.link>=count||sections[(int)s.link].type!=3)throw new IOException("Tabla dinámica ELF no válida.");
                Section st=sections[(int)s.link];
                if(st.size<=0||st.size>32L*1024*1024)throw new IOException("Tabla de nombres fuera del límite.");
                byte[] strings=new byte[(int)st.size];f.seek(st.off);f.readFully(strings);
                for(long i=0;i<s.size/s.entsize;i++){
                    f.seek(s.off+i*s.entsize);long name=u32(f);int info=f.readUnsignedByte(),other=f.readUnsignedByte(),ndx=u16(f);
                    long addr=u64(f),size=u64(f);
                    if(name==0||ndx==0||ndx>=count||(other&3)==2)continue;
                    String symbol=str(strings,name);
                    boolean scriptRelated=(symbol.contains("CRunningScript")||symbol.contains("CTheScripts"))&&
                        (symbol.contains("ProcessCommands")||symbol.contains("ProcessOneCommand")||symbol.contains("StartNewScript")||
                         symbol.contains("CollectParameters")||symbol.contains("PointerToScriptVariable")||symbol.contains("UpdateCompareFlag"));
                    if(wanted.contains(symbol)||scriptRelated){
                        if(found.size()>=300&&!wanted.contains(symbol))continue;
                        found.putIfAbsent(symbol,new Hit(addr,size,info&15,ndx));
                    }
                }
            }
            if(tables==0)throw new IOException("No se encontró SHT_DYNSYM.");
            StringBuilder out=new StringBuilder("ELF64 AArch64 · ").append(len).append(" bytes\nSHA256: ").append(digest(lib)).append("\n");
            int yes=0;
            for(String name:SYMBOLS){
                Hit hit=found.remove(name);
                out.append(hit==null?"NO  ":"SI  ").append(name);
                if(hit!=null){yes++;appendHit(out,hit,sections,f,len);}
                out.append("\n");
            }
            for(Map.Entry<String,Hit> entry:found.entrySet()){
                extra.append("SI  ").append(entry.getKey());appendHit(extra,entry.getValue(),sections,f,len);extra.append("\n");
            }
            return out.append("\nSímbolos de referencia: ").append(yes).append("/").append(SYMBOLS.length)
                .append("\nVariantes adicionales:\n").append(extra)
                .append("\nSolo lectura. Los símbolos no prueban compatibilidad de estructuras ni ejecución de CLEO. No se instaló ni ejecutó ningún script.").toString();
        }
    }
    private static void appendHit(StringBuilder out,Hit hit,Section[] sections,RandomAccessFile f,long file)throws IOException{
        out.append(" · RVA ").append(hex(hit.addr)).append(" · size ").append(hit.size);
        Section s=sections[hit.section];
        if(hit.type!=2||s.type==8||(s.flags&4)==0||hit.addr<s.addr||hit.addr-s.addr>=s.size||hit.size<=0)return;
        long offset=hit.addr-s.addr;int n=(int)Math.min(16,Math.min(hit.size,s.size-offset));
        range(s.off+offset,n,file);f.seek(s.off+offset);
        out.append(" · bytes ");
        for(int i=0;i<n;i++)out.append(String.format(Locale.ROOT,"%02x",f.readUnsignedByte()));
    }
}
