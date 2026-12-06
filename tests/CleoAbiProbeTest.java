package com.samodmanager.app;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
public class CleoAbiProbeTest{
    static void section(ByteBuffer b,int i,int type,long flags,long addr,long off,long size,int link,long entsize){
        b.position(512+64*i);b.putInt(0).putInt(type).putLong(flags).putLong(addr).putLong(off).putLong(size)
            .putInt(link).putInt(0).putLong(8).putLong(entsize);
    }
    public static void main(String[] args)throws Exception{
        ByteBuffer b=ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{0x7f,69,76,70,2,1,1,0,0,0,0,0,0,0,0,0});
        b.putShort((short)3).putShort((short)183).putInt(1);
        b.position(40);b.putLong(512);
        b.position(58);b.putShort((short)64).putShort((short)4);
        byte[] name=("\0"+CleoAbiProbe.SYMBOLS[0]+"\0").getBytes(StandardCharsets.UTF_8);
        b.position(128);b.put(name);
        b.position(256+24);b.putInt(1).put((byte)0x12).put((byte)0).putShort((short)3).putLong(0x1000).putLong(4);
        b.position(400);b.put(new byte[]{0x1f,0x20,3,(byte)0xd5});
        section(b,1,3,0,0,128,name.length,0,0);
        section(b,2,11,0,0,256,48,1,24);
        section(b,3,1,6,0x1000,400,4,0,0);
        File f=File.createTempFile("cleo-abi-test",".elf");
        try{
            Files.write(f.toPath(),b.array());
            String result=CleoAbiProbe.inspectElf(f);
            if(!result.contains("SI  "+CleoAbiProbe.SYMBOLS[0]+" · RVA 0x1000 · size 4 · bytes 1f2003d5")||
                !result.contains("NO  "+CleoAbiProbe.SYMBOLS[1]))throw new AssertionError(result);
            b.put(4,(byte)1);Files.write(f.toPath(),b.array());
            try{CleoAbiProbe.inspectElf(f);throw new AssertionError("ELF32 accepted");}
            catch(IOException expected){}
            System.out.println("CLEO ELF64 symbol inspection checks passed");
        }finally{f.delete();}
    }
}
