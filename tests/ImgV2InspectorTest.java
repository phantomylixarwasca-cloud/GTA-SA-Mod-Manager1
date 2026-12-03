package com.samodmanager.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

public class ImgV2InspectorTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    static void put16(byte[] b, int p, int v) {
        b[p]=(byte)v; b[p+1]=(byte)(v>>>8);
    }
    static void put32(byte[] b, int p, long v) {
        b[p]=(byte)v; b[p+1]=(byte)(v>>>8); b[p+2]=(byte)(v>>>16); b[p+3]=(byte)(v>>>24);
    }
    static byte[] archive(String name, long offset, int streaming, int stored) {
        byte[] b=new byte[4096];
        b[0]='V';b[1]='E';b[2]='R';b[3]='2';put32(b,4,1);
        put32(b,8,offset);put16(b,12,streaming);put16(b,14,stored);
        byte[] n=name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(n,0,b,16,Math.min(24,n.length));
        return b;
    }
    public static void main(String[] args) throws Exception {
        String valid=ImgV2Inspector.inspect(new ByteArrayInputStream(archive("infernus.dff",1,0,1)),4096,10);
        check(valid.contains("IMG VER2 válido"),"valid header");
        check(valid.contains("entradas declaradas: 1"),"entry count");
        check(valid.contains("DFF 1"),"file extension classification");
        check(valid.contains("infernus.dff"),"file name");
        check(valid.contains("rangos inválidos: 0"),"valid sector range");

        String streaming=ImgV2Inspector.inspect(new ByteArrayInputStream(archive("walk.ifp",1,1,0)),4096,10);
        check(streaming.contains("IFP 1"),"streaming sector size used");

        String invalidRange=ImgV2Inspector.inspect(new ByteArrayInputStream(archive("bad.txd",2,0,1)),4096,10);
        check(invalidRange.contains("rangos inválidos: 1"),"out of bounds entry detected");

        byte[] wrong=archive("x.dff",1,0,1);wrong[0]='X';
        String invalidHeader=ImgV2Inspector.inspect(new ByteArrayInputStream(wrong),4096,10);
        check(invalidHeader.contains("firma distinta de VER2"),"reject wrong header");

        byte[] truncated=Arrays.copyOf(archive("x.dff",1,0,1),20);
        String shortTable=ImgV2Inspector.inspect(new ByteArrayInputStream(truncated),4096,10);
        check(shortTable.contains("tabla inválida")||shortTable.contains("truncada"),"reject truncated table");
        java.util.Set<String> names=ImgV2Inspector.readResourceNames(
            new ByteArrayInputStream(archive("sentinel.dff",1,0,1)),4096);
        check(names.contains("sentinel.dff"),"read DFF inventory name");
        java.util.Set<String> invalidNames=ImgV2Inspector.readResourceNames(
            new ByteArrayInputStream(archive("outside.txd",2,0,1)),4096);
        check(invalidNames.isEmpty(),"exclude out-of-range inventory entries");
        System.out.println("7 IMG v2 parser cases passed");
    }
}
