package com.samodmanager.app;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Read-only original game resources from OBB archives, installed split APKs or loose files. */
final class GameAssetSource {
    static final String[] IMGS={"anim/anim.img","anim/cuts.img","texdb/gta3.img","texdb/gta_int.img","texdb/player.img","texdb/cutscene.img"};
    static final String[] CACHES={"gta3","gta_int","player","cutscene","txd"};
    final String label;
    final boolean apkBased;
    private final Map<String,List<Asset>> entries=new LinkedHashMap<>();
    private GameAssetSource(String label,boolean apkBased){this.label=label;this.apkBased=apkBased;}

    static final class Asset {
        final File file;
        final String zipName,path;
        final long size;
        Asset(File file,String zipName,String path,long size){this.file=file;this.zipName=zipName;this.path=path;this.size=size;}
        InputStream open() throws IOException {
            if(zipName==null)return new BufferedInputStream(new FileInputStream(file));
            ZipFile z=new ZipFile(file);
            try {
                ZipEntry e=z.getEntry(zipName);
                if(e==null)throw new IOException("Recurso desaparecido: "+path);
                return new FilterInputStream(z.getInputStream(e)){
                    @Override public void close()throws IOException{try{super.close();}finally{z.close();}}
                };
            }catch(IOException|RuntimeException e){z.close();throw e;}
        }
    }

    static GameAssetSource fromObb(File root)throws IOException {
        if(root==null||!root.isDirectory())throw new IOException("No hay carpeta OBB legible.");
        File[] files=root.listFiles((d,n)->n.toLowerCase(Locale.ROOT).endsWith(".obb"));
        if(files==null||files.length==0)throw new IOException("No hay OBB legibles en "+root);
        Arrays.sort(files,Comparator.comparing(File::getName));
        return fromArchives("OBB: "+root, false, Arrays.asList(files));
    }

    static GameAssetSource fromArchives(String label,boolean apk,List<File> archives)throws IOException {
        GameAssetSource source=new GameAssetSource(label,apk);
        LinkedHashSet<String> seen=new LinkedHashSet<>();
        for(File file:archives){
            if(file==null||!file.isFile()||!file.canRead()||!seen.add(file.getCanonicalPath()))continue;
            try(ZipFile zip=new ZipFile(file)){
                Enumeration<? extends ZipEntry> all=zip.entries();
                while(all.hasMoreElements()){
                    ZipEntry e=all.nextElement();
                    if(e.isDirectory())continue;
                    String rel=recognized(e.getName());
                    if(rel!=null&&e.getSize()>0)source.add(new Asset(file,e.getName(),rel,e.getSize()));
                }
            }catch(ZipException ignored){}
        }
        return source;
    }

    static GameAssetSource fromLoose(File root)throws IOException {
        if(root==null||!root.isDirectory())throw new IOException("Carpeta de recursos extraídos no legible.");
        GameAssetSource source=new GameAssetSource("Archivos extraídos: "+root,false);
        for(String name:new String[]{"anim","texdb"}){
            File dir=new File(root,name);
            source.readLoose(root,dir,0);
        }
        return source;
    }

    private void readLoose(File root,File dir,int depth)throws IOException {
        if(depth>2||!dir.isDirectory()||java.nio.file.Files.isSymbolicLink(dir.toPath()))return;
        File[] files=dir.listFiles();
        if(files==null)return;
        for(File f:files){
            if(java.nio.file.Files.isSymbolicLink(f.toPath()))continue;
            if(f.isDirectory()){readLoose(root,f,depth+1);continue;}
            if(!f.isFile()||!f.canRead())continue;
            String relative=root.toPath().relativize(f.toPath()).toString().replace('\\','/');
            String rel=recognized(relative);
            if(rel!=null&&f.length()>0)add(new Asset(f,null,rel,f.length()));
        }
    }

