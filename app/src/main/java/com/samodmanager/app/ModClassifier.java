package com.samodmanager.app;

import java.util.*;
import java.nio.charset.StandardCharsets;

final class ModClassifier {
    static final class Result {
        final String category, destination, confidence, reason;
        Result(String c,String d,String f,String r){category=c;destination=d;confidence=f;reason=r;}
    }
    private static final Set<String> DATA=new HashSet<>(Arrays.asList(
        "handling.cfg","vehicles.ide","weapon.dat","ped.dat","peds.ide","timecyc.dat",
        "gta.dat","default.dat","carcols.dat","carmods.dat","water.dat","object.dat",
        "surface.dat","surfinfo.dat","popcycle.dat","pedstats.dat","shopping.dat"));
    private static final Set<String> IMG=new HashSet<>(Arrays.asList(
        "gta3","gta_int","player","cutscene","gta3.img","gta_int.img","player.img",
        "cutscene.img","anim.img","cuts.img"));
    private static final Set<String> INFO_DIRS=new HashSet<>(Arrays.asList(
        "preview","previews","screenshot","screenshots","screen","screens","pictures",
        "photos","showcase","documentation","docs","manual","readme"));
    static String normalize(String p){return p.replace('\\','/');}
    static boolean unsafe(String p){
        p=normalize(p);
        return p.startsWith("/")||p.matches("^[A-Za-z]:.*")||p.indexOf('\0')>=0||Arrays.asList(p.split("/")).contains("..");
    }
    static String leaf(String p){return p.substring(p.lastIndexOf('/')+1);}
    static boolean isPhotoFolderPath(String path){
        String normalized=normalize(path).toLowerCase(Locale.ROOT);
        for(String part:normalized.split("/"))if(part.equals("photos")||part.equals("photo"))return true;
        return false;
    }
    static boolean isSaveGamePath(String path){
        String normalized=normalize(path).toLowerCase(Locale.ROOT);
        String file=leaf(normalized);
        if(file.matches("gtasasf[0-9]+\\.b"))return true;
        int dot=file.lastIndexOf('.');
        if(dot<0)return false;
        String ext=file.substring(dot+1);
        if(!(ext.equals("b")||ext.equals("sav")||ext.equals("save")||ext.equals("savestate")||ext.equals("state")))return false;
        for(String part:normalized.split("/")){
            String folder=part.replaceAll("[\\s_-]","");
            if(folder.equals("save")||folder.equals("saves")||folder.equals("savegame")||
                folder.equals("savegames")||folder.equals("savedgame")||folder.equals("savedgames")||
                folder.equals("savedata")||folder.equals("savefiles")||folder.equals("gamesaves")||
                folder.equals("partida")||folder.equals("partidas")||folder.equals("partidaguardada")||
                folder.equals("partidasguardadas"))return true;
        }
        return false;
    }
    static boolean has(String[] parts,String value){for(int i=0;i<parts.length-1;i++)if(parts[i].equals(value))return true;return false;}
    static String canonicalImg(String name){
        String lower=name.toLowerCase(Locale.ROOT).trim();
        String compact=lower.replaceAll("[^a-z0-9]","");
        switch(lower){
            case "anim": case "anim.img": return "anim/anim.img";
            case "cuts": case "cuts.img": return "anim/cuts.img";
            case "gta3": case "gta3.img": case "gta3.txt": return "texdb/gta3.img";
            case "gta_int": case "gta_int.img": case "gta_int.txt": return "texdb/gta_int.img";
            case "player": case "player.img": return "texdb/player.img";
            case "cutscene": case "cutscene.img": return "texdb/cutscene.img";
            default:
                // The source modpack uses instruction-folder names such as
                // "Replace In Gta3.img" and "Import To Gta3.txt".
                if(compact.contains("gta3img")||compact.contains("gta3txt"))return "texdb/gta3.img";
                if(compact.contains("gtaintimg")||compact.contains("gtainttxt"))return "texdb/gta_int.img";
                if(compact.equals("animimg"))return "anim/anim.img";
                if(compact.equals("cutsimg"))return "anim/cuts.img";
                if(compact.contains("playerimg"))return "texdb/player.img";
                if(compact.contains("cutsceneimg"))return "texdb/cutscene.img";
                return "";
        }
    }
    static String container(String[] parts){
        String found="";
        for(int i=0;i<parts.length-1;i++){
            String v=canonicalImg(parts[i]);
            if(v.isEmpty())continue;
            if(!found.isEmpty()&&!found.equals(v))return "";
            found=v;
        }
        return found;
    }
    static boolean starts(byte[] b,String s){byte[] x=s.getBytes(StandardCharsets.US_ASCII);if(b.length<x.length)return false;for(int i=0;i<x.length;i++)if(b[i]!=x[i])return false;return true;}
    static boolean rw(byte[] b,int id){return b.length>=12&&(b[0]&255)==id&&b[1]==0&&b[2]==0&&b[3]==0;}
    static Result result(String c,String d,String f,String r){return new Result(c,d,f,r);}

