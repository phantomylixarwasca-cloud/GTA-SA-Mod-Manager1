// Original SAMM diagnostic plugin. No third-party scripts or proprietary game code bundled.
// Executes a two-opcode synthetic script (NOP; TERMINATE_THIS_SCRIPT) once on the game thread.
#include <android/log.h>
#include <dlfcn.h>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <atomic>
#include <string>

namespace {
using Start = void*(*)(uint8_t*);
using Command = bool(*)(void*);
using Draw = void(*)();
using Hook = void*(*)(const char*,const char*,void*,void**);
Start start_script=nullptr;
Command command=nullptr;
Draw original_draw=nullptr;
void** active=nullptr;
void** idle=nullptr;
void* hook_stub=nullptr;
std::atomic<bool> attempted{false};
std::string& report_path(){static std::string value;return value;}
alignas(16) uint8_t script[]={0x00,0x00,0x4e,0x00,0x4e,0x00};

void log(const char* message){
    __android_log_print(ANDROID_LOG_INFO,"SAMM-CLEO", "%s",message);
    if(!report_path().empty()){
        if(FILE* f=fopen(report_path().c_str(),"a")){fprintf(f,"%s\n",message);fclose(f);}
    }
}
template<class T> T checked(void* h,const char* name,uintptr_t rva,const uint8_t* signature,size_t n){
    void* ptr=dlsym(h,name);Dl_info info{};
    if(!ptr||!dladdr(ptr,&info)||reinterpret_cast<uintptr_t>(ptr)-reinterpret_cast<uintptr_t>(info.dli_fbase)!=rva||
       (n&&memcmp(ptr,signature,n)!=0)){
        log(name);log("BLOCKED: signature/RVA mismatch; no game modification.");return nullptr;
    }
    return reinterpret_cast<T>(ptr);
}
bool ip_is(void* s,uint8_t* expected){
    uint8_t* ip=nullptr;
    memcpy(&ip,static_cast<uint8_t*>(s)+0x20,sizeof(ip));
    return ip==expected;
}
void draw(){
    if(original_draw)original_draw();
    if(attempted.load()||!active||!idle||!*active||!*idle)return;
    bool expected=false;if(!attempted.compare_exchange_strong(expected,true))return;
    // Called only on the normal game HUD thread, not the loader's initialization thread.
    log("HUD reached; active and idle script lists present.");
    void* s=start_script(script);
    if(!s){log("FAIL: StartNewScript returned null.");return;}
    log("StartNewScript returned a handle.");
    if(!ip_is(s,script)){
        log("INCONCLUSIVE: unexpected current-IP layout. No manual VM call; synthetic script left to native scheduler.");
        return;
    }
    log("IP layout +0x20 confirmed for synthetic script.");
    command(s);
    if(!ip_is(s,script+2)){
        log("INCONCLUSIVE: native NOP did not advance IP as expected. No further manual VM call.");
        return;
    }
    log("PASS: native opcode 0000 advanced IP by 2.");
    command(s);
    // Native terminate returns the script to the idle list. Do not dereference it after termination.
    if(*idle==s)log("PASS: native opcode 004E returned script to idle list.");
    else log("INCONCLUSIVE: termination did not return expected idle-list head.");
    log("Synthetic test ended. CSA/CSI runtime and CLEO custom opcodes are NOT implemented yet.");
}
__attribute__((constructor)) void init(){
    const char* path=getenv("ML_PLUGIN_DIR");
    if(path&&*path){report_path()=std::string(path)+"/samm-cleo-test.log";if(FILE* f=fopen(report_path().c_str(),"w"))fclose(f);}
    log("SAMM CLEO ARM64 synthetic test v0.1; no external scripts executed.");
    void* game=dlopen("libGame.so",RTLD_NOW|RTLD_NOLOAD);
    void* loader=dlopen("libmodloader.so",RTLD_NOW|RTLD_NOLOAD);
    if(!game||!loader){log("BLOCKED: game or Mod Loader not loaded.");return;}
    const uint8_t st[]={0x2a,0x21,0x00,0xf0,0xe8,0x03,0x00,0xaa,0x4a,0x0d,0x41,0xf9,0x40,0x01,0x40,0xf9};
    const uint8_t pc[]={0x28,0x21,0x00,0xf0,0x2b,0x21,0x00,0xf0,0x08,0xad,0x41,0xf9,0x09,0x10,0x40,0xf9};
    const uint8_t hd[]={0xfd,0x7b,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0xfd,0x03,0x00,0x91,0x28,0x19,0x00,0x90};
    start_script=checked<Start>(game,"_ZN11CTheScripts14StartNewScriptEPh",0x412130,st,sizeof(st));
    command=checked<Command>(game,"_ZN14CRunningScript17ProcessOneCommandEv",0x412f00,pc,sizeof(pc));
    auto hud=checked<Draw>(game,"_ZN4CHud4DrawEv",0x513f10,hd,sizeof(hd));
    active=checked<void**>(game,"_ZN11CTheScripts14pActiveScriptsE",0x994068,nullptr,0);
    idle=checked<void**>(game,"_ZN11CTheScripts12pIdleScriptsE",0x994070,nullptr,0);
    if(!start_script||!command||!hud||!active||!idle)return;
    // Reuse Mod Loader's initialized ShadowHook instance; do not install a second hook library.
    auto hook=reinterpret_cast<Hook>(dlsym(loader,"shadowhook_hook_sym_name"));
    if(!hook){log("BLOCKED: Mod Loader does not export shadowhook_hook_sym_name.");return;}
    hook_stub=hook("libGame.so","_ZN4CHud4DrawEv",reinterpret_cast<void*>(&draw),reinterpret_cast<void**>(&original_draw));
    if(!hook_stub||!original_draw){log("BLOCKED: could not install HUD test hook.");return;}
    log("HUD hook installed; open gameplay to run the synthetic test.");
}
}
