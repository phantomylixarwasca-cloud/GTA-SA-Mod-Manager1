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
import java.nio.file.Path;
import java.nio.file.Paths;
import com.github.junrar.Archive;
import com.github.junrar.rarfile.FileHeader;
import com.github.junrar.rarfile.BaseBlock;
import com.github.junrar.rarfile.rar5.Rar5MainHeader;
import org.json.*;

public class MainActivity extends Activity {
    private static final String GAME = "com.rockstargames.gtasa";
    private static final int PICK = 100, EXPORT_SAVE = 101, IMPORT_SAVE = 102, PICK_LOADER = 103, EXPORT_LOADER = 104, PICK_CLEO = 105, PICK_CLEO_PACK = 106;
    private Uri pendingLoader;
    private static final int BG = 0xff101418, PANEL = 0xff20282e, ACCENT = 0xffa6e47a, MUTED = 0xffb1bfc7;
    private LinearLayout root, catalog;
    private TextView status,accessStatus;
    private AccessController access;
    private Button importButton;
    private File pendingSaveExport;
    private JSONArray mods = new JSONArray();

    private ProgressWindow activeProgress;
    private final class ProgressWindow {
        final AlertDialog dialog;
        final ProgressBar bar;
        final TextView phase,details;
        final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        final long start=android.os.SystemClock.elapsedRealtime();
        long phaseStart=start,done=0,total=0;
        String current="";
        boolean closed=false;
        final Runnable tick=new Runnable(){public void run(){if(!closed){render();handler.postDelayed(this,1000);}}};
        ProgressWindow(String title){
            LinearLayout layout=new LinearLayout(MainActivity.this);layout.setOrientation(1);layout.setPadding(dp(24),dp(14),dp(24),dp(20));
            phase=text(title,16,Color.WHITE);details=text("Calculando tiempo…",14,MUTED);
            bar=new ProgressBar(MainActivity.this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);bar.setIndeterminate(true);
            add(layout,phase);add(layout,bar);add(layout,details);
            dialog=new AlertDialog.Builder(MainActivity.this).setTitle(title).setView(layout).setCancelable(false).create();
            dialog.show();handler.post(tick);
        }
        void update(String label,long completed,long maximum){
            handler.post(()->{
                if(closed)return;
                if(!current.equals(label)||total!=maximum||completed<done){
                    current=label;phaseStart=android.os.SystemClock.elapsedRealtime();
                }
                done=Math.max(0,completed);total=Math.max(0,maximum);render();
            });
        }
        String duration(long millis){
            long seconds=Math.max(0,millis/1000);
            return String.format(Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
        }
        void render(){
            long now=android.os.SystemClock.elapsedRealtime(),elapsed=now-start,phaseElapsed=now-phaseStart;
            phase.setText(current.isEmpty()?"Iniciando…":current);
            if(total>0){
                double fraction=Math.min(1.0,(double)done/total);
                bar.setIndeterminate(false);bar.setProgress((int)(fraction*1000));
                String eta=done>0&&phaseElapsed>=2000?duration((long)(phaseElapsed*(1.0-fraction)/fraction)):"calculando…";
                details.setText(String.format(Locale.ROOT,"Fase: %.0f%% · transcurrido %s\nRestante de esta fase: %s",fraction*100,duration(elapsed),eta));
            }else{
                bar.setIndeterminate(true);
                details.setText("Transcurrido: "+duration(elapsed)+"\nRestante: calculando (fase sin tamaño conocido)");
            }
        }
        void close(){if(closed)return;closed=true;handler.removeCallbacksAndMessages(null);dialog.dismiss();}
    }
    private ProgressWindow beginProgress(String title){
        if(isFinishing()||isDestroyed())return null;
        if(activeProgress!=null){toast("Ya hay una operación en curso.");return null;}
        activeProgress=new ProgressWindow(title);return activeProgress;
    }
    private void endProgress(ProgressWindow window){
        if(window==null)return;window.close();if(activeProgress==window)activeProgress=null;
    }
    private void runBusy(String label,Runnable work){
        ProgressWindow window=beginProgress(label);if(window==null)return;
        new Thread(()->{
            OperationProgress.attach(window::update);
            try{work.run();}finally{OperationProgress.clear();runOnUiThread(()->endProgress(window));}
        },"samm-operation").start();
    }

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
        add(root,text("SA / MOD TOOLS     •     "+appVersion(),13,ACCENT));
        add(root,title("SA Mod Manager",32));
        add(root,text("Análisis ZIP/RAR, selección de módulos e instalación reversible de recursos compatibles.",16,MUTED));
        LinearLayout game=panel(); add(game,title("GTA San Andreas clásico",20));
        status=text("",15,MUTED); add(game,status);
        add(game,button("Abrir GTA San Andreas",()->{
            Intent i=getPackageManager().getLaunchIntentForPackage(GAME);
            if(i!=null) startActivity(i); else toast("Juego clásico no detectado.");
        })); add(root,game);
        add(root,accessPanel());
        LinearLayout savePanel=panel();
        add(savePanel,title("Gestor de partidas guardadas",20));
        add(savePanel,text("Detecta partidas en la ruta confirmada. Puedes exportarlas, crear copias privadas y restaurarlas desde un archivo. Cierra GTA SA antes de cualquier operación.",14,MUTED));
        add(savePanel,button("Buscar partidas guardadas",()->runSaveGameProbe()));
        add(savePanel,button("Exportar partida detectada",()->chooseSaveToExport()));
        add(savePanel,button("Crear copia de seguridad local",()->confirmBackupSaves()));
        add(savePanel,button("Restaurar copia local",()->chooseLocalBackupToRestore()));
        add(savePanel,button("Importar / restaurar desde archivo",()->openSaveImportPicker()));
        add(savePanel,text("Las copias locales se guardan en el almacenamiento privado de la app. Exporta una partida para conservarla fuera del dispositivo o de la aplicación.",12,MUTED));
        add(root,savePanel);
        LinearLayout loaderPanel=panel();
        add(loaderPanel,title("Preparar Mod Loader 2.11 · ARM64",20));
        add(loaderPanel,text("Importa el ZIP original del cargador y exporta una copia firmada de GTA SA. No modifica ni desinstala el juego. Antes de cambiar de APK, exporta y verifica tus partidas.",14,MUTED));
        add(loaderPanel,button("Preparar APK con Mod Loader",()->pickLoader()));
        add(loaderPanel,button("Diagnosticar motor CLEO ARM64 (solo lectura)",()->probeCleoAbi()));
        add(loaderPanel,button("Instalar prueba nativa CLEO ARM64",()->confirmCleoTest()));
        add(loaderPanel,button("Analizar / importar CSA, CSI o FXT",()->pickCleoFile()));
        add(loaderPanel,button("Importar paquete CLEO ZIP completo",()->pickCleoPack()));
        add(loaderPanel,button("Retirar paquete CLEO",()->removeImportedCleo("PACK")));
        add(loaderPanel,button("Retirar CSA importado",()->removeImportedCleo("CSA")));
        add(loaderPanel,button("Retirar CSI importado",()->removeImportedCleo("CSI")));
        add(loaderPanel,button("Retirar FXT importado",()->removeImportedCleo("FXT")));
        add(loaderPanel,button("Diagnosticar todos los scripts (GTA cerrado)",()->auditInstalledCleo()));
        add(loaderPanel,button("Leer informe de prueba CLEO",()->readCleoTest()));
        add(loaderPanel,button("Retirar prueba nativa CLEO",()->removeCleoTest()));
        add(root,loaderPanel);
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
        add(p,button("Analizar recursos del juego · OBB/APK (solo lectura)",()->runDirectObbScan()));
        add(p,button("Detectar ModLoader y rutas (solo lectura)",()->runModLoaderProbe()));
        add(p,text("Lee OBB antiguos o recursos de APK instalados. Android/data puede requerir acceso adicional; detectar una ruta no confirma que el juego cargue mods.",13,MUTED));