    static boolean isInformationalImage(String path){
        String p=normalize(path).toLowerCase(Locale.ROOT);
        String n=leaf(p);
        String ext=n.substring(n.lastIndexOf('.')+1);
        if(!(ext.equals("png")||ext.equals("jpg")||ext.equals("jpeg")||ext.equals("webp")||ext.equals("gif")||ext.equals("bmp")))return false;
        String[] parts=p.split("/");
        for(int i=0;i<parts.length-1;i++)if(INFO_DIRS.contains(parts[i]))return true;
        return n.matches("^(evo|preview|screenshot|screen|render|cover|logo|thumb|thumbnail|banner|poster|photo|picture|pic|image|img)[-_ .]?\\d*\\.(png|jpg|jpeg|webp|gif|bmp)$");
    }

    private static String textureBaseHint(String[] parts){
        for(int i=0;i<parts.length-1;i++){
            String component=parts[i].toLowerCase(Locale.ROOT).replaceAll("\\.(txt|ini|cfg)$","");
            if(component.contains("gta_int")||component.contains("gta int"))return "texdb/gta_int.img";
            if(component.contains("gta3")||component.contains("gta 3"))return "texdb/gta3.img";
            if(component.contains("cutscene"))return "texdb/cutscene.img";
            if(component.equals("player")||component.contains("player textures"))return "texdb/player.img";
        }
        return "";
    }

    private static boolean textureSourcePath(String[] parts){
        for(int i=0;i<parts.length-1;i++){
            String component=parts[i].toLowerCase(Locale.ROOT);
            String compactComponent=component.replaceAll("[^a-z0-9]","");
            if(component.contains("texture")||component.contains("texdb")||
                component.equals("txd")||component.startsWith("import to gta")||
                component.startsWith("import_to_gta")||
                compactComponent.startsWith("importtotxd")||
                compactComponent.contains("radar")||compactComponent.contains("bill")||
                compactComponent.contains("magazine")||compactComponent.contains("painting")||
                compactComponent.contains("poker")||compactComponent.contains("mural")||
                compactComponent.contains("sexshop"))return true;
        }
        return false;
    }

