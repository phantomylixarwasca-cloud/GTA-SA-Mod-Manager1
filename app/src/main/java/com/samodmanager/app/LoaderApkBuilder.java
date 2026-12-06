package com.samodmanager.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import org.jf.dexlib2.*;
import org.jf.dexlib2.builder.MutableMethodImplementation;
import org.jf.dexlib2.builder.instruction.*;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.*;
import org.jf.dexlib2.iface.debug.DebugItem;
import org.jf.dexlib2.iface.instruction.*;
import org.jf.dexlib2.iface.reference.*;
import org.jf.dexlib2.immutable.*;
import org.jf.dexlib2.immutable.reference.ImmutableStringReference;
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference;
import org.jf.dexlib2.writer.pool.DexPool;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;

final class LoaderApkBuilder {
    static final String GAME="com.rockstargames.gtasa";
    static final String TYPE="Lcom/rockstargames/oswrapper/GameNative;";
    static final String ALIAS="samm-local-modloader-v1";
    static final Set<String> LIBS=new LinkedHashSet<>(Arrays.asList(
        "libmodloader.so","libshadowhook_nothing.so","libstd.bank.so","libstd.stream.so",
        "libstd.fx.so","libstd.data.so","libstd.asi.so","libstd.text.so","libstd.scm.so"));
    private LoaderApkBuilder(){}

