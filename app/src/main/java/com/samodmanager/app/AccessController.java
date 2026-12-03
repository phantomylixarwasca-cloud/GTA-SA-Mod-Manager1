package com.samodmanager.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.*;
import android.os.Process;
import rikka.shizuku.Shizuku;

final class AccessController {
    interface Result {void show(String s);}
    private final Activity activity;
    private final Result output;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Shizuku.UserServiceArgs args;
    private boolean closed=false,bound=false,busy=false,write=false,scanObb=false;
    private int generation=0;
    private final Shizuku.OnRequestPermissionResultListener permission=(code,grant)->{
        if(code!=310||closed||!busy)return;
        if(grant==PackageManager.PERMISSION_GRANTED)bind();
        else finish("Permiso Shizuku denegado.");
    };
    private final Shizuku.OnBinderDeadListener dead=()->{
        if(busy&&!closed)finish("Shizuku se desconectó. Reinicia su servicio.");
    };
    private final ServiceConnection conn=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            if(closed||!busy)return;
            final int token=generation;
            final boolean doWrite=write;
            final boolean doScanObb=scanObb;
            final int user=Process.myUid()/100000;
            final IGameAccess api=IGameAccess.Stub.asInterface(binder);
            new Thread(()->{
                String result;
                try{result=doScanObb?api.scanObb(user):api.diagnose(user,doWrite);}
                catch(Exception e){result="Diagnóstico Shizuku fallido: "+e;}
                final String msg=result;
                handler.post(()->{if(!closed&&busy&&token==generation)finish(msg);});
            },"sa-storage-probe").start();
        }
        @Override public void onServiceDisconnected(ComponentName n){if(busy&&!closed)finish("Servicio de archivos desconectado.");}
    };
    AccessController(Activity a,Result o){
        activity=a;output=o;
        args=new Shizuku.UserServiceArgs(new ComponentName(a,GameAccessService.class))
            .daemon(false).processNameSuffix("game_access").tag("sa_game_access").version(5);
        Shizuku.addRequestPermissionResultListener(permission);
        Shizuku.addBinderDeadListener(dead);
    }
    String status(){
        try{
            if(!Shizuku.pingBinder())return "Shizuku: no conectado";
            if(Shizuku.isPreV11())return "Shizuku: versión antigua";
            if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED)return "Shizuku: conectado, falta autorización";
            return "Shizuku: autorizado · UID "+Shizuku.getUid();
        }catch(Exception e){return "Shizuku: "+e.getClass().getSimpleName();}
    }
    void scanObb(){ startInternal(false,true); }
    void start(boolean doWrite){ startInternal(doWrite,false); }
    private void startInternal(boolean doWrite,boolean doScanObb){
        if(closed)return;
        if(busy){output.show("Ya hay un diagnóstico en curso.");return;}
        busy=true;write=doWrite;scanObb=doScanObb;generation++;
        try{
            if(!Shizuku.pingBinder()){finish("Inicia Shizuku y vuelve a intentarlo. Android "+Build.VERSION.RELEASE);return;}
            if(Shizuku.isPreV11()){finish("Actualiza Shizuku.");return;}
            if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED){bind();return;}
            if(Shizuku.shouldShowRequestPermissionRationale()){finish("Autoriza SA Mod Manager en Shizuku y vuelve a intentar.");return;}
            Shizuku.requestPermission(310);
        }catch(Exception e){finish("No se pudo solicitar acceso: "+e);}
    }
    private void bind(){
        try{
            bound=true;
            Shizuku.bindUserService(args,conn);
            final int token=generation;
            handler.postDelayed(()->{if(!closed&&busy&&generation==token)finish("Diagnóstico sin respuesta. Revisa Shizuku.");},45000);
        }catch(Exception e){finish("No se pudo iniciar el servicio: "+e);}
    }
    private void unbind(){
        if(bound){
            bound=false;
            try{Shizuku.unbindUserService(args,conn,false);}catch(Exception ignored){}
        }
    }
    private void finish(String msg){
        busy=false;generation++;unbind();if(!closed)output.show(msg);
    }
    void close(){
        closed=true;busy=false;generation++;unbind();
        Shizuku.removeRequestPermissionResultListener(permission);
        Shizuku.removeBinderDeadListener(dead);
        handler.removeCallbacksAndMessages(null);
    }
}
