package com.samodmanager.app;

import java.util.*;

/** Groups archive entries into a safe, user-selectable plan; never writes game files. */
final class ModPackStructureAnalyzer {
    static final class Module {
        final String id, name, type, conflictGroup;
        final boolean optional, defaultSelected;
        int fileCount;
        final List<String> samples = new ArrayList<>();
        Module(String id,String name,String type,String conflictGroup,boolean optional,boolean selected){
            this.id=id;this.name=name;this.type=type;this.conflictGroup=conflictGroup;
            this.optional=optional;this.defaultSelected=selected;
        }
        void add(String path){fileCount++;if(samples.size()<4)samples.add(path);}
    }
    static final class Result {
        final List<Module> modules;
        final int photosIgnored, informationalIgnored, saveGameFiles, coreFiles, optionalFiles;
        Result(List<Module> modules,int photos,int info,int saves,int core,int optional){
            this.modules=Collections.unmodifiableList(new ArrayList<>(modules));
            photosIgnored=photos;informationalIgnored=info;saveGameFiles=saves;coreFiles=core;optionalFiles=optional;
        }
        int optionalModuleCount(){
            int count=0;for(Module module:modules)if("OPTIONAL".equals(module.type))count++;return count;
        }
        String report(){
            StringBuilder out=new StringBuilder("ESTRUCTURA DEL MODPACK\n");
            if(coreFiles>0)out.append("• Contenido principal: ").append(coreFiles).append(" archivos · seleccionado por defecto\n");
            boolean hasOptional=false;
            for(Module module:modules){
                if(!"OPTIONAL".equals(module.type))continue;
                hasOptional=true;
                out.append("• Opcional: ").append(module.name).append(" · ").append(module.fileCount)
                    .append(" archivos · desactivado por defecto");
                if(!module.conflictGroup.isEmpty())out.append(" · elegir solo una variante del grupo");
                out.append("\n");
            }
            if(!hasOptional)out.append("• No se detectaron carpetas opcionales reconocibles.\n");
            if(saveGameFiles>0)out.append("• Partidas guardadas: ").append(saveGameFiles)
                .append(" archivos · módulo independiente; no se mezclan con los mods\n");
            if(photosIgnored>0)out.append("• Photos: ").append(photosIgnored).append(" archivos excluidos automáticamente\n");
            if(informationalIgnored>0)out.append("• Documentación y otros archivos informativos: ")
                .append(informationalIgnored).append(" omitidos de los módulos\n");
            return out.toString().trim();
        }
    }
    private ModPackStructureAnalyzer(){}

    static Result analyze(Collection<String> archivePaths){
        List<String> paths=new ArrayList<>();
        if(archivePaths!=null)for(String raw:archivePaths){
            if(raw==null)continue;
            String path=ModClassifier.normalize(raw).trim();
            if(path.isEmpty()||ModClassifier.unsafe(path))continue;
            paths.add(path);
        }
        String wrapper=commonModpackWrapper(paths);
        Module main=new Module("main","Contenido principal","MAIN","",false,true);
        Module saves=new Module("save-games","Partidas guardadas","SAVE_GAMES","",true,false);
        LinkedHashMap<String,Module> optional=new LinkedHashMap<>();
        int photos=0,info=0,saveCount=0,core=0,optionalCount=0;
        for(String original:paths){
            String path=stripWrapper(original,wrapper);
            if(ModClassifier.isPhotoFolderPath(path)){photos++;continue;}
            ModClassifier.Result classification=ModClassifier.classify(path,new byte[0]);
            if("SKIP".equals(classification.confidence)){photos++;continue;}
            if("SAVE".equals(classification.confidence)){saves.add(path);saveCount++;continue;}
            if("INFO".equals(classification.confidence)){info++;continue;}
            Module module=optionalModule(path,optional);
            if(module!=null){module.add(path);optionalCount++;}
            else{main.add(path);core++;}
        }
        List<Module> result=new ArrayList<>();
        if(main.fileCount>0)result.add(main);
        result.addAll(optional.values());
        if(saveCount>0)result.add(saves);
        return new Result(result,photos,info,saveCount,core,optionalCount);
    }

    static String normalizedPath(String rawPath,Collection<String> archivePaths){
        if(rawPath==null)return "";
        String path=ModClassifier.normalize(rawPath).trim();
        if(path.isEmpty()||ModClassifier.unsafe(path))return "";
        List<String> all=new ArrayList<>();
        if(archivePaths!=null)for(String value:archivePaths)if(value!=null)all.add(value);
        return stripWrapper(path,commonModpackWrapper(all));
    }

    static String moduleIdForPath(String rawPath,Collection<String> archivePaths){
        String path=normalizedPath(rawPath,archivePaths);
        if(path.isEmpty()||ModClassifier.isPhotoFolderPath(path))return "";
        String confidence=ModClassifier.classify(path,new byte[0]).confidence;
        if("SKIP".equals(confidence)||"INFO".equals(confidence))return "";
        if("SAVE".equals(confidence))return "save-games";
        LinkedHashMap<String,Module> optional=new LinkedHashMap<>();
        Module module=optionalModule(path,optional);
        return module==null?"main":module.id;
    }

    private static Module optionalModule(String path,Map<String,Module> optional){
        String[] parts=path.split("/");
        for(int i=0;i<parts.length-1;i++){
            if(compact(parts[i]).equals("nudecj")){
                String variant=i+1<parts.length?compact(parts[i+1]):"";
                String key=variant.contains("bd")?"bd":variant.contains("hd")?"hd":"";
                if(!key.isEmpty())return get(optional,"variant:nude-cj:"+key,
                    "Nude CJ — "+(key.equals("bd")?"BD":"HD"),"nude-cj");
                return get(optional,"variant:nude-cj:other","Nude CJ — otros archivos","");
            }
        }
        for(int i=0;i<parts.length-1;i++){
            String part=compact(parts[i]);
            if(part.equals("optional")||part.equals("optionals")||part.equals("optionalmods")||part.equals("optionalcontent")){
                String child=parts[i+1].trim().isEmpty()?"Otros opcionales":parts[i+1];
                return get(optional,"optional:"+slug(child),child,"");
            }
        }
        return null;
    }
    private static Module get(Map<String,Module> modules,String id,String name,String conflict){
        Module module=modules.get(id);
        if(module==null){module=new Module(id,name,"OPTIONAL",conflict,true,false);modules.put(id,module);}
        return module;
    }
    private static String commonModpackWrapper(List<String> paths){
        String first=null;
        for(String path:paths){
            String[] parts=path.split("/");
            if(parts.length<2)continue;
            if(first==null)first=parts[0];
            else if(!first.equalsIgnoreCase(parts[0]))return "";
        }
        if(first==null)return "";
        String name=compact(first);
        return name.contains("modpack")||name.equals("gtasa")||name.equals("gtasanandreas")||name.equals("gtasamobile")?first:"";
    }
    private static String stripWrapper(String path,String wrapper){
        if(wrapper.isEmpty())return path;
        String prefix=wrapper+"/";
        return path.regionMatches(true,0,prefix,0,prefix.length())?path.substring(prefix.length()):path;
    }
    private static String compact(String value){
        return value==null?"":value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");
    }
    private static String slug(String value){
        String slug=value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","-").replaceAll("(^-+|-+$)","");
        return slug.isEmpty()?"optional":slug;
    }
}
