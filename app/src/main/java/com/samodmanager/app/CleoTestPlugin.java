package com.samodmanager.app;
import java.io.*;
import java.nio.file.*;
import java.util.*;
final class CleoTestPlugin {
    static final String TARGET="modloader/samm-cleo-test/libsamcleo_test.so";
    static final String HASH="4c6a7445e30b27afdda781302e4db9bac89c28fc1181b68b1eef16f84d6a282e";
    static boolean isArm64(File f)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(f,"r")){
            if(in.length()<64||in.length()>4194304)return false;
            return in.readInt()==0x7f454c46&&in.readUnsignedByte()==2&&in.readUnsignedByte()==1&&
                checkHeader(in);
        }
    }
    private static boolean checkHeader(RandomAccessFile in)throws IOException{
        in.seek(16);return Short.reverseBytes(in.readShort())==3&&Short.reverseBytes(in.readShort())==183;
    }
    static ModPackInstaller.Prepared prepare(InputStream in,File cache)throws IOException{
        File dir=Files.createTempDirectory(cache.toPath(),"cleo-test-").toFile();
        File so=new File(dir,"libsamcleo_test.so");
        boolean ok=false;
        try{
            try(InputStream src=in;OutputStream out=new FileOutputStream(so)){
                byte[] buf=new byte[65536];int n;long total=0;
                while((n=src.read(buf))!=-1){total+=n;if(total>4194304)throw new IOException("Plugin demasiado grande.");out.write(buf,0,n);}
            }
            if(!isArm64(so))throw new IOException("Plugin no es ELF64 AArch64 ET_DYN.");
            ModPackInstallPlan.InstallItem item=new ModPackInstallPlan.InstallItem("Prueba nativa CLEO ARM64",TARGET,"main","CLEO_TEST",so.length());
            ModPackInstaller.Prepared prepared=new ModPackInstaller.Prepared(null,dir,Collections.singletonList(new ModPackInstaller.StagedItem(item,so)),"");
            ok=true;return prepared;
        }finally{if(!ok){so.delete();dir.delete();}}
    }
}
