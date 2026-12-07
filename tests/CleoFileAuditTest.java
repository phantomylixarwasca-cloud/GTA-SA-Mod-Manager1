package com.samodmanager.app;
public final class CleoFileAuditTest{
    public static void main(String[] args)throws Exception{
        byte[] ok={(byte)0xd5,0x0d,3,0,0,1,0,1,(byte)0xf4,1,0,0,0x4e,0};
        if(!CleoFileAudit.inspect(ok).valid)throw new AssertionError("valid fixture");
        byte[][] bad={{0,0},{0x4e,0,0,0},{(byte)0xff,0x7f,0x4e,0},{(byte)0xd5,0x0d,3,32,0,0x4e,0},{1,0,1,-1,-1,-1,-1,0x4e,0},{1,0,1,0}};
        for(byte[] b:bad)if(CleoFileAudit.inspect(b).valid)throw new AssertionError("invalid accepted");
        byte[] big=new byte[8192];big[0]=0x34;big[1]=0x12;
        byte[] loaded=CleoFileAudit.read(new java.io.ByteArrayInputStream(big));
        CleoFileAudit.Result result=CleoFileAudit.inspect(loaded);
        if(loaded.length!=8192||result.valid||!result.report.contains("Opcode 1234")||!result.report.contains("8192 bytes")||!result.report.contains("Contexto hexadecimal"))
            throw new AssertionError("large file should be audited but not executable");
        byte[] prefix={ (byte)0xa4,3,9,'T','E','S','T',0,0,0,0,1,0,4,0,(byte)0xd6,0,4,0,0x56,2,2,8,0,0x4d,0,1,(byte)0xf5,-1,-1,-1,(byte)0xdf,(byte)0x80,2,12,0,(byte)0xff,0x7f };
        String p=CleoFileAudit.diagnosticPrefix(prefix);
        if(!p.contains("SCRIPT_NAME")||!p.contains("0x000B")||!p.contains("NOT ACTOR_DRIVING")||!p.contains("7FFF"))throw new AssertionError(p);
        if(CleoFileAudit.inspect(prefix).valid)throw new AssertionError("diagnostic must not enable execution");
        String f=CleoFileAudit.inspectFxt("HELLO Test\nHELLO Again\n# comment\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!f.contains("Entradas reconocidas: 2")||!f.contains("Duplicados: 1"))throw new AssertionError(f);
        byte[] mixed={1,0,4,0,1,0,5,(byte)0xf4,1,1,0,4,5,0x4e,0};
        if(!CleoFileAudit.inspect(mixed).valid)throw new AssertionError("mixed WAIT literals");
        byte[][] badWait={{1,0,4,-1,0x4e,0},{1,0,5,0,-128,0x4e,0},{1,0,5,0}};
        for(byte[] w:badWait)if(CleoFileAudit.inspect(w).valid)throw new AssertionError("invalid WAIT");
        String rejected=CleoFileAudit.inspectFxt("GOOD Hello\nTOOLONG8 Test\nEMPTY\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!rejected.contains("Línea 2:")||!rejected.contains("Línea 3:"))throw new AssertionError(rejected);
        byte[] named={(byte)0xa4,3,9,'T','E','S','T',0,0,0,0,6,0,3,0,0,4,-1,6,0,3,1,0,5,(byte)0xf4,1,0x4e,0};
        if(!CleoFileAudit.inspect(named).valid)throw new AssertionError("named locals");
        byte[] sub={0x50,0,1,(byte)0xf4,-1,-1,-1,0x55,0x66,0x77,0x55,0x66,0x51,0};
        String flow=CleoFileAudit.diagnosticPrefix(sub);
        if(!flow.contains("0x000C")||!flow.contains("RETURN")||flow.contains("6655"))throw new AssertionError(flow);
        byte[] cmp={0x29,(byte)0x80,3,0,0,4,2,0x19,0,3,0,0,4,4,0x4e,0};
        String comp=CleoFileAudit.diagnosticPrefix(cmp);
        if(!comp.contains("NOT LOCAL_INT_GREATER_OR_EQUAL")||!comp.contains("LOCAL_INT_GREATER"))throw new AssertionError(comp);
        byte[] conditions={(byte)213,13,3,0,0,(byte)214,0,4,21,41,0,3,0,0,4,2,25,0,3,0,0,4,0,77,0,1,(byte)221,(byte)255,(byte)255,(byte)255,(byte)213,13,3,1,0,1,0,5,(byte)244,1,78,0};
        if(!CleoFileAudit.inspect(conditions).valid)throw new AssertionError(CleoFileAudit.inspect(conditions).report);
        conditions[26]=(byte)0xf7;
        if(CleoFileAudit.inspect(conditions).valid)throw new AssertionError("interior jump");
        byte[] mutex={(byte)0xdd,0x0d,3,0,0,4,0,0x4e,0};
        if(!CleoFileAudit.diagnosticPrefix(mutex).contains("GET_MUTEX_VAR")||!CleoFileAudit.inspect(mutex).valid)throw new AssertionError("mutex GET");
        byte[] writer={(byte)220,13,4,7,5,(byte)210,4,1,0,4,0,78,0};
        if(!CleoFileAudit.inspect(writer).valid)throw new AssertionError("mutex writer");
        byte[] invalidGet={(byte)0xdd,0x0d,4,1,4,2,0x4e,0};
        if(CleoFileAudit.inspect(invalidGet).valid)throw new AssertionError("invalid GET");
        byte[] normalized=CleoFileAudit.normalizeFxt("# comment\nhello Text\nEMPTY\nWORLD Other\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        if(!new String(normalized,java.nio.charset.StandardCharsets.UTF_8).equals("HELLO Text\nWORLD Other\n"))throw new AssertionError("FXT normalize");
        if(!java.util.Arrays.equals(normalized,CleoFileAudit.normalizeFxt(normalized)))throw new AssertionError("FXT idempotence");
        try{CleoFileAudit.normalizeFxt("A One\na Two\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));throw new AssertionError("FXT duplicate");}catch(java.io.IOException expected){}
        byte[] variableName={(byte)0xa4,3,14,3,'A','B','C',0x4e,0};
        if(!CleoFileAudit.inspect(variableName).valid)throw new AssertionError("variable name");
        byte[] badName={(byte)0xa4,3,14,20,'A',0x4e,0};
        if(CleoFileAudit.inspect(badName).valid)throw new AssertionError("truncated name");
        StringBuilder largeFxt=new StringBuilder();
        for(int i=0;i<602;i++)largeFxt.append("K").append(i).append(" Text\n");
        if(CleoFileAudit.normalizeFxt(largeFxt.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).length==0)throw new AssertionError("large FXT");
        byte[] area={0x7e,0x07,3,0,0,(byte)0xd5,0x0d,3,1,0,0x4e,0};
        if(!CleoFileAudit.inspect(area).valid)throw new AssertionError("native area");
        area[2]=2;
        if(CleoFileAudit.inspect(area).valid)throw new AssertionError("native area invalid output");
        byte[] world={(byte)0xb6,1,4,8,(byte)0xc0,0,4,12,4,0,(byte)0xb7,1,0x4e,0};
        if(!CleoFileAudit.inspect(world,true).valid||CleoFileAudit.inspect(world,false).valid)throw new AssertionError("manual world policy");
        world[3]=20;
        if(CleoFileAudit.inspect(world,true).valid)throw new AssertionError("weather range");
        byte[] many=new byte[8192];
        CleoFileAudit.Result limit=CleoFileAudit.inspect(many);
        if(limit.valid||!limit.report.contains("256 instrucciones"))throw new AssertionError("instruction cap");
        try{CleoFileAudit.read(new java.io.ByteArrayInputStream(new byte[CleoFileAudit.MAX_AUDIT_BYTES+1]));throw new AssertionError("oversize audit");}catch(java.io.IOException expected){}
    }
}
