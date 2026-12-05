package com.samodmanager.app;

import java.util.*;

/**
 * Conservative, read-only relationship analysis for RenderWare DFF/TXD assets.
 * It groups by filename convention only; it never claims that a TXD is a paintjob
 * without inspecting its contents, and it never generates an install operation.
 */
final class ModPackageAnalyzer {
    static final class Asset {
        final String path;
        final long size;
        final byte[] header;
        Asset(String path,long size,byte[] header){
            this.path=ModClassifier.normalize(path==null?"":path);
            this.size=size;
            this.header=header==null?new byte[0]:Arrays.copyOf(header,header.length);
        }
        String name(){return ModClassifier.leaf(path);}
        String stem(){
            String n=name().toLowerCase(Locale.ROOT);
            int dot=n.lastIndexOf('.');
            return dot<0?n:n.substring(0,dot);
        }
        String extension(){
            String n=name().toLowerCase(Locale.ROOT);
            int dot=n.lastIndexOf('.');
            return dot<0?"":n.substring(dot+1);
        }
    }

    private ModPackageAnalyzer(){}

    static boolean validDff(Asset a){return validRw(a,0x10);}
    static boolean validTxd(Asset a){return validRw(a,0x16);}

    private static boolean validRw(Asset a,int expectedType){
        if(a==null||a.size<12||a.header.length<12)return false;
        long type=u32(a.header,0);
        long payload=u32(a.header,4);
        return type==expectedType&&payload>0&&payload<=a.size-12;
    }

    private static long u32(byte[] b,int p){
        return ((long)b[p]&255L)|(((long)b[p+1]&255L)<<8)|
            (((long)b[p+2]&255L)<<16)|(((long)b[p+3]&255L)<<24);
    }

    private static boolean numberedVariant(String base,String candidate){
        if(!candidate.startsWith(base)||candidate.length()<=base.length())return false;
        String suffix=candidate.substring(base.length());
        if(suffix.length()>2||suffix.charAt(0)=='0')return false;
        for(int i=0;i<suffix.length();i++)if(!Character.isDigit(suffix.charAt(i)))return false;
        try{return Integer.parseInt(suffix)>=1&&Integer.parseInt(suffix)<=99;}
        catch(NumberFormatException e){return false;}
    }

    private static List<String> originalContainers(String filename,Set<String> inventory){
        List<String> found=new ArrayList<>();
        String wanted=filename.toLowerCase(Locale.ROOT);
        if(inventory==null)return found;
        for(String record:inventory){
            int split=record.indexOf('|');
            if(split<=0||split>=record.length()-1)continue;
            String name=record.substring(split+1).replace('\\','/').toLowerCase(Locale.ROOT);
            if(name.equals(wanted)){
                String container=record.substring(0,split);
                if(!found.contains(container))found.add(container);
            }
        }
        Collections.sort(found);
        return found;
    }