    private static String recognized(String path){
        String p=path.replace('\\','/');
        if(p.startsWith("assets/"))p=p.substring(7);
        if(p.startsWith("assets/"))p=p.substring(7);
        if(p.startsWith("/")||p.contains("../")||p.contains("/./"))return null;
        String lower=p.toLowerCase(Locale.ROOT);
        for(String img:IMGS)if(lower.equals(img))return p;
        for(String cache:CACHES){
            String leaf=lower.substring(lower.lastIndexOf('/')+1);
            if(!(lower.equals("texdb/"+leaf)||lower.equals("texdb/"+cache+"/"+leaf)))continue;
            if(leaf.equals(cache+".txt")||leaf.matches(java.util.regex.Pattern.quote(cache)+"\\.(dxt|etc|pvr)\\.(dat|toc|tmb)"))return p;
        }
        return null;
    }

    private void add(Asset a){entries.computeIfAbsent(a.path.toLowerCase(Locale.ROOT),k->new ArrayList<>()).add(a);}
    Asset find(String path)throws IOException{
        List<Asset> list=entries.get(path.toLowerCase(Locale.ROOT));
        if(list==null)return null;
        if(list.size()!=1)throw new IOException("Origen ambiguo para "+path+" en "+label);
        return list.get(0);
    }
    Asset require(String path)throws IOException{
        Asset a=find(path);
        if(a==null)throw new IOException("No se encontró "+path+" en "+label);
        return a;
    }
    boolean hasMain()throws IOException{return find("texdb/gta3.img")!=null;}
    String cachePrefix(String cache)throws IOException{
        Asset flat=find("texdb/"+cache+".txt"), nested=find("texdb/"+cache+"/"+cache+".txt");
        if(flat!=null&&nested!=null)throw new IOException("Dos manifiestos TEXDB para "+cache+"; no se elegirá uno a ciegas.");
        Asset a=flat!=null?flat:nested;
        if(a==null)throw new IOException("No se encontró el manifiesto "+cache+".txt en "+label);
        return a.path.substring(0,a.path.lastIndexOf('/')+1);
    }
    Map<String,Asset> cache(String cache)throws IOException{
        String prefix=cachePrefix(cache);
        Map<String,Asset> result=new LinkedHashMap<>();
        for(String path:entries.keySet()){
            String lowerPrefix=prefix.toLowerCase(Locale.ROOT);
            if(!path.startsWith(lowerPrefix))continue;
            String leaf=path.substring(lowerPrefix.length());
            if(leaf.equals(cache+".txt")||leaf.matches(java.util.regex.Pattern.quote(cache)+"\\.(dxt|etc|pvr)\\.(dat|toc|tmb)"))
                result.put(leaf,require(path));
        }
        return result;
    }
    Set<String> inventory()throws IOException{
        Set<String> result=new LinkedHashSet<>();
        for(String img:IMGS){
            Asset a=find(img);
            if(a==null)continue;
            try(InputStream in=a.open()){
                for(String name:ImgV2Inspector.readResourceNames(in,a.size))result.add(img+"|"+name);
            }
        }
        return result;
    }
    String report()throws IOException{
        StringBuilder s=new StringBuilder("Origen de recursos: ").append(label).append("\nSolo lectura; no se modificó el juego.\n");
        for(String img:IMGS){
            Asset a=find(img);
            if(a!=null)s.append(img).append(" · ").append(a.size).append(" bytes · ").append(a.file.getName()).append("\n");
        }
        for(String cache:CACHES){
            if(find("texdb/"+cache+".txt")==null&&find("texdb/"+cache+"/"+cache+".txt")==null)continue;
            s.append("\n").append(cachePrefix(cache)).append(cache).append(".txt\n");
            for(Map.Entry<String,Asset> e:cache(cache).entrySet())s.append("  ").append(e.getKey()).append(" · ").append(e.getValue().file.getName()).append("\n");
        }
        Set<String> inv=inventory();
        s.append("\nInventario IMG: ").append(inv.size()).append(" recursos.\n");
        s.append("@@SAMM_INV_COUNT@@").append(inv.size()).append("\n");
        for(String n:inv)s.append("@@SAMM_INV@@").append(n).append("\n");
        return s.toString();
    }
}
