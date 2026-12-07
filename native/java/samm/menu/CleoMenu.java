package samm.menu;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import java.lang.reflect.Field;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

/** In-process menu for the diagnostic and one validated imported CSI slot. */
public final class CleoMenu {
    private static native void event(int code);
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static Activity attached;
    private static Button button;
    private static AlertDialog dialog;
    private static String directory;
    private static boolean requested;
    public static void install(String path){
        MAIN.post(()->{
            if(requested)return;
            requested=true;directory=path;attach(0);
        });
    }
    // Read the resumed Activity on its own UI thread. If the OS disallows
    // this lookup, stop rather than bypass hidden API restrictions.
    private static Activity current() throws Exception{
        Class<?> at=Class.forName("android.app.ActivityThread");
        Object thread=at.getMethod("currentActivityThread").invoke(null);
        Field activities=at.getDeclaredField("mActivities");
        activities.setAccessible(true);
        Object records=activities.get(thread);
        if(!(records instanceof Map))return null;
        for(Object record:((Map<?,?>)records).values()){
            Class<?> c=record.getClass();
            Field paused=c.getDeclaredField("paused");paused.setAccessible(true);
            if(paused.getBoolean(record))continue;
            Field activity=c.getDeclaredField("activity");activity.setAccessible(true);
            Object v=activity.get(record);
            if(v instanceof Activity&&!((Activity)v).isFinishing()&&!((Activity)v).isDestroyed())return (Activity)v;
        }
        return null;
    }
    private static int dp(Activity a,int d){return Math.round(d*a.getResources().getDisplayMetrics().density);}
    private static void attach(int tries){
        try{
            Activity a=current();
            if(a==null){if(tries<8)MAIN.postDelayed(()->attach(tries+1),500);else event(2);return;}
            View decor=a.getWindow().getDecorView();
            if(!(decor instanceof FrameLayout)){event(3);return;}
            FrameLayout root=(FrameLayout)decor;
            attached=a;
            button=new Button(a);
            button.setText("CLEO");button.setAllCaps(false);button.setTextSize(12);
            button.setTextColor(Color.WHITE);
            GradientDrawable bg=new GradientDrawable();
            bg.setColor(0xdd20342b);bg.setCornerRadius(dp(a,9));bg.setStroke(dp(a,1),0xffa6e47a);
            button.setBackground(bg);
            button.setElevation(dp(a,12));button.setPadding(dp(a,8),0,dp(a,8),0);
            button.setContentDescription("Abrir menu CLEO");
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(a,76),dp(a,40),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            lp.topMargin=dp(a,24);
            button.setOnClickListener(v->open());
            root.addView(button,lp);button.bringToFront();
            event(1);
        }catch(Throwable e){android.util.Log.w("SAMM-CLEO","Menu activity unavailable",e);event(2);}
    }
    public static void showResult(String message){
        MAIN.post(()->{
            Activity a=attached;
            if(a!=null&&!a.isFinishing()&&!a.isDestroyed()){
                button.setText(message.startsWith("PASS")?"CLEO OK":"CLEO");
                android.widget.Toast.makeText(a,message,android.widget.Toast.LENGTH_LONG).show();
                MAIN.postDelayed(()->{if(button!=null)button.setText("CLEO");},4000);
            }
        });
    }
    private static void open(){
        Activity a=attached;
        if(a==null||a.isFinishing()||a.isDestroyed())return;
        if(dialog!=null&&dialog.isShowing())return;
        event(4);
        ArrayList<String> names=new ArrayList<>();
        names.add("Ejecutar prueba CSI (NOP)");
        final boolean imported=new File(directory,"samm-import.csi").isFile();
        if(imported)names.add("Ejecutar CSI importado");
        File[] files=new File(directory).listFiles();
        if(files!=null){
            ArrayList<String> found=new ArrayList<>();
            for(File f:files){
                String n=f.getName();
                if(n.equals("samm-probe.csi")||n.equals("samm-import.csi")||!n.toLowerCase(Locale.ROOT).endsWith(".csi")||!f.isFile())continue;
                found.add(n+" · solo listado");
                if(found.size()>=32)break;
            }
            Collections.sort(found);names.addAll(found);
        }
        dialog=new AlertDialog.Builder(a)
            .setTitle("CLEO MENU · SAMM 1.0.2")
            .setItems(names.toArray(new String[0]),(d,which)->{
                if(which==0){event(5);}
                else if(imported&&which==1){event(6);}
                else new AlertDialog.Builder(a).setTitle("CSI detectado")
                    .setMessage("La ejecución de scripts externos desde el menú todavía no está habilitada.")
                    .setPositiveButton("Cerrar",null).show();
            })
            .setNegativeButton("Cerrar",null).create();
        dialog.show();
    }
}