    static Result classify(String path,byte[] header){
        if(unsafe(path))return result("Bloqueado","Ninguno","BLOQUEADO","Ruta insegura");
        String p=normalize(path).toLowerCase(Locale.ROOT), n=leaf(p);
        if(isPhotoFolderPath(p))return result("Carpeta de capturas","No se instala","SKIP","La carpeta Photos contiene material visual de referencia y se excluye por completo del análisis instalable");
        if(isSaveGamePath(p))return result("Partida guardada","Gestor de partidas","SAVE","Se administra por separado; no se instala junto con los mods");
        String[] parts=p.split("/");
        String img=container(parts);
        if(n.matches(".+\\.(dxt|etc|pvr|unc)\\.(dat|toc|tmb)"))
            return result("Caché texdb","texdb / grupo "+n.substring(0,n.lastIndexOf('.')),"REVISAR","Validar conjunto, GPU y base original");
        if(n.endsWith(".txt")&&has(parts,"texdb")&&!n.startsWith("readme"))
            return result("Índice texdb","texdb / "+n,"REVISAR","Comprobar que pertenece a la caché correspondiente");
        if(DATA.contains(n))return result("Configuración","data/"+n,"PROBABLE","Nombre de archivo conocido; comprobar versión");
        if(n.startsWith("readme")||n.startsWith("leeme")||n.startsWith("install")||
            n.startsWith("instrucciones")||n.startsWith("license")||n.startsWith("licence")||
            n.startsWith("changelog")||n.startsWith("credits")||n.endsWith(".pdf")||
            n.endsWith(".md")||n.endsWith(".nfo")||n.endsWith(".url"))
            return result("Material informativo","No se instala","INFO","Documento o instrucciones del autor; se conserva como referencia y se omite de la instalación");
        if(isInformationalImage(p))
            return result("Imagen de referencia","No se instala","INFO","Captura, vista previa o imagen de presentación; no forma parte de los archivos instalables");
        if(n.endsWith(".dff")){
            if(!rw(header,0x10)&&!rw(header,0x2b))return result("Modelo DFF","Sin confirmar","REVISAR","Cabecera RenderWare no reconocida");
            return result("Modelo DFF",img.isEmpty()?"Comparar con inventario de IMG Android":img+" / "+n,img.isEmpty()?"REVISAR":"PROBABLE",img.isEmpty()?"El nombre no identifica por sí solo el contenedor":"Contenedor Android identificado; comprobar que la entrada base exista");
        }
        if(n.endsWith(".txd")){
            String base=textureBaseHint(parts);
            String destination=base.isEmpty()?"Importar a TEXDB / identificar base":
                "Importar / convertir a TEXDB · base sugerida: "+base;
            String reason=rw(header,0x16)
                ?"Diccionario RenderWare TXD coherente; requiere importación/conversión al formato TEXDB Android"
                :"Cabecera TXD no reconocida; no se debe importar hasta validarla";
            return result("Textura TXD",destination,"REVISAR",reason);
        }
        if(n.endsWith(".png")||n.endsWith(".bmp")||n.endsWith(".jpg")||n.endsWith(".jpeg")||
            n.endsWith(".webp")||n.endsWith(".gif")||n.endsWith(".dds")||n.endsWith(".tga")||
            n.endsWith(".tif")||n.endsWith(".tiff")){
            if(textureSourcePath(parts)){
                String base=textureBaseHint(parts);
                String destination=base.isEmpty()?"Conversión a TEXDB / identificar base":
                    "Conversión a TEXDB · base sugerida: "+base;
                return result("Textura fuente",destination,"REVISAR",
                    "La ruta indica que es un recurso fuente de textura. No se instala como PNG directamente; requiere conversión e integración compatible con la caché Android.");
            }
            return result("Imagen de textura / referencia","Identificar textura y base texdb","REVISAR",
                "Imagen no identificada como presentación; comprobar si es textura fuente o solo referencia");
        }
        if(n.endsWith(".ifp")){
            boolean signature=starts(header,"ANPK")||starts(header,"ANP3");
            if(!signature)return result("Animación IFP","Sin confirmar","REVISAR","Cabecera IFP no reconocida");
            if(!img.isEmpty())return result("Animación IFP",img+" / "+n,"PROBABLE","Contenedor Android identificado; comprobar que la entrada base exista");
            if(n.equals("ped.ifp"))return result("Animación IFP","anim/ped.ifp","PROBABLE","Archivo independiente identificado en el OBB Android; comprobar que el mod sea compatible");
            return result("Animación IFP","Comparar con anim/anim.img, anim/cuts.img y anim/ped.ifp","REVISAR","La carpeta anim por sí sola no identifica el contenedor; comprobar el inventario Android");
        }
        if(n.endsWith(".col"))return result("Colisión",img.isEmpty()?"Comparar con inventario de IMG Android":img+" / "+n,"REVISAR","Validar entrada y formato antes de instalar");
        if(n.endsWith(".img"))return result("Contenedor IMG","Identificar contenedor original","REVISAR",starts(header,"VER2")?"IMG VER2; revisar reemplazo completo":"Cabecera no reconocida");
        if(n.endsWith(".ide")||n.endsWith(".ipl"))return result("Mapa / objetos","Identificar ruta data/maps","REVISAR","Comprobar registro en gta.dat");
        if(n.endsWith(".csa")||n.endsWith(".csi")||n.endsWith(".cs"))return result("Script CLEO","Directorio del cargador compatible","REVISAR","Código ejecutable; verificar versión y origen");
        if(n.endsWith(".so"))return result("Plugin nativo","Directorio AML compatible","REVISAR","Código ejecutable; comprobar ABI y origen");
        if(n.endsWith(".zip")||n.endsWith(".rar")||n.endsWith(".7z"))return result("Archivo anidado","Importar por separado","REVISAR","No se abre automáticamente");
        if(n.endsWith(".apk")||n.endsWith(".exe")||n.endsWith(".dll"))return result("Ejecutable externo","Ninguno","BLOQUEADO","No se instala desde el gestor");
        return result("Sin clasificar","Sin destino","REVISAR","No se puede determinar automáticamente");
    }
}
