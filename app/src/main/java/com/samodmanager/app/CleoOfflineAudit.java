package com.samodmanager.app;
import java.util.*;

// Read-only companion to the 1.2.1 native SCM profile. No native dispatch.
public final class CleoOfflineAudit {
    private static final int MAX_STEPS=32768;
    private static final String ARITY="0111222222222222222222222222222222222222222222222222222222222000002222200000010210650000222222222222"+
        "2222222222222222222222222222222222222222222222221111116100004406851411440222680000000033300223400000"+
        "0000000000000011020202010230000000006666665550000000008888886665122202221100300111000000001000000400"+
        "0000000000020000000000000000000D20210100200033030106440012062320554A00222222020300001000222220424511"+
        "1100000000000000066666888886866880302110020441002111110150000000000000000000000000044406622120001001"+
        "1202091200000055566633214100000611230002000002022022036600000000032400022100012032011100000900000010"+
        "0000000000000000000000000000000000000000000000000000000000012011310500001001000552266000000000000100"+
        "0001664000000011104611041060200205001622100010003160002000222220050600770000900011000000000010000220"+
        "0102022600170000222001022B00003241111100110004812000007000005202114620100020050000000040000000000420"+
        "4000006049821023151200002023042110011032010111000061006051022003340101133112111701140000201010011101"+
        "0000021110031200000002207000000700000100000020012030011000020200200612203232000000001000020000202101"+
        "0000000430022145000020038121100022602555666300100000200020001212300102005120000000000062246101010122"+
        "222222225C21020070007100100000502167091222100202212326810682011111008004D210702032060030157000210012"+
        "0005622222100000002000002000000000000000006201000002002010112000020000000222230214202000111050102200"+
        "00000010012200022060100000002011000021140441584422200220A0000010022322133211220112430205094620033464"+
        "6410002000000202111002222677777799999916394000220512023331102231071005222222222000322211539822000000"+
        "002200212006101110222322000412222112220557A7A7A00024202409779772285851114321133000000003228800000042"+
        "0209551222222911853200437B232AB521041170000112200911600022211642232321112222210104008010120200554221"+
        "29A21134400A2271002000220002304402231687221101120002206801260133029A23322810050000611111221100020022"+
        "3300224000111033221052234070213420021010002241000000410433611202200214022000000221121105555402022600"+
        "1002072200440214240072263000002451140532300251320101E020005100209290G4231220521110140112152000006001"+
        "2232033044422224111100000120232205203242002021004051110110000II12280210402220203200324B2460020020002"+
        "3001205270312232110114020111222222222222222222242104000003219032231F41155117952122172156242210041222"+
        "010212005222220010211032102222107662804120203503004111000086082201202210122352225121401100124441C143"+
        "2200912211100311004101112042220041212702211332300120302110213012A21160121222111420325222811241017106"+
        "210202622002111006521033011052E117112102121402102122000112130120001132241010233011226192221222431202"+
        "2110117112120501012121715100112010200000011111121123352322220014412122214504121122222222222222222387"+
        "01101";
    private static final int[][] SPECS={
        {0x0256,1,1,0,1,0,1,0},
        {0x00df,1,1,0,1,0,0,0},
        {0x00dd,2,1,0,1,0,0,0},
        {0x047a,1,1,0,1,0,0,0},
        {0x04c8,1,1,0,1,0,0,0},
        {0x04a7,1,1,0,1,0,0,0},
        {0x03c0,2,0,2,1,0,0,0},
        {0x02e3,2,0,2,0,0,0,0},
        {0x0011,2,0,1,0,0,0,0},
        {0x0092,2,0,3,0,0,0,0},
        {0x0029,2,1,1,0,0,0,0},
        {0x0019,2,1,1,0,0,0,0},
        {0x0039,2,1,1,0,0,0,0},
        {0x0006,2,0,1,0,0,0,0},
        {0x0007,2,0,1,0,0,0,0},
        {0x000a,2,0,1,0,0,0,0},
        {0x000e,2,0,1,0,0,0,0},
        {0x000b,2,0,1,0,0,0,0},
        {0x000f,2,0,1,0,0,0,0},
        {0x0013,2,0,1,0,0,0,0},
        {0x0922,4,0,0,0,0,0,0},
        {0x067c,9,0,0,1,0,0,0},
        {0x04c4,7,0,112,1,0,0,0},
        {0x0936,8,0,0,0,0,0,0},
        {0x02eb,0,0,0,0,0,0,0},
        {0x0247,1,0,0,0,0,0,0},
        {0x0248,1,1,0,0,0,0,0},
        {0x0611,2,1,0,1,2,0,0},
        {0x0a52,1,1,0,0,0,0,0},
        {0x0819,2,0,2,1,0,0,0},
        {0x077e,1,0,1,0,0,0,0},
        {0x00a0,4,0,14,1,0,0,0},
        {0x01b6,1,0,0,0,0,0,0},
        {0x01b7,0,0,0,0,0,0,0},
        {0x00c0,2,0,0,0,0,0,0},
        {0x03ee,1,1,0,1,0,1,0},
        {0x0107,5,0,16,0,0,0,0},
        {0x0108,1,0,0,0,0,0,0},
        {0x015f,6,0,0,0,0,0,0},
        {0x0160,4,0,0,0,0,0,0},
        {0x02d8,2,1,0,1,0,0,0},
        {0x0400,7,0,112,0,0,0,0},
        {0x070a,10,0,0,1,384,0,0},
        {0x001b,2,1,2,0,0,0,0},
        {0x01b4,2,0,0,1,0,1,0},
        {0x0373,0,0,0,0,0,0,0},
        {0x0a51,1,1,0,0,0,0,0},
        {0x0a5a,2,0,2,0,0,0,0},
        {0x0a69,1,0,0,0,1,0,0},
        {0x0a6a,2,0,0,0,1,0,0},
        {0x0a6b,1,0,0,0,0,0,0},
        {0x0085,2,0,3,0,0,0,0},
        {0x0087,2,0,3,0,0,0,0},
        {0x005a,2,0,3,0,0,0,0},
        {0x0012,2,0,1,0,0,0,0},
        {0x0023,2,1,2,0,0,0,0},
        {0x003b,2,1,3,0,0,0,0},
        {0x00a1,4,0,0,1,0,0,0},
        {0x00a5,5,0,16,0,0,0,0},
        {0x00a6,1,0,0,0,0,0,0},
        {0x0117,1,1,0,1,0,1,0},
        {0x0172,2,0,2,1,0,0,0},
        {0x0175,2,0,0,0,0,0,0},
        {0x01c3,1,0,0,0,0,0,0},
        {0x01e5,4,0,0,0,1,0,0},
        {0x020a,2,0,0,0,0,0,0},
        {0x0249,1,0,0,0,0,0,0},
        {0x033e,3,0,0,0,4,0,0},
        {0x033f,2,0,0,0,0,0,0},
        {0x0340,4,0,0,0,0,0,0},
        {0x0342,1,0,0,0,0,0,0},
        {0x038b,0,0,0,0,0,0,0},
        {0x03d5,1,0,0,0,1,0,0},
        {0x03e5,1,0,0,0,1,0,0},
        {0x03e6,0,0,0,0,0,0,0},
        {0x03f0,1,0,0,0,0,0,0},
        {0x0575,2,0,0,1,0,0,0},
        {0x0741,1,1,0,1,0,0,0},
        {0x07e4,7,0,126,0,0,0,0},
        {0x081f,1,1,0,0,0,0,0},
        {0x092b,3,0,4,1,0,0,1},
        {0x056d,1,1,0,0,0,0,0},
        {0x0860,2,0,0,1,0,0,0},
        {0x0a0c,1,1,0,1,0,1,0},
        {0x08d4,9,0,256,0,1,0,0},
        {0x08da,1,0,0,0,0,0,0},
        {0x08db,15,0,0,0,32764,0,0},
        {0x090e,2,0,0,0,0,0,0},
        {0x0512,1,0,0,0,1,0,0},
        {0x0021,2,1,1,0,0,0,0},
        {0x001d,2,1,3,0,0,0,0},
        {0x015a,0,0,0,0,0,0,0},
        {0x016f,10,0,0,0,0,0,0},
        {0x0173,2,0,0,1,0,0,0},
        {0x01c2,1,0,0,1,0,0,0},
        {0x0208,3,0,4,0,0,0,0},
        {0x023c,2,0,0,0,2,0,0},
        {0x023d,1,1,0,0,0,0,0},
        {0x0296,1,0,0,0,0,0,0},
        {0x04ad,1,1,0,1,0,0,0},
        {0x0665,2,0,2,1,0,0,0},
        {0x09c7,2,0,0,1,0,1,0},
        {0x070d,1,0,0,1,0,1,0},
        {0x075d,1,0,0,0,1,0,0},
        {0x075e,1,0,0,0,1,0,0},
        {0x075f,1,0,1,0,0,0,0},
        {0x0760,2,0,2,0,0,0,0},
        {0x0783,3,0,4,0,0,0,0},
        {0x0793,0,0,0,0,0,0,0},
        {0x0794,0,0,0,0,0,0,0},
        {0x087c,0,0,0,0,0,0,0},
        {0x08d7,2,0,2,0,0,0,0},
        {0x02a9,2,0,0,1,0,0,0},
        {0x0063,2,0,3,0,0,0,0},
        {0x0818,1,1,0,1,0,0,0},
        {0x083c,4,0,0,1,0,0,0},
        {0x083d,4,0,14,1,0,0,0},
        {0x00e1,2,1,0,0,0,0,0},
        {0x009a,6,0,32,0,0,0,0},
        {0x04a3,2,1,1,0,0,0,0},
        {0x001a,2,1,2,0,0,0,0},
        {0x008e,2,0,3,0,0,0,0},
        {0x00fe,8,1,0,1,0,0,0},
        {0x016a,2,0,0,0,0,0,0},
        {0x04bb,1,0,0,0,0,0,0},
        {0x04ed,1,0,0,0,1,0,0},
        {0x04ee,1,1,0,0,1,0,0},
        {0x04ef,1,0,0,0,1,0,0},
        {0x0118,1,1,0,1,0,0,0},
        {0x0784,4,0,0,1,0,1,0},
        {0x08b7,2,1,1,0,0,0,0},
        {0x08bd,2,0,1,0,0,0,0},
        {0x08c3,2,0,1,0,0,0,0}
    };
    private static final Map<Integer,int[]> SPEC=new HashMap<>();
    static{for(int[] s:SPECS)SPEC.put(s[0],s);}
    private static int u(byte b){return b&255;}
    private static int u16(byte[] b,int p){return u(b[p])|(u(b[p+1])<<8);}
    private static int i32(byte[] b,int p){return u16(b,p)|(u16(b,p+2)<<16);}
    private static int localArity(int op){
        switch(op){
            case 0:case 0x4e:case 0x51:return 0;
            case 1:case 2:case 0x4d:case 0x50:case 0xd6:case 0x3a4:case 0xdd5:return 1;
            case 0xddc:case 0xddd:return 2;
            case 0xde0:return 3;case 0xde2:return 1;
            default:return -1;
        }
    }
    private static int arity(int op){
        if(op<ARITY.length())return Character.digit(ARITY.charAt(op),36);
        switch(op){
            case 0xdd0:case 0xdd1:case 0xdd3:case 0xdd4:case 0xddc:case 0xddd:case 0xde3:case 0xdf2:return 2;
            case 0xdd2:case 0xdd5:case 0xdd6:case 0xdd7:case 0xde2:return 1;
            case 0xdd8:return 4;
            case 0xdd9:case 0xde1:return 5;
            case 0xdda:case 0xddb:case 0xde0:return 3;
            case 0xdf3:return 0;
            default:return -1;
        }
    }
    static final class Arg {
        int type,value,end;
        boolean local(){return type==3&&value>=0&&value<34;}
        boolean literal(){return type==1||type==4||type==5;}
        boolean integer(){return local()||literal();}
        boolean string(){return type==9||type==14;}
    }
    private static Arg arg(byte[] b,int p){
        if(p>=b.length)return null;
        Arg a=new Arg();a.type=u(b[p++]);int n;
        switch(a.type){
            case 1:case 6:n=4;break;
            case 2:case 3:case 5:case 10:case 11:case 16:case 17:n=2;break;
            case 4:n=1;break;
            case 7:case 8:case 12:case 13:case 18:case 19:n=6;break;
            case 9:n=8;break;
            case 15:n=16;break;
            case 14:if(p>=b.length)return null;n=u(b[p++]);break;
            default:return null;
        }
        if(n>b.length-p)return null;
        if(a.type==1||a.type==6)a.value=i32(b,p);
        else if(a.type==2||a.type==3)a.value=u16(b,p);
        else if(a.type==4)a.value=b[p];
        else if(a.type==5)a.value=(short)u16(b,p);
        else a.value=n;
        a.end=p+n;return a;
    }
    static final class Result {
        final Map<Integer,Integer> missing=new TreeMap<>();
        final Map<Integer,String> invalid=new TreeMap<>();
        final ArrayList<String> unresolved=new ArrayList<>();
        int decoded,unresolvedCount;
        boolean budget;
        void problem(int at,String why){unresolvedCount++;if(unresolved.size()<30)unresolved.add(String.format(Locale.ROOT,"0x%X: %s",at,why));}
        boolean clean(){return missing.isEmpty()&&invalid.isEmpty()&&unresolvedCount==0&&!budget;}
    }
    static Result scan(byte[] b){
        Result r=new Result();
        if(b.length<2||b.length>CleoPack.MAX_FILE){r.problem(0,"tamano fuera de perfil");return r;}
        boolean[] seen=new boolean[b.length],owned=new boolean[b.length];
        ArrayDeque<Integer> pending=new ArrayDeque<>();pending.push(0);
        int attempts=0;
        while(!pending.isEmpty()&&attempts++<MAX_STEPS){
            int at=pending.pop();
            if(at<0||at>b.length-2){r.problem(at,"destino fuera de archivo");continue;}
            if(seen[at])continue;
            seen[at]=true;
            if(owned[at]){r.problem(at,"destino dentro de instruccion");continue;}
            int raw=u16(b,at),op=raw&0x7fff,p=at+2;
            int[] s=SPEC.get(op);
            int local=localArity(op);
            int n=s!=null?s[1]:local>=0?local:arity(op);
            boolean supported=s!=null||local>=0;
            if(!supported)r.missing.merge(op,1,Integer::sum);
            if(n<0){r.problem(at,String.format(Locale.ROOT,"opcode %04X: formato no definido",raw));continue;}
            Arg[] args=new Arg[n];boolean ok=true;
            for(int k=0;k<n;k++){args[k]=arg(b,p);if(args[k]==null){ok=false;break;}p=args[k].end;}
            if(!ok){r.problem(at,"parametro desconocido o truncado");continue;}
            for(int i=at;i<p;i++)if(owned[i]){ok=false;break;}
            if(!ok){r.problem(at,"instrucciones superpuestas");continue;}
            for(int i=at;i<p;i++)owned[i]=true;
            r.decoded++;
            if(supported){
                String why=null;
                if((raw&0x8000)!=0&&(s==null||s[2]==0))why="negacion no admitida";
                for(int k=0;k<n&&why==null;k++){
                    Arg a=args[k];int mask=1<<k;
                    if(!(a.type>=1&&a.type<=6||a.string()))why="tipo de operando no admitido";
                    else if(a.type==3&&!a.local())why="local fuera de rango";
                    else if(a.type==6&&!Float.isFinite(Float.intBitsToFloat(a.value)))why="float no finito";
                    else if(a.type==14&&(a.value<1||a.value>96))why="texto fuera de rango";
                    else if(s!=null){
                        if((s[3]&mask)!=0&&!a.local())why="destino local requerido";
                        else if(a.type==2&&((s[4]&mask)==0||(a.value!=8&&a.value!=12&&!(a.value==44&&(s[7]&mask)!=0))))why="variable global fuera del perfil";
                        else if(a.string()!=((s[5]&mask)!=0))why="tipo de texto incompatible";
                    }
                }
                if(why==null){
                    if((op==0x11||op==0x13||op==0x92)&&!(args[1].local()||args[1].type==6))why="fuente float incompatible";
                    else if(op==1&&(!args[0].integer()||(args[0].literal()&&(args[0].value<0||args[0].value>60000))))why="WAIT incompatible";
                    else if(op==0xd6&&(!args[0].literal()||args[0].value<0||(args[0].value>7&&(args[0].value<21||args[0].value>27))))why="IF incompatible";
                    else if(op==0x3a4&&!args[0].string())why="nombre de script incompatible";
                    else if((op==0xde0||op==0xde2)&&!args[0].local())why="salida tactil no local";
                    else if(op==0xde0&&(!args[1].integer()||!args[2].integer()))why="argumentos tactiles incompatibles";
                    else if((op==0x4a3&&!args[1].literal())||(op==0x1a&&!args[0].literal()))why="comparacion requiere literal";
                    else if((op==0x8b7||op==0x8bd||op==0x8c3)&&(!args[1].literal()||args[1].value<0||args[1].value>31))why="bit fuera de rango";
                    else if(op==0xdd5&&!args[0].local())why="salida de plataforma no local";
                    else if(op==0xddc&&(!args[0].integer()||!args[1].integer()))why="mutex incompatible";
                    else if(op==0xddd&&(!args[0].local()||!args[1].integer()))why="mutex de salida incompatible";
                    else if(p-at>192)why="instruccion demasiado larga";
                }
                if(why!=null)r.invalid.put(at,String.format(Locale.ROOT,"%04X: %s",raw,why));
            }
            if(op==2||op==0x4d||op==0x50){
                if(args.length==1&&args[0].type==1&&args[0].value<0&&-(long)args[0].value<b.length)pending.push(-args[0].value);
                else r.problem(at,"salto externo o no resuelto");
            }
            if(op!=2&&op!=0x4e&&op!=0x51)pending.push(p);
        }
        r.budget=!pending.isEmpty();return r;
    }
    static String report(Map<String,byte[]> pack){
        StringBuilder out=new StringBuilder("SAMM 1.2.4 - AUDITORIA MASIVA SIN GTA\nPerfil de referencia: SCM 1.2.4. Solo lectura; no autoriza ejecucion.\n");
        Map<Integer,Integer> affected=new TreeMap<>();
        int scripts=0,fxt=0,clean=0,partial=0;
        for(Map.Entry<String,byte[]> e:new TreeMap<>(pack).entrySet()){
            String name=e.getKey();byte[] b=e.getValue();
            if(name.toLowerCase(Locale.ROOT).endsWith(".fxt")){fxt++;continue;}
            scripts++;Result r=scan(b);
            if(r.clean())clean++;
            if(r.unresolvedCount!=0||r.budget)partial++;
            out.append("\n").append(name).append(" | ").append(b.length).append(" bytes | ").append(r.clean()?"Sin bloqueos estaticos detectados":"Bloqueos detectados").append("\n");
            out.append("Instrucciones decodificadas: ").append(r.decoded).append(" | regiones no resueltas: ").append(r.unresolvedCount).append(" | limite: ").append(r.budget).append("\n");
            out.append("Opcodes faltantes: ");
            for(Map.Entry<Integer,Integer> m:r.missing.entrySet()){out.append(String.format(Locale.ROOT,"%04X(%d) ",m.getKey(),m.getValue()));affected.merge(m.getKey(),1,Integer::sum);}
            if(r.missing.isEmpty())out.append("ninguno detectado");
            out.append("\nOperandos incompatibles: ").append(r.invalid.size()).append("\n");
            int shown=0;for(Map.Entry<Integer,String> bad:r.invalid.entrySet()){if(shown++>=30){out.append("... mas operandos incompatibles\n");break;}out.append(String.format(Locale.ROOT,"0x%X: %s\n",bad.getKey(),bad.getValue()));}
            for(String problem:r.unresolved)out.append(problem).append("\n");
        }
        out.append("\nRESUMEN: ").append(scripts).append(" scripts, ").append(fxt).append(" FXT conservados, ").append(clean).append(" sin bloqueos estaticos detectados, ").append(partial).append(" parciales.\n");
        out.append("Opcodes faltantes distintos: ").append(affected.size()).append("\nOpcode: scripts afectados\n");
        ArrayList<Map.Entry<Integer,Integer>> order=new ArrayList<>(affected.entrySet());
        order.sort((a,b)->{int c=Integer.compare(b.getValue(),a.getValue());return c!=0?c:Integer.compare(a.getKey(),b.getKey());});
        for(Map.Entry<Integer,Integer> m:order)out.append(String.format(Locale.ROOT,"%04X: %d\n",m.getKey(),m.getValue()));
        return out.append("FIN DEL INFORME\n").toString();
    }
}
