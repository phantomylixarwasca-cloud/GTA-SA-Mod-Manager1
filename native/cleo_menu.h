#pragma once
#include <jni.h>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <string>
#include <mutex>

#ifndef SAMM_MENU_DEX
#error SAMM_MENU_DEX not set
#endif
asm(".section .rodata\n.balign 8\n.global samm_menu_dex\nsamm_menu_dex:\n.incbin \"" SAMM_MENU_DEX "\"\n.global samm_menu_dex_end\nsamm_menu_dex_end:\n.previous");
extern "C" const char samm_menu_dex[],samm_menu_dex_end[];

namespace samm_menu {
using EnvGetter=JNIEnv*(*)();
inline EnvGetter get_env=nullptr;
inline std::atomic<unsigned> events{0};
inline std::mutex selection_lock;
inline std::string selection;
inline jboolean JNICALL selectPack(JNIEnv* env,jclass,jstring name){
    if(!name)return JNI_FALSE;
    const char* chars=env->GetStringUTFChars(name,nullptr);
    if(!chars)return JNI_FALSE;
    std::string s(chars);env->ReleaseStringUTFChars(name,chars);
    if(s.size()<14||s.size()>110||s.compare(0,5,"pack-")||(s.substr(s.size()-9)!=".csi.samm"&&s.substr(s.size()-9)!=".csa.samm")||s.find("..")!=std::string::npos)return JNI_FALSE;
    for(unsigned char ch:s)if(!((ch>='a'&&ch<='z')||(ch>='A'&&ch<='Z')||(ch>='0'&&ch<='9')||ch==' '||ch=='_'||ch=='+'||ch=='-'||ch=='.'))return JNI_FALSE;
    std::lock_guard<std::mutex> guard(selection_lock);
    if(!selection.empty())return JNI_FALSE;
    selection=s;return JNI_TRUE;
}
inline std::string takeSelection(){
    std::lock_guard<std::mutex> guard(selection_lock);
    std::string s;selection.swap(s);return s;
}
inline jclass menu_class=nullptr;
inline jmethodID result_method=nullptr;
inline void JNICALL event(JNIEnv*,jclass,jint code){
    if(code>=1&&code<=13)events.fetch_or(1u<<static_cast<unsigned>(code),std::memory_order_release);
}
inline bool failed(JNIEnv* e){
    if(!e->ExceptionCheck())return false;
    e->ExceptionDescribe();e->ExceptionClear();return true;
}
inline void notify(const char* message){
    JNIEnv* e=get_env?get_env():nullptr;
    if(!e||!menu_class||!result_method)return;
    jstring text=e->NewStringUTF(message);
    if(failed(e)||!text)return;
    e->CallStaticVoidMethod(menu_class,result_method,text);
    failed(e);e->DeleteLocalRef(text);
}
inline bool install(const std::string& dir){
    JNIEnv* e=get_env?get_env():nullptr;
    if(!e)return false;
    if(e->PushLocalFrame(24)<0){failed(e);return false;}
    bool ok=false;
    do{
        const auto size=reinterpret_cast<uintptr_t>(samm_menu_dex_end)-reinterpret_cast<uintptr_t>(samm_menu_dex);
        if(!size||size>1024*1024)break;
        jobject buf=e->NewDirectByteBuffer(const_cast<char*>(samm_menu_dex),static_cast<jlong>(size));
        if(failed(e)||!buf)break;
        jclass cl=e->FindClass("java/lang/ClassLoader");
        if(failed(e)||!cl)break;
        jmethodID parentMethod=e->GetStaticMethodID(cl,"getSystemClassLoader","()Ljava/lang/ClassLoader;");
        if(failed(e)||!parentMethod)break;
        jobject parent=e->CallStaticObjectMethod(cl,parentMethod);
        if(failed(e)||!parent)break;
        jclass dex=e->FindClass("dalvik/system/InMemoryDexClassLoader");
        if(failed(e)||!dex)break;
        jmethodID ctor=e->GetMethodID(dex,"<init>","(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V");
        if(failed(e)||!ctor)break;
        jobject loader=e->NewObject(dex,ctor,buf,parent);
        if(failed(e)||!loader)break;
        jmethodID load=e->GetMethodID(cl,"loadClass","(Ljava/lang/String;)Ljava/lang/Class;");
        if(failed(e)||!load)break;
        jstring name=e->NewStringUTF("samm.menu.CleoMenu");
        if(failed(e)||!name)break;
        jclass klass=static_cast<jclass>(e->CallObjectMethod(loader,load,name));
        if(failed(e)||!klass)break;
        JNINativeMethod methods[]={
            {const_cast<char*>("event"),const_cast<char*>("(I)V"),reinterpret_cast<void*>(&event)},
            {const_cast<char*>("selectPack"),const_cast<char*>("(Ljava/lang/String;)Z"),reinterpret_cast<void*>(&selectPack)}
        };
        const int registered=e->RegisterNatives(klass,methods,2);
        if(failed(e)||registered!=0)break;
        jmethodID start=e->GetStaticMethodID(klass,"install","(Ljava/lang/String;)V");
        if(failed(e)||!start)break;
        result_method=e->GetStaticMethodID(klass,"showResult","(Ljava/lang/String;)V");
        if(failed(e)||!result_method)break;
        menu_class=static_cast<jclass>(e->NewGlobalRef(klass));
        if(failed(e)||!menu_class)break;
        jstring path=e->NewStringUTF(dir.c_str());
        if(failed(e)||!path)break;
        e->CallStaticVoidMethod(klass,start,path);
        ok=!failed(e);
    }while(false);
    if(!ok&&menu_class){e->DeleteGlobalRef(menu_class);menu_class=nullptr;result_method=nullptr;}
    e->PopLocalFrame(nullptr);return ok;
}
}