    static String analyze(List<Asset> assets,Set<String> inventory){
        List<Asset> dffs=new ArrayList<>(),txds=new ArrayList<>();
        Map<String,List<Asset>> txdByStem=new LinkedHashMap<>();
        for(Asset a:assets){
            if("dff".equals(a.extension()))dffs.add(a);
            else if("txd".equals(a.extension())){
                txds.add(a);
                txdByStem.computeIfAbsent(a.stem(),k->new ArrayList<>()).add(a);
            }
        }
        StringBuilder out=new StringBuilder();
        out.append("ANÁLISIS DE MODELOS Y TEXTURAS\n");
        out.append("DFF: ").append(dffs.size()).append(" · TXD: ").append(txds.size()).append("\n");
        if(dffs.isEmpty()&&txds.isEmpty()){
            out.append("No se encontraron modelos DFF ni diccionarios TXD en el paquete.\n");
            return out.toString();
        }
        boolean hasInventory=inventory!=null&&!inventory.isEmpty();
        if(!hasInventory){
            out.append("Inventario OBB: no disponible. Pulsa «Actualizar análisis contra OBB» en la tarjeta del mod para volver a comparar los nombres originales.\n");
        }else{
            out.append("Inventario OBB local: ").append(inventory.size()).append(" entradas registradas.\n");
        }

        Set<Asset> consumedTxds=Collections.newSetFromMap(new IdentityHashMap<Asset,Boolean>());
        int groupNo=0,invalidDff=0,invalidTxd=0;
        for(Asset dff:dffs){
            groupNo++;
            String stem=dff.stem();
            boolean dffOk=validDff(dff);
            if(!dffOk)invalidDff++;
            List<Asset> base=txdByStem.getOrDefault(stem,Collections.emptyList());
            List<Asset> variants=new ArrayList<>();
            for(Asset txd:txds)if(numberedVariant(stem,txd.stem()))variants.add(txd);
            for(Asset txd:base)consumedTxds.add(txd);
            for(Asset txd:variants)consumedTxds.add(txd);

            out.append("\n").append(groupNo).append(". PAQUETE «").append(stem).append("»\n");
            out.append("   Modelo: ").append(dff.name()).append(" · ").append(dffOk?"cabecera RenderWare DFF coherente":"cabecera DFF no validada").append(" · ").append(dff.size).append(" B\n");
            if(base.isEmpty()){
                out.append("   Textura principal: no se encontró ").append(stem).append(".txd con el mismo nombre.\n");
            }else{
                for(Asset txd:base){
                    boolean ok=validTxd(txd);if(!ok)invalidTxd++;
                    out.append("   Textura principal: ").append(txd.name()).append(" · ").append(ok?"cabecera RenderWare TXD coherente":"cabecera TXD no validada").append(" · ").append(txd.size).append(" B\n");
                }
            }
            if(variants.isEmpty()){
                out.append("   Variantes numeradas: ninguna detectada.\n");
            }else{
                out.append("   Variantes numeradas: ").append(variants.size()).append(" (posibles paintjobs; relación inferida por nombre, no por contenido).\n");
                for(Asset txd:variants){
                    boolean ok=validTxd(txd);if(!ok)invalidTxd++;
                    out.append("      • ").append(txd.name()).append(" · ").append(ok?"TXD válido":"TXD no validado").append("\n");
                }
            }
            if(!dffOk)out.append("   Atención: no se debe tratar este DFF como instalable hasta validar su cabecera y tamaño.\n");
            if(base.size()>1)out.append("   Atención: hay varias TXD con el mismo nombre base; revisar duplicados.\n");

            List<String> found=originalContainers(dff.name(),inventory);
            String explicit=ModClassifier.container(dff.path.split("/"));
            if(found.size()==1){
                out.append("   Base del juego: ").append(dff.name()).append(" existe en ").append(found.get(0)).append(".\n");
                out.append("   Destino candidato del DFF: reemplazar esa entrada dentro del IMG indicado; requiere respaldo y reconstrucción segura del IMG.\n");
            }else if(found.size()>1){
                out.append("   Base del juego: nombre encontrado en varios IMG: ").append(found).append(". Destino ambiguo; no elegir automáticamente.\n");
            }else if(!explicit.isEmpty()){
                out.append("   Ruta del paquete: declara ").append(explicit).append(", pero no se confirmó una entrada base en el inventario.\n");
            }else if(hasInventory){
                out.append("   Base del juego: no se encontró coincidencia exacta de ").append(dff.name()).append(" en los IMG inventariados. No se puede asignar un destino seguro.\n");
            }else{
                out.append("   Destino del DFF: pendiente de comparar con el inventario IMG del dispositivo.\n");
            }
            if(base.size()>0||!variants.isEmpty()){
                out.append("   Relación DFF/TXD: agrupación por nombre de archivo. Hay que comprobar que los TXD correspondan al modelo antes de instalarlos.\n");
            }else{
                out.append("   Relación DFF/TXD: no hay TXD con nombre coincidente; el modelo puede depender de otro diccionario.\n");
            }
        }

        int standalone=0;
        for(Asset txd:txds){
            if(consumedTxds.contains(txd))continue;
            standalone++;
            boolean ok=validTxd(txd);if(!ok)invalidTxd++;
            if(standalone<=30){
                out.append("\nTXD independiente: ").append(txd.path).append(" · ").append(ok?"cabecera RenderWare coherente":"cabecera TXD no validada").append(".\n");
                out.append("   No se encontró un DFF del mismo nombre base; no se asigna automáticamente a un vehículo.\n");
            }
        }
        if(standalone>30)out.append("\n… y ").append(standalone-30).append(" TXD independientes más.\n");
        out.append("\nVALIDACIÓN Y DESTINOS\n");
        out.append("Cabeceras DFF no validadas: ").append(invalidDff).append(" · cabeceras TXD no validadas: ").append(invalidTxd).append("\n");
        out.append("Los DFF y TXD del juego viven como entradas de IMG VER2. Si el nombre coincide exactamente con una sola entrada del inventario, el instalador puede sustituir esa entrada reconstruyendo una copia del IMG.\n");
        out.append("Los TXD RenderWare no son intercambiables con las cachés TEXDB Android (.dat/.tmb/.toc). Las imágenes PNG/DDS/TGA siguen necesitando conversión y no se copian directamente.\n");
        out.append("Las animaciones IFP también requieren coincidencia exacta y única dentro de anim/anim.img o anim/cuts.img.\n");
        out.append("Este análisis solo agrupa y compara nombres/cabeceras. No modifica OBB, IMG, TEXDB ni archivos del juego.\n");
        return out.toString();
    }
}
