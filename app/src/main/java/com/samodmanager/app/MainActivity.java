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
import org.json.*;

public class MainActivity extends Activity {
    private static final String GAME = "com.rockstargames.gtasa";
    private static final int PICK = 100;
    private static final int BG = 0xff101418, PANEL = 0xff20282e, ACCENT = 0xffa6e47a, MUTED = 0xffb1bfc7;
    private LinearLayout root, catalog;
    private TextView status;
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
        add(root,text("SA / MOD TOOLS     •     0.2.0",13,ACCENT));
        add(root,title("SA Mod Manager",32));
        add(root,text("Organiza tus mods de San Andreas.",16,MUTED));
        LinearLayout game=panel(); add(game,title("GTA San Andreas clásico",20));
        status=text("",15,MUTED); add(game,status);
        add(game,button("Abrir GTA San Andreas",()->{
            Intent i=getPackageManager().getLaunchIntentForPackage(GAME);
            if(i!=null) startActivity(i); else toast("Juego clásico no detectado.");
        })); add(root,game);
        importButton=button("＋  Importar mod ZIP",()->{
            Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i,PICK);
        }); add(root,importButton);
        add(root,text("Vista previa segura: no modifica archivos del juego.",14,MUTED));
        add(root,title("Mis mods",23));
        catalog=new LinearLayout(this); catalog.setOrientation(1); add(root,catalog);
        refresh(); 
    }
    @Override protected void onResume(){super.onResume(); if(status!=null) refreshGame();}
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
            LinearLayout c=panel(); add(c,title(m.optString("name"),18));
            add(c,text(m.optString("summary"),14,MUTED));
            add(c,text(m.optString("planStatus","Solo analizado · Sin instalar"),13,ACCENT));
            Button info=button("Ver plan de instalación",()->new AlertDialog.Builder(this).setTitle(m.optString("name"))
                .setMessage(m.optString("preview")).setPositiveButton("Cerrar",null).show()); add(c,info);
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
        return "Archivo ZIP";
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        importButton.setEnabled(false); importButton.setText("Analizando...");
        new Thread(()->{
            try {
                JSONObject m=inspect(u);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    if(mods.length()>=100){toast("Catálogo lleno (100 archivos).");}
                    else{mods.put(m);save();refresh();toast("Mod analizado. No se han cambiado archivos.");}
                    importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP");
                });
            } catch(Exception ex){runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                importButton.setEnabled(true);importButton.setText("＋  Importar mod ZIP");
                toast("No se pudo analizar: "+ex.getMessage());
            });}
        }).start();
    }
    private JSONObject inspect(Uri u)throws Exception {
        Map<String,Integer> count=new LinkedHashMap<>();
        Map<String,Integer> destinations=new HashMap<>();
        Set<String> paths=new HashSet<>();
        int entries=0, files=0, review=0, blocked=0, probable=0, conflicts=0;
        long bytes=0; StringBuilder preview=new StringBuilder();
        try(InputStream raw=getContentResolver().openInputStream(u)){
            if(raw==null)throw new IOException("archivo no accesible");
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
                ZipEntry e; byte[] buffer=new byte[32768];
                while((e=zip.getNextEntry())!=null){
                    if(++entries>10000)throw new IOException("demasiados archivos");
                    String n=ModClassifier.normalize(e.getName());
                    ByteArrayOutputStream prefix=new ByteArrayOutputStream(16);
                    int k;
                    while((k=zip.read(buffer))!=-1){
                        bytes+=k;if(bytes>536870912L)throw new IOException("ZIP supera el límite de análisis de 512 MiB");
                        int need=16-prefix.size();if(need>0)prefix.write(buffer,0,Math.min(need,k));
                    }
                    zip.closeEntry();
                    if(e.isDirectory()){if(ModClassifier.unsafe(n))blocked++;continue;}
                    files++;
                    ModClassifier.Result c=ModClassifier.classify(n,prefix.toByteArray());
                    count.put(c.category,count.getOrDefault(c.category,0)+1);
                    if(c.confidence.equals("REVISAR"))review++;
                    if(c.confidence.equals("BLOQUEADO"))blocked++;
                    if(c.confidence.equals("PROBABLE")){
                        probable++;
                        int seen=destinations.getOrDefault(c.destination,0);
                        if(seen>0)conflicts++;
                        destinations.put(c.destination,seen+1);
                    }
                    if(!paths.add(n.toLowerCase(Locale.ROOT)))conflicts++;
                    if(files<=150){
                        preview.append(n.length()>200?n.substring(0,200)+"…":n)
                            .append("\n  ").append(c.category).append(" · ").append(c.confidence)
                            .append("\n  → ").append(c.destination).append("\n  ").append(c.reason).append("\n\n");
                    }
                }
            }
        }
        if(files==0)throw new IOException("ZIP vacío o formato no compatible");
        StringBuilder summary=new StringBuilder(files+" archivos");
        for(Map.Entry<String,Integer> x:count.entrySet())summary.append("\n").append(x.getKey()).append(": ").append(x.getValue());
        String flags=probable+" probables · "+review+" por revisar · "+blocked+" bloqueados";
        if(conflicts>0)flags+=" · "+conflicts+" posibles conflictos";
        if(files>150)preview.append("… Vista limitada a 150 archivos; los conteos incluyen todos.");
        JSONObject m=new JSONObject();
        m.put("name",name(u));m.put("summary",summary.toString());
        m.put("planStatus",flags+" · Sin instalar");
        m.put("preview",flags+"\nDestinos orientativos, no verificados contra el juego.\n\n"+preview);
        return m;
    }
}
