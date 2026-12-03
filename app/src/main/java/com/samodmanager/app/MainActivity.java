package com.samodmanager.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.Paths;
import com.github.junrar.Archive;
import com.github.junrar.rarfile.FileHeader;
import com.github.junrar.rarfile.BaseBlock;
import com.github.junrar.rarfile.rar5.Rar5MainHeader;
import org.json.*;

public class MainActivity extends Activity {
    private static final String GAME = "com.rockstargames.gtasa";
    private static final int PICK = 100;
    private static final int BG = 0xff101418, PANEL = 0xff20282e, ACCENT = 0xffa6e47a, MUTED = 0xffb1bfc7;
    private LinearLayout root, catalog;
    private TextView status,accessStatus;
    private AccessController access;
    private Button importButton;
    private JSONArray mods = new JSONArray();
    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(16)); return d;
    }
    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    private TextView title(String s, int size) {
        TextView t = text(s,size,Color.WHITE); t.setTypeface(null,Typeface.BOLD); return t;
    }
    private void add(LinearLayout p, View v) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1,-2);
        l.bottomMargin=dp(12); p.addView(v,l);
    }
    private LinearLayout panel() {
        LinearLayout l=new LinearLayout(this); l.setOrientation(1); l.setPadding(dp(16),dp(16),dp(16),dp(16)); l.setBackground(rounded(PANEL)); return l;
    }
    private Button button(String s, Runnable run) {
        Button b=new Button(this); b.setText(s); b.setAllCaps(false); b.setTextColor(BG); b.setTextSize(16);
        b.setBackground(rounded(ACCENT)); b.setMinHeight(dp(52)); b.setOnClickListener(v->run.run()); return b;
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        try { mods=new JSONArray(getPreferences(0).getString("mods","[]")); } catch(JSONException ignored){}
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        ScrollView sc=new ScrollView(this); sc.setFillViewport(true); sc.setBackgroundColor(BG);
        root=new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(20),dp(28),dp(20),dp(28));
        if(android.os.Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets bars=i.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(dp(20)+bars.left,dp(28)+bars.top,dp(20)+bars.right,dp(28)+bars.bottom); return i;
        });
        sc.addView(root); setContentView(sc);
        add(root,text("SA / MOD TOOLS     •     0.4.1",13,ACCENT));
        add(root,title("SA Mod Manager",32));
        add(root,text("Gestión directa de Android_unprotected, análisis OBB y reconocimiento de modelos DFF/TXD.",16,MUTED));
        LinearLayout game=panel(); add(game,title("GTA San Andreas clásico",20));
        status=text("",15,MUTED); add(game,status);
        add(game,button("Abrir GTA San Andreas",()->{
            Intent i=getPackageManager().getLaunchIntentForPackage(GAME);
            if(i!=null) startActivity(i); else toast("Juego clásico no detectado.");
        })); add(root,game);
        add(root,accessPanel());
        LinearLayout savePanel=panel();
        add(savePanel,title("Gestor de partidas guardadas",20));
        add(savePanel,text("Busca partidas dentro de Android_unprotected/data del juego. La búsqueda es de solo lectura y no presupone una carpeta de destino.",14,MUTED));
        add(savePanel,button("Buscar partidas guardadas",()->runSaveGameProbe()));
        add(root,savePanel);
        importButton=button("＋  Importar mod ZIP / RAR",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i,PICK);
        }); add(root,importButton);
        add(root,text("Vista previa segura: no modifica archivos del juego.",14,MUTED));
        add(root,title("Mis mods",23));
        catalog=new LinearLayout(this); catalog.setOrientation(1); add(root,catalog);
        refresh(); 
    }
    @Override protected void onResume(){super.onResume(); if(status!=null) refreshGame(); if(accessStatus!=null)refreshAccess();}
    private LinearLayout accessPanel(){
        LinearLayout p=panel();
        add(p,title("Acceso directo al juego",20));
        add(p,text("Android "+android.os.Build.VERSION.RELEASE+" · API "+android.os.Build.VERSION.SDK_INT,14,MUTED));
        accessStatus=text("",14,MUTED);add(p,accessStatus);
        refreshAccess();
        add(p,button("Diagnosticar rutas directamente",()->runDirectDiagnostic(false)));
        add(p,button("Gestionar permiso de archivos de Android",()->openAllFilesSettings()));
        add(p,button("Probar escritura directa (con confirmación)",()->new AlertDialog.Builder(this)
            .setTitle("Prueba de escritura directa")
            .setMessage("Cierra GTA SA antes de continuar. La aplicación intentará crear, leer y borrar archivos temporales únicos dentro de Android_unprotected/data. No reemplazará archivos del juego.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Probar",(d,w)->runDirectDiagnostic(true)).show()));
        add(p,button("Analizar OBB e IMG directamente (solo lectura)",()->runDirectObbScan()));
        add(p,button("Detectar ModLoader y rutas (solo lectura)",()->runModLoaderProbe()));
        add(p,text("Modo principal: acceso normal de Android a Android_unprotected. No se inicia ni solicita Shizuku. El análisis OBB se ejecuta dentro de esta aplicación.",13,MUTED));

        LinearLayout fallback=panel();
        add(fallback,title("Respaldo opcional",17));
        add(fallback,text("Shizuku queda como alternativa manual si el acceso directo no puede leer o escribir una ruta concreta. No es necesario para el uso habitual de Android_unprotected.",13,MUTED));
        add(fallback,button("Diagnóstico con Shizuku (opcional)",()->getAccessController().start(false)));
        add(fallback,button("Analizar OBB con Shizuku (opcional)",()->getAccessController().scanObb()));
        add(p,fallback);
        return p;
    }
    private AccessController getAccessController(){
        if(access==null)access=new AccessController(this,this::showAccessReport);
        return access;
    }
    private boolean hasDirectStorageAccess(){
        return android.os.Build.VERSION.SDK_INT>=30&&android.os.Environment.isExternalStorageManager();
    }
    private void openAllFilesSettings(){
        if(android.os.Build.VERSION.SDK_INT<30){
            toast("El permiso especial de todos los archivos requiere Android 11 o posterior.");
            return;
        }
        if(hasDirectStorageAccess()){
            toast("El acceso a todos los archivos ya está concedido.");
            return;
        }
        try{
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:"+getPackageName())));
        }catch(Exception first){
            try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}
            catch(Exception second){toast("No se pudieron abrir los ajustes de almacenamiento.");}
        }
    }
    private void runDirectDiagnostic(boolean write){
        new Thread(()->{
            String report=StorageProbe.diagnose(android.os.Process.myUid()/100000,write,"Acceso directo de SA Mod Manager");
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        },"direct-storage-diagnostic").start();
    }
    private void runDirectObbScan(){
        new Thread(()->{
            String report=StorageProbe.scanObb(android.os.Process.myUid()/100000);
            runOnUiThread(()->{
                if(!isDestroyed()&&!isFinishing()){
                    showAccessReport(report);
                    refreshAccess();
                }
            });
        },"direct-obb-scan").start();
    }
    private void runModLoaderProbe(){
        new Thread(()->{
            int userId=android.os.Process.myUid()/100000;
            java.nio.file.Path gameData=Paths.get("/storage/emulated/"+userId+"/Android_unprotected/data/"+GAME);
            String report=ModLoaderProbe.inspect(gameData);
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        },"direct-modloader-probe").start();
    }
    private void runSaveGameProbe(){
        new Thread(()->{
            int userId=android.os.Process.myUid()/100000;
            java.nio.file.Path gameData=Paths.get("/storage/emulated/"+userId+"/Android_unprotected/data/"+GAME);
            String report=SaveGameProbe.inspect(gameData);
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        },"direct-savegame-probe").start();
    }
    private Set<String> loadObbInventory(){
        Set<String> inventory=new LinkedHashSet<>();
        try{
            JSONArray saved=new JSONArray(getPreferences(0).getString("obbInventory","[]"));
            for(int i=0;i<saved.length();i++){
                String value=saved.optString(i,"");
                if(value.contains("|"))inventory.add(value);
            }
        }catch(JSONException ignored){}
        return inventory;
    }
    private void refreshAccess(){
        Set<String> inventory=loadObbInventory();
        long inventoryAt=getPreferences(0).getLong("obbInventoryAt",0L);
        String inventoryStatus=inventory.isEmpty()?"Inventario IMG: pendiente de analizar":
            "Inventario IMG: "+inventory.size()+" recursos guardados"+
            (inventoryAt>0?" · "+new java.text.SimpleDateFormat("dd/MM HH:mm",Locale.ROOT).format(new Date(inventoryAt)):"");
        File gameData=new File("/storage/emulated/"+(android.os.Process.myUid()/100000)+"/Android_unprotected/data/"+GAME);
        File gameObb=new File("/storage/emulated/"+(android.os.Process.myUid()/100000)+"/Android_unprotected/obb/"+GAME);
        String direct=hasDirectStorageAccess()?"concedido":"pendiente";
        String routes="Android_unprotected/data: "+(gameData.isDirectory()?"detectado":"no visible")+
            "\nAndroid_unprotected/obb: "+(gameObb.isDirectory()?"detectado":"no visible");
        accessStatus.setText("Acceso directo a archivos: "+direct+"\n"+routes+"\n"+inventoryStatus);
    }
    private void copyToClipboard(String label,String value){
        android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if(clipboard==null){toast("No se pudo acceder al portapapeles.");return;}
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label,value));
        toast("Informe copiado. Ya puedes pegarlo en el chat.");
    }
    private JSONArray modulesToJson(ModPackStructureAnalyzer.Result structure)throws JSONException{
        JSONArray modules=new JSONArray();
        for(ModPackStructureAnalyzer.Module module:structure.modules){
            JSONObject item=new JSONObject();
            item.put("id",module.id);item.put("name",module.name);item.put("type",module.type);
            item.put("optional",module.optional);item.put("selected",module.defaultSelected);
            item.put("defaultSelected",module.defaultSelected);item.put("conflictGroup",module.conflictGroup);
            item.put("fileCount",module.fileCount);
            JSONArray samples=new JSONArray();for(String sample:module.samples)samples.put(sample);
            item.put("samples",samples);modules.put(item);
        }
        return modules;
    }
    private String selectedPlanText(JSONObject mod,JSONArray modules,Map<String,CheckBox> controls){
        StringBuilder out=new StringBuilder("GTA SA Modpack\nPLAN DE MÓDULOS · SOLO VISTA PREVIA\n\n");
        for(int i=0;i<modules.length();i++){
            JSONObject item=modules.optJSONObject(i);if(item==null)continue;
            String id=item.optString("id","");String type=item.optString("type","");
            int count=item.optInt("fileCount",0);
            if("SAVE_GAMES".equals(type)){
                out.append("• Partidas guardadas: ").append(count)
                    .append(" archivos · módulo independiente; no se instala con los mods\n");
            }else{
                CheckBox check=controls.get(id);
                boolean selected=check!=null?check.isChecked():item.optBoolean("selected",item.optBoolean("defaultSelected",false));
                out.append(selected?"[x] ":"[ ] ").append(item.optString("name","Módulo"))
                    .append(" · ").append(count).append(" archivos");
                String group=item.optString("conflictGroup","");
                if(!group.isEmpty())out.append(" · alternativa ").append(group);
                out.append("\n");
            }
        }
        int photos=mod.optInt("photosIgnored",0);
        if(photos>0)out.append("\nPhotos: ").append(photos).append(" archivos excluidos automáticamente.\n");
        out.append("\nSelección guardada solo como plan. No se ha instalado, copiado ni modificado ningún archivo del juego.");
        return out.toString();
    }
    private void showPlanDialog(JSONObject mod){
        JSONArray modules=mod.optJSONArray("modules");
        if(modules==null||modules.length()==0){
            String report="GTA SA Modpack\n\n"+mod.optString("preview","Sin informe disponible.");
            new AlertDialog.Builder(this).setTitle("GTA SA Modpack").setMessage(mod.optString("preview","Sin informe disponible."))
                .setNeutralButton("Copiar informe completo",(d,w)->copyToClipboard("GTA SA Modpack",report))
                .setPositiveButton("Cerrar",null).show();
            return;
        }
        LinearLayout content=new LinearLayout(this);content.setOrientation(1);content.setPadding(dp(12),dp(8),dp(12),dp(8));
        add(content,text("Selecciona los módulos opcionales que quieras incluir en tu plan. Esto todavía no instala ni copia archivos.",14,MUTED));
        Map<String,CheckBox> controls=new LinkedHashMap<>();
        Map<String,String> groups=new LinkedHashMap<>();
        for(int i=0;i<modules.length();i++){
            JSONObject item=modules.optJSONObject(i);if(item==null)continue;
            String id=item.optString("id","");String type=item.optString("type","");
            String group=item.optString("conflictGroup","");int count=item.optInt("fileCount",0);
            LinearLayout card=panel();
            CheckBox check=new CheckBox(this);
            check.setTextColor(Color.WHITE);check.setTextSize(16);
            check.setText(item.optString("name","Módulo")+" · "+count+" archivos");
            check.setChecked(item.optBoolean("selected",item.optBoolean("defaultSelected",false)));
            if("SAVE_GAMES".equals(type)){
                check.setChecked(false);check.setEnabled(false);
                check.setText("Partidas guardadas · "+count+" archivos (gestión independiente)");
            }
            controls.put(id,check);groups.put(id,group);add(card,check);
            String detail="MAIN".equals(type)?"Contenido principal del modpack.":
                "SAVE_GAMES".equals(type)?"No se mezcla con los mods. La importación y restauración se harán desde el gestor de partidas, con copia de seguridad y confirmación.":
                "Carpeta opcional. Está desactivada hasta que la selecciones.";
            if(!group.isEmpty())detail+=" BD y HD son alternativas: solo se puede seleccionar una.";
            add(card,text(detail,13,MUTED));
            JSONArray samples=item.optJSONArray("samples");
            if(samples!=null)for(int j=0;j<samples.length()&&j<3;j++)add(card,text("• "+samples.optString(j),12,MUTED));
            add(content,card);
            if(!group.isEmpty()&&check.isChecked()){
                for(Map.Entry<String,String> other:groups.entrySet()){
                    if(!other.getKey().equals(id)&&group.equals(other.getValue())){
                        CheckBox previous=controls.get(other.getKey());if(previous!=null)previous.setChecked(false);
                    }
                }
            }
            if(!group.isEmpty())check.setOnCheckedChangeListener((buttonView,isChecked)->{
                if(!isChecked)return;
                for(Map.Entry<String,String> other:groups.entrySet()){
                    if(!other.getKey().equals(id)&&group.equals(other.getValue())){
                        CheckBox previous=controls.get(other.getKey());if(previous!=null)previous.setChecked(false);
                    }
                }
            });
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Plan de instalación · GTA SA Modpack")
            .setView(scroll).setNegativeButton("Cerrar",null)
            .setNeutralButton("Copiar plan",(d,w)->copyToClipboard("Plan GTA SA Modpack",selectedPlanText(mod,modules,controls)))
            .setPositiveButton("Guardar selección",(d,w)->{
                for(int i=0;i<modules.length();i++){
                    JSONObject item=modules.optJSONObject(i);if(item==null||"SAVE_GAMES".equals(item.optString("type","")))continue;
                    CheckBox check=controls.get(item.optString("id",""));
                    try{if(check!=null)item.put("selected",check.isChecked());}catch(JSONException ignored){}
                }
                save();refresh();toast("Selección guardada. No se instalaron archivos.");
            }).create();
        dialog.show();
    }
    private void showAccessReport(String s){
        if(isDestroyed()||isFinishing())return;
        StringBuilder visible=new StringBuilder();
        Set<String> inventory=new LinkedHashSet<>();
        int inventoryCount=-1;
        for(String line:s.split("\\n")){
            if(line.startsWith("@@SAMM_INV@@")){
                String value=line.substring("@@SAMM_INV@@".length()).trim();
                if(value.contains("|"))inventory.add(value);
            }else if(line.startsWith("@@SAMM_INV_COUNT@@")){
                try{inventoryCount=Integer.parseInt(line.substring("@@SAMM_INV_COUNT@@".length()).trim());}
                catch(NumberFormatException ignored){inventoryCount=-1;}
            }else{
                visible.append(line).append("\n");
            }
        }
        if(inventoryCount>=0){
            JSONArray saved=new JSONArray();
            for(String value:inventory)saved.put(value);
            getPreferences(0).edit().putString("obbInventory",saved.toString())
                .putLong("obbInventoryAt",System.currentTimeMillis()).apply();
            visible.append("\nInventario IMG actualizado: ").append(inventory.size())
                .append(" recursos de los contenedores Android compatibles.\n");
            if(inventory.size()!=inventoryCount)
                visible.append("Aviso: el número de entradas leídas difiere del contador informado.\n");
        }
        String report=visible.toString().trim();
        refreshAccess();
        new AlertDialog.Builder(this).setTitle("Diagnóstico de acceso").setMessage(report)
            .setNeutralButton("Copiar diagnóstico",(d,w)->copyToClipboard("Diagnóstico SA Mod Manager",report)).setPositiveButton("Cerrar",null).show();
    }
    @Override protected void onDestroy(){if(access!=null)access.close();super.onDestroy();}
    private void refreshGame(){
        try {PackageInfo p=getPackageManager().getPackageInfo(GAME,0);
            status.setText("Detectado • versión "+p.versionName);
        } catch(Exception e){status.setText("No detectado • requiere la edición clásica");}
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void refresh(){
        refreshGame(); catalog.removeAllViews();
        if(mods.length()==0){add(catalog,text("Todavía no has importado mods.",15,MUTED)); return;}
        for(int i=0;i<mods.length();i++){
            JSONObject m=mods.optJSONObject(i); if(m==null)continue;
            final int index=i;
            LinearLayout c=panel(); add(c,title("GTA SA Modpack",18));
            add(c,text(m.optString("summary"),14,MUTED));
            add(c,text(m.optString("planStatus","Solo analizado · Sin instalar"),13,ACCENT));
            Button info=button("Ver plan de instalación",()->showPlanDialog(m)); add(c,info);
            Button copy=button("Copiar informe completo",()->copyToClipboard("GTA SA Modpack","GTA SA Modpack\n\n"+m.optString("preview","Sin informe disponible."))); add(c,copy);
            Button remove=button("Quitar del catálogo",()->new AlertDialog.Builder(this).setTitle("Quitar mod")
                .setMessage("El archivo original no se elimina.").setNegativeButton("Cancelar",null)
                .setPositiveButton("Quitar",(d,w)->{mods.remove(index);save();refresh();}).show()); add(c,remove); add(catalog,c);
        }
    }
    private void save(){getPreferences(0).edit().putString("mods",mods.toString()).apply();}
    private String name(Uri u){
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }catch(Exception ignored){}
        return "Archivo comprimido";
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        try{
            int grantFlags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if((grantFlags&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0)
                getContentResolver().takePersistableUriPermission(u,grantFlags);
        }catch(Exception ignored){}
        importButton.setEnabled(false); importButton.setText("Analizando ZIP / RAR...");
        new Thread(()->{
            try {
                JSONObject m=inspect(u);
                m.put("sourceUri",u.toString());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(mods.length()>=100){toast("Catálogo lleno (100 archivos).");}
                    else{mods.put(m);save();refresh();toast("Mod analizado. No se han cambiado archivos.");}
                    importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP / RAR");
                });
            } catch(Exception ex){runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP / RAR");
                toast("No se pudo analizar: "+ex.getMessage());
            });}
        }).start();
    }
    private JSONObject inspect(Uri u)throws Exception {
        String archiveName=name(u);
        ArchiveFormat.Kind kind=ArchiveFormat.fromName(archiveName);
        if(kind==ArchiveFormat.Kind.RAR)return inspectRar(u,archiveName);
        if(kind==ArchiveFormat.Kind.ZIP)return inspectZip(u,archiveName);
        throw new IOException("Formato no compatible. Selecciona un archivo .ZIP o .RAR.");
    }

    private JSONObject inspectZip(Uri u,String archiveName)throws Exception {
        Map<String,Integer> count=new LinkedHashMap<>();
        Map<String,Integer> destinations=new HashMap<>();
        Set<String> paths=new HashSet<>();
        int entries=0, files=0, review=0, blocked=0, probable=0, conflicts=0, informational=0, actionables=0;
        long bytes=0; StringBuilder preview=new StringBuilder(), infoList=new StringBuilder();
        List<ModPackageAnalyzer.Asset> rwAssets=new ArrayList<>();
        List<String> archivePaths=new ArrayList<>();
        try(InputStream raw=getContentResolver().openInputStream(u)){
            if(raw==null)throw new IOException("archivo no accesible");
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
                ZipEntry e; byte[] buffer=new byte[32768];
                while((e=zip.getNextEntry())!=null){
                    if(++entries>10000)throw new IOException("demasiados archivos");
                    String n=ModClassifier.normalize(e.getName());
                    ByteArrayOutputStream prefix=new ByteArrayOutputStream(24);
                    long entryBytes=0;
                    int k;
                    while((k=zip.read(buffer))!=-1){
                        entryBytes+=k;
                        bytes+=k;if(bytes>536870912L)throw new IOException("ZIP supera el límite de análisis de 512 MiB");
                        int need=24-prefix.size();if(need>0)prefix.write(buffer,0,Math.min(need,k));
                    }
                    zip.closeEntry();
                    if(e.isDirectory()){if(ModClassifier.unsafe(n))blocked++;continue;}
                    files++;
                    archivePaths.add(n);
                    byte[] header=prefix.toByteArray();
                    if(n.toLowerCase(Locale.ROOT).endsWith(".dff")||n.toLowerCase(Locale.ROOT).endsWith(".txd"))
                        rwAssets.add(new ModPackageAnalyzer.Asset(n,entryBytes,header));
                    ModClassifier.Result c=ModClassifier.classify(n,header);
                    if(c.confidence.equals("SKIP"))continue;
                    count.put(c.category,count.getOrDefault(c.category,0)+1);
                    if(c.confidence.equals("SAVE"))continue;
                    if(c.confidence.equals("INFO")){
                        informational++;
                        if(informational<=50)infoList.append("• ").append(n).append("\n");
                    }else{
                        actionables++;
                        if(c.confidence.equals("REVISAR"))review++;
                        if(c.confidence.equals("BLOQUEADO"))blocked++;
                        if(c.confidence.equals("PROBABLE")){
                            probable++;
                            int seen=destinations.getOrDefault(c.destination,0);
                            if(seen>0)conflicts++;
                            destinations.put(c.destination,seen+1);
                        }
                        if(actionables<=150){
                            preview.append(n.length()>200?n.substring(0,200)+"…":n)
                                .append("\n  ").append(c.category).append(" · ").append(c.confidence)
                                .append("\n  → ").append(c.destination).append("\n  ").append(c.reason).append("\n\n");
                        }
                    }
                    if(!paths.add(n.toLowerCase(Locale.ROOT)))conflicts++;
                }
            }
        }
        if(files==0)throw new IOException("ZIP vacío o formato no compatible");
        ModPackStructureAnalyzer.Result structure=ModPackStructureAnalyzer.analyze(archivePaths);
        StringBuilder summary=new StringBuilder(files+" archivos · "+informational+" informativos · "+structure.optionalModuleCount()+" módulos opcionales · "+structure.saveGameFiles+" partidas · "+structure.photosIgnored+" archivos Photos excluidos");
        for(Map.Entry<String,Integer> x:count.entrySet())summary.append("\n").append(x.getKey()).append(": ").append(x.getValue());
        String flags=probable+" probables · "+review+" por revisar · "+blocked+" bloqueados · "+informational+" informativos omitidos";
        if(conflicts>0)flags+=" · "+conflicts+" posibles conflictos";
        if(structure.optionalModuleCount()>0)flags+=" · "+structure.optionalModuleCount()+" módulos opcionales";
        if(structure.saveGameFiles>0)flags+=" · "+structure.saveGameFiles+" partidas separadas";
        if(actionables>150)preview.append("… Vista limitada a 150 archivos instalables/revisables; los conteos incluyen todos.");
        JSONObject m=new JSONObject();
        m.put("name","GTA SA Modpack");m.put("summary",summary.toString());
        m.put("planStatus",flags+" · Sin instalar");
        m.put("modules",modulesToJson(structure));m.put("photosIgnored",structure.photosIgnored);m.put("saveGameCount",structure.saveGameFiles);
        String structureReport=structure.report()+"\n\n";
        String infoSection=informational==0?"":"Material informativo — se omite de la instalación:\n"+infoList+(informational>50?"… y "+(informational-50)+" archivos informativos más.\n":"")+"\n";
        String modelAnalysis=ModPackageAnalyzer.analyze(rwAssets,loadObbInventory());
        m.put("preview",flags+"\n"+structureReport+infoSection+"Destinos orientativos, no verificados contra el juego.\n\n"+preview+"\n"+modelAnalysis);
        return m;
    }

    private static final long MAX_RAR_ARCHIVE_BYTES=1024L*1024L*1024L;
    private static final long MAX_RAR_UNPACKED_BYTES=536870912L;
    private static final long MAX_RAR_ENTRY_BYTES=134217728L;
    private static final int MAX_RAR_ENTRIES=10000;

    private static final class PrefixDiscardOutputStream extends OutputStream {
        private final byte[] prefix=new byte[24];
        private final long maxEntry;
        private final long[] total;
        private int prefixLength=0;
        private long written=0;
        PrefixDiscardOutputStream(long maxEntry,long[] total){this.maxEntry=maxEntry;this.total=total;}
        private void account(int length)throws IOException{
            if(length<0||written>maxEntry-length||total[0]>MAX_RAR_UNPACKED_BYTES-length)
                throw new IOException("El contenido RAR supera los límites de seguridad.");
            written+=length;total[0]+=length;
        }
        @Override public void write(int value)throws IOException{
            account(1);
            if(prefixLength<prefix.length)prefix[prefixLength++]=(byte)value;
        }
        @Override public void write(byte[] bytes,int offset,int length)throws IOException{
            if(bytes==null)throw new NullPointerException();
            if(offset<0||length<0||offset>bytes.length-length)throw new IndexOutOfBoundsException();
            account(length);
            int copy=Math.min(length,prefix.length-prefixLength);
            if(copy>0){System.arraycopy(bytes,offset,prefix,prefixLength,copy);prefixLength+=copy;}
        }
        byte[] prefix(){return Arrays.copyOf(prefix,prefixLength);}
    }

    private File stageRar(Uri uri)throws Exception{
        File dir=new File(getCacheDir(),"rar-import");
        if(!dir.exists()&&!dir.mkdirs())throw new IOException("No se pudo crear la caché temporal.");
        if(dir.getUsableSpace()<8L*1024L*1024L)throw new IOException("No hay espacio temporal suficiente para analizar el RAR.");
        File temp=File.createTempFile("sa-mod-import-",".rar",dir);
        boolean complete=false;
        try(InputStream in=getContentResolver().openInputStream(uri);
            FileOutputStream out=new FileOutputStream(temp)){
            if(in==null)throw new IOException("Archivo RAR no accesible.");
            byte[] buffer=new byte[65536];long copied=0;int n;
            while((n=in.read(buffer))!=-1){
                if(copied>MAX_RAR_ARCHIVE_BYTES-n)
                    throw new IOException("RAR demasiado grande: límite de 1 GiB para el archivo comprimido.");
                copied+=n;out.write(buffer,0,n);
            }
            out.flush();
            if(copied==0)throw new IOException("El archivo RAR está vacío.");
            complete=true;
            return temp;
        }finally{
            if(!complete)temp.delete();
        }
    }

    private JSONObject inspectRar(Uri uri,String archiveName)throws Exception{
        File staged=null;
        try{
            staged=stageRar(uri);
            try(Archive archive=new Archive(staged)){
                if(archive.hasBrokenHeaders())
                    throw new IOException("El RAR contiene cabeceras dañadas; se canceló el análisis.");
                if(archive.isPasswordProtected())
                    throw new IOException("El RAR está protegido con contraseña. El análisis de RAR con contraseña todavía no está habilitado.");
                if(archive.getMainHeader()!=null&&archive.getMainHeader().isMultiVolume())
                    throw new IOException("RAR multipartes detectado. Por ahora importa un RAR de un solo volumen.");
                for(BaseBlock block:archive.getHeaders()){
                    if(block instanceof Rar5MainHeader&&((Rar5MainHeader)block).isVolume())
                        throw new IOException("RAR5 multipartes detectado. Por ahora importa un RAR de un solo volumen.");
                }
                List<FileHeader> headers=archive.getFileHeaders();
                if(headers.isEmpty())throw new IOException("El RAR no contiene archivos legibles.");
                if(headers.size()>MAX_RAR_ENTRIES)throw new IOException("El RAR supera el límite de 10.000 entradas.");

                Map<String,Integer> count=new LinkedHashMap<>();
                Map<String,Integer> destinations=new HashMap<>();
                Set<String> paths=new HashSet<>();
                int files=0,review=0,blocked=0,probable=0,conflicts=0,informational=0,actionables=0;
                long declaredTotal=0;
                long[] actualTotal={0};
                StringBuilder preview=new StringBuilder(),infoList=new StringBuilder();
                List<ModPackageAnalyzer.Asset> rwAssets=new ArrayList<>();
                List<String> archivePaths=new ArrayList<>();

                for(FileHeader header:headers){
                    if(header.isDirectory())continue;
                    files++;
                    String path=ModClassifier.normalize(header.getFileName()==null?"":header.getFileName());
                    archivePaths.add(path);
                    if(header.isSplitBefore()||header.isSplitAfter())
                        throw new IOException("RAR multipartes detectado. Por ahora importa un RAR de un solo volumen.");
                    if(header.isEncrypted())
                        throw new IOException("El RAR contiene archivos protegidos con contraseña. Esa modalidad todavía no está habilitada.");
                    if(header.isUnpSizeUnknown())
                        throw new IOException("El RAR contiene una entrada de tamaño desconocido; se canceló por seguridad.");

                    long unpacked=header.getFullUnpackSize();
                    if(unpacked<0||unpacked>MAX_RAR_ENTRY_BYTES)
                        throw new IOException("Una entrada supera el límite de 128 MiB por archivo.");
                    if(declaredTotal>MAX_RAR_UNPACKED_BYTES-unpacked)
                        throw new IOException("El contenido descomprimido supera el límite de 512 MiB.");
                    declaredTotal+=unpacked;

                    PrefixDiscardOutputStream sink=new PrefixDiscardOutputStream(MAX_RAR_ENTRY_BYTES,actualTotal);
                    archive.extractFile(header,sink);
                    byte[] headerPrefix=sink.prefix();
                    if(path.toLowerCase(Locale.ROOT).endsWith(".dff")||path.toLowerCase(Locale.ROOT).endsWith(".txd"))
                        rwAssets.add(new ModPackageAnalyzer.Asset(path,unpacked,headerPrefix));
                    ModClassifier.Result c=ModClassifier.classify(path,headerPrefix);
                    if(c.confidence.equals("SKIP"))continue;
                    count.put(c.category,count.getOrDefault(c.category,0)+1);
                    if(c.confidence.equals("SAVE"))continue;
                    if(c.confidence.equals("INFO")){
                        informational++;
                        if(informational<=50)infoList.append("• ").append(path).append("\n");
                    }else{
                        actionables++;
                        if(c.confidence.equals("REVISAR"))review++;
                        if(c.confidence.equals("BLOQUEADO"))blocked++;
                        if(c.confidence.equals("PROBABLE")){
                            probable++;
                            int seen=destinations.getOrDefault(c.destination,0);
                            if(seen>0)conflicts++;
                            destinations.put(c.destination,seen+1);
                        }
                        if(actionables<=150){
                            preview.append(path.length()>200?path.substring(0,200)+"…":path)
                                .append("\n  ").append(c.category).append(" · ").append(c.confidence)
                                .append("\n  → ").append(c.destination).append("\n  ").append(c.reason).append("\n\n");
                        }
                    }
                    if(!paths.add(path.toLowerCase(Locale.ROOT)))conflicts++;
                }
                if(files==0)throw new IOException("El RAR no contiene archivos para analizar.");
                ModPackStructureAnalyzer.Result structure=ModPackStructureAnalyzer.analyze(archivePaths);
                StringBuilder summary=new StringBuilder(files+" archivos · "+informational+" informativos · "+structure.optionalModuleCount()+" módulos opcionales · "+structure.saveGameFiles+" partidas · "+structure.photosIgnored+" archivos Photos excluidos");
                for(Map.Entry<String,Integer> x:count.entrySet())
                    summary.append("\n").append(x.getKey()).append(": ").append(x.getValue());
                String flags=probable+" probables · "+review+" por revisar · "+blocked+" bloqueados · "+informational+" informativos omitidos";
                if(conflicts>0)flags+=" · "+conflicts+" posibles conflictos";
                if(structure.optionalModuleCount()>0)flags+=" · "+structure.optionalModuleCount()+" módulos opcionales";
                if(structure.saveGameFiles>0)flags+=" · "+structure.saveGameFiles+" partidas separadas";
                if(actionables>150)preview.append("… Vista limitada a 150 archivos instalables/revisables; los conteos incluyen todos.");
                JSONObject m=new JSONObject();
                m.put("name","GTA SA Modpack");m.put("summary",summary.toString());
                m.put("planStatus",flags+" · RAR analizado · Sin instalar");
                m.put("modules",modulesToJson(structure));m.put("photosIgnored",structure.photosIgnored);m.put("saveGameCount",structure.saveGameFiles);
                String structureReport=structure.report()+"\n\n";
                String infoSection=informational==0?"":"Material informativo — se omite de la instalación:\n"+infoList+(informational>50?"… y "+(informational-50)+" archivos informativos más.\n":"")+"\n";
                String modelAnalysis=ModPackageAnalyzer.analyze(rwAssets,loadObbInventory());
                m.put("preview",flags+"\n"+structureReport+"RAR leído sin extraer archivos al almacenamiento.\nSe procesaron los datos de forma controlada para identificar cabeceras; no se modificó GTA SA.\n\n"+infoSection+preview+"\n"+modelAnalysis);
                return m;
            }
        }catch(IOException e){
            throw e;
        }catch(Exception e){
            String detail=e.getMessage();
            if(detail==null||detail.trim().isEmpty())detail=e.getClass().getSimpleName();
            throw new IOException("No se pudo analizar el RAR: "+detail+". Si está dividido en partes o protegido, todavía no es compatible.",e);
        }finally{
            if(staged!=null)staged.delete();
        }
    }

}