    static String build(Context context,InputStream loader,OutputStream destination)throws Exception {
        PackageInfo pkg=context.getPackageManager().getPackageInfo(GAME,0);
        if(pkg.versionName==null||!(pkg.versionName.equals("2.11")||pkg.versionName.startsWith("2.11.")))
            throw new IOException("Solo GTA SA clásico 2.11: se detectó "+pkg.versionName);
        ApplicationInfo app=pkg.applicationInfo;
        if(app==null||app.sourceDir==null)throw new IOException("APK base no disponible.");
        List<File> apks=new ArrayList<>();apks.add(new File(app.sourceDir));
        if(app.splitSourceDirs!=null)for(String s:app.splitSourceDirs)apks.add(new File(s));
        long total=0;
        for(File f:apks){if(!f.isFile()||!f.canRead())throw new IOException("APK no legible: "+f.getName());total=Math.addExact(total,f.length());}
        File work=Files.createTempDirectory(context.getCacheDir().toPath(),"loader-build-").toFile();
        try{
            if(work.getUsableSpace()<Math.addExact(Math.multiplyExact(total,2),128L*1024*1024))
                throw new IOException("Falta espacio temporal. Se requieren aproximadamente dos veces el tamaño de los APK instalados.");
            Map<String,File> libs=readLibraries(loader,work);
            OperationProgress.report("Localizando GameNative en los APK",0,apks.size());
            File dexPatch=new File(work,"modified.dex");
            String dexName=null;int dexOwner=-1;boolean gameArm64=false;
            for(int i=0;i<apks.size();i++){
                try(ZipFile zip=new ZipFile(apks.get(i))){
                    if(zip.getEntry("lib/arm64-v8a/libGame.so")!=null)gameArm64=true;
                    for(String lib:LIBS)if(zip.getEntry("lib/arm64-v8a/"+lib)!=null)
                        throw new IOException("El APK ya contiene "+lib+". No se aplicará un segundo cargador.");
                    Enumeration<? extends ZipEntry> entries=zip.entries();
                    while(entries.hasMoreElements()){
                        ZipEntry e=entries.nextElement();
                        if(!e.getName().matches("classes([2-9]|[1-9][0-9]+)?\\.dex"))continue;
                        if(e.getSize()<=0||e.getSize()>128L*1024*1024)throw new IOException("DEX fuera de rango: "+e.getName());
                        try(InputStream in=new BufferedInputStream(zip.getInputStream(e))){
                            DexBackedDexFile dex=DexBackedDexFile.fromInputStream(null,in);
                            for(ClassDef cls:dex.getClasses())if(TYPE.equals(cls.getType())){
                                if(dexOwner!=-1)throw new IOException("GameNative duplicado en los APK.");
                                patchDex(dex,cls,dexPatch);
                                dexName=e.getName();dexOwner=i;
                                break;
                            }
                        }
                    }
                }
                OperationProgress.report("Localizando GameNative en los APK",i+1,apks.size());
            }
            if(!gameArm64||dexOwner<0)throw new IOException("No se encontró libGame ARM64 y GameNative compatibles.");
            ApkSigner.SignerConfig key=signer();
            List<File> outputs=new ArrayList<>();
            Set<String> used=new HashSet<>();
            for(int i=0;i<apks.size();i++){
                File original=apks.get(i);
                String name=i==0?"base.apk":original.getName();
                if(!name.matches("[A-Za-z0-9_.-]+\\.apk")||!used.add(name))throw new IOException("Nombre de split no válido.");
                File unsigned=new File(work,"unsigned.apk");
                File signed=new File(work,name);
                rewrite(original,unsigned,i==dexOwner?dexName:null,dexPatch,i==0?libs:Collections.emptyMap());
                OperationProgress.report("Firmando "+name,0,0);
                new ApkSigner.Builder(Collections.singletonList(key))
                    .setInputApk(unsigned).setOutputApk(signed).setMinSdkVersion(26)
                    .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true)
                    .setV4SigningEnabled(false).build().sign();
                OperationProgress.report("Verificando firma "+name,0,0);
                ApkVerifier.Result verified=new ApkVerifier.Builder(signed).setMinCheckedPlatformVersion(26).build().verify();
                if(!verified.isVerified())throw new IOException("Firma APK inválida: "+verified.getErrors());
                if(!unsigned.delete())throw new IOException("No se pudo liberar el APK temporal.");
                outputs.add(signed);
            }
            long size=0;for(File f:outputs)size=Math.addExact(size,f.length());
            try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(destination))){
                out.setLevel(0);long done=0;
                byte[] buffer=new byte[262144];
                for(File f:outputs){
                    out.putNextEntry(new ZipEntry(f.getName()));
                    try(InputStream in=new BufferedInputStream(new FileInputStream(f))){
                        int n;long last=0;while((n=in.read(buffer))!=-1){out.write(buffer,0,n);done+=n;
                            long now=System.nanoTime();if(now-last>350000000L){OperationProgress.report("Exportando APK firmados · bytes",done,size);last=now;}}
                    }out.closeEntry();
                }
                out.putNextEntry(new ZipEntry("LEEME.txt"));
                out.write(("GTA SA "+pkg.versionName+"\nAPK preparados: "+outputs.size()+
                    "\nFirmados con una clave local distinta de Rockstar.\nNo se modificó el juego instalado.\n"+
                    "No desinstales el original sin exportar y verificar tus partidas.\n"+
                    "La compatibilidad del cargador debe comprobarse dentro del juego.\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
            OperationProgress.report("Exportando APK firmados · bytes",size,size);
            return "APK firmados y verificados: "+outputs.size()+"\nGTA SA "+pkg.versionName+
                "\nSe exportó un ZIP con base.apk y, si existen, todos los splits.\nNo se modificó el juego instalado. No lo desinstales sin respaldar las partidas y comprobar la compatibilidad.";
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(work.toPath())){
                paths.sorted(Comparator.reverseOrder()).forEach(x->{try{Files.deleteIfExists(x);}catch(IOException ignored){}});
            }
        }
    }

    static Map<String,File> readLibraries(InputStream input,File dir)throws IOException {
        Map<String,File> found=new LinkedHashMap<>();
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))){
            ZipEntry entry;byte[] buf=new byte[65536];int count=0;
            while((entry=zip.getNextEntry())!=null){
                if(++count>100)throw new IOException("ZIP del cargador no reconocido.");
                String path=entry.getName();String name=path.substring(path.lastIndexOf('/')+1);
                if(!entry.isDirectory()&&LIBS.contains(name)){
                    if(!path.equals("modloader-android/libs/"+name)||found.containsKey(name))
                        throw new IOException("Ruta o biblioteca duplicada: "+path);
                    File dest=new File(dir,name);long size=0;
                    try(OutputStream out=new FileOutputStream(dest)){int n;while((n=zip.read(buf))!=-1){
                        size+=n;if(size>32L*1024*1024)throw new IOException("Biblioteca demasiado grande.");out.write(buf,0,n);
                    }}
                    try(RandomAccessFile elf=new RandomAccessFile(dest,"r")){
                        byte[] head=new byte[20];elf.readFully(head);
                        if(head[0]!=0x7f||head[1]!='E'||head[2]!='L'||head[3]!='F'||head[4]!=2||head[5]!=1||
                            head[16]!=3||head[17]!=0||(head[18]&255)!=183||head[19]!=0)
                            throw new IOException("Biblioteca ELF ARM64 inválida: "+name);
                    }
                    found.put(name,dest);
                    OperationProgress.report("Validando bibliotecas ARM64",found.size(),LIBS.size());
                }else if(!entry.isDirectory()&&!path.equals("modloader-android/patch_apk.sh")){
                    throw new IOException("Entrada inesperada en el ZIP del cargador: "+path);
                }else if(!entry.isDirectory()){
                    long scriptSize=0;int n;
                    while((n=zip.read(buf))!=-1){scriptSize+=n;if(scriptSize>65536)throw new IOException("Script inesperadamente grande.");}
                }
                zip.closeEntry();
            }
        }
        if(!found.keySet().equals(LIBS))throw new IOException("Faltan bibliotecas Mod Loader ARM64.");
        return found;
    }

    static void patchDex(DexBackedDexFile dex,ClassDef target,File out)throws IOException {
        List<Method> methods=new ArrayList<>();int found=0;
        for(Method method:target.getMethods()){
            if(!"<clinit>".equals(method.getName())){methods.add(method);continue;}
            if(!method.getParameterTypes().isEmpty()||!"V".equals(method.getReturnType())||method.getImplementation()==null)
                throw new IOException("Inicializador GameNative incompatible.");
            MethodImplementation original=method.getImplementation();
            int reg=original.getRegisterCount();
            if(reg>=256)throw new IOException("No hay registro disponible para el cargador.");
            Map<Integer,String> strings=new HashMap<>();int hit=-1,index=0;
            for(Instruction ins:original.getInstructions()){
                Opcode op=ins.getOpcode();
                if((op==Opcode.CONST_STRING||op==Opcode.CONST_STRING_JUMBO)&&ins instanceof OneRegisterInstruction&&ins instanceof ReferenceInstruction){
                    String str=((StringReference)((ReferenceInstruction)ins).getReference()).getString();
                    if("modloader".equals(str))throw new IOException("GameNative ya contiene Mod Loader.");
                    strings.put(((OneRegisterInstruction)ins).getRegisterA(),str);
                }else if((op==Opcode.INVOKE_STATIC||op==Opcode.INVOKE_STATIC_RANGE)&&ins instanceof ReferenceInstruction){
                    Reference ref=((ReferenceInstruction)ins).getReference();
                    if(ref instanceof MethodReference){
                        MethodReference m=(MethodReference)ref;
                        if(m.getDefiningClass().equals("Ljava/lang/System;")&&m.getName().equals("loadLibrary")&&
                            m.getParameterTypes().size()==1&&m.getParameterTypes().get(0).toString().equals("Ljava/lang/String;")&&m.getReturnType().equals("V")){
                            int arg=ins instanceof FiveRegisterInstruction?((FiveRegisterInstruction)ins).getRegisterC():((RegisterRangeInstruction)ins).getStartRegister();
                            if("Game".equals(strings.get(arg))){
                                if(hit>=0)throw new IOException("Carga de libGame ambigua.");hit=index;
                            }
                        }
                    }
                }else if(op.setsRegister()&&ins instanceof OneRegisterInstruction){
                    int r=((OneRegisterInstruction)ins).getRegisterA();strings.remove(r);
                    if(op.setsWideRegister())strings.remove(r+1);
                }
                index++;
            }
            if(hit<0)throw new IOException("No se encontró System.loadLibrary(\"Game\") en GameNative.");
            MethodImplementation expanded=new MethodImplementation(){
                public int getRegisterCount(){return reg+1;}
                public Iterable<? extends Instruction> getInstructions(){return original.getInstructions();}
                public List<? extends TryBlock<? extends ExceptionHandler>> getTryBlocks(){return original.getTryBlocks();}
                public Iterable<? extends DebugItem> getDebugItems(){return original.getDebugItems();}
            };
            MutableMethodImplementation impl=new MutableMethodImplementation(expanded);
            impl.addInstruction(hit+1,new BuilderInstruction31c(Opcode.CONST_STRING_JUMBO,reg,new ImmutableStringReference("modloader")));
            impl.addInstruction(hit+2,new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE,reg,1,
                new ImmutableMethodReference("Ljava/lang/System;","loadLibrary",Collections.singletonList("Ljava/lang/String;"),"V")));
            methods.add(new ImmutableMethod(method.getDefiningClass(),method.getName(),method.getParameters(),
                method.getReturnType(),method.getAccessFlags(),method.getAnnotations(),method.getHiddenApiRestrictions(),impl));
            found++;
        }
        if(found!=1)throw new IOException("Inicializador GameNative no único.");
        ImmutableClassDef replacement=new ImmutableClassDef(target.getType(),target.getAccessFlags(),target.getSuperclass(),
            target.getInterfaces(),target.getSourceFile(),target.getAnnotations(),target.getFields(),methods);
        DexPool pool=new DexPool(dex.getOpcodes());
        for(ClassDef cls:dex.getClasses())pool.internClass(TYPE.equals(cls.getType())?replacement:cls);
        pool.writeTo(new org.jf.dexlib2.writer.io.FileDataStore(out));
    }

    private static ApkSigner.SignerConfig signer()throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias(ALIAS)){
            KeyPairGenerator generator=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setCertificateSubject(new javax.security.auth.x500.X500Principal("CN=SAMM Local Mod Loader"))
                .setCertificateSerialNumber(java.math.BigInteger.ONE)
                .setCertificateNotBefore(new Date(1577836800000L))
                .setCertificateNotAfter(new Date(2524608000000L)).build());
            generator.generateKeyPair();
        }
        PrivateKey key=(PrivateKey)store.getKey(ALIAS,null);
        X509Certificate cert=(X509Certificate)store.getCertificate(ALIAS);
        if(key==null||cert==null)throw new IOException("Clave local de firma no disponible.");
        return new ApkSigner.SignerConfig.Builder("SAMM",key,Collections.singletonList(cert)).build();
    }

    static boolean oldSignature(String name){
        return name.matches("(?i)META-INF/([^/]+\\.(SF|RSA|DSA|EC)|MANIFEST\\.MF)");
    }
    static final class Counter extends FilterOutputStream{
        long count;
        Counter(OutputStream out){super(out);}
        @Override public void write(int value)throws IOException{out.write(value);count++;}
        @Override public void write(byte[] b,int off,int len)throws IOException{out.write(b,off,len);count+=len;}
    }
    static void align(ZipEntry entry,long offset,int boundary){
        int name=entry.getName().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        int extra=(int)((boundary-(offset+30+name)%boundary)%boundary);
        if(extra==0)return;
        if(extra<4)extra+=boundary;
        byte[] pad=new byte[extra];pad[0]=0x35;pad[1]=(byte)0xd9;pad[2]=(byte)(extra-4);pad[3]=(byte)((extra-4)>>>8);
        entry.setExtra(pad);
    }
    static void rewrite(File source,File output,String dexName,File dex,Map<String,File> libs)throws IOException{
        try(ZipFile input=new ZipFile(source);Counter count=new Counter(new BufferedOutputStream(new FileOutputStream(output)));
            ZipOutputStream zip=new ZipOutputStream(count)){
            Set<String> seen=new HashSet<>();byte[] buffer=new byte[262144];long total=0,done=0,last=0;
            Enumeration<? extends ZipEntry> all=input.entries();
            while(all.hasMoreElements()){ZipEntry e=all.nextElement();if(!oldSignature(e.getName())&&e.getSize()>0)total=Math.addExact(total,e.getSize());}
            all=input.entries();
            while(all.hasMoreElements()){
                ZipEntry old=all.nextElement();String name=old.getName();
                if(oldSignature(name))continue;
                if(!seen.add(name))throw new IOException("Entrada duplicada: "+name);
                File replacement=name.equals(dexName)?dex:null;
                ZipEntry entry=new ZipEntry(name);entry.setTime(946684800000L);
                boolean stored=old.getMethod()==ZipEntry.STORED||name.endsWith(".so");
                if(stored){
                    entry.setMethod(ZipEntry.STORED);
                    if(replacement!=null){entry.setSize(replacement.length());entry.setCrc(crc(replacement));}
                    else{entry.setSize(old.getSize());entry.setCrc(old.getCrc());}
                    align(entry,count.count,name.endsWith(".so")?16384:4);
                }else entry.setMethod(ZipEntry.DEFLATED);
                zip.putNextEntry(entry);
                try(InputStream in=replacement==null?input.getInputStream(old):new FileInputStream(replacement)){
                    int n;while((n=in.read(buffer))!=-1){zip.write(buffer,0,n);
                        if(replacement==null)done+=n;
                        long now=System.nanoTime();if(now-last>350000000L){OperationProgress.report("Reconstruyendo "+source.getName()+" · bytes",done,total);last=now;}
                    }
                }zip.closeEntry();
                if(replacement!=null)done+=old.getSize();
            }
            for(Map.Entry<String,File> lib:libs.entrySet()){
                String name="lib/arm64-v8a/"+lib.getKey();if(!seen.add(name))throw new IOException("Biblioteca duplicada.");
                ZipEntry entry=new ZipEntry(name);entry.setTime(946684800000L);entry.setMethod(ZipEntry.STORED);
                entry.setSize(lib.getValue().length());entry.setCrc(crc(lib.getValue()));align(entry,count.count,16384);
                zip.putNextEntry(entry);
                try(InputStream in=new FileInputStream(lib.getValue())){int n;while((n=in.read(buffer))!=-1)zip.write(buffer,0,n);}
                zip.closeEntry();
            }
            OperationProgress.report("Reconstruyendo "+source.getName()+" · bytes",total,total);
        }
    }
    static long crc(File file)throws IOException{CRC32 crc=new CRC32();byte[] b=new byte[65536];try(InputStream in=new FileInputStream(file)){int n;while((n=in.read(b))!=-1)crc.update(b,0,n);}return crc.getValue();}
}
