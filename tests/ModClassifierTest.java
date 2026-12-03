package com.samodmanager.app;
public class ModClassifierTest {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static byte[] rw(int t){byte[] a=new byte[12];a[0]=(byte)t;return a;}
    public static void main(String[] args){
        check(ModClassifier.classify("pack/cars/gta3.img/infernus.dff",rw(16)).destination.equals("gta3.img / infernus.dff"),"explicit IMG");
        check(ModClassifier.classify("cars/infernus.dff",rw(16)).confidence.equals("REVISAR"),"unknown IMG");
        check(ModClassifier.classify("x/anim/ped.ifp","ANP3".getBytes()).destination.equals("anim/ped.ifp"),"ped animation");
        check(ModClassifier.classify("x/gta3.img/bomber.ifp","ANPK".getBytes()).destination.equals("gta3.img / bomber.ifp"),"IMG animation");
        check(ModClassifier.classify("texdb/gta3/gta3.dxt.dat",new byte[0]).category.equals("Caché texdb"),"mobile cache");
        check(ModClassifier.classify("data/handling.cfg",new byte[0]).destination.equals("data/handling.cfg"),"known config");
        check(ModClassifier.classify("x/../evil.dff",rw(16)).confidence.equals("BLOQUEADO"),"zip traversal");
        check(ModClassifier.classify("x\\..\\evil.dff",rw(16)).confidence.equals("BLOQUEADO"),"backslash traversal");
        check(ModClassifier.classify("fake.dff",new byte[0]).confidence.equals("REVISAR"),"bad header");
        check(ModClassifier.classify("x/mod.so",new byte[0]).confidence.equals("REVISAR"),"native plugin");
        check(ModClassifier.classify("pack/textures/road.png",new byte[0]).confidence.equals("REVISAR"),"ambiguous texture");
        System.out.println("11 classifier cases passed");
    }
}
