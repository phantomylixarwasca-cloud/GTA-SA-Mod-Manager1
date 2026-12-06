package com.samodmanager.app;

import java.io.*;
import java.util.Locale;

/** Mirrors the bounded native file VM grammar; no game code or files are modified. */
final class CleoFileAudit {
    static final int MAX_BYTES=4096; // execution/installation limit, mirrored by C++
    static final int MAX_AUDIT_BYTES=16*1024*1024; // analysis only
    static final String TARGET="modloader/samm-cleo-test/samm-import.csa";
    static final class Result {
        final boolean valid; final String report;
        Result(boolean valid,String report){this.valid=valid;this.report=report;}
    }
    static byte[] read(InputStream in)throws IOException{
        if(in==null)throw new IOException("No se pudo abrir el archivo.");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192];int n;
        while((n=in.read(b))!=-1){if(n==0)continue;if(out.size()+n>MAX_AUDIT_BYTES)throw new IOException("El archivo supera 16 MiB, límite de lectura del analizador. No se ha instalado ni ejecutado.");out.write(b,0,n);}
        return out.toByteArray();
    }
    private static int u(byte b){return b&255;}
    private static int u16(byte[] b,int i){return u(b[i])|(u(b[i+1])<<8);}
    private static long u32(byte[] b,int i){return (long)u(b[i])|((long)u(b[i+1])<<8)|((long)u(b[i+2])<<16)|((long)u(b[i+3])<<24);}
    private static String hex(byte[] b,int start,int end){
        StringBuilder out=new StringBuilder();
        final char[] digits="0123456789ABCDEF".toCharArray();
        for(int i=Math.max(0,start);i<Math.min(b.length,end);i++){
            if(out.length()>0)out.append(' ');
            int value=u(b[i]);out.append(digits[value>>>4]).append(digits[value&15]);
        }
        return out.toString();
    }
    private static String sha256(byte[] b){
        try{
            byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(b);
            return hex(hash,0,hash.length).replace(" ","");
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static Result inspect(byte[] b){
        StringBuilder report=new StringBuilder("Tamaño: ").append(b.length).append(" bytes\n");
        if(b.length<2||b.length>MAX_AUDIT_BYTES)return fail(report,b,0,"Tamaño fuera del límite de análisis");
        report.append("SHA-256: ").append(sha256(b)).append("\n");
        report.append("Cabecera (hasta 64 bytes): ").append(hex(b,0,64)).append("\n");
        boolean sizeAllowed=b.length<=MAX_BYTES;
        if(!sizeAllowed)report.append("Solo análisis: supera el límite experimental de ejecución de 4096 bytes.\n");
        report.append("\nPrefijo de instrucciones reconocido:\n");
        int i=0,count=0;long wait=0;
        while(i<b.length){
            int offset=i;
            if(count++>=256)return fail(report,b,offset,"Límite de 256 instrucciones del intérprete; no se presupone el formato restante");
            if(b.length-i<2)return fail(report,b,offset,"Opcode truncado");
            int op=u16(b,i);i+=2;
            report.append(String.format(Locale.ROOT,"%04X · %04X ",offset,op));
            switch(op){
                case 0:report.append("NOP\n");break;
                case 1:
                    if(b.length-i<5||u(b[i])!=1)return fail(report,b,offset,"WAIT requiere literal int32");
                    long ms=u32(b,i+1);i+=5;wait+=ms;
                    if(ms>10000||wait>30000)return fail(report,b,offset,"WAIT fuera de límites");
                    report.append("WAIT ").append(ms).append(" ms\n");break;
                case 0x0dd5:
                    if(b.length-i<3||u(b[i])!=3)return fail(report,b,offset,"GET_PLATFORM requiere variable local");
                    int local=u16(b,i+1);i+=3;
                    if(local>=32)return fail(report,b,offset,"Variable fuera de rango");
                    report.append("GET_PLATFORM ").append(local).append("@\n");break;
                case 0x004e:
                    if(i!=b.length)return fail(report,b,offset,"Datos después de TERMINATE");
                    report.append("TERMINATE\n\nCompatible con el intérprete limitado SAMM. Instrucciones: ").append(count).append(". WAIT total: ").append(wait).append(" ms.");
                    if(!sizeAllowed)return fail(report,b,offset,"Supera el límite de ejecución");
                    return new Result(true,report.toString());
                default:return fail(report,b,offset,String.format(Locale.ROOT,"Opcode %04X no implementado",op));
            }
        }
        return fail(report,b,i,"Falta TERMINATE");
    }
    private static Result fail(StringBuilder s,byte[] bytes,int at,String why){
        int start=Math.max(0,at-16);
        s.append("\nNO EJECUTABLE con SAMM actual · offset ").append(at)
            .append(String.format(Locale.ROOT," (0x%X): ",at)).append(why).append(".\n");
        s.append(String.format(Locale.ROOT,"Contexto hexadecimal desde 0x%X: ",start))
            .append(hex(bytes,start,at+48)).append("\n");
        s.append("No se ejecutará el archivo. El análisis lineal se detiene donde ya no puede determinar con certeza el tamaño de la instrucción; el resto no se clasifica como opcodes.");
        return new Result(false,s.toString());
    }
}