        LinearLayout fallback=panel();
        add(fallback,title("Respaldo opcional",17));
        add(fallback,text("Shizuku queda como alternativa manual si el acceso directo no puede leer o escribir una ruta concreta. No es necesario para el uso habitual de Android_unprotected.",13,MUTED));
        add(fallback,button("Diagnóstico con Shizuku (opcional)",()->runShizukuDiagnostic(false)));
        add(fallback,button("Comprobar Mod Loader 2.11 con Shizuku",()->probeStandardLoader()));
        add(fallback,button("Analizar OBB con Shizuku (opcional)",()->runShizukuDiagnostic(true)));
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
        runBusy("Diagnosticando almacenamiento",()->{
            String report=StorageProbe.diagnose(android.os.Process.myUid()/100000,write,"Acceso directo de SA Mod Manager");
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        });
    }
    private void runDirectObbScan(){
        runBusy("Analizando recursos del juego",()->{
            String result;
            try{result=gameAssets().report();}catch(Exception e){result="No se pudo identificar la base del juego.\n"+e.getMessage()+"\n"+packageAssetReport();}
            final String report=result;
            runOnUiThread(()->{
                if(!isDestroyed()&&!isFinishing()){
                    showAccessReport(report);
                    refreshAccess();
                }
            });
        });
    }
    private void runModLoaderProbe(){
        runBusy("Buscando Mod Loader",()->{
            int userId=android.os.Process.myUid()/100000;
            String report=ModLoaderProbe.inspect(Paths.get("/storage/emulated/"+userId+"/Android_unprotected/data/"+GAME))+
                "\n"+ModLoaderProbe.inspect(Paths.get("/storage/emulated/"+userId+"/Android/data/"+GAME));
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        });
    }
    private Path gameDataRoot(){
        int userId=android.os.Process.myUid()/100000;
        Path custom=Paths.get("/storage/emulated/"+userId+"/Android_unprotected/data/"+GAME);
        Path standard=Paths.get("/storage/emulated/"+userId+"/Android/data/"+GAME);
        return java.nio.file.Files.isDirectory(custom)?custom:standard;
    }
    private File saveBackupDirectory(){return new File(getFilesDir(),"save_backups");}
    private void runSaveGameProbe(){
        runBusy("Buscando partidas",()->{
            String report=SaveGameProbe.inspect(gameDataRoot());
            runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())showAccessReport(report);});
        });
    }
    private void chooseSaveToExport(){
        runBusy("Buscando partidas para exportar",()->{
            try{
                List<SaveGameManager.SaveEntry> entries=SaveGameManager.find(gameDataRoot());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(entries.isEmpty()){toast("No se encontraron partidas GTASAsfN.b en files/.");return;}
                    if(entries.size()==1){launchSaveExport(entries.get(0).path.toFile());return;}
                    String[] labels=new String[entries.size()];
                    for(int i=0;i<entries.size();i++)labels[i]=entries.get(i).label();
                    new AlertDialog.Builder(this).setTitle("Selecciona la partida")
                        .setItems(labels,(d,which)->launchSaveExport(entries.get(which).path.toFile())).show();
                });
            }catch(Exception e){runOnUiThread(()->toast("No se pudo listar las partidas: "+e.getMessage()));}
        });
    }
    private void launchSaveExport(File source){
        if(source==null||!source.isFile()){toast("La partida ya no está disponible.");return;}
        pendingSaveExport=source;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE,source.getName());
        try{startActivityForResult(intent,EXPORT_SAVE);}
        catch(Exception e){pendingSaveExport=null;toast("No se pudo abrir el selector de destino.");}
    }
    private void exportSave(Uri destination,File source){
        runBusy("Exportando partida",()->{
            String result;
            try(OutputStream output=getContentResolver().openOutputStream(destination)){
                if(output==null)throw new IOException("No se pudo abrir el destino elegido.");
                long bytes=SaveGameManager.copyToOutput(source,output);
                result="Partida exportada correctamente.\nArchivo: "+source.getName()+"\nTamaño: "+bytes+" bytes.\n\nEl archivo de origen no fue modificado.";
            }catch(Exception e){result="No se pudo exportar la partida: "+e.getMessage();}
            final String message=result;
            runOnUiThread(()->showSaveOperationResult("Exportación de partida",message));
        });
    }
    private void openSaveImportPicker(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(intent,IMPORT_SAVE);}
        catch(Exception e){toast("No se pudo abrir el selector de archivos.");}
    }
    private void beginSaveImport(Uri source){
        String selectedName=name(source);
        String saveName=SaveGameManager.canonicalSaveName(selectedName);
        if(saveName==null){toast("Archivo no compatible. Selecciona una partida llamada GTASAsfN.b.");return;}
        Path target=gameDataRoot().resolve("files").resolve(saveName);
        boolean replacing=java.nio.file.Files.exists(target,java.nio.file.LinkOption.NOFOLLOW_LINKS);
        String message="Se importará "+saveName+" en:\n"+target+
            (replacing?"\n\nEl destino ya existe. Antes de reemplazarlo se creará una copia privada automática.":
                "\n\nEl destino no existe; se creará como una nueva ranura.")+
            "\n\nCierra GTA San Andreas antes de continuar.";
        new AlertDialog.Builder(this).setTitle("Confirmar importación de partida").setMessage(message)
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Importar",(d,w)->performSaveImport(source,saveName)).show();
    }
    private void performSaveImport(Uri source,String saveName){
        runBusy("Importando partida",()->{
            String result;
            try(InputStream input=getContentResolver().openInputStream(source)){
                if(input==null)throw new IOException("No se pudo abrir el archivo seleccionado.");
                SaveGameManager.RestoreResult restored=SaveGameManager.restore(input,saveName,gameDataRoot(),saveBackupDirectory());
                result="Partida importada correctamente.\nDestino: "+restored.target+"\nTamaño: "+restored.bytes+" bytes."+
                    (restored.backup!=null?"\nCopia automática del archivo anterior: "+restored.backup.getAbsolutePath():
                        "\nNo había una partida anterior que respaldar.")+
                    "\n\nCierra y vuelve a abrir GTA San Andreas para comprobarla.";
            }catch(Exception e){result="No se pudo importar la partida: "+e.getMessage();}
            final String message=result;
            runOnUiThread(()->showSaveOperationResult("Importación de partida",message));
        });
    }
    private void confirmBackupSaves(){
        runBusy("Buscando partidas para respaldar",()->{
            try{
                List<SaveGameManager.SaveEntry> entries=SaveGameManager.find(gameDataRoot());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(entries.isEmpty()){toast("No se encontraron partidas para respaldar.");return;}
                    new AlertDialog.Builder(this).setTitle("Crear copia de seguridad")
                        .setMessage("Se crearán "+entries.size()+" copia(s) privadas dentro de SA Mod Manager. Las partidas originales no se modificarán.\n\nPara conservarlas fuera de la app, utiliza Exportar partida.")
                        .setNegativeButton("Cancelar",null)
                        .setPositiveButton("Crear copias",(d,w)->createLocalBackups(entries)).show();
                });
            }catch(Exception e){runOnUiThread(()->toast("No se pudieron buscar partidas: "+e.getMessage()));}
        });
    }
    private void createLocalBackups(List<SaveGameManager.SaveEntry> entries){
        runBusy("Creando copias de seguridad",()->{
            SaveGameManager.BackupBatch batch=SaveGameManager.backupAll(entries,saveBackupDirectory());
            StringBuilder report=new StringBuilder("Copias creadas: "+batch.backups.size()+" de "+entries.size()+".");
            for(File backup:batch.backups)report.append("\n• ").append(backup.getName());
            if(!batch.errors.isEmpty()){
                report.append("\n\nErrores:");
                for(String error:batch.errors)report.append("\n• ").append(error);
            }
            report.append("\n\nUbicación privada: ").append(saveBackupDirectory().getAbsolutePath());
            final String message=report.toString();
            runOnUiThread(()->showSaveOperationResult("Copia de seguridad",message));
        });
    }
    private void chooseLocalBackupToRestore(){
        runBusy("Buscando copias",()->{
            try{
                List<File> backups=SaveGameManager.listBackups(saveBackupDirectory());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(backups.isEmpty()){toast("Todavía no hay copias locales.");return;}
                    String[] labels=new String[backups.size()];
                    for(int i=0;i<backups.size();i++)labels[i]=backups.get(i).getName();
                    new AlertDialog.Builder(this).setTitle("Selecciona una copia local")
                        .setItems(labels,(d,which)->confirmLocalBackupRestore(backups.get(which))).show();
                });
            }catch(Exception e){runOnUiThread(()->toast("No se pudieron listar las copias: "+e.getMessage()));}
        });
    }
    private void confirmLocalBackupRestore(File backup){
        new AlertDialog.Builder(this).setTitle("Restaurar copia local")
            .setMessage("Se restaurará "+backup.getName()+". Si la ranura actual existe, se respaldará automáticamente antes de reemplazarla.\n\nCierra GTA San Andreas antes de continuar.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Restaurar",(d,w)->performLocalBackupRestore(backup)).show();
    }
    private void performLocalBackupRestore(File backup){
        runBusy("Restaurando partida",()->{
            String result;
            try{
                SaveGameManager.RestoreResult restored=SaveGameManager.restoreBackup(backup,gameDataRoot(),saveBackupDirectory());
                result="Copia restaurada correctamente.\nDestino: "+restored.target+"\nTamaño: "+restored.bytes+" bytes."+
                    (restored.backup!=null?"\nLa versión que estaba instalada se guardó en: "+restored.backup.getAbsolutePath():"");
            }catch(Exception e){result="No se pudo restaurar la copia: "+e.getMessage();}
            final String message=result;
            runOnUiThread(()->showSaveOperationResult("Restauración de copia",message));
        });
    }
    private void showSaveOperationResult(String titleText,String message){
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle(titleText).setMessage(message).setPositiveButton("Cerrar",null).show();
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
    private Set<String> ensureObbInventory()throws IOException{
        return ensureGameInventory(gameAssets());
    }
    private Set<String> ensureGameInventory(GameAssetSource assets)throws IOException{
        // Read the actual source every time; old inventories must not survive game upgrades.
        Set<String> inventory=assets.inventory();
        if(!StorageProbe.hasContainerEntries(inventory,"texdb/gta3.img"))
            throw new IOException("El origen no contiene un gta3.img VER2 legible.");
        JSONArray saved=new JSONArray();
        for(String value:inventory)saved.put(value);
        if(!getPreferences(0).edit().putString("obbInventory",saved.toString())
            .putLong("obbInventoryAt",System.currentTimeMillis()).commit())
            throw new IOException("No se pudo guardar el inventario IMG.");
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
        if(mod.has("lastInstall"))out.append("\nHay una instalación registrada; puedes revertirla desde la tarjeta del mod.");
        else out.append("\nSelección guardada solo como plan. Todavía no se ha instalado ningún archivo.");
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
            if(inventory.size()==inventoryCount){
                JSONArray saved=new JSONArray();
                for(String value:inventory)saved.put(value);
                boolean committed=getPreferences(0).edit().putString("obbInventory",saved.toString())
                    .putLong("obbInventoryAt",System.currentTimeMillis()).commit();
                visible.append("\nInventario IMG ").append(committed?"actualizado y guardado: ":"leído, pero no guardado: ")
                    .append(inventory.size()).append(" recursos de los contenedores Android compatibles.\n");
            }else{
                visible.append("\nAviso: inventario OBB incompleto (").append(inventory.size())
                    .append(" de ").append(inventoryCount).append("). No se guardó para evitar comparaciones incorrectas.\n");
            }
        }
        String report=visible.toString().trim();
        refreshAccess();
        new AlertDialog.Builder(this).setTitle("Diagnóstico de acceso").setMessage(report)
            .setNeutralButton("Copiar diagnóstico",(d,w)->copyToClipboard("Diagnóstico SA Mod Manager",report)).setPositiveButton("Cerrar",null).show();
    }
    @Override protected void onDestroy(){if(activeProgress!=null)endProgress(activeProgress);if(access!=null)access.close();super.onDestroy();}
    private String appVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "desconocida" : info.versionName;
        } catch (Exception e) {
            return "desconocida";
        }
    }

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
            Button reanalyze=button("Actualizar análisis contra el juego",()->refreshModAnalysis(m)); add(c,reanalyze);
            Button install=button("Instalar módulos compatibles",()->prepareModPackInstall(m)); add(c,install);
            if(m.has("lastInstall")){
                Button rollback=button("Revertir última instalación",()->confirmModPackRollback(m)); add(c,rollback);
            }
            Button copy=button("Copiar informe completo",()->copyToClipboard("GTA SA Modpack","GTA SA Modpack\n\n"+m.optString("preview","Sin informe disponible."))); add(c,copy);
            Button remove=button("Quitar del catálogo",()->new AlertDialog.Builder(this).setTitle("Quitar mod")
                .setMessage("El archivo original no se elimina.").setNegativeButton("Cancelar",null)
                .setPositiveButton("Quitar",(d,w)->{mods.remove(index);save();refresh();}).show()); add(c,remove); add(catalog,c);
        }
    }
    private void refreshModAnalysis(JSONObject mod){
        String sourceText=mod==null?"":mod.optString("sourceUri","");
        if(sourceText.isEmpty()){toast("Vuelve a importar el archivo: no hay una ruta de origen guardada.");return;}
        toast("Actualizando análisis contra los recursos del juego...");
        Uri source=Uri.parse(sourceText);
        runBusy("Actualizando análisis",()->{
            try{
                JSONObject updated=inspect(source);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    try{
                        JSONArray previous=mod.optJSONArray("modules");
                        JSONArray refreshed=updated.optJSONArray("modules");
                        Map<String,Boolean> selections=new HashMap<>();
                        if(previous!=null)for(int i=0;i<previous.length();i++){
                            JSONObject item=previous.optJSONObject(i);
                            if(item!=null)selections.put(item.optString("id",""),
                                item.optBoolean("selected",item.optBoolean("defaultSelected",false)));
                        }
                        if(refreshed!=null)for(int i=0;i<refreshed.length();i++){
                            JSONObject item=refreshed.optJSONObject(i);
                            if(item!=null&&selections.containsKey(item.optString("id","")))
                                item.put("selected",selections.get(item.optString("id","")));
                        }
                        mod.put("summary",updated.optString("summary",mod.optString("summary","")));
                        mod.put("preview",updated.optString("preview",mod.optString("preview","")));
                        if(refreshed!=null)mod.put("modules",refreshed);
                        mod.put("photosIgnored",updated.optInt("photosIgnored",mod.optInt("photosIgnored",0)));
                        mod.put("saveGameCount",updated.optInt("saveGameCount",mod.optInt("saveGameCount",0)));
                        if(!mod.has("lastInstall"))
                            mod.put("planStatus",updated.optString("planStatus",mod.optString("planStatus","")));
                        save();refresh();
                        toast("Análisis actualizado con "+loadObbInventory().size()+" entradas del inventario OBB.");
                    }catch(JSONException e){toast("El análisis se completó, pero no se pudo guardar: "+e.getMessage());}
                });
            }catch(Exception e){
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(()->showSaveOperationResult("Actualizar análisis OBB",
                    "No se pudo actualizar el análisis. No se modificó GTA SA.\n\n"+message));
            }
        });
    }

    private Set<String> selectedModuleIds(JSONObject mod){
        Set<String> selected=new LinkedHashSet<>();
        JSONArray modules=mod.optJSONArray("modules");
        if(modules==null){selected.add("main");return selected;}
        for(int i=0;i<modules.length();i++){
            JSONObject item=modules.optJSONObject(i);if(item==null)continue;
            if("SAVE_GAMES".equals(item.optString("type","")))continue;
            if(item.optBoolean("selected",item.optBoolean("defaultSelected",false))){
                String id=item.optString("id","");if(!id.isEmpty())selected.add(id);
            }
        }
        return selected;
    }

    private Path cleoFileSwapRoot(){
        int userId=android.os.Process.myUid()/100000;
        return Paths.get("/storage/emulated/"+userId+"/cleo/sa").toAbsolutePath().normalize();
    }

    private File gameObbRoot(){
        int userId=android.os.Process.myUid()/100000;
        File unprotected=new File("/storage/emulated/"+userId+"/Android_unprotected/obb/"+GAME);
        File standard=new File("/storage/emulated/"+userId+"/Android/obb/"+GAME);
        File[] first=unprotected.listFiles((dir,name)->name.toLowerCase(Locale.ROOT).endsWith(".obb"));
        if(unprotected.isDirectory()&&first!=null&&first.length>0)return unprotected;
        File[] second=standard.listFiles((dir,name)->name.toLowerCase(Locale.ROOT).endsWith(".obb"));
        if(standard.isDirectory()&&second!=null&&second.length>0)return standard;
        return null;
    }

    private String packageAssetReport(){
        StringBuilder out=new StringBuilder("APK instalados de GTA SA:\n");
        try{
            PackageInfo info=getPackageManager().getPackageInfo(GAME,0);
            out.append("Versión: ").append(info.versionName).append("\n");
            android.content.pm.ApplicationInfo app=info.applicationInfo;
            if(app!=null){
                List<String> paths=new ArrayList<>();
                if(app.sourceDir!=null)paths.add(app.sourceDir);
                if(app.splitSourceDirs!=null)Collections.addAll(paths,app.splitSourceDirs);
                for(String path:paths){
                    File f=new File(path);
                    out.append(f.getName()).append(" · ").append(f.length()).append(" bytes · lectura: ").append(f.canRead()).append("\n");
                }
            }
        }catch(Exception e){out.append("No se pudo consultar el paquete: ").append(e.getMessage());}
        return out.toString();
    }

    private GameAssetSource gameAssets()throws IOException{
        String version="";
        List<File> apks=new ArrayList<>();
        try{
            PackageInfo info=getPackageManager().getPackageInfo(GAME,0);
            version=info.versionName==null?"":info.versionName;
            android.content.pm.ApplicationInfo app=info.applicationInfo;
            if(app!=null){
                if(app.sourceDir!=null)apks.add(new File(app.sourceDir));
                if(app.splitSourceDirs!=null)for(String path:app.splitSourceDirs)if(path!=null)apks.add(new File(path));
            }
        }catch(Exception e){throw new IOException("No se pudo detectar GTA SA clásico instalado.",e);}
        boolean newer=version.equals("2.11")||version.startsWith("2.11.");
        File obb=gameObbRoot();
        if(!newer&&obb!=null){
            GameAssetSource source=GameAssetSource.fromObb(obb);
            if(source.hasMain())return source;
        }
        GameAssetSource apk=GameAssetSource.fromArchives("APK/split APK instalados · GTA SA "+version,true,apks);
        if(apk.hasMain())return apk;
        if(newer)throw new IOException("No se encontró gta3.img en los APK legibles de GTA SA "+version+
            ". Abre el juego y completa sus descargas. No se utilizarán OBB de una versión anterior automáticamente.\n"+packageAssetReport());
        throw new IOException("No se encontró gta3.img en OBB ni APK instalados.\n"+packageAssetReport());
    }

    private void runShizukuDiagnostic(boolean obb){
        ProgressWindow window=beginProgress(obb?"Analizando OBB con Shizuku":"Diagnosticando con Shizuku");if(window==null)return;
        window.update("Conectando y leyendo recursos",0,0);
        getAccessController().execute((api,user)->obb?api.scanObb(user):api.diagnose(user,false),message->{endProgress(window);showAccessReport(message);});
    }
    private void probeStandardLoader(){
        ProgressWindow window=beginProgress("Comprobando Mod Loader");
        if(window==null)return;
        window.update("Conectando a Shizuku",0,0);
        getAccessController().execute((api,user)->api.loaderStatus(user),message->{
            endProgress(window);showAccessReport(message);
        });
    }

    private void chooseModPackDestination(JSONObject mod,ModPackInstaller.Prepared prepared,GameAssetSource assets){
        if(!assets.apkBased){
            showModPackInstallConfirmation(mod,prepared,cleoFileSwapRoot(),true,assets.label);
            return;
        }
        if(prepared.staged.isEmpty()){prepared.cleanup();toast("No hay modelos y texturas compatibles para el modo ligero.");return;}
        long bytes=0;for(ModPackInstaller.StagedItem item:prepared.staged)bytes+=item.item.size;
        new AlertDialog.Builder(this).setTitle("Mod Loader · instalación ligera")
            .setMessage("Destino: Android/data/com.rockstargames.gtasa/files/modloader/\n"+
                "Archivos individuales: "+prepared.staged.size()+"\nTamaño: "+String.format(Locale.ROOT,"%.1f MiB",bytes/1048576.0)+
                "\n\n"+prepared.textureAuditSummary+
                "\n\nRequiere Mod Loader activo y Shizuku. Cierra GTA SA antes de instalar. El cargador creará su IMG pequeño de caché al iniciar.")
            .setNegativeButton("Cancelar",(a,b)->prepared.cleanup())
            .setOnCancelListener(a->prepared.cleanup())
            .setPositiveButton("Instalar",(a,b)->installStandardGraphics(mod,prepared,prepared.staged)).show();
    }

    private void installStandardGraphics(JSONObject mod,ModPackInstaller.Prepared prepared,List<ModPackInstaller.StagedItem> graphics){
        ProgressWindow window=beginProgress("Instalando gráficos con Shizuku");
        if(window==null){prepared.cleanup();return;}
        window.update("Conectando y comprobando cargador",0,0);
        getAccessController().execute((api,user)->{
            android.os.ParcelFileDescriptor[] pipe=android.os.ParcelFileDescriptor.createPipe();
            java.util.concurrent.atomic.AtomicReference<Exception> sendError=new java.util.concurrent.atomic.AtomicReference<>();
            long size=0;
            for(ModPackInstaller.StagedItem item:graphics)size=Math.addExact(size,item.item.size);
            final long total=size;
            Thread sender=new Thread(()->{
                try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])))){
                    out.writeInt(graphics.size());out.writeLong(total);
                    long copied=0,lastUpdate=0;
                    byte[] buffer=new byte[262144];
                    for(ModPackInstaller.StagedItem item:graphics){
                        out.writeUTF(item.item.targetPath.toLowerCase(Locale.ROOT));out.writeLong(item.item.size);
                        try(InputStream in=new BufferedInputStream(new FileInputStream(item.stagedFile))){
                            int n;while((n=in.read(buffer))!=-1){
                                out.write(buffer,0,n);copied+=n;
                                long now=android.os.SystemClock.elapsedRealtime();
                                if(now-lastUpdate>=350){window.update("Transfiriendo archivos gráficos · bytes",copied,total);lastUpdate=now;}
                            }
                        }
                    }
                    if(copied!=total)throw new IOException("Tamaño de transferencia incorrecto.");
                    out.flush();
                    window.update("Aplicando copias y verificando en Android/data",0,0);
                }catch(Exception e){sendError.set(e);}
            },"samm-shizuku-transfer");
            sender.start();
            String reply;
            try{reply=api.installGraphics(user,pipe[0],new IOperationProgress.Stub(){
                @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
            });}
            finally{try{pipe[0].close();}catch(IOException ignored){}sender.join();}
            if(sendError.get()!=null){
                try{if(new JSONObject(reply).has("error"))return reply;}catch(JSONException ignored){}
                throw sendError.get();
            }
            return reply;
        },reply->{
            endProgress(window);prepared.cleanup();
            try{
                JSONObject record=new JSONObject(reply);
                if(record.has("error"))throw new IOException(record.getString("error"));
                mod.put("lastInstall",record);
                mod.put("planStatus","Gráficos instalados por Shizuku · reinicia GTA SA");
                save();refresh();
                showSaveOperationResult("Instalación completada","Archivos instalados: "+record.getJSONArray("files").length()+
                    "\nRespaldos: "+record.optInt("backupCount")+"\nDestino: "+record.getString("targetRoot")+
                    "\nRegistro de recuperación: "+record.getString("backupDirectory")+
                    "\n\nReinicia GTA SA y comprueba los gráficos. CLEO no se instaló.");
            }catch(Exception e){showSaveOperationResult("Instalación no confirmada",e.getMessage()==null?reply:e.getMessage());}
        });
    }

    private void prepareModPackInstall(JSONObject mod){
        if(mod.has("lastInstall")){toast("Revierte primero la instalación anterior de este paquete.");return;}
        String sourceText=mod.optString("sourceUri","");
        if(sourceText.isEmpty()){toast("Vuelve a importar el archivo: no hay una ruta de origen guardada.");return;}
        Set<String> selected=selectedModuleIds(mod);
        if(selected.isEmpty()){toast("No hay módulos seleccionados. Abre el plan y selecciona al menos uno.");return;}
        Uri source=Uri.parse(sourceText);
        toast("Preparando instalación segura del GTA SA Modpack...");
        runBusy("Preparando módulos compatibles",()->{
            File rar=null;
            try{
                ArchiveFormat.Kind kind=ArchiveFormat.fromName(name(source));
                ModPackInstaller.Prepared prepared;
                File stageRoot=new File(getCacheDir(),"modpack-install-stage");
                OperationProgress.report("Localizando recursos originales",0,0);
                GameAssetSource assets=gameAssets();
                OperationProgress.report("Leyendo inventario IMG",0,0);
                Set<String> inventory=ensureGameInventory(assets);
                if(kind==ArchiveFormat.Kind.ZIP){
                    prepared=ModPackInstaller.prepareZip(
                        ()->getContentResolver().openInputStream(source),stageRoot,selected,inventory,assets,assets.apkBased);
                }else if(kind==ArchiveFormat.Kind.RAR){
                    rar=stageRar(source);
                    prepared=ModPackInstaller.prepareRar(rar,stageRoot,selected,inventory,assets,assets.apkBased);
                }else{
                    throw new IOException("Formato no compatible. Importa ZIP o RAR.");
                }
                final ModPackInstaller.Prepared ready=prepared;
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()){ready.cleanup();return;}
                    chooseModPackDestination(mod,ready,assets);
                });
            }catch(Exception e){
                String message=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(()->showSaveOperationResult("Preparación de instalación","No se pudo preparar el paquete. No se modificó GTA SA.\n\n"+message));
            }finally{
                if(rar!=null)rar.delete();
            }
        });
    }

    private void showModPackInstallConfirmation(JSONObject mod,ModPackInstaller.Prepared prepared,Path target,boolean legacy,String origin){
        if(prepared.staged.isEmpty()){
            String message="No hay archivos compatibles para instalar con los módulos seleccionados.\n\n"+
                prepared.plan.summary()+
                "\n\nLos DFF/IFP requieren integración en IMG y los TXD/PNG requieren conversión a la caché TEXDB. No se copiarán a ciegas.";
            new AlertDialog.Builder(this).setTitle("Nada compatible para instalar").setMessage(message)
                .setPositiveButton("Cerrar",(d,w)->prepared.cleanup()).show();
            return;
        }
        boolean exists=java.nio.file.Files.isDirectory(target,java.nio.file.LinkOption.NOFOLLOW_LINKS);
        int graphicsCandidates=prepared.plan.dffCandidates+prepared.plan.txdCandidates+prepared.plan.ifpCandidates+prepared.plan.textureSourceCandidates;
        String resourceNote;
        if(prepared.plan.imgResourceFiles==0&&prepared.plan.txdFiles==0&&prepared.plan.pngFiles==0&&graphicsCandidates>0){
            resourceNote="\n\nATENCIÓN: se detectaron "+graphicsCandidates+" recursos gráficos, pero ninguno tiene un contenedor IMG identificable. No se instalarán. Revisa que el paquete incluya carpetas reconocibles como Cars/Vehicles, Animations, Player o una ruta explícita gta3.img.";
        }else{
            resourceNote="";
            if(prepared.plan.imgResourceFiles>0){
                resourceNote+="\n\nSe reconstruirán "+prepared.plan.imgContainerCount+" contenedores IMG con "+
                    prepared.plan.imgResourceFiles+" recursos DFF/IFP: "+prepared.plan.knownReplacements+
                    " coincidencias y "+prepared.plan.plannedNewEntries+
                    " nombres sin coincidencia en el inventario. Los IMG originales no se modificarán.";
            }
            if(prepared.plan.txdFiles>0||prepared.plan.pngFiles>0){
                resourceNote+="\n\nSe convertirán "+prepared.plan.txdFiles+" TXD y "+prepared.plan.pngFiles+
                    " PNG a texturas móviles TEXDB. Se reconstruirán las cachés del juego; no se insertarán TXD/PNG dentro de gta3.img.";
            }
            if(prepared.plan.imgResourceFiles==0&&prepared.plan.txdFiles==0&&prepared.plan.pngFiles==0){
                resourceNote+="\n\nEl paquete no contiene DFF/IFP/TXD compatibles seleccionados.";
            }
        }
        if(prepared.plan.inventoryEntries==0)
            resourceNote+="\nInventario OBB guardado: 0 entradas. La asignación se basa en las carpetas del modpack; el OBB original debe contener los IMG indicados.";
        String message="GTA SA Modpack · instalación preparada\n\n"+prepared.plan.summary()+
            (prepared.textureAuditSummary.isEmpty()?"":"\n\n"+prepared.textureAuditSummary)+
            "\n\nOrigen base: "+origin+"\nDestino "+(legacy?"CLEO file-swap":"archivos externos (solo gráficos)")+":\n"+target+
            (exists?"\nLa carpeta de destino ya existe.":"\nLa carpeta no existe; se creará al instalar.")+
            (legacy?"\n\nREQUISITO: CLEO con file-swap debe estar instalado y activo. No se comprueban los opcodes de scripts.":
                "\n\nREQUISITO: confirma que esta instalación de GTA SA admite reemplazar recursos desde files/. Un APK original no necesariamente los carga. Los scripts CLEO se excluyen de este modo.")+
            resourceNote+
            "\n\nLos DFF/IFP compatibles se integran en copias reconstruidas de los IMG. Los modelos DFF con texturas ausentes se omiten para evitar modelos blancos. Los TXD/PNG se convierten y se importan en TEXDB. Los OBB y archivos originales permanecen intactos."+
            "\n\nSe hará copia de seguridad de cada archivo que vaya a reemplazarse. Cierra GTA San Andreas antes de continuar.";
        new AlertDialog.Builder(this).setTitle("Confirmar instalación automática").setMessage(message)
            .setNegativeButton("Cancelar",(d,w)->prepared.cleanup())
            .setNeutralButton("Copiar plan",(d,w)->{
                copyToClipboard("Plan de instalación GTA SA Modpack",message);
                prepared.cleanup();
            })
            .setOnCancelListener(d->prepared.cleanup())
            .setPositiveButton("Instalar",(d,w)->performModPackInstall(mod,prepared,target,legacy)).show();
    }

    private void performModPackInstall(JSONObject mod,ModPackInstaller.Prepared prepared,Path target,boolean legacy){
        if(android.os.Build.VERSION.SDK_INT>=30&&!android.os.Environment.isExternalStorageManager()){
            prepared.cleanup();
            new AlertDialog.Builder(this).setTitle("Falta permiso de almacenamiento")
                .setMessage("Concede el acceso a todos los archivos para escribir en el destino seleccionado. Android puede seguir bloqueando Android/data.")
                .setNegativeButton("Cerrar",null)
                .setPositiveButton("Abrir ajustes",(d,w)->openAllFilesSettings()).show();
            return;
        }
        if(!legacy&&!java.nio.file.Files.isDirectory(target,java.nio.file.LinkOption.NOFOLLOW_LINKS)){
            prepared.cleanup();toast("La carpeta files/ seleccionada ya no existe.");return;
        }
        File backup=new File(getFilesDir(),"mod_install_backups/"+System.currentTimeMillis());
        runBusy("Instalando módulos",()->{
            try{
                ModPackInstaller.InstallResult result=ModPackInstaller.install(prepared,target,backup);
                JSONObject record=new JSONObject();
                record.put("targetRoot",result.targetRoot.toString());
                record.put("backupDirectory",result.backupDirectory.getAbsolutePath());
                record.put("installedAt",System.currentTimeMillis());
                JSONArray files=new JSONArray();
                for(ModPackInstaller.InstalledFile item:result.files){
                    JSONObject file=new JSONObject();
                    file.put("targetRelative",item.targetRelative);
                    file.put("backupRelative",item.backupRelative==null?JSONObject.NULL:item.backupRelative);
                    file.put("sha256",item.sha256);file.put("size",item.size);files.put(file);
                }
                record.put("files",files);
                runOnUiThread(()->{
                    try{
                        mod.put("lastInstall",record);
                        mod.put("planStatus","Instalado · "+result.files.size()+" archivos · reinicia GTA SA para probar");
                        save();refresh();
                    }catch(JSONException ignored){}
                    prepared.cleanup();
                    String report="Instalación completada.\n\nArchivos instalados: "+result.files.size()+
                        "\nArchivos anteriores respaldados: "+result.backupCount+
                        "\nDestino: "+result.targetRoot+
                        "\nCopia privada: "+result.backupDirectory+
                        "\n\nReinicia GTA San Andreas para probar. "+(legacy?"Requiere CLEO file-swap compatible.":"Requiere un cargador compatible con los recursos externos en files/. Los scripts no se instalaron.");
                    showSaveOperationResult("Instalación de GTA SA Modpack",report);
                });
            }catch(Exception e){
                prepared.cleanup();
                String detail=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(()->showSaveOperationResult("Instalación cancelada","No se pudo completar la instalación. Se intentó revertir cualquier archivo ya aplicado.\n\n"+detail));
            }
        });
    }

    private void confirmModPackRollback(JSONObject mod){
        JSONObject record=mod.optJSONObject("lastInstall");
        if(record==null){toast("No hay una instalación que revertir.");return;}
        if(record.optBoolean("remote",false)){
            new AlertDialog.Builder(this).setTitle("Revertir con Shizuku")
                .setMessage("Cierra GTA SA. Se restaurarán las copias anteriores y se conservarán los archivos modificados posteriormente.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Revertir",(d,w)->rollbackStandardGraphics(mod,record)).show();return;
        }
        String root=record.optString("targetRoot","");
        String backup=record.optString("backupDirectory","");
        JSONArray files=record.optJSONArray("files");
        int count=files==null?0:files.length();
        new AlertDialog.Builder(this).setTitle("Revertir última instalación")
            .setMessage("Se restaurarán las versiones anteriores de los archivos reemplazados y se eliminarán los archivos nuevos.\n\nArchivos registrados: "+count+
                "\nDestino: "+root+"\n\nSi un archivo fue modificado después de instalarlo, se conservará para evitar borrar cambios posteriores. Cierra GTA SA.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Revertir",(d,w)->performModPackRollback(mod,root,backup,files)).show();
    }

    private void rollbackStandardGraphics(JSONObject mod,JSONObject record){
        ProgressWindow window=beginProgress("Revirtiendo con Shizuku");if(window==null)return;
        window.update("Restaurando y verificando archivos externos",0,0);
        getAccessController().execute((api,user)->api.rollbackGraphics(user,record.optString("token"),new IOperationProgress.Stub(){
            @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
        }),reply->{
            endProgress(window);
            try{
                JSONObject result=new JSONObject(reply);
                if(result.has("error"))throw new IOException(result.getString("error"));
                JSONArray conflicts=result.getJSONArray("conflicts");
                if(conflicts.length()==0){mod.remove("lastInstall");mod.put("planStatus","Instalación revertida");save();refresh();}
                showSaveOperationResult("Reversión","Restaurados: "+result.getInt("restored")+
                    "\nEliminados: "+result.getInt("removed")+"\nConflictos conservados: "+conflicts);
            }catch(Exception e){showSaveOperationResult("Reversión no confirmada",reply);}
        });
    }

    private void performModPackRollback(JSONObject mod,String rootText,String backupText,JSONArray files){
        if(files==null||rootText.isEmpty()||backupText.isEmpty()){toast("El registro de instalación está incompleto.");return;}
        runBusy("Revirtiendo instalación",()->{
            try{
                List<ModPackInstaller.InstalledFile> installed=new ArrayList<>();
                for(int i=0;i<files.length();i++){
                    JSONObject file=files.optJSONObject(i);if(file==null)continue;
                    Object backup=file.opt("backupRelative");
                    String backupRelative=backup==null||backup==JSONObject.NULL?null:String.valueOf(backup);
                    installed.add(new ModPackInstaller.InstalledFile(
                        file.optString("targetRelative",""),backupRelative,
                        file.optString("sha256",""),file.optLong("size",0)));
                }
                ModPackInstaller.RollbackResult result=ModPackInstaller.rollback(
                    Paths.get(rootText),new File(backupText),installed);
                runOnUiThread(()->{
                    if(result.conflicts.isEmpty()){
                        mod.remove("lastInstall");
                        try{mod.put("planStatus","Instalación revertida · archivos originales restaurados");}catch(JSONException ignored){}
                    }else{
                        JSONObject record=mod.optJSONObject("lastInstall");
                        JSONArray remaining=new JSONArray();
                        Set<String> conflictNames=new HashSet<>();
                        for(String conflict:result.conflicts){
                            int suffix=conflict.indexOf(" (");
                            conflictNames.add(suffix<0?conflict:conflict.substring(0,suffix));
                        }
                        for(int i=0;i<files.length();i++){
                            JSONObject file=files.optJSONObject(i);
                            if(file!=null&&conflictNames.contains(file.optString("targetRelative","")))remaining.put(file);
                        }
                        if(record!=null)try{record.put("files",remaining);}catch(JSONException ignored){}
                    }
                    save();refresh();
                    StringBuilder report=new StringBuilder("Archivos restaurados: "+result.restored+
                        "\nArchivos nuevos eliminados: "+result.removed);
                    if(!result.conflicts.isEmpty()){
                        report.append("\n\nArchivos conservados porque cambiaron después de instalar:");
                        for(String conflict:result.conflicts)report.append("\n• ").append(conflict);
                    }
                    showSaveOperationResult("Reversión de instalación",report.toString());
                });
            }catch(Exception e){
                String detail=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                runOnUiThread(()->showSaveOperationResult("No se pudo revertir",detail));
            }
        });
    }

    private void save(){getPreferences(0).edit().putString("mods",mods.toString()).apply();}
    private String name(Uri u){
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }catch(Exception ignored){}
        return "Archivo comprimido";
    }
    private void confirmCleoTest(){
        if(!getSharedPreferences("cleo_test",MODE_PRIVATE).getString("token","").isEmpty()){toast("Retira la prueba CLEO anterior antes de instalar la nueva.");return;}
        new AlertDialog.Builder(this).setTitle("Prueba experimental CLEO ARM64")
            .setMessage("Cierra GTA SA y respalda tus partidas. Se instalará únicamente un plugin propio de prueba que comprueba el opcode CLEO 0DD5 (plataforma Android) y el despacho del motor nativo con un script sintético. No ejecuta tus scripts CSA/CSI. Puede provocar un cierre si el motor no responde como se espera. Puedes retirar el plugin sin reinstalar GTA.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Instalar prueba",(d,w)->{
                runBusy("Verificando GTA y plugin CLEO",()->{
                    try{
                        PackageInfo info=getPackageManager().getPackageInfo(GAME,0);
                        List<File> apks=new ArrayList<>();apks.add(new File(info.applicationInfo.sourceDir));
                        if(info.applicationInfo.splitSourceDirs!=null)for(String s:info.applicationInfo.splitSourceDirs)apks.add(new File(s));
                        String abi=CleoAbiProbe.inspectInstalled(apks,getCacheDir(),info.versionName);
                        if(!"2.11.311".equals(info.versionName)||!abi.contains("SHA256: "+CleoTestPlugin.HASH))
                            throw new IOException("libGame.so no coincide con la versión exacta analizada.");
                        ModPackInstaller.Prepared prepared=CleoTestPlugin.prepare(getAssets().open("cleo/libsamcleo_test.so"),getCacheDir());
                        runOnUiThread(()->{
                            if(isFinishing()||isDestroyed()){prepared.cleanup();return;}
                            new AlertDialog.Builder(this).setTitle("Plugin comprobado")
                                .setMessage("Biblioteca ARM64 con prototipo de menú CLEO preparada. Confirma que GTA está cerrado.")
                                .setNegativeButton("Cancelar",(x,y)->prepared.cleanup()).setOnCancelListener(x->prepared.cleanup())
                                .setPositiveButton("Transferir",(x,y)->installCleoTest(prepared)).show();
                        });
                    }catch(Exception e){runOnUiThread(()->showSaveOperationResult("CLEO no instalado",String.valueOf(e.getMessage())));}
                });
            }).show();
    }
    private void installCleoTest(ModPackInstaller.Prepared prepared){
        ProgressWindow window=beginProgress("Instalando prueba CLEO");
        if(window==null){prepared.cleanup();return;}
        getAccessController().execute((api,user)->{
            android.os.ParcelFileDescriptor[] pipe=android.os.ParcelFileDescriptor.createPipe();
            ModPackInstaller.StagedItem item=prepared.staged.get(0);
            java.util.concurrent.atomic.AtomicReference<Exception> error=new java.util.concurrent.atomic.AtomicReference<>();
            Thread sender=new Thread(()->{
                try(DataOutputStream out=new DataOutputStream(new android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]));
                    InputStream in=new FileInputStream(item.stagedFile)){
                    out.writeInt(1);out.writeLong(item.item.size);out.writeUTF(item.item.targetPath);out.writeLong(item.item.size);
                    byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }catch(Exception e){error.set(e);}
            },"samm-cleo-transfer");sender.start();
            String result;
            try{result=api.installGraphics(user,pipe[0],new IOperationProgress.Stub(){
                @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
            });}finally{try{pipe[0].close();}catch(IOException ignored){}sender.join();}
            if(error.get()!=null&&!result.contains("\"error\""))throw error.get();
            return result;
        },result->{
            endProgress(window);prepared.cleanup();
            try{
                JSONObject record=new JSONObject(result);
                if(record.has("error"))throw new IOException(record.getString("error"));
                getSharedPreferences("cleo_test",MODE_PRIVATE).edit().putString("token",record.getString("token")).apply();
                showSaveOperationResult("Prueba CLEO instalada","Abre GTA y entra en una partida (no guardes durante esta prueba). Busca el botón CLEO arriba, abre el menú y pulsa Ejecutar prueba CSI. Cierra el juego y lee el informe. Si se cierra inesperadamente, retira la prueba.");
            }catch(Exception e){showSaveOperationResult("CLEO no confirmado",result);}
        });
    }
    private void pickCleoPack(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent,PICK_CLEO_PACK);
    }
    private void auditCleoPack(Uri uri){
        if(!getSharedPreferences("cleo_pack_import",MODE_PRIVATE).getString("token","").isEmpty()){
            toast("Retira el paquete anterior antes de importar otro.");return;
        }
        runBusy("Analizando paquete CLEO",()->{
            try{
                final java.util.Map<String,byte[]> pack;
                try(InputStream in=getContentResolver().openInputStream(uri)){pack=CleoPack.readZip(in);}
                StringBuilder report=new StringBuilder("Archivos originales: ").append(pack.size()).append("\n");
                for(java.util.Map.Entry<String,byte[]> e:pack.entrySet())
                    report.append(e.getKey()).append(" · ").append(e.getValue().length).append(" bytes · ").append(CleoPack.status(e.getKey(),e.getValue())).append("\n");
                report.append("\nSe conservan todos los archivos. CSA y CSI pueden solicitar inicio manual mediante el motor SCM nativo, que valida todas las instrucciones alcanzables. No hay autoarranque del paquete todavía.");
                runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Paquete CLEO completo").setMessage(report.toString())
                    .setNeutralButton("Copiar",(d,w)->copyToClipboard("Paquete CLEO",report.toString()))
                    .setNegativeButton("Cancelar",null).setPositiveButton("Instalar todos",(d,w)->installCleoPack(pack)).show());
            }catch(Exception e){runOnUiThread(()->showSaveOperationResult("Paquete no importado",String.valueOf(e.getMessage())));}
        });
    }
    private void installCleoPack(java.util.Map<String,byte[]> pack){
        ProgressWindow window=beginProgress("Instalando paquete CLEO");
        if(window==null)return;
        getAccessController().execute((api,user)->{
            android.os.ParcelFileDescriptor[] pipe=android.os.ParcelFileDescriptor.createPipe();
            java.util.concurrent.atomic.AtomicReference<Exception> error=new java.util.concurrent.atomic.AtomicReference<>();
            Thread sender=new Thread(()->{
                try(DataOutputStream out=new DataOutputStream(new android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]))){
                    long total=0;for(byte[] b:pack.values())total+=b.length;
                    out.writeInt(pack.size());out.writeLong(total);
                    for(java.util.Map.Entry<String,byte[]> e:pack.entrySet()){
                        out.writeUTF(CleoPack.target(e.getKey()));out.writeLong(e.getValue().length);out.write(e.getValue());
                    }
                }catch(Exception e){error.set(e);}
            },"samm-cleo-pack");sender.start();
            String result;
            try{result=api.installGraphics(user,pipe[0],new IOperationProgress.Stub(){
                @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
            });}finally{try{pipe[0].close();}catch(IOException ignored){}sender.join();}
            if(error.get()!=null&&!result.contains("\"error\""))throw error.get();
            return result;
        },result->{
            endProgress(window);
            try{
                JSONObject record=new JSONObject(result);
                if(record.has("error"))throw new IOException(record.getString("error"));
                getSharedPreferences("cleo_pack_import",MODE_PRIVATE).edit().putString("token",record.getString("token")).apply();
                showSaveOperationResult("Paquete CLEO instalado",pack.size()+" archivos conservados. Abre GTA y pulsa CLEO → Paquete de mods. No se habilitan opcodes desconocidos.");
            }catch(Exception e){showSaveOperationResult("Paquete no confirmado",result);}
        });
    }
    private void pickCleoFile(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent,PICK_CLEO);
    }
    private void auditCleoFile(Uri uri){
        runBusy("Analizando archivo CLEO",()->{
            try{
                String filename=name(uri);
                String lower=filename.toLowerCase(Locale.ROOT);
                if(!lower.endsWith(".csa")&&!lower.endsWith(".csi")&&!lower.endsWith(".fxt"))throw new IOException("Selecciona CSA, CSI o FXT.");
                final byte[] bytes;
                try(InputStream in=getContentResolver().openInputStream(uri)){bytes=CleoFileAudit.read(in);}
                CleoFileAudit.Result result=lower.endsWith(".fxt")?new CleoFileAudit.Result(false,CleoFileAudit.inspectFxt(bytes)):CleoFileAudit.inspect(bytes,lower.endsWith(".csi"));
                boolean csi=lower.endsWith(".csi");
                boolean fxt=lower.endsWith(".fxt");
                String report=filename+"\n"+result.report+(csi?"\n\nCSI: "+(result.valid?"instalación manual disponible en el menú CLEO.":"no ejecutable con el perfil actual."):"");
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Compatibilidad CLEO").setMessage(report)
                        .setNeutralButton("Copiar",(d,w)->copyToClipboard("Compatibilidad CLEO",report))
                        .setNegativeButton("Cerrar",null);
                    if(result.valid&&(csi||lower.endsWith(".csa")))dialog.setPositiveButton(csi?"Instalar CSI":"Instalar CSA",(d,w)->confirmImportedCleo(bytes,csi?"CSI":"CSA"));
                    if(fxt)dialog.setPositiveButton("Preparar FXT",(d,w)->{
                        try{
                            byte[] normalized=CleoFileAudit.normalizeFxt(bytes);
                            new AlertDialog.Builder(this).setTitle("Importar entradas FXT reconocidas")
                                .setMessage("Se instalarán únicamente las entradas reconocidas del informe, normalizadas a UTF-8. Las líneas no reconocidas se omitirán. Solo consulta desde el menú CLEO; no se reemplazan textos de GTA.")
                                .setNegativeButton("Cancelar",null).setPositiveButton("Continuar",(x,y)->confirmImportedCleo(normalized,"FXT")).show();
                        }catch(Exception e){showSaveOperationResult("FXT no instalado",String.valueOf(e.getMessage()));}
                    });
                    dialog.show();
                });
            }catch(Exception e){runOnUiThread(()->showSaveOperationResult("CLEO no analizado",String.valueOf(e.getMessage())));}
        });
    }
    private void confirmImportedCleo(byte[] bytes,String type){
        String pref=type.equals("PACK")?"cleo_pack_import":type.equals("FXT")?"cleo_fxt_import":type.equals("CSI")?"cleo_csi_import":"cleo_import";
        boolean csi=type.equals("CSI"),fxt=type.equals("FXT");
        if(!getSharedPreferences(pref,MODE_PRIVATE).getString("token","").isEmpty()){toast("Retira el "+type+" importado antes de instalar otro.");return;}
        new AlertDialog.Builder(this).setTitle("Instalar "+type+" compatible")
            .setMessage("Cierra GTA SA e instala el plugin CLEO 1.1.0. "+(fxt?"El diccionario se consultará desde el menú.":csi?"El script se ejecutará solo al seleccionarlo en el menú.":"El script se iniciará automáticamente una vez por sesión.")+" Intérprete limitado. No guardes la partida durante pruebas.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Instalar",(d,w)->installImportedCleo(bytes,type)).show();
    }
    private void installImportedCleo(byte[] bytes,String type){
        String pref=type.equals("PACK")?"cleo_pack_import":type.equals("FXT")?"cleo_fxt_import":type.equals("CSI")?"cleo_csi_import":"cleo_import";
        boolean csi=type.equals("CSI"),fxt=type.equals("FXT");
        ProgressWindow window=beginProgress("Instalando "+type+" compatible");
        if(window==null)return;
        getAccessController().execute((api,user)->{
            android.os.ParcelFileDescriptor[] pipe=android.os.ParcelFileDescriptor.createPipe();
            java.util.concurrent.atomic.AtomicReference<Exception> error=new java.util.concurrent.atomic.AtomicReference<>();
            Thread sender=new Thread(()->{
                try(DataOutputStream out=new DataOutputStream(new android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]))){
                    out.writeInt(1);out.writeLong(bytes.length);out.writeUTF(fxt?CleoFileAudit.FXT_TARGET:csi?CleoFileAudit.CSI_TARGET:CleoFileAudit.TARGET);out.writeLong(bytes.length);out.write(bytes);
                }catch(Exception e){error.set(e);}
            },"samm-cleo-import");sender.start();
            String result;
            try{result=api.installGraphics(user,pipe[0],new IOperationProgress.Stub(){
                @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
            });}finally{try{pipe[0].close();}catch(IOException ignored){}sender.join();}
            if(error.get()!=null&&!result.contains("\"error\""))throw error.get();
            return result;
        },result->{
            endProgress(window);
            try{
                JSONObject record=new JSONObject(result);
                if(record.has("error"))throw new IOException(record.getString("error"));
                getSharedPreferences(pref,MODE_PRIVATE).edit().putString("token",record.getString("token")).apply();
                showSaveOperationResult(type+" instalado",fxt?"Abre GTA SA y pulsa CLEO → Consultar textos FXT.":csi?"Abre GTA SA, carga una partida y selecciona CSI importado en el menú CLEO.":"Abre GTA SA, carga una partida y consulta el informe CLEO. El archivo se iniciará una vez por sesión.");
            }catch(Exception e){showSaveOperationResult(type+" no confirmado",result);}
        });
    }
    private void removeImportedCleo(String type){
        String pref=type.equals("PACK")?"cleo_pack_import":type.equals("FXT")?"cleo_fxt_import":type.equals("CSI")?"cleo_csi_import":"cleo_import";
        boolean csi=type.equals("CSI"),fxt=type.equals("FXT");
        String token=getSharedPreferences(pref,MODE_PRIVATE).getString("token","");
        if(token.isEmpty()){toast("No hay registro local de "+type+" importado; no se borrará nada.");return;}
        new AlertDialog.Builder(this).setTitle("Retirar "+type+" importado").setMessage("Cierra GTA SA. Se revierte solamente el registro del "+type+" importado.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Retirar",(d,w)->{
                ProgressWindow window=beginProgress("Retirando "+type);
                if(window==null)return;
                getAccessController().execute((api,user)->api.rollbackGraphics(user,token,new IOperationProgress.Stub(){
                    @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
                }),result->{
                    endProgress(window);
                    try{
                        JSONObject record=new JSONObject(result);
                        if(!record.has("error")&&record.getJSONArray("conflicts").length()==0)
                            getSharedPreferences(pref,MODE_PRIVATE).edit().remove("token").apply();
                    }catch(Exception ignored){}
                    showSaveOperationResult("Retirar "+type,result);
                });
            }).show();
    }
    private void auditInstalledCleo(){
        ProgressWindow window=beginProgress("Analizando scripts sin iniciar GTA");
        if(window==null)return;
        getAccessController().execute((api,user)->api.auditCleoPack(user),message->{
            endProgress(window);
            new AlertDialog.Builder(this).setTitle("Diagnostico masivo CLEO").setMessage(message)
                .setNeutralButton("Copiar informe",(d,w)->copyToClipboard("Diagnostico masivo CLEO",message))
                .setPositiveButton("Cerrar",null).show();
        });
    }
    private void readCleoTest(){
        ProgressWindow window=beginProgress("Leyendo informe CLEO");
        if(window==null)return;
        getAccessController().execute((api,user)->api.loaderStatus(user),message->{
            endProgress(window);
            new AlertDialog.Builder(this).setTitle("Informe CLEO").setMessage(message)
                .setNeutralButton("Copiar",(d,w)->copyToClipboard("Informe CLEO",message)).setPositiveButton("Cerrar",null).show();
        });
    }
    private void removeCleoTest(){
        new AlertDialog.Builder(this).setTitle("Retirar prueba CLEO")
            .setMessage("Cierra completamente GTA SA. Shizuku buscará el registro real del plugin de prueba. Si no encuentra un registro inequívoco, conservará la biblioteca en cuarentena fuera de Mod Loader. No se tocarán otros mods ni partidas.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Retirar",(d,w)->{
                ProgressWindow window=beginProgress("Retirando prueba CLEO");
                if(window==null)return;
                getAccessController().execute((api,user)->api.rollbackGraphics(user,"cleo-test-recover",new IOperationProgress.Stub(){
                    @Override public void update(String phase,long done,long total){window.update(phase,done,total);}
                }),result->{
                    endProgress(window);
                    try{JSONObject r=new JSONObject(result);if(!r.has("error")&&r.getJSONArray("conflicts").length()==0)
                        getSharedPreferences("cleo_test",MODE_PRIVATE).edit().remove("token").apply();}catch(Exception ignored){}
                    showSaveOperationResult("Retirar prueba CLEO",result);
                });
            }).show();
    }
    private void probeCleoAbi(){
        runBusy("Diagnóstico CLEO ARM64",()->{
            String report;
            try{
                PackageInfo info=getPackageManager().getPackageInfo(GAME,0);
                if(info.applicationInfo==null||info.applicationInfo.sourceDir==null)throw new IOException("GTA SA no disponible.");
                List<File> apks=new ArrayList<>();
                apks.add(new File(info.applicationInfo.sourceDir));
                if(info.applicationInfo.splitSourceDirs!=null)for(String split:info.applicationInfo.splitSourceDirs)apks.add(new File(split));
                report=CleoAbiProbe.inspectInstalled(apks,getCacheDir(),info.versionName);
            }catch(Exception e){report="Diagnóstico CLEO no completado: "+e.getMessage();}
            final String message=report;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                new AlertDialog.Builder(this).setTitle("Diagnóstico CLEO ARM64").setMessage(message)
                    .setNeutralButton("Copiar informe",(d,w)->copyToClipboard("Diagnóstico CLEO ARM64",message))
                    .setPositiveButton("Cerrar",null).show();
            });
        });
    }
    private void pickLoader(){
        new AlertDialog.Builder(this).setTitle("Preparar copia local de GTA SA")
            .setMessage("Usa únicamente el ZIP ARM64 original de Mod Loader. Las bibliotecas se ejecutarán dentro del juego si instalas la copia. La copia tendrá una firma diferente; no se desinstalará ni reemplazará nada automáticamente. Exporta tus partidas antes de instalarla.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Seleccionar ZIP",(d,w)->{
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent,PICK_LOADER);
            }).show();
    }
    private void prepareLoaderExport(Uri source,Uri destination){
        runBusy("Preparando APK con Mod Loader",()->{
            String message;boolean success=false;
            try(InputStream input=getContentResolver().openInputStream(source);
                OutputStream output=getContentResolver().openOutputStream(destination,"w")){
                if(input==null||output==null)throw new IOException("No se pudo abrir el ZIP o su destino.");
                message=LoaderApkBuilder.build(this,input,output);success=true;
            }catch(Exception e){
                message="No se pudo preparar la copia: "+e.getClass().getSimpleName()+": "+e.getMessage()+
                    "\nEl GTA instalado no fue modificado. Si se creó un ZIP incompleto, elimínalo.";
                android.util.Log.e("SAMM","Loader export failed",e);
            }
            final boolean ok=success;final String report=message;
            runOnUiThread(()->showSaveOperationResult(ok?"Copia preparada y verificada":"Preparación no completada",report));
        });
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK_CLEO_PACK){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null)auditCleoPack(data.getData());
            return;
        }
        if(request==PICK_CLEO){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null)auditCleoFile(data.getData());
            return;
        }
        if(request==PICK_LOADER){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){
                pendingLoader=data.getData();
                try{getContentResolver().takePersistableUriPermission(pendingLoader,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
                Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE);
                intent.putExtra(Intent.EXTRA_TITLE,"GTA-SA-2.11-ModLoader-local.zip");
                startActivityForResult(intent,EXPORT_LOADER);
            }return;
        }
        if(request==EXPORT_LOADER){
            Uri source=pendingLoader;pendingLoader=null;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&source!=null)prepareLoaderExport(source,data.getData());
            return;
        }
        if(request==EXPORT_SAVE){
            File source=pendingSaveExport;pendingSaveExport=null;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&source!=null)exportSave(data.getData(),source);
            return;
        }
        if(request==IMPORT_SAVE){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null)beginSaveImport(data.getData());
            return;
        }
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        try{
            int grantFlags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if((grantFlags&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0)getContentResolver().takePersistableUriPermission(u,grantFlags);
        }catch(Exception ignored){}
        importButton.setEnabled(false);importButton.setText("Analizando ZIP / RAR...");
        runBusy("Analizando ZIP / RAR",()->{
            try{
                JSONObject m=inspect(u);m.put("sourceUri",u.toString());
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(mods.length()>=100)toast("Catálogo lleno (100 archivos).");
                    else{mods.put(m);save();refresh();toast("Mod analizado. No se han cambiado archivos.");}
                    importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP / RAR");
                });
            }catch(Exception ex){runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP / RAR");
                toast("No se pudo analizar: "+ex.getMessage());
            });}
        });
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
        Set<String> obbInventory=loadObbInventory();
        String inventoryWarning="";
        if(!rwAssets.isEmpty()){
            try{obbInventory=ensureObbInventory();}
            catch(IOException scanError){
                obbInventory=Collections.emptySet();
                inventoryWarning="\n\nNo se pudo validar automáticamente el inventario IMG: "+scanError.getMessage();
            }
        }
        String destinationIntro=obbInventory.isEmpty()?"Destinos orientativos, no verificados contra el juego.":"Destinos comparados contra el inventario IMG del juego.";
        String modelAnalysis=ModPackageAnalyzer.analyze(rwAssets,obbInventory)+inventoryWarning;
        m.put("preview",flags+"\n"+structureReport+infoSection+destinationIntro+"\n\n"+preview+"\n"+modelAnalysis);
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
                Set<String> obbInventory=loadObbInventory();
        String inventoryWarning="";
        if(!rwAssets.isEmpty()){
            try{obbInventory=ensureObbInventory();}
            catch(IOException scanError){
                obbInventory=Collections.emptySet();
                inventoryWarning="\n\nNo se pudo validar automáticamente el inventario IMG: "+scanError.getMessage();
            }
        }
        String destinationIntro=obbInventory.isEmpty()?"Destinos orientativos, no verificados contra el juego.":"Destinos comparados contra el inventario IMG del juego.";
        String modelAnalysis=ModPackageAnalyzer.analyze(rwAssets,obbInventory)+inventoryWarning;
                m.put("preview",flags+"\n"+structureReport+"RAR leído sin extraer archivos al almacenamiento.\nSe procesaron los datos de forma controlada para identificar cabeceras; no se modificó GTA SA.\n\n"+destinationIntro+"\n\n"+infoSection+preview+"\n"+modelAnalysis);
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
