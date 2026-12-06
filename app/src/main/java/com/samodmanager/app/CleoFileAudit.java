package com.samodmanager.app;

import java.io.*;
import java.util.Locale;

/** Mirrors the bounded native file VM grammar; no game code or files are modified. */
final class CleoFileAudit {
    static final int MAX_BYTES=4096;
    static final String TARGET="modloader/samm-cleo-test/samm-import.csa";
    static final class Result {
        final boolean valid; final String report;
        Result(boolean valid,String report){this.valid=valid;this.report=report;}
    }
    static byte[] read(InputStream in)throws IOException{
        if(in==null)throw new IOException("No se pudo abrir el archivo.");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[1024];int n;
        while((n=in.read(b))!=-1){if(n==0)continue;if(out.size()+n>MAX_BYTES)throw new IOException("Supera 4096 bytes; no compatible con este intérprete experimental.");out.write(b,0,n);}
        return out.toByteArray();
    }
    private static int u(byte b){return b&255;}
    private static int u16(byte[] b,int i){return u(b[i])|(u(b[i+1])<<8);}
    private static long u32(byte[] b,int i){return (long)u(b[i])|((long)u(b[i+1])<<8)|((long)u(b[i+2])<<16)|((long)u(b[i+3])<<24);}
    static Result inspect(byte[] b){
        StringBuilder report=new StringBuilder("Tamaño: ").append(b.length).append(" bytes\n");
        if(b.length<2||b.length>MAX_BYTES)return fail(report,0,"Tamaño inválido");
        int i=0,count=0;long wait=0;
        while(i<b.length){
            int offset=i;
            if(count++>=256||b.length-i<2)return fail(report,offset,"Límite de instrucciones o opcode truncado");
            int op=u16(b,i);i+=2;
            report.append(String.format(Locale.ROOT,"%04X · %04X ",offset,op));
            switch(op){
                case 0:report.append("NOP\n");break;
                case 1:
                    if(b.length-i<5||u(b[i])!=1)return fail(report,offset,"WAIT requiere literal int32");
                    long ms=u32(b,i+1);i+=5;wait+=ms;
                    if(ms>10000||wait>30000)return fail(report,offset,"WAIT fuera de límites");
                    report.append("WAIT ").append(ms).append(" ms\n");break;
                case 0x0dd5:
                    if(b.length-i<3||u(b[i])!=3)return fail(report,offset,"GET_PLATFORM requiere variable local");
                    int local=u16(b,i+1);i+=3;
                    if(local>=32)return fail(report,offset,"Variable fuera de rango");
                    report.append("GET_PLATFORM ").append(local).append("@\n");break;
                case 0x004e:
                    if(i!=b.length)return fail(report,offset,"Datos después de TERMINATE");
                    report.append("TERMINATE\n\nCompatible con el intérprete limitado SAMM. Instrucciones: ").append(count).append(". WAIT total: ").append(wait).append(" ms.");
                    return new Result(true,report.toString());
                default:return fail(report,offset,String.format(Locale.ROOT,"Opcode %04X no implementado",op));
            }
        }
        return fail(report,i,"Falta TERMINATE");
    }
    private static Result fail(StringBuilder s,int at,String why){
        return new Result(false,s.append("\nNO COMPATIBLE · offset ").append(at).append(": ").append(why).append(".\nNo se ejecutará el archivo. El análisis se detuvo en la primera instrucción incompatible.").toString());
    }
}
