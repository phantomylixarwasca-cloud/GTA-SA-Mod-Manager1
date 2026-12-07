package com.samodmanager.app;
import java.io.*;
import java.util.*;
import java.util.zip.*;
public final class CleoPackTest{
    static byte[] zip(String[] names,byte[][] data)throws IOException{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(b)){
            for(int i=0;i<names.length;i++){z.putNextEntry(new ZipEntry(names[i]));z.write(data[i]);z.closeEntry();}
        }
        return b.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        byte[] csi={0,0,0x4e,0},other={1,2,3},fxt="KEY Hello\n".getBytes("UTF-8");
        Map<String,byte[]> p=CleoPack.readZip(new ByteArrayInputStream(zip(new String[]{"One.csi","Two + three.csa","Names.fxt"},new byte[][]{csi,other,fxt})));
        if(p.size()!=3||!Arrays.equals(p.get("Two + three.csa"),other)||!CleoPack.executable("One.csi",csi)||CleoPack.executable("Two.csa",csi))throw new AssertionError("pack round trip");
        for(String n:p.keySet())if(!CleoPack.targetOk(CleoPack.target(n)))throw new AssertionError(n);
        for(String bad:new String[]{"../evil.csi","a/b.csa","evil.so","X..csi"}){
            try{CleoPack.readZip(new ByteArrayInputStream(zip(new String[]{bad},new byte[][]{csi})));throw new AssertionError("unsafe name");}catch(IOException expected){}
        }
        System.out.println("PASS: CLEO pack preservation, filename bounds, and execution classification");
    }
}
