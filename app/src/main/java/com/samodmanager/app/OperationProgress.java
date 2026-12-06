package com.samodmanager.app;

/** Thread-local phase updates. No invented percentage for tasks with unknown totals. */
final class OperationProgress {
    interface Listener { void update(String phase,long done,long total); }
    private static final ThreadLocal<Listener> CURRENT=new ThreadLocal<>();
    static void attach(Listener listener){CURRENT.set(listener);}
    static void clear(){CURRENT.remove();}
    static void report(String phase,long done,long total){
        Listener listener=CURRENT.get();
        if(listener!=null)listener.update(phase,done,total);
    }
    private OperationProgress(){}
}
