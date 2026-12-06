package com.samodmanager.app;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
public class LoaderApkBuilderTest {
    @Test public void archiveRewriteKeepsAssetsAndAlignsStoredLibraries()throws Exception{
        File root=Files.createTempDirectory("loader-test").toFile();
        File original=new File(root,"original.apk"),out=new File(root,"out.apk"),lib=new File(root,"lib.so");
        Files.write(lib.toPath(),new byte[]{1,2,3,4});
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(original))){
            zip.putNextEntry(new ZipEntry("assets/test"));zip.write(new byte[]{9,8,7});zip.closeEntry();
            zip.putNextEntry(new ZipEntry("META-INF/OLD.RSA"));zip.write(1);zip.closeEntry();
        }
        LoaderApkBuilder.rewrite(original,out,null,null,Collections.singletonMap("libmodloader.so",lib));
        try(ZipFile zip=new ZipFile(out)){
            assertArrayEquals(new byte[]{9,8,7},zip.getInputStream(zip.getEntry("assets/test")).readAllBytes());
            assertNull(zip.getEntry("META-INF/OLD.RSA"));
            assertEquals(ZipEntry.STORED,zip.getEntry("lib/arm64-v8a/libmodloader.so").getMethod());
        }
        byte[] bytes=Files.readAllBytes(out.toPath());
        boolean aligned=false;
        for(int i=0;i+30<bytes.length;i++){
            if(bytes[i]!=0x50||bytes[i+1]!=0x4b||bytes[i+2]!=3||bytes[i+3]!=4)continue;
            int n=(bytes[i+26]&255)|((bytes[i+27]&255)<<8),e=(bytes[i+28]&255)|((bytes[i+29]&255)<<8);
            if(i+30+n>bytes.length)continue;
            String name=new String(bytes,i+30,n,java.nio.charset.StandardCharsets.UTF_8);
            if(name.equals("lib/arm64-v8a/libmodloader.so")){assertEquals(0,(i+30+n+e)%16384);aligned=true;break;}
        }
        assertTrue(aligned);
    }
}
