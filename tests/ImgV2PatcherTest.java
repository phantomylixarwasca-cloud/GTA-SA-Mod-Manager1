package com.samodmanager.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class ImgV2PatcherTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void u16(RandomAccessFile f,int value)throws IOException{f.write(value&255);f.write((value>>>8)&255);}
    static void u32(RandomAccessFile f,long value)throws IOException{
        f.write((int)value&255);f.write((int)(value>>>8)&255);f.write((int)(value>>>16)&255);f.write((int)(value>>>24)&255);
    }
    static byte[] rw(int type){
        byte[] b=new byte[20];
        b[0]=(byte)type;b[1]=(byte)(type>>>8);b[2]=(byte)(type>>>16);b[3]=(byte)(type>>>24);
        b[4]=8;b[5]=0;b[6]=0;b[7]=0;
        return b;
    }
    static byte[] ifp(String signature){
        byte[] b=new byte[20];byte[] s=signature.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(s,0,b,0,4);return b;
    }
    static void createImg(File file)throws IOException{
        String[] names={"model.dff","texture.txd","ped.ifp"};
        byte[][] payloads={rw(0x10),rw(0x16),ifp("ANPK")};
        try(RandomAccessFile out=new RandomAccessFile(file,"rw")){
            out.setLength(0);out.write(new byte[]{'V','E','R','2'});u32(out,names.length);
            for(int i=0;i<names.length;i++){
                u32(out,i+1);u16(out,1);u16(out,1);
                byte[] name=new byte[24];byte[] encoded=names[i].getBytes(StandardCharsets.ISO_8859_1);
                System.arraycopy(encoded,0,name,0,encoded.length);out.write(name);
            }
            byte[] tablePadding=new byte[(int)(2048-out.getFilePointer())];
            out.write(tablePadding);
            byte[] sector=new byte[2048];
            for(byte[] payload:payloads){
                Arrays.fill(sector,(byte)0);System.arraycopy(payload,0,sector,0,payload.length);out.write(sector);
            }
        }
    }
    static byte[] readEntryPrefix(File img,String wanted)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(img,"r")){
            byte[] header=new byte[8];in.readFully(header);
            long count=((long)header[4]&255)|(((long)header[5]&255)<<8)|(((long)header[6]&255)<<16)|(((long)header[7]&255)<<24);
            for(int i=0;i<count;i++){
                byte[] row=new byte[32];in.readFully(row);
                int end=8;while(end<32&&row[end]!=0)end++;
                String name=new String(row,8,end-8,StandardCharsets.ISO_8859_1);
                if(name.equalsIgnoreCase(wanted)){
                    long sector=((long)row[0]&255)|(((long)row[1]&255)<<8)|(((long)row[2]&255)<<16)|(((long)row[3]&255)<<24);
                    in.seek(sector*2048L);byte[] prefix=new byte[4];in.readFully(prefix);return prefix;
                }
            }
        }
        throw new IOException("Entry not found "+wanted);
    }
    static File resource(File dir,String name,byte[] bytes)throws IOException{
        File file=new File(dir,name);try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}return file;
    }
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("img-patcher-test").toFile();
        try{
            File base=new File(dir,"base.img");createImg(base);
            File newDff=resource(dir,"new.dff",rw(0x10));
            byte[] txd=rw(0x16);txd[12]=77;File newTxd=resource(dir,"new.txd",txd);
            File newIfp=resource(dir,"new.ifp",ifp("ANP3"));
            File addedDff=resource(dir,"newcar.dff",rw(0x10));
            File addedTxd=resource(dir,"newcar.txd",rw(0x16));
            File addedIfp=resource(dir,"run.ifp",ifp("ANPK"));
            File output=new File(dir,"patched.img");
            ImgV2Patcher.patchFile(base,Arrays.asList(
                new ImgV2Patcher.Replacement("model.dff",newDff),
                new ImgV2Patcher.Replacement("ped.ifp",newIfp),
                new ImgV2Patcher.Replacement("newcar.dff",addedDff),
                new ImgV2Patcher.Replacement("run.ifp",addedIfp)
            ),output);
            String report;
            try(InputStream in=new FileInputStream(output)){report=ImgV2Inspector.inspect(in,output.length(),0);}
            check(report.contains("IMG VER2 válido")&&report.contains("rangos inválidos: 0"),"rebuilt IMG passes directory validation");
            check(Arrays.equals(readEntryPrefix(output,"model.dff"),Arrays.copyOf(rw(0x10),4)),"DFF replacement is present");
            check(Arrays.equals(readEntryPrefix(output,"texture.txd"),Arrays.copyOf(rw(0x16),4)),"untouched base TXD entry is preserved");
            check(Arrays.equals(readEntryPrefix(output,"ped.ifp"),Arrays.copyOf(ifp("ANP3"),4)),"IFP replacement is present");
            check(output.length()>base.length(),"rebuilt IMG includes added resources and complete sectors");
            Set<String> names;
            try(InputStream in=new FileInputStream(output)){names=ImgV2Inspector.readResourceNames(in,output.length());}
            check(names.contains("model.dff")&&names.contains("texture.txd")&&names.contains("ped.ifp"),
                "rebuilt IMG directory still exposes all original resource names");
            check(names.contains("newcar.dff")&&!names.contains("newcar.txd")&&names.contains("run.ifp"),
                "only DFF and IFP entries are added to the IMG directory");
            check(Arrays.equals(readEntryPrefix(output,"newcar.dff"),Arrays.copyOf(rw(0x10),4)),
                "new DFF payload is present");
            boolean txdRejected=false;
            try{ImgV2Patcher.patchFile(base,Collections.singletonList(
                new ImgV2Patcher.Replacement("newcar.txd",addedTxd)),new File(dir,"wrong-txd.img"));}
            catch(IOException expected){txdRejected=true;}
            check(txdRejected,"TXD dictionaries are rejected by IMG patching and must go through TEXDB");
            check(Arrays.equals(readEntryPrefix(output,"run.ifp"),Arrays.copyOf(ifp("ANPK"),4)),
                "new IFP payload is present");

            boolean duplicate=false;
            try{ImgV2Patcher.patchFile(base,Arrays.asList(
                new ImgV2Patcher.Replacement("model.dff",newDff),
                new ImgV2Patcher.Replacement("MODEL.DFF",newDff)),new File(dir,"duplicate.img"));}
            catch(IOException expected){duplicate=true;}
            check(duplicate,"duplicate replacement names are rejected");
            System.out.println("11 IMG VER2 patcher checks passed");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(dir.toPath())){
                paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});
            }
        }
    }
}
