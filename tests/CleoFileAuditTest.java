package com.samodmanager.app;
public final class CleoFileAuditTest{
    public static void main(String[] args)throws Exception{
        byte[] ok={(byte)0xd5,0x0d,3,0,0,1,0,1,(byte)0xf4,1,0,0,0x4e,0};
        if(!CleoFileAudit.inspect(ok).valid)throw new AssertionError("valid fixture");
        byte[][] bad={{0,0},{0x4e,0,0,0},{(byte)0xff,0x7f,0x4e,0},{(byte)0xd5,0x0d,3,32,0,0x4e,0},{1,0,1,-1,-1,-1,-1,0x4e,0},{1,0,1,0}};
        for(byte[] b:bad)if(CleoFileAudit.inspect(b).valid)throw new AssertionError("invalid accepted");
        try{CleoFileAudit.read(new java.io.ByteArrayInputStream(new byte[4097]));throw new AssertionError("oversize");}catch(java.io.IOException expected){}
    }
}
