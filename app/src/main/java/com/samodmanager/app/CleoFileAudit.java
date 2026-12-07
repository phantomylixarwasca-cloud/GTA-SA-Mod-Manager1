package com.samodmanager.app;

import java.io.*;
import java.util.Locale;

/** Mirrors the bounded native file VM grammar; no game code or files are modified. */
final class CleoFileAudit {
    static final int MAX_BYTES=4096; // execution/installation limit, mirrored by C++
    static final int MAX_AUDIT_BYTES=16*1024*1024; // analysis only
    static final String TARGET="modloader/samm-cleo-test/samm-import.csa";
    static final String CSI_TARGET="modloader/samm-cleo-test/samm-import.csi";
    static final String FXT_TARGET="modloader/samm-cleo-test/samm-import.fxt";
    static final int MAX_FXT_BYTES=65536;
    static boolean isTarget(String name){return TARGET.equals(name)||CSI_TARGET.equals(name)||FXT_TARGET.equals(name);}
    static int targetLimit(String name){return FXT_TARGET.equals(name)?MAX_FXT_BYTES:MAX_BYTES;}
    // Normalize only explicitly supported entries; never execute text as code.
    static byte[] normalizeFxt(byte[] b)throws IOException{
        if(b.length>1024*1024)throw new IOException("FXT supera 1 MiB");
        for(byte x:b)if(x==0)throw new IOException("FXT contiene NUL");
        String t=new String(b,java.nio.charset.StandardCharsets.UTF_8);
        if(t.startsWith("\uFEFF"))t=t.substring(1);
        if(t.indexOf('\uFFFD')>=0)t=new String(b,java.nio.charset.Charset.forName("windows-1252"));
        java.util.Set<String> keys=new java.util.HashSet<>();
        StringBuilder out=new StringBuilder();
        for(String line:t.split("\\r?\\n")){
            String s=line.trim();
            if(s.isEmpty()||s.startsWith("#")||s.startsWith("//")||s.startsWith(";"))continue;
            int sep=0;while(sep<s.length()&&!Character.isWhitespace(s.charAt(sep)))sep++;
            String key=s.substring(0,sep).toUpperCase(Locale.ROOT);
            String value=s.substring(sep).trim();
            if(!key.matches("[A-Z0-9_]{1,7}")||value.isEmpty())continue;
            if(!keys.add(key))throw new IOException("Clave FXT duplicada: "+key);
            if(value.length()>1024||keys.size()>1024)throw new IOException("FXT fuera del perfil de texto");
            out.append(key).append(' ').append(value).append('\n');
        }
        byte[] normalized=out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if(normalized.length==0||normalized.length>MAX_FXT_BYTES)throw new IOException("Diccionario FXT vacío o supera 64 KiB");
        return normalized;
    }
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
    private static final class IntegerOperand {
        final int value,end; final boolean local;
        IntegerOperand(int value,int end,boolean local){this.value=value;this.end=end;this.local=local;}
    }
    private static IntegerOperand intOperand(byte[] b,int i){
        if(i>=b.length)return null;
        int type=u(b[i++]),width=type==1?4:type==4?1:(type==5||type==3)?2:0;
        if(width==0||b.length-i<width)return null;
        long bits=width==1?u(b[i]):width==2?u16(b,i):u32(b,i);
        if(type==3)return bits<32?new IntegerOperand((int)bits,i+width,true):null;
        long value=(u(b[i+width-1])&128)!=0?bits-(1L<<(width*8)):bits;
        return new IntegerOperand((int)value,i+width,false);
    }
    static Result inspect(byte[] b){return inspect(b,true);}
    static Result inspect(byte[] b,boolean manual){
        StringBuilder report=new StringBuilder("Tamaño: ").append(b.length).append(" bytes\n");
        if(b.length<2||b.length>MAX_AUDIT_BYTES)return fail(report,b,0,"Tamaño fuera del límite de análisis");
        report.append("SHA-256: ").append(sha256(b)).append("\n");
        report.append("Cabecera (hasta 64 bytes): ").append(hex(b,0,64)).append("\n");
        boolean sizeAllowed=b.length<=MAX_BYTES;
        if(!sizeAllowed)report.append("Solo análisis: supera el límite experimental de ejecución de 4096 bytes.\n");
        report.append("\nPrefijo de instrucciones reconocido:\n");
        int i=0,count=0;long wait=0;
        int remaining=0;boolean needBranch=false;
        java.util.Set<Integer> entries=new java.util.HashSet<>();
        java.util.List<Integer> targets=new java.util.ArrayList<>();
        while(i<b.length){
            int offset=i;
            if(count++>=256)return fail(report,b,offset,"Límite de 256 instrucciones del intérprete; no se presupone el formato restante");
            if(b.length-i<2)return fail(report,b,offset,"Opcode truncado");
            if(remaining==0&&!needBranch)entries.add(offset);
            int op=u16(b,i);i+=2;
            if(!manual&&(op==0x01b6||op==0x01b7||op==0x00c0))return fail(report,b,offset,"Cambios de clima/hora solo permitidos en CSI manual");
            boolean cmp=op==0x0019||op==0x0029||op==0x8019||op==0x8029;
            if((remaining>0&&!cmp)||(needBranch&&remaining==0&&op!=0x004d)||(remaining==0&&cmp)||(!needBranch&&op==0x004d))
                return fail(report,b,offset,"Secuencia IF no admitida");
            report.append(String.format(Locale.ROOT,"%04X · %04X ",offset,op));
            switch(op){
                case 0:report.append("NOP\n");break;
                case 1:
                    if(i>=b.length)return fail(report,b,offset,"Falta parámetro WAIT");
                    int type=u(b[i++]),width=type==1?4:type==4?1:type==5?2:0;
                    if(width==0||b.length-i<width)return fail(report,b,offset,"WAIT requiere literal int8, int16 o int32");
                    if((u(b[i+width-1])&128)!=0)return fail(report,b,offset,"WAIT negativo");
                    long ms=width==1?u(b[i]):width==2?u16(b,i):u32(b,i);
                    i+=width;wait+=ms;
                    if(ms>10000||wait>30000)return fail(report,b,offset,"WAIT fuera de límites");
                    report.append("WAIT ").append(ms).append(" ms\n");break;
                case 0x03a4:
                    if(i>=b.length)return fail(report,b,offset,"SCRIPT_NAME sin parámetro");
                    int nameType=u(b[i++]),nameLength=8;
                    if(nameType==14){
                        if(i>=b.length)return fail(report,b,offset,"SCRIPT_NAME sin longitud");
                        nameLength=u(b[i++]);
                        if(nameLength==0||nameLength>64)return fail(report,b,offset,"Longitud de nombre fuera de perfil");
                    }else if(nameType!=9)return fail(report,b,offset,"SCRIPT_NAME requiere texto literal");
                    if(b.length-i<nameLength)return fail(report,b,offset,"SCRIPT_NAME truncado");
                    i+=nameLength;report.append("SCRIPT_NAME (metadato)\n");break;
                case 0x00d6:
                    if(b.length-i<2||u(b[i])!=4)return fail(report,b,offset,"IF requiere modo int8");
                    int mode=u(b[i+1]);i+=2;
                    if(mode>7&&(mode<21||mode>27))return fail(report,b,offset,"Modo IF fuera de rango");
                    remaining=mode<=7?mode+1:mode-19;needBranch=true;
                    report.append("IF ").append(mode>=21?"OR ":"AND ").append(remaining).append("\n");break;
                case 0x004d:case 0x0002:
                    if(b.length-i<5||u(b[i])!=1)return fail(report,b,offset,"Salto requiere etiqueta int32");
                    long label=(int)u32(b,i+1);i+=5;
                    if(label>=0||-label>=b.length)return fail(report,b,offset,"Solo destinos negativos dentro del script");
                    targets.add((int)-label);needBranch=false;
                    report.append(op==0x004d?"JUMP_IF_FALSE ":"JUMP ").append(-label).append("\n");break;
                case 0x0006:case 0x0019:case 0x0029:case 0x8019:case 0x8029:
                    if(b.length-i<4||u(b[i])!=3)return fail(report,b,offset,"SET_LOCAL requiere destino local");
                    int dst=u16(b,i+1);i+=3;
                    if(dst>=32)return fail(report,b,offset,"Variable fuera de rango");
                    int literalType=u(b[i++]),literalWidth=literalType==1?4:literalType==4?1:literalType==5?2:0;
                    if(literalWidth==0||b.length-i<literalWidth)return fail(report,b,offset,"SET_LOCAL requiere entero literal");
                    long bits=literalWidth==1?u(b[i]):literalWidth==2?u16(b,i):u32(b,i);
                    long value=(u(b[i+literalWidth-1])&128)!=0?bits-(1L<<(literalWidth*8)):bits;
                    i+=literalWidth;
                    if(cmp){
                        remaining--;
                        report.append((op&0x8000)!=0?"NOT ":"").append("COMPARE ").append(dst).append("@ ").append((op&0x7fff)==0x0019?"> ":">= ").append(value).append("\n");
                    }else report.append("SET_LOCAL ").append(dst).append("@ = ").append(value).append("\n");
                    break;
                case 0x0ddc:case 0x0ddd:
                    IntegerOperand first=intOperand(b,i);
                    IntegerOperand second=first==null?null:intOperand(b,first.end);
                    if(first==null||second==null||(op==0x0ddd&&!first.local))
                        return fail(report,b,offset,"MUTEX requiere enteros o locales; GET requiere destino local");
                    i=second.end;
                    report.append(op==0x0ddc?"SET_MUTEX_VAR ":"GET_MUTEX_VAR ")
                        .append(first.value).append(first.local?"@ ":" ").append(second.value).append(second.local?"@":"").append("\n");break;
                case 0x01b6:case 0x00c0:
                    IntegerOperand world=intOperand(b,i);
                    if(world==null||world.local||world.value<0||world.value>(op==0x01b6?19:23))
                        return fail(report,b,offset,"Clima/hora requiere literal dentro de rango");
                    i=world.end;
                    if(op==0x00c0){
                        IntegerOperand minute=intOperand(b,i);
                        if(minute==null||minute.local||minute.value<0||minute.value>59)return fail(report,b,offset,"Minutos fuera de rango");
                        i=minute.end;report.append("SET_TIME_OF_DAY ").append(world.value).append(":").append(minute.value).append("\n");
                    }else report.append("FORCE_WEATHER_NOW ").append(world.value).append("\n");
                    break;
                case 0x01b7:report.append("RELEASE_WEATHER\n");break;
                case 0x0dd5:case 0x077e:
                    if(b.length-i<3||u(b[i])!=3)return fail(report,b,offset,"GET_PLATFORM requiere variable local");
                    int local=u16(b,i+1);i+=3;
                    if(local>=32)return fail(report,b,offset,"Variable fuera de rango");
                    report.append(op==0x077e?"GET_AREA_VISIBLE (native bridge) ":"GET_PLATFORM ").append(local).append("@\n");break;
                case 0x004e:
                    if(i!=b.length)return fail(report,b,offset,"Datos después de TERMINATE");
                    for(int target:targets)if(!entries.contains(target))return fail(report,b,target,"Salto a destino no alineado o interior de IF");
                    report.append("TERMINATE\n\nCompatible con el intérprete limitado SAMM. Instrucciones: ").append(count).append(". WAIT total: ").append(wait).append(" ms.");
                    if(!sizeAllowed)return fail(report,b,offset,"Supera el límite de ejecución");
                    return new Result(true,report.toString());
                default:return fail(report,b,offset,String.format(Locale.ROOT,"Opcode %04X no implementado",op));
            }
        }
        return fail(report,b,i,"Falta TERMINATE");
    }
    // Read-only fixed-arity metadata; never used by the execution allowlist.
    private static int argc(int op){
        switch(op){
            case 0x0000:case 0x004e:case 0x0051:case 0x0df3:case 0x038b:return 0;
            case 0x0001:case 0x0002:case 0x004d:case 0x0050:case 0x00d6:
            case 0x0256:case 0x00df:case 0x03a4:case 0x0dd5:case 0x0df5:case 0x0df6:case 0x077e:case 0x0247:case 0x04ed:case 0x04ee:return 1;
            case 0x0004:case 0x0005:case 0x0006:case 0x0007:case 0x0019:case 0x0029:case 0x0038:case 0x0039:return 2;
            case 0x0ddc:case 0x0ddd:case 0x0df2:case 0x0df4:return 2;
            case 0x0de0:case 0x092b:return 3;
            case 0x00a0:return 4;
            default:return -1;
        }
    }
    private static String mnemonic(int op){
        switch(op){
            case 0x0000:return "NOP";case 0x0001:return "WAIT";case 0x0002:return "JUMP";
            case 0x004d:return "JUMP_IF_FALSE";case 0x004e:return "TERMINATE";
            case 0x0050:return "GOSUB";case 0x0051:return "RETURN";
            case 0x00d6:return "IF";case 0x0256:return "PLAYER_DEFINED";
            case 0x00df:return "ACTOR_DRIVING";case 0x03a4:return "SCRIPT_NAME";
            case 0x00a0:return "GET_ACTOR_COORDINATES";case 0x0dd5:return "GET_PLATFORM";
            case 0x0ddd:return "GET_MUTEX_VAR";case 0x0ddc:return "SET_MUTEX_VAR";
            case 0x0df2:return "CREATE_MENU";case 0x0df3:return "DELETE_MENU";case 0x0df4:return "GET_MENU_TOUCHED_ITEM";case 0x0df5:return "SET_MENU_ACTIVE_ITEM";case 0x0df6:return "GET_MENU_ACTIVE_ITEM";case 0x0de0:return "GET_TOUCH_POINT_STATE";
            case 0x077e:return "GET_AREA_VISIBLE";case 0x0247:return "REQUEST_MODEL";case 0x038b:return "LOAD_ALL_MODELS_NOW";case 0x04ed:return "REQUEST_ANIMATION";case 0x04ee:return "HAS_ANIMATION_LOADED";case 0x092b:return "GET_GROUP_MEMBER";case 0x0039:return "LOCAL_INT_EQUAL";
            case 0x0006:return "SET_LOCAL_INT";case 0x0019:return "LOCAL_INT_GREATER";case 0x0029:return "LOCAL_INT_GREATER_OR_EQUAL";
            default:return "SCM";
        }
    }
    private static int operandEnd(byte[] b,int i){
        if(i>=b.length)return -1;
        int t=u(b[i++]),size;
        switch(t){
            case 1:case 6:size=4;break;
            case 2:case 3:case 5:case 10:case 11:case 16:case 17:size=2;break;
            case 4:size=1;break;
            case 9:size=8;break;
            case 7:case 8:case 12:case 13:case 18:case 19:size=6;break;
            case 15:size=16;break;
            case 14:if(i>=b.length)return -1;size=u(b[i++]);break;
            default:return -1;
        }
        return size<=b.length-i?i+size:-1;
    }
    static String diagnosticPrefix(byte[] b){
        StringBuilder s=new StringBuilder("\n\nReconocimiento SCM (solo lectura; no implica ejecución):\n");
        int i=0,count=0;
        java.util.Set<Integer> visited=new java.util.HashSet<>();
        java.util.ArrayDeque<Integer> pending=new java.util.ArrayDeque<>();
        pending.add(0);
        while(!pending.isEmpty()&&count<128){
            i=pending.removeFirst();
            if(i<0||i>=b.length||!visited.add(i))continue;
            int start=i;
            if(b.length-i<2){s.append("Opcode truncado.\n");continue;}
            int raw=u16(b,i),op=raw&0x7fff,n=argc(op);i+=2;
            if(n<0){s.append(String.format(Locale.ROOT,"0x%04X · %04X: definición pendiente.\n",start,raw));continue;}
            int args=i;
            boolean ok=true;
            for(int a=0;a<n;a++){
                int next=operandEnd(b,i);
                if(next<0){ok=false;break;}i=next;
            }
            if(!ok){s.append(String.format(Locale.ROOT,"0x%04X · %04X: parámetro desconocido o truncado.\n",start,raw));continue;}
            s.append(String.format(Locale.ROOT,"0x%04X · %04X %s%s · %s\n",start,raw,(raw&0x8000)!=0?"NOT ":"",mnemonic(op),hex(b,args,i)));
            count++;
            if(op==0x004e||op==0x0051)continue;
            if(op==0x0002||op==0x004d||op==0x0050){
                // SCM negative offsets refer to this script; nonnegative offsets
                // refer to main.scm. Do not guess at indirect or external targets.
                if(i-args==5&&u(b[args])==1){
                    long label=(int)u32(b,args+1),target=-label;
                    if(label<0&&target<b.length-1){
                        s.append(String.format(Locale.ROOT,"  destino local candidato: 0x%04X\n",target));
                        if(op==0x004d&&i<b.length)pending.addFirst(i);
                        pending.addLast((int)target);
                    }else{
                        s.append("  destino externo o fuera de archivo; no seguido.\n");
                        if(op==0x004d&&i<b.length)pending.addFirst(i);
                    }
                }else{
                    s.append("  destino no resuelto.\n");
                    if(op==0x004d&&i<b.length)pending.addFirst(i);
                }
                if(op==0x0050)s.append("  retorno potencial: no se decodifica sin confirmar el flujo de retorno.\n");
                continue;
            }
            if(i<b.length)pending.addFirst(i);
        }
        return s.append("Instrucciones reconocidas: ").append(count).append(". Flujo estático parcial; los destinos son candidatos, no se ejecuta código ni se infieren instrucciones desconocidas.").toString();
    }
    static String inspectFxt(byte[] b){
        if(b.length>1024*1024)return "FXT: supera el límite de análisis de 1 MiB.";
        for(byte value:b)if(value==0)return "FXT: contiene NUL; no se reconoce como texto plano.";
        String text=new String(b,java.nio.charset.StandardCharsets.UTF_8);
        if(text.startsWith("\uFEFF"))text=text.substring(1);
        boolean replacement=text.indexOf('\uFFFD')>=0;
        if(replacement)text=new String(b,java.nio.charset.Charset.forName("windows-1252"));
        java.util.Set<String> keys=new java.util.HashSet<>();
        int entries=0,duplicates=0,invalid=0,lines=0;
        StringBuilder rejected=new StringBuilder();
        for(String line:text.split("\\r?\\n")){
            lines++;String trimmed=line.trim();
            if(trimmed.isEmpty()||trimmed.startsWith("#")||trimmed.startsWith("//")||trimmed.startsWith(";"))continue;
            int sep=0;while(sep<trimmed.length()&&!Character.isWhitespace(trimmed.charAt(sep)))sep++;
            String key=trimmed.substring(0,sep);
            String reason=sep==trimmed.length()?"sin separador o valor":
                !key.matches("[A-Za-z0-9_]{1,7}")?"clave fuera del perfil (1-7 caracteres ASCII alfanuméricos o _)":
                trimmed.substring(sep).trim().isEmpty()?"valor vacío":null;
            if(reason!=null){
                invalid++;
                if(invalid<=32)rejected.append("\nLínea ").append(lines).append(": ").append(reason);
                continue;
            }
            entries++;if(!keys.add(key.toUpperCase(Locale.ROOT)))duplicates++;
        }
        return "FXT · diccionario de textos (solo análisis)\nTamaño: "+b.length+" bytes\nCodificación estimada: "+(replacement?"Windows-1252":"UTF-8")+
            "\nLíneas: "+lines+"\nEntradas reconocidas: "+entries+"\nClaves únicas: "+keys.size()+"\nDuplicados: "+duplicates+"\nLíneas no reconocidas: "+invalid+
            rejected.toString()+(invalid>32?"\nOtras líneas omitidas: "+(invalid-32):"")+
            "\nPerfil conservador: claves alfanuméricas de hasta 7 caracteres y texto separado por espacios. No se cargaron textos en GTA.";
    }
    private static Result fail(StringBuilder s,byte[] bytes,int at,String why){
        int start=Math.max(0,at-16);
        s.append("\nNO EJECUTABLE con SAMM actual · offset ").append(at)
            .append(String.format(Locale.ROOT," (0x%X): ",at)).append(why).append(".\n");
        s.append(String.format(Locale.ROOT,"Contexto hexadecimal desde 0x%X: ",start))
            .append(hex(bytes,start,at+48)).append("\n");
        s.append("No se ejecutará el archivo. El análisis lineal se detiene donde ya no puede determinar con certeza el tamaño de la instrucción; el resto no se clasifica como opcodes.");
        s.append(diagnosticPrefix(bytes));
        return new Result(false,s.toString());
    }
}
