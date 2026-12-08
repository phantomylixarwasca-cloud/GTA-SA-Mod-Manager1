package samm.menu;

import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.text.TextUtils;
import android.view.ViewGroup;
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
    private static native boolean selectPack(String filename);
    private static native void inputEvent(int id,int zone,int action);
    private static android.view.Window.Callback observedCallback;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static Activity attached;
    private static Button button;
    private static FrameLayout root;
    private static LinearLayout panel;
    private static TextView status;
    private static int statusGeneration;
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
            root=(FrameLayout)decor;
            attached=a;
            button=new Button(a);
            button.setText("CLEO");button.setAllCaps(false);button.setTextSize(12);
            button.setTextColor(Color.WHITE);
            GradientDrawable bg=new GradientDrawable();
            bg.setColor(0xdd20342b);bg.setCornerRadius(dp(a,9));bg.setStroke(dp(a,1),0xffa6e47a);
            button.setBackground(bg);
            button.setElevation(dp(a,12));button.setPadding(dp(a,8),0,dp(a,8),0);
            button.setContentDescription("Abrir menu CLEO");
            button.setFocusable(false);
            button.setFocusableInTouchMode(false);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(a,76),dp(a,40),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            lp.topMargin=dp(a,24);
            button.setOnClickListener(v->{if(panel!=null)closePanel();else open();});
            root.addView(button,lp);button.bringToFront();
            event(1);
        }catch(Throwable e){android.util.Log.w("SAMM-CLEO","Menu activity unavailable",e);event(2);}
    }
    private static GradientDrawable background(Activity a,int fill,int stroke,int radius){
        GradientDrawable b=new GradientDrawable();
        b.setColor(fill);b.setCornerRadius(dp(a,radius));
        b.setStroke(dp(a,1),stroke);return b;
    }
    private static TextView text(Activity a,String value,int size,int color){
        TextView t=new TextView(a);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setFocusable(false);t.setFocusableInTouchMode(false);return t;
    }
    private static void closePanel(){
        if(panel!=null&&root!=null)root.removeView(panel);
        panel=null;
        if(button!=null)button.setText("CLEO");
    }
    // The panel lives inside the existing game window, not a Dialog, PopupWindow
    // or another Activity. It never requests keyboard or window focus.
    private static LinearLayout page(String title){
        Activity a=attached;
        closePanel();
        if(a==null||a.isFinishing()||a.isDestroyed()||root==null)return null;
        panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(a,12),dp(a,10),dp(a,12),dp(a,10));
        panel.setBackground(background(a,0xf51c2521,0xff8dbb74,12));
        panel.setElevation(dp(a,18));panel.setClickable(true);
        panel.setFocusable(false);panel.setFocusableInTouchMode(false);
        panel.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        LinearLayout head=new LinearLayout(a);head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=text(a,title,16,0xffe7f3e0);
        label.setTypeface(null,android.graphics.Typeface.BOLD);
        head.addView(label,new LinearLayout.LayoutParams(0,dp(a,38),1));
        TextView close=text(a,"CERRAR",12,0xffa6e47a);close.setGravity(Gravity.CENTER);
        close.setPadding(dp(a,10),0,dp(a,10),0);close.setOnClickListener(v->closePanel());
        close.setFocusable(false);head.addView(close,new LinearLayout.LayoutParams(-2,dp(a,38)));
        panel.addView(head,new LinearLayout.LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(a);
        scroll.setFillViewport(false);scroll.setFocusable(false);scroll.setFocusableInTouchMode(false);
        LinearLayout rows=new LinearLayout(a);rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        int width=root.getWidth(),height=root.getHeight();
        if(width<=0||height<=0){width=a.getResources().getDisplayMetrics().widthPixels;height=a.getResources().getDisplayMetrics().heightPixels;}
        int w=Math.min(dp(a,440),Math.max(dp(a,180),width-dp(a,32)));
        int h=Math.min(dp(a,350),Math.max(dp(a,110),height-dp(a,90)));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w,h,Gravity.CENTER);
        root.addView(panel,lp);panel.bringToFront();
        return rows;
    }
    private static void row(LinearLayout rows,String title,Runnable action){
        Activity a=attached;
        TextView v=text(a,title,14,Color.WHITE);v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(a,12),dp(a,8),dp(a,12),dp(a,8));
        v.setMinHeight(dp(a,42));
        v.setBackground(background(a,0xff2b3830,0xff45554a,7));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(a,5);rows.addView(v,lp);
        v.setOnClickListener(x->action.run());v.setFocusable(false);
    }
    private static void runAction(int code){
        closePanel();event(code);
    }
    public static void showResult(String message){
        MAIN.post(()->{
            Activity a=attached;
            if(a==null||a.isFinishing()||a.isDestroyed()||root==null||button==null)return;
            button.setText(message.startsWith("PASS")?"CLEO OK":"CLEO");
            if(status!=null)root.removeView(status);
            status=text(a,message,13,Color.WHITE);
            status.setGravity(Gravity.CENTER);status.setPadding(dp(a,12),dp(a,8),dp(a,12),dp(a,8));
            status.setMaxLines(2);status.setEllipsize(TextUtils.TruncateAt.END);
            status.setBackground(background(a,0xee1b2520,0xff8dbb74,10));
            status.setElevation(dp(a,16));status.setClickable(false);
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin=dp(a,24);lp.leftMargin=dp(a,16);lp.rightMargin=dp(a,16);
            root.addView(status,lp);
            final int generation=++statusGeneration;
            MAIN.postDelayed(()->{
                if(generation!=statusGeneration)return;
                if(status!=null&&root!=null){root.removeView(status);status=null;}
                if(button!=null)button.setText("CLEO");
            },3500);
        });
    }
    private static void showFxt(){showFxt(new File(directory,"samm-import.fxt"),false);}
    private static void showFxt(File f,boolean pack){
        Activity a=attached;
        if(a==null||a.isFinishing()||a.isDestroyed())return;
        try{
            if(!f.isFile()||f.length()>(pack?com.samodmanager.app.CleoPack.MAX_FILE:65536))throw new java.io.IOException("FXT ausente o supera 64 KiB");
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            try(java.io.InputStream in=new java.io.FileInputStream(f)){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){
                    if(out.size()+n>(pack?com.samodmanager.app.CleoPack.MAX_FILE:65536))throw new java.io.IOException("FXT supera 64 KiB");
                    out.write(buffer,0,n);
                }
            }
            byte[] raw=out.toByteArray();
            String data=new String(pack?com.samodmanager.app.CleoPack.normalizedFxt(raw):raw,java.nio.charset.StandardCharsets.UTF_8);
            ArrayList<String> keys=new ArrayList<>(),values=new ArrayList<>();
            for(String line:data.split("\\n")){
                int i=line.indexOf(' ');
                if(i<=0||i>=line.length()-1||!line.substring(0,i).matches("[A-Z0-9_]{1,7}"))continue;
                keys.add(line.substring(0,i));values.add(line.substring(i+1));
                if(keys.size()>=1024)break;
            }
            if(keys.isEmpty())throw new java.io.IOException("Sin entradas reconocidas");
            LinearLayout rows=page("FXT · "+keys.size()+" textos");
            if(rows==null)return;
            row(rows,"Volver al menu",()->{if(pack)showPack();else open();});
            for(int i=0;i<keys.size();i++){
                final String key=keys.get(i),value=values.get(i);
                row(rows,key,()->{
                    LinearLayout detail=page(key);
                    if(detail==null)return;
                    row(detail,"Volver a FXT",()->showFxt(f,pack));
                    TextView v=text(a,value,15,Color.WHITE);
                    v.setPadding(dp(a,8),dp(a,12),dp(a,8),dp(a,12));
                    detail.addView(v,new LinearLayout.LayoutParams(-1,-2));
                });
            }
            android.util.Log.i("SAMM-CLEO","FXT dictionary opened: "+keys.size()+" entries");
        }catch(Exception e){closePanel();showResult("FXT no disponible: "+String.valueOf(e.getMessage()));}
    }
    private static void showPack(){
        LinearLayout rows=page("Paquete de mods CLEO");
        if(rows==null)return;
        row(rows,"Volver",()->open());
        File[] files=new File(directory).listFiles();
        ArrayList<File> found=new ArrayList<>();
        if(files!=null)for(File f:files){
            String n=f.getName();
            if(n.startsWith("pack-")&&n.endsWith(".samm")&&com.samodmanager.app.CleoPack.nameOk(n.substring(5,n.length()-5))&&f.isFile()){
                found.add(f);if(found.size()>=64)break;
            }
        }
        Collections.sort(found,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
        for(File f:found){
            String stored=f.getName(),name=stored.substring(5,stored.length()-5);
            String state;
            try(java.io.InputStream in=new java.io.FileInputStream(f)){
                byte[] bytes=com.samodmanager.app.CleoPack.bounded(in,com.samodmanager.app.CleoPack.MAX_FILE);
                state=com.samodmanager.app.CleoPack.status(name,bytes);
            }catch(Exception e){state="Error de lectura";}
            row(rows,name+" · "+state,()->packDetail(f,name));
        }
        if(found.isEmpty())row(rows,"Importa un ZIP desde SAMM",()->closePanel());
    }
    private static boolean enableTouchObservation(){
        try{
            android.view.Window w=attached.getWindow();
            if(observedCallback!=null&&w.getCallback()==observedCallback)return true;
            final android.view.Window.Callback original=w.getCallback();
            if(original==null)return false;
            observedCallback=(android.view.Window.Callback)java.lang.reflect.Proxy.newProxyInstance(
                CleoMenu.class.getClassLoader(),new Class<?>[]{android.view.Window.Callback.class},(proxy,method,args)->{
                    try{
                        if(method.getName().equals("dispatchTouchEvent")&&args!=null&&args.length==1&&args[0] instanceof android.view.MotionEvent){
                            android.view.MotionEvent m=(android.view.MotionEvent)args[0];int action=m.getActionMasked(),i=m.getActionIndex();
                            if(action==android.view.MotionEvent.ACTION_CANCEL||panel!=null)inputEvent(0,0,3);
                            else if(action==android.view.MotionEvent.ACTION_DOWN||action==android.view.MotionEvent.ACTION_POINTER_DOWN){
                                int width=root.getWidth(),height=root.getHeight();
                                if(width>0&&height>0){
                                    int x=Math.max(0,Math.min(2,(int)(m.getX(i)*3/width)));
                                    int y=Math.max(0,Math.min(2,(int)(m.getY(i)*3/height)));
                                    inputEvent(m.getPointerId(i),1+x*3+y,1);
                                }
                            }else if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_POINTER_UP)inputEvent(m.getPointerId(i),0,2);
                        }else if(method.getName().equals("dispatchKeyEvent")&&args!=null&&args.length==1&&args[0] instanceof android.view.KeyEvent){
                            android.view.KeyEvent k=(android.view.KeyEvent)args[0];
                            if(k.getKeyCode()==android.view.KeyEvent.KEYCODE_MENU)inputEvent(-1,0,k.getAction()==android.view.KeyEvent.ACTION_DOWN?1:2);
                        }else if(method.getName().equals("onWindowFocusChanged")&&args!=null&&Boolean.FALSE.equals(args[0]))inputEvent(0,0,3);
                    }catch(Throwable ignored){}
                    try{return method.invoke(original,args);}catch(java.lang.reflect.InvocationTargetException ex){throw ex.getCause();}
                });
            w.setCallback(observedCallback);inputEvent(0,1,4);return true;
        }catch(Throwable e){inputEvent(0,0,4);return false;}
    }
    private static void packDetail(File f,String name){
        if(name.toLowerCase(Locale.ROOT).endsWith(".fxt")){showFxt(f,true);return;}
        LinearLayout rows=page(name);
        if(rows==null)return;
        row(rows,"Volver al paquete",()->showPack());
        try(java.io.InputStream in=new java.io.FileInputStream(f)){
            byte[] bytes=com.samodmanager.app.CleoPack.bounded(in,com.samodmanager.app.CleoPack.MAX_FILE);
            row(rows,"Iniciar / detener con motor SCM nativo",()->{closePanel();if(!enableTouchObservation()){showResult("Entrada tactil no disponible");return;}if(!selectPack(f.getName()))showResult("SCM no seleccionado");});
            row(rows,"El motor valida todas las instrucciones alcanzables antes de iniciar.",()->{});
            String report="Diagnostico del interprete anterior (no determina compatibilidad SCM nativa):\n"+com.samodmanager.app.CleoPack.report(name,bytes);
            TextView t=text(attached,report,12,Color.WHITE);
            rows.addView(t,new LinearLayout.LayoutParams(-1,-2));
        }catch(Exception e){row(rows,"Error de lectura",()->closePanel());}
    }
    private static void open(){
        if(attached==null||attached.isFinishing()||attached.isDestroyed())return;
        LinearLayout rows=page("CLEO MENU · 1.2.4");
        if(rows==null)return;
        event(4);
        row(rows,"Paquete de mods",()->showPack());
        row(rows,"Clima soleado",()->runAction(8));
        row(rows,"Lluvia",()->runAction(9));
        row(rows,"Restaurar clima automatico",()->runAction(10));
        row(rows,"Hora: mediodia",()->runAction(11));
        row(rows,"Hora: medianoche",()->runAction(12));
        if(new File(directory,"samm-import.csi").isFile())row(rows,"Ejecutar CSI importado",()->runAction(6));
        if(new File(directory,"samm-import.fxt").isFile())row(rows,"Consultar textos FXT",()->showFxt());
        row(rows,"Prueba CSI (NOP)",()->runAction(5));
        row(rows,"Prueba nativa: interior actual",()->runAction(7));
        File[] files=new File(directory).listFiles();
        if(files!=null){
            ArrayList<String> found=new ArrayList<>();
            for(File f:files){
                String n=f.getName();
                if(n.equals("samm-probe.csi")||n.equals("samm-import.csi")||!n.toLowerCase(Locale.ROOT).endsWith(".csi")||!f.isFile())continue;
                found.add(n);if(found.size()>=32)break;
            }
            Collections.sort(found);
            for(String n:found)row(rows,n+" · solo listado",()->{closePanel();showResult("CSI no validado para ejecucion");});
        }
    }
}
