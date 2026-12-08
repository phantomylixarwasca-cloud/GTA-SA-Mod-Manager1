// Original SAMM diagnostic plugin. No third-party scripts or proprietary game code bundled.
// Tests CLEO Android 0DD5 (get_platform), then observes the native scheduler with a harmless script.
#include <android/log.h>
#include <dlfcn.h>
#include <link.h>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <atomic>
#include <string>
#include <chrono>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>
#include <dirent.h>
#include "cleo_file_vm.h"
#include "cleo_menu.h"
#include "cleo_scm.h"

namespace {
using Start = void*(*)(uint8_t*);
using Command = bool(*)(void*);
using Draw = void(*)();
using Process = void(*)(void*);
using Var = int32_t*(*)(void*,uint8_t);
using Hook = void*(*)(const char*,const char*,void*,void**);
Start start_script=nullptr;
Command command=nullptr;
Command original_command=nullptr;
Var get_var=nullptr;
void* manual_handle=nullptr;
void* scheduled_handle=nullptr;
unsigned scheduler_hits=0,frames=0,observed_commands=0;
bool wait1_seen=false,wait2_seen=false,locals_preserved=false,completion_seen=false;
unsigned waiting_entries=0;
using Clock=std::chrono::steady_clock;
Clock::time_point wait_start{};
bool manual_pass=false,scheduler_reported=false,manual_nop_hook=false;
Draw original_draw=nullptr;
Process original_process=nullptr;
Draw original_scripts_process=nullptr;
unsigned process_hits=0, scripts_process_hits=0, scheduled_process_hits=0;
bool scheduled_platform_pass=false, scheduled_platform_attempted=false;
void* process_stub=nullptr;
void* scripts_process_stub=nullptr;
void** active=nullptr;
void** idle=nullptr;
void* hook_stub=nullptr;
std::atomic<bool> attempted{false};
std::string& report_path(){static std::string value;return value;}
std::string& plugin_dir(){static std::string value;return value;}
samm::Vm file_vm;
bool menu_requested=false,manual_running=false;
samm::Vm manual_vm;
std::vector<scm::Program> native_programs;
struct PackAudit { bool running=false; size_t next=0,accepted=0,blocked=0,unread=0,partial=0; std::vector<std::string> names; std::map<uint16_t,unsigned> affected; std::string report; };
PackAudit batch;
Clock::time_point manual_start{};
samm::MutexStore session_mutex;
bool imported_started=false,imported_running=false;
samm::Vm imported_vm;
Clock::time_point imported_start{};
bool file_probe_started=false,file_running=false;
Clock::time_point file_started{};
const uint8_t fixture_csa[]={213,13,3,0,0,214,0,4,21,41,0,3,0,0,4,2,25,0,3,0,0,4,0,77,0,1,221,255,255,255,213,13,3,1,0,1,0,5,244,1,78,0};
const uint8_t fixture_csi[]={0,0,0x4e,0};
// 0000 NOP; 0DD5 get_platform 0@ (type 03, uint16 index 0); 004E terminate.
alignas(16) uint8_t script[]={0x00,0x00,0xd5,0x0d,0x03,0x00,0x00,0x4e,0x00};
// Native bytecode only: WAIT 500, WAIT 500, TERMINATE.
// Integer operand type 01, little-endian 32-bit value 500.
alignas(16) uint8_t scheduled[]={0x01,0x00,0x01,0xf4,0x01,0x00,0x00,0x01,0x00,0x01,0xf4,0x01,0x00,0x00,0x4e,0x00};
alignas(16) uint8_t second_operand[]={0x03,0x01,0x00};
alignas(16) uint8_t terminate[]={0x4e,0x00};

void log(const char* message){
    __android_log_print(ANDROID_LOG_INFO,"SAMM-CLEO", "%s",message);
    if(!report_path().empty()){
        if(FILE* f=fopen(report_path().c_str(),"a")){fprintf(f,"%s\n",message);fclose(f);}
    }
}
// Files are generated once for the controlled probe, never overwritten.
bool load_fixture(const char* name,const uint8_t* fixture,size_t size,std::vector<samm::Op>& ops){
    if(plugin_dir().empty()){log("FILE BLOCKED: no plugin directory.");return false;}
    const std::string path=plugin_dir()+"/"+name;
    int fd=fixture?open(path.c_str(),O_WRONLY|O_CREAT|O_EXCL|O_CLOEXEC|O_NOFOLLOW,0600):-1;
    if(fd>=0){
        size_t sent=0;while(sent<size){ssize_t n=write(fd,fixture+sent,size-sent);if(n<0&&errno==EINTR)continue;if(n<=0)break;sent+=size_t(n);}
        close(fd);
        if(sent!=size){log("FILE FAIL: incomplete fixture write.");return false;}
    }else if(fixture&&errno!=EEXIST){log("FILE FAIL: cannot create fixture.");return false;}
    fd=open(path.c_str(),O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_NONBLOCK);
    if(fd<0){log(!fixture&&errno==ENOENT?"IMPORT: no CSA selected.":"FILE BLOCKED: cannot open regular script.");return false;}
    struct stat st{};
    if(fstat(fd,&st)!=0||!S_ISREG(st.st_mode)||st.st_size<2||st.st_size>static_cast<off_t>(samm::max_bytes)){
        close(fd);log("FILE BLOCKED: invalid file type or size.");return false;
    }
    std::array<uint8_t,samm::max_bytes+1> data{};
    size_t used=0;while(used<data.size()){
        ssize_t n=read(fd,data.data()+used,data.size()-used);
        if(n<0&&errno==EINTR)continue;
        if(n<0){close(fd);log("FILE FAIL: read error.");return false;}
        if(n==0)break;used+=size_t(n);
    }
    close(fd);
    if(used!=static_cast<size_t>(st.st_size)){log("FILE BLOCKED: size changed during read.");return false;}
    const char* error=nullptr;
    if(!samm::parse(data.data(),used,ops,error)){
        char msg[160];snprintf(msg,sizeof(msg),"FILE REJECTED %s: %s.",name,error);log(msg);return false;
    }
    char msg[160];snprintf(msg,sizeof(msg),"PASS: FILE %s validated; bytes=%zu, instructions=%zu.",name,used,ops.size());log(msg);return true;
}
// A separate store keeps diagnostics from changing imported script values.
void mutex_probe(){
    const uint8_t writer[]={220,13,4,7,5,210,4,1,0,4,0,78,0};
    const uint8_t reader[]={221,13,3,0,0,4,7,221,13,3,1,0,4,8,78,0};
    samm::MutexStore store;
    samm::Vm w,r;w.shared=&store;r.shared=&store;const char* err=nullptr;
    if(!samm::parse(writer,sizeof writer,w.ops,err)||!samm::parse(reader,sizeof reader,r.ops,err)){
        log("FAIL: MUTEX probe parse.");return;
    }
    w.tick(0);r.tick(0);w.tick(1);
    if(w.done&&!w.fault&&r.done&&!r.fault&&r.locals[0]==1234&&r.locals[1]==0&&w.mutex_writes==1&&r.mutex_reads==2)
        log("PASS: MUTEX two isolated VMs share value 1234; unset key returns 0 (SAMM profile).");
    else log("FAIL: MUTEX cross-VM probe.");
}
bool native_area_read(int32_t& result);
bool native_world_change(samm::Kind kind,uint32_t arg,int32_t value);
void native_area_probe();
bool start_or_stop_native(const std::string& name);
void native_program_tick();
void batch_begin();
void batch_tick();
void menu_tick(){
    if(!completion_seen||plugin_dir().empty())return;
    if(!menu_requested){
        menu_requested=true;
        log(samm_menu::install(plugin_dir())?"MENU: Java overlay requested; waiting for UI confirmation.":"MENU BLOCKED: JNI or DEX initialization unavailable.");
    }
    const unsigned events=samm_menu::events.exchange(0,std::memory_order_acquire);
    if(events&(1u<<1))log("PASS: CLEO MENU button attached to game Activity.");
    if(events&(1u<<2))log("MENU BLOCKED: resumed Activity unavailable or OS restricted lookup.");
    if(events&(1u<<3))log("MENU BLOCKED: game decor is not a FrameLayout.");
    if(events&(1u<<4))log("PASS: CLEO MENU opened by touch.");
    if(events&(1u<<13))batch_begin();
    if(batch.running){
        // Only static analysis during the batch; no dispatch from this path.
        // Any concurrent menu selections are discarded, never queued to run later.
        samm_menu::takeSelection();
        batch_tick();
        return;
    }
    if(events&(1u<<5)){
        // Execute the original harmless CSI fixture only after an explicit tap.
        samm::Vm selected;const char* error=nullptr;
        if(samm::parse(fixture_csi,sizeof fixture_csi,selected.ops,error)){
            selected.tick(0);
            if(selected.done&&!selected.fault&&selected.nops==1){
                log("PASS: manual CSI selection executed NOP and TERMINATE.");
                samm_menu::notify("PASS: prueba CSI completada");
            }else{log("FAIL: manual CSI execution.");samm_menu::notify("FAIL: prueba CSI");}
        }else{log("FAIL: manual CSI parse.");samm_menu::notify("FAIL: CSI no validado");}
    }
    if(events&(1u<<7))native_area_probe();
    struct Action { unsigned event; samm::Kind kind; uint32_t arg; int32_t value; const char* message; };
    const Action actions[]={
        {8,samm::Kind::Weather,0,0,"PASS: clima soleado"},
        {9,samm::Kind::Weather,8,0,"PASS: lluvia"},
        {10,samm::Kind::ReleaseWeather,0,0,"PASS: clima automatico"},
        {11,samm::Kind::Time,12,0,"PASS: hora 12:00"},
        {12,samm::Kind::Time,0,0,"PASS: hora 00:00"}
    };
    for(const auto& action:actions)if(events&(1u<<action.event)){
        if(native_world_change(action.kind,action.arg,action.value))samm_menu::notify(action.message);
        else samm_menu::notify("FAIL: accion GTA no confirmada");
    }
    std::string selected_pack=samm_menu::takeSelection();
    if(!selected_pack.empty()){
        start_or_stop_native(selected_pack);
    }
    if(events&(1u<<6)){
        if(manual_running)samm_menu::notify("CSI en ejecución");
        else{
            manual_vm=samm::Vm{};
            manual_vm.shared=&session_mutex;
            manual_vm.read_area=&native_area_read;
            manual_vm.change_world=&native_world_change;
            if(load_fixture("samm-import.csi",nullptr,0,manual_vm.ops)){
                manual_running=true;manual_start=Clock::now();
                log("CSI IMPORT: explicitly selected from CLEO menu.");
            }else samm_menu::notify("FAIL: CSI ausente o incompatible");
        }
    }
    native_program_tick();
    if(manual_running){
        const auto ms=std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-manual_start).count();
        manual_vm.tick(static_cast<uint64_t>(ms));
        if(manual_vm.done||ms>45000){
            manual_running=false;
            if(manual_vm.fault||!manual_vm.done){
                log("CSI IMPORT STOPPED: execution budget exceeded.");
                samm_menu::notify("FAIL: CSI detenido por límite");
            }else{
                char msg[256];snprintf(msg,sizeof(msg),"PASS: IMPORT CSI TERMINATE; 0@=%d 1@=%d steps=%u WAIT=%u native_reads=%u wall_ms=%lld.",manual_vm.locals[0],manual_vm.locals[1],manual_vm.executed,manual_vm.yields,manual_vm.native_reads,static_cast<long long>(ms));log(msg);
                char result[128];snprintf(result,sizeof(result),"PASS: CSI completado | 0@=%d | 1@=%d",manual_vm.locals[0],manual_vm.locals[1]);samm_menu::notify(result);
            }
        }
    }
}
void file_tick(){
    if(!file_probe_started){
        if(!completion_seen||!locals_preserved||!scheduled_platform_pass)return;
        file_probe_started=true;
        mutex_probe();
        imported_vm.shared=&session_mutex;
        imported_vm.read_area=&native_area_read;
        // World-changing opcodes are manual-only; never apply them at session start.
        file_vm.shared=&session_mutex;
        std::vector<samm::Op> interactive;
        if(load_fixture("samm-probe.csi",fixture_csi,sizeof(fixture_csi),interactive))
            log("CSI fixture validated; awaits explicit menu selection.");
        if(!load_fixture("samm-flow-probe.csa",fixture_csa,sizeof(fixture_csa),file_vm.ops))return;
        file_running=true;file_started=Clock::now();
        log("CSA autostart: isolated allowlist interpreter on game scheduler; no external bytecode passed to native VM.");
    }
    if(!file_running){
        if(!imported_started&&file_vm.done&&!file_vm.fault){
            imported_started=true;
            if(load_fixture("samm-import.csa",nullptr,0,imported_vm.ops)){
                imported_running=true;imported_start=Clock::now();
                log("IMPORT CSA autostart: validated file, isolated VM.");
            }
        }
        if(imported_running){
            const auto elapsed=std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-imported_start).count();
            imported_vm.tick(static_cast<uint64_t>(elapsed));
            if(imported_vm.done){
                imported_running=false;
                if(imported_vm.fault){log("IMPORT CSA STOPPED: execution budget exceeded.");return;}
                char msg[240];snprintf(msg,sizeof(msg),"PASS: IMPORT CSA TERMINATE; platforms=%u WAIT=%u NOP=%u 0@=%d 1@=%d wall_ms=%lld.",imported_vm.platforms,imported_vm.yields,imported_vm.nops,imported_vm.locals[0],imported_vm.locals[1],static_cast<long long>(elapsed));log(msg);
            }
        }
        return;
    }
    const auto ms=std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-file_started).count();
    file_vm.tick(static_cast<uint64_t>(ms));
    if(file_vm.done){
        file_running=false;
        if(file_vm.fault){log("CSA STOPPED: execution budget exceeded.");return;}
        char msg[256];snprintf(msg,sizeof(msg),
            "PASS: CSA TERMINATE; platforms=%u WAIT=%u NOP=%u 0@=%d 1@=%d wall_ms=%lld.",
            file_vm.platforms,file_vm.yields,file_vm.nops,file_vm.locals[0],file_vm.locals[1],static_cast<long long>(ms));log(msg);
        snprintf(msg,sizeof(msg),"FLOW: branches=%u taken=%u steps=%u.",file_vm.branches,file_vm.taken,file_vm.executed);log(msg);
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
uint8_t* read_ip(void* s){
    uint8_t* ip=nullptr;memcpy(&ip,static_cast<uint8_t*>(s)+0x20,sizeof(ip));return ip;
}
void write_ip(void* s,uint8_t* ip){memcpy(static_cast<uint8_t*>(s)+0x20,&ip,sizeof(ip));}
struct ExecLookup { uintptr_t base; uintptr_t addr; bool executable; };
int find_exec(dl_phdr_info* info,size_t,void* opaque){
    auto* q=static_cast<ExecLookup*>(opaque);
    if(static_cast<uintptr_t>(info->dlpi_addr)!=q->base)return 0;
    for(size_t i=0;i<info->dlpi_phnum;++i){
        const auto& p=info->dlpi_phdr[i];
        if(p.p_type!=PT_LOAD||!(p.p_flags&PF_X)||p.p_memsz<16)continue;
        const uintptr_t start=q->base+p.p_vaddr;
        if(q->addr>=start&&q->addr-start<=p.p_memsz-16)q->executable=true;
    }
    return 1;
}
// Optional entry points are looked up by exact exported name, never guessed offsets.
bool inspect_process_symbol(void* game,const char* name){
    void* ptr=dlsym(game,name);
    Dl_info anchor{},info{};
    if(!ptr||!dladdr(reinterpret_cast<void*>(start_script),&anchor)||!dladdr(ptr,&info)||
       info.dli_fbase!=anchor.dli_fbase||info.dli_saddr!=ptr||
       (reinterpret_cast<uintptr_t>(ptr)&3)){
        log(name);log("OPTIONAL: symbol absent or ownership/alignment check failed.");return false;
    }
    ExecLookup q{reinterpret_cast<uintptr_t>(info.dli_fbase),reinterpret_cast<uintptr_t>(ptr),false};
    dl_iterate_phdr(find_exec,&q);
    if(!q.executable){log(name);log("OPTIONAL: symbol outside executable segment.");return false;}
    char buf[256];char hex[33]={};
    auto* bytes=static_cast<const uint8_t*>(ptr);
    for(unsigned i=0;i<16;++i)snprintf(hex+2*i,3,"%02x",bytes[i]);
    snprintf(buf,sizeof(buf),"ABI %s RVA=0x%llx bytes=%s",name,static_cast<unsigned long long>(q.addr-q.base),hex);log(buf);
    return true;
}
// Decode only two fixed synthetic operands. Restore the native IP before
// returning to the game; custom opcodes never enter the native dispatcher.
bool platform_local(void* s,uint8_t* operand,bool write){
    uint8_t* saved=read_ip(s);
    write_ip(s,operand);
    int32_t* local=get_var(s,0);
    const uintptr_t delta=reinterpret_cast<uintptr_t>(local)-reinterpret_cast<uintptr_t>(s);
    const bool valid=local&&delta>=0x28&&delta<=0xfc&&!(delta&3)&&read_ip(s)==operand+3;
    if(valid&&write)*local=1;
    const bool passed=valid&&*local==1;
    write_ip(s,saved);
    return passed;
}
void hooked_process(void* s){
    if(!scheduled_handle){original_process(s);return;}
    ++process_hits;
    if(s!=scheduled_handle||*idle==s){original_process(s);return;}
    uint8_t* before=read_ip(s);
    if(before!=scheduled&&before!=scheduled+7&&before!=scheduled+14){
        original_process(s);return;
    }
    ++scheduled_process_hits;
    if(before==scheduled&&!scheduled_platform_attempted){
        scheduled_platform_attempted=true;
        const bool first=platform_local(s,script+4,true);
        const bool second=platform_local(s,second_operand,true);
        scheduled_platform_pass=first&&second;
        wait_start=Clock::now();
        log(scheduled_platform_pass?
            "PASS: scheduler dispatched two consecutive synthetic CLEO 0DD5 operations (0@ and 1@).":
            "FAIL: one or more synthetic CLEO local operands failed validation.");
    }
    if(before==scheduled+7||before==scheduled+14)++waiting_entries;
    original_process(s);
    // The engine may retire a thread on this call. Do not read its IP after
    // a confirmed return to idle, and do not modify the scheduler lists.
    if(*idle==s){
        if(wait1_seen&&wait2_seen){
            completion_seen=true;
            const auto ms=std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-wait_start).count();
            char msg[160];snprintf(msg,sizeof(msg),"PASS: native WAIT sequence completed and thread returned to idle; wall_ms=%lld.",static_cast<long long>(ms));log(msg);
        }else log("INCONCLUSIVE: thread returned to idle before both WAIT transitions were observed.");
        return;
    }
    // Only read the known handle while it still has an expected test IP.
    uint8_t* after=read_ip(s);
    if(before==scheduled&&after==scheduled+7&&!wait1_seen){
        wait1_seen=true;
        log("PASS: native WAIT 1 advanced IP and yielded before the next instruction.");
    }
    if(before==scheduled+7&&after==scheduled+14&&wait1_seen&&!wait2_seen){
        wait2_seen=true;
        const bool first=platform_local(s,script+4,false);
        const bool second=platform_local(s,second_operand,false);
        locals_preserved=first&&second;
        log("PASS: native scheduler resumed after WAIT 1 and yielded at WAIT 2.");
        log(locals_preserved?"PASS: native locals 0@ and 1@ preserved across WAIT.":"FAIL: native local persistence check.");
    }
}
void hooked_scripts_process(){
    if(scheduled_handle)++scripts_process_hits;
    original_scripts_process();
    file_tick();
    menu_tick();
}
void log_process_counts(){
    char buf[256];snprintf(buf,sizeof(buf),
        "Scheduler route: global=%u, running=%u, synthetic=%u, auto CLEO=%s, WAIT1=%u, WAIT2=%u, locals=%u, completion=%u, waiting entries=%u.",
        scripts_process_hits,process_hits,scheduled_process_hits,
        scheduled_platform_pass?"PASS":(scheduled_platform_attempted?"FAIL":"NOT REACHED"),
        unsigned(wait1_seen),unsigned(wait2_seen),unsigned(locals_preserved),unsigned(completion_seen),waiting_entries);log(buf);
}
bool hooked_command(void* s){
    if(scheduled_handle) ++observed_commands;
    if(s==manual_handle&&read_ip(s)==script)manual_nop_hook=true;
    if(s==manual_handle&&read_ip(s)==script+2){
        // Only interpret our known, fixed-size synthetic buffer; never arbitrary script bytes.
        write_ip(s,script+4);
        int32_t* local=get_var(s,0);
        uintptr_t delta=reinterpret_cast<uintptr_t>(local)-reinterpret_cast<uintptr_t>(s);
        if(!local||delta<0x28||delta>0xfc||(delta&3)||read_ip(s)!=script+7){
            log("FAIL: local-variable layout/operand consumption mismatch.");
            write_ip(s,terminate);
            return original_command(s);
        }
        *local=1;
        manual_pass=(*local==1);
        if(manual_pass)log("PASS: CLEO 0DD5 get_platform wrote Android=1 to native local 0@.");
        return false; // continue interpreting, no wait
    }
    if(s==scheduled_handle)++scheduler_hits;
    return original_command(s);
}
// Test one known, read-only native opcode on a dedicated synthetic thread.
bool native_area_read(int32_t& result){
    alignas(16) static uint8_t area_script[]={0x7e,0x07,0x03,0x00,0x00,0x4e,0x00};
    if(!start_script||!original_command||!get_var||!active||!idle||!*idle){
        log("NATIVE AREA BLOCKED: no idle thread or verified dispatcher.");
        return false;
    }
    void* s=start_script(area_script);
    if(!s||*active!=s||*idle==s||read_ip(s)!=area_script){
        log("NATIVE AREA INCONCLUSIVE: synthetic thread layout unexpected.");
        return false;
    }
    write_ip(s,area_script+2);
    int32_t* local=get_var(s,0);
    const uintptr_t delta=reinterpret_cast<uintptr_t>(local)-reinterpret_cast<uintptr_t>(s);
    if(!local||delta<0x28||delta>0xfc||(delta&3)||read_ip(s)!=area_script+5){
        write_ip(s,terminate);original_command(s);
        log("NATIVE AREA BLOCKED: local operand validation failed.");
        return false;
    }
    *local=-123456789;
    write_ip(s,area_script);
    original_command(s);
    if(*idle==s||*active!=s){
        log("NATIVE AREA INCONCLUSIVE: thread no longer at active head.");
        return false;
    }
    const int32_t value=*local;
    const bool valid=read_ip(s)==area_script+5&&value>=0&&value<=255;
    write_ip(s,terminate);original_command(s);
    if(valid&&*idle==s){
        char msg[160];snprintf(msg,sizeof(msg),"PASS: native 077E GET_AREA_VISIBLE; area=%d; thread retired.",value);log(msg);
        result=value;return true;
    }else{
        log("NATIVE AREA INCONCLUSIVE: value, IP or termination not verified.");
        return false;
    }
}
void native_area_probe(){
    int32_t value=0;
    if(native_area_read(value)){
        char msg[128];snprintf(msg,sizeof(msg),"PASS: GTA interior actual = %d",value);samm_menu::notify(msg);
    }else samm_menu::notify("FAIL: resultado nativo no confirmado");
}
// Only fixed, known opcodes with bounded literal operands enter the game VM.
bool native_world_change(samm::Kind kind,uint32_t arg,int32_t value){
    alignas(16) static uint8_t buf[8]={};
    size_t consumed=0;uint16_t opcode=0;
    if(kind==samm::Kind::Weather&&arg<=19){opcode=0x01b6;buf[2]=4;buf[3]=static_cast<uint8_t>(arg);consumed=4;}
    else if(kind==samm::Kind::ReleaseWeather){opcode=0x01b7;consumed=2;}
    else if(kind==samm::Kind::Time&&arg<=23&&value>=0&&value<=59){opcode=0x00c0;buf[2]=4;buf[3]=static_cast<uint8_t>(arg);buf[4]=4;buf[5]=static_cast<uint8_t>(value);consumed=6;}
    else return false;
    if(!completion_seen||!start_script||!original_command||!active||!idle||!*idle)return false;
    buf[0]=static_cast<uint8_t>(opcode);buf[1]=static_cast<uint8_t>(opcode>>8);
    buf[consumed]=0x4e;buf[consumed+1]=0;
    void* s=start_script(buf);
    if(!s||*active!=s||*idle==s||read_ip(s)!=buf){log("WORLD: thread not confirmed.");return false;}
    original_command(s);
    if(*idle==s||*active!=s){log("WORLD: thread unexpectedly changed.");return false;}
    const bool advanced=read_ip(s)==buf+consumed;
    write_ip(s,terminate);original_command(s);
    const bool ok=advanced&&*idle==s;
    char msg[160];snprintf(msg,sizeof(msg),"%s: native world opcode %04X arg=%u value=%d; dispatcher/IP/termination.",ok?"PASS":"FAIL",unsigned(opcode),arg,value);log(msg);
    return ok;
}
// Each native instruction uses a scratch thread that is retired before returning
// to the game scheduler. The external program's registers and stack live in SAMM.
bool scm_dispatch(const scm::Instruction& ins,std::array<int32_t,scm::local_count>& regs,bool& condition){
    alignas(16) static uint8_t buf[256];
    if(!completion_seen||!start_script||!original_command||!get_var||!active||!idle||!*idle||ins.bytes.size()>192)return false;
    size_t first=ins.condition?4:0;
    if(ins.condition){buf[0]=0xd6;buf[1]=0;buf[2]=4;buf[3]=0;}
    size_t instruction_size=ins.bytes.size();
    memcpy(buf+first,ins.bytes.data(),instruction_size);
    // In single-player, legacy global player/actor arguments for Player
    // functions resolve to player index zero. Do not rewrite Char or Group handles.
    const auto* spec=scm::spec(ins.op);
    if(spec&&(spec->players&1)&&!ins.args.empty()&&ins.args[0].type==2){
        memmove(buf+first+4,buf+first+5,instruction_size-5);
        buf[first+2]=4;buf[first+3]=0;--instruction_size;
    }
    size_t end=first+instruction_size,fall=end+7,target=fall+2;
    if(ins.condition){
        buf[end]=0x4d;buf[end+1]=0;buf[end+2]=1;
        uint32_t off=uint32_t(0)-uint32_t(target);for(int i=0;i<4;i++)buf[end+3+i]=uint8_t(off>>(8*i));
        buf[fall]=0;buf[fall+1]=0;buf[target]=0;buf[target+1]=0;
    }else target=end;
    buf[target+2]=0x4e;buf[target+3]=0;
    void* s=start_script(buf);
    if(!s||*active!=s||*idle==s||read_ip(s)!=buf)return false;
    auto retire=[&](){if(*active!=s||*idle==s)return false;write_ip(s,terminate);original_command(s);return *idle==s;};
    std::array<int32_t*,scm::local_count> vars{};
    for(const auto& a:ins.args)if(a.type==3&&!vars[size_t(a.value)]){
        uint8_t operand[]={3,uint8_t(a.value),uint8_t(unsigned(a.value)>>8)};
        write_ip(s,operand);int32_t* v=get_var(s,0);
        uintptr_t d=reinterpret_cast<uintptr_t>(v)-reinterpret_cast<uintptr_t>(s);
        if(!v||d<0x28||d>0xfc||(d&3)||read_ip(s)!=operand+3){retire();return false;}
        vars[size_t(a.value)]=v;*v=regs[size_t(a.value)];
    }
    // The game's base IP is at +0x18 in the ARM64 CRunningScript layout.
    // Change it only on this temporary thread, restore before retirement.
    uint8_t* old_base=nullptr;bool base_changed=false;
    if(ins.condition){
        memcpy(&old_base,static_cast<uint8_t*>(s)+0x18,sizeof(old_base));
        uint8_t* base=buf;memcpy(static_cast<uint8_t*>(s)+0x18,&base,sizeof(base));base_changed=true;
    }
    auto finish=[&](bool ok){
        if(*active!=s||*idle==s)return false;
        if(base_changed)memcpy(static_cast<uint8_t*>(s)+0x18,&old_base,sizeof(old_base));
        return retire()&&ok;
    };
    write_ip(s,buf);
    if(ins.condition){original_command(s);if(*active!=s||*idle==s||read_ip(s)!=buf+first)return finish(false);}
    original_command(s);
    if(*active!=s||*idle==s||read_ip(s)!=buf+end)return finish(false);
    for(size_t i=0;i<vars.size();i++)if(vars[i])regs[i]=*vars[i];
    if(ins.condition){
        original_command(s);
        if(*active!=s||*idle==s)return false;
        uint8_t* ip=read_ip(s);if(ip!=buf+fall&&ip!=buf+target)return finish(false);
        condition=ip==buf+fall;
    }
    return finish(true);
}
void restore_scm_player_control(){
    scm::Instruction ins;ins.raw=ins.op=0x01b4;ins.native=true;ins.bytes={0xb4,1,4,0,4,1};
    std::array<int32_t,scm::local_count> regs{};bool condition=false;
    scm_dispatch(ins,regs,condition);
}
void restore_scm_camera(){
    scm::Instruction ins;ins.raw=ins.op=0x02eb;ins.native=true;ins.bytes={0xeb,0x02};
    std::array<int32_t,scm::local_count> regs{};bool condition=false;
    scm_dispatch(ins,regs,condition);
}
bool audit_filename(const std::string& n){
    if(n.size()<14||n.size()>110||n.compare(0,5,"pack-")||n.find("..")!=std::string::npos)return false;
    std::string lower=n;
    for(char& ch:lower)if(ch>='A'&&ch<='Z')ch=char(ch-'A'+'a');
    if(lower.substr(lower.size()-9)!=".csi.samm"&&lower.substr(lower.size()-9)!=".csa.samm")return false;
    for(unsigned char ch:n)if(!((ch>='a'&&ch<='z')||(ch>='A'&&ch<='Z')||(ch>='0'&&ch<='9')||ch==' '||ch=='_'||ch=='+'||ch=='-'||ch=='.'))return false;
    return true;
}
bool read_audit_script(const std::string& name,std::vector<uint8_t>& bytes){
    const std::string path=plugin_dir()+"/"+name;
    int fd=open(path.c_str(),O_RDONLY|O_NOFOLLOW|O_CLOEXEC|O_NONBLOCK);
    struct stat st{};
    if(fd<0||fstat(fd,&st)!=0||!S_ISREG(st.st_mode)||st.st_size<2||st.st_size>static_cast<off_t>(scm::max_file)){
        if(fd>=0)close(fd);
        return false;
    }
    bytes.resize(static_cast<size_t>(st.st_size));
    size_t used=0;
    while(used<bytes.size()){
        ssize_t n=read(fd,bytes.data()+used,bytes.size()-used);
        if(n<0&&errno==EINTR)continue;
        if(n<=0)break;
        used+=size_t(n);
    }
    uint8_t extra=0;ssize_t tail;
    do{tail=read(fd,&extra,1);}while(tail<0&&errno==EINTR);
    close(fd);
    return used==bytes.size()&&tail==0;
}
bool write_audit_report(const std::string& report){
    std::string path=plugin_dir()+"/samm-pack-audit.tmp.XXXXXX";
    std::vector<char> temp(path.begin(),path.end());temp.push_back(0);
    int fd=mkstemp(temp.data());
    if(fd<0)return false;
    size_t written=0;
    while(written<report.size()){
        ssize_t n=write(fd,report.data()+written,report.size()-written);
        if(n<0&&errno==EINTR)continue;
        if(n<=0)break;
        written+=size_t(n);
    }
    const bool ok=written==report.size()&&fsync(fd)==0;
    const int closed=close(fd);
    const std::string target=plugin_dir()+"/samm-pack-audit.txt";
    if(ok&&closed==0&&rename(temp.data(),target.c_str())==0)return true;
    unlink(temp.data());return false;
}
void batch_begin(){
    if(batch.running){samm_menu::notify("Diagnostico en curso");return;}
    if(manual_running||imported_running||file_running||std::any_of(native_programs.begin(),native_programs.end(),[](const auto& p){return !p.done;})){
        samm_menu::notify("Deten los scripts activos antes del diagnostico");return;
    }
    batch=PackAudit{};
    DIR* dir=opendir(plugin_dir().c_str());
    if(!dir){samm_menu::notify("No se pudo leer la carpeta CLEO");return;}
    bool overflow=false,read_error=false;
    for(;;){
        errno=0;dirent* e=readdir(dir);
        if(!e){read_error=errno!=0;break;}
        std::string n=e->d_name;
        if(!audit_filename(n))continue;
        if(batch.names.size()>=64){overflow=true;break;}
        batch.names.push_back(n);
    }
    closedir(dir);
    if(overflow||read_error){samm_menu::notify("Diagnostico cancelado: listado incompleto o fuera de limites");return;}
    std::sort(batch.names.begin(),batch.names.end());
    if(batch.names.empty()){samm_menu::notify("No hay scripts del paquete instalado");return;}
    batch.report="SAMM 1.2.2 - DIAGNOSTICO MASIVO SCM (solo lectura)\n";
    batch.report+="No se ejecutan scripts. ACEPTADO significa validacion estatica, no compatibilidad en juego.\n";
    batch.report+="Scripts CSA/CSI encontrados: "+std::to_string(batch.names.size())+"\n\n";
    batch.running=true;
    log("PACK AUDIT START: static analysis only.");
    samm_menu::notify("Diagnostico masivo iniciado");
}
void batch_tick(){
    if(!batch.running)return;
    if(batch.next<batch.names.size()){
        const std::string name=batch.names[batch.next++];
        batch.report+="["+std::to_string(batch.next)+"/"+std::to_string(batch.names.size())+"] "+name.substr(5,name.size()-10)+"\n";
        std::vector<uint8_t> bytes;
        if(!read_audit_script(name,bytes)){
            ++batch.unread;batch.report+="ERROR DE LECTURA O TAMANO\n\n";
        }else{
            scm::Program p;std::string error;
            const bool ok=scm::parse(bytes,p,error);
            const auto audit=scm::audit_scan(bytes);
            if(ok)++batch.accepted;else ++batch.blocked;
            if(audit.unresolved||audit.budget_hit)++batch.partial;
            batch.report+="Bytes: "+std::to_string(bytes.size())+" | "+(ok?"ACEPTADO ESTATICAMENTE":"BLOQUEADO: "+error)+"\n";
            batch.report+=scm::audit_format(audit)+"\n\n";
            for(const auto& m:audit.missing)++batch.affected[m.first];
        }
        return; // one script per game scheduler iteration
    }
    batch.report+="RESUMEN\nAceptados estaticamente: "+std::to_string(batch.accepted)+"\nBloqueados: "+std::to_string(batch.blocked)+"\nNo leidos: "+std::to_string(batch.unread)+"\nAnalisis parcial: "+std::to_string(batch.partial)+"\n";
    batch.report+="Opcodes faltantes distintos: "+std::to_string(batch.affected.size())+"\nOpcode : cantidad de scripts afectados\n";
    std::vector<std::pair<uint16_t,unsigned>> sorted(batch.affected.begin(),batch.affected.end());
    std::sort(sorted.begin(),sorted.end(),[](const auto& a,const auto& b){return a.second!=b.second?a.second>b.second:a.first<b.first;});
    for(const auto& m:sorted){char buf[48];snprintf(buf,sizeof(buf),"%04X : %u\n",unsigned(m.first),m.second);batch.report+=buf;}
    batch.report+="FIN DEL DIAGNOSTICO MASIVO\n";
    batch.running=false;
    if(batch.report.size()>256*1024||!write_audit_report(batch.report)){
        log("PACK AUDIT FAIL: report exceeds limit or could not be saved.");
        samm_menu::notify("FAIL: no se pudo guardar informe");return;
    }
    log("PACK AUDIT END: report saved to samm-pack-audit.txt.");
    char msg[128];snprintf(msg,sizeof(msg),"PASS: %zu scripts analizados; %zu aceptados; %zu bloqueados; %zu no leidos.",batch.names.size(),batch.accepted,batch.blocked,batch.unread);
    samm_menu::notify(msg);
}
bool start_or_stop_native(const std::string& name){
    for(auto& p:native_programs)if(p.name==name&&!p.done){
        p.done=true;if(p.camera)restore_scm_camera();if(p.player_control)restore_scm_player_control();
        log(("SCM stopped: "+name).c_str());samm_menu::notify("SCM detenido");return true;
    }
    native_programs.erase(std::remove_if(native_programs.begin(),native_programs.end(),[](const auto& p){return p.done;}),native_programs.end());
    if(native_programs.size()>=4){samm_menu::notify("Limite de 4 scripts activos");return false;}
    const std::string path=plugin_dir()+"/"+name;
    int fd=open(path.c_str(),O_RDONLY|O_NOFOLLOW|O_CLOEXEC|O_NONBLOCK);
    struct stat st{};
    if(fd<0||fstat(fd,&st)!=0||!S_ISREG(st.st_mode)||st.st_size<2||st.st_size>static_cast<off_t>(scm::max_file)){
        if(fd>=0)close(fd);samm_menu::notify("Archivo SCM no disponible");return false;
    }
    std::vector<uint8_t> bytes(static_cast<size_t>(st.st_size));size_t used=0;
    while(used<bytes.size()){ssize_t n=read(fd,bytes.data()+used,bytes.size()-used);if(n<0&&errno==EINTR)continue;if(n<=0)break;used+=size_t(n);}
    uint8_t extra=0;const ssize_t tail=read(fd,&extra,1);close(fd);
    scm::Program p;std::string err;
    if(used!=bytes.size()||tail!=0||!scm::parse(bytes,p,err)){
        if(err.empty())err="file changed or read incomplete";
        log(("SCM REJECT "+name+": "+err).c_str());
        if(used==bytes.size()&&tail==0)log(("SCM AUDIT "+name+": "+scm::audit_missing(bytes)).c_str());
        samm_menu::notify(("SCM no compatible: "+err).c_str());return false;
    }
    p.name=name;char msg[160];snprintf(msg,sizeof(msg),"SCM START: %s; reachable=%zu.",name.c_str(),p.code.size());log(msg);
    native_programs.push_back(std::move(p));samm_menu::notify("SCM iniciado; toca el mismo mod para detener");return true;
}
void native_program_tick(){
    const uint64_t now=static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count());
    for(auto& p:native_programs)if(!p.done){
        scm::tick(p,now,&scm_dispatch,session_mutex);
        if(p.done){
            if(p.camera)restore_scm_camera();
            if(p.player_control)restore_scm_player_control();
            char msg[256];snprintf(msg,sizeof(msg),"SCM %s: %s; steps=%u; IP=0x%zX; %s",p.fault?"FAIL":"END",p.name.c_str(),p.steps,p.pc,p.error.c_str());log(msg);
            samm_menu::notify(p.fault?"SCM detenido: consulta informe":"PASS: SCM terminado");
        }
    }
}
void draw(){
    if(original_draw)original_draw();
    if(attempted.load()){
        if(scheduled_handle&&!scheduler_reported){
            ++frames;
            if(*idle==scheduled_handle){
                log(scheduled_platform_pass&&wait1_seen&&wait2_seen&&locals_preserved&&completion_seen?"PASS: full synthetic scheduler / WAIT / local persistence sequence.":"OBSERVED: script returned to idle; full sequence not confirmed.");
                char buf[160];snprintf(buf,sizeof(buf),"Scheduler observation: HUD=%u, all command hooks=%u, synthetic hooks=%u.",frames,observed_commands,scheduler_hits);log(buf);
                log_process_counts();
                scheduled_handle=nullptr;scheduler_reported=true;
            }else if(frames>=900){
                char buf[160];snprintf(buf,sizeof(buf),"INCONCLUSIVE: scheduler observation expired; HUD=%u, all command hooks=%u, synthetic hooks=%u.",frames,observed_commands,scheduler_hits);log(buf);
                log_process_counts();
                // Do not dereference or force-terminate an unverified/recycled script handle.
                scheduled_handle=nullptr;scheduler_reported=true;
            }
        }
        return;
    }
    if(!active||!idle||!*active||!*idle)return;
    bool expected=false;if(!attempted.compare_exchange_strong(expected,true))return;
    log("HUD reached; starting controlled CLEO opcode test.");
    void* s=start_script(script);
    if(!s){log("FAIL: StartNewScript returned null.");return;}
    if(read_ip(s)!=script){log("INCONCLUSIVE: unexpected IP layout; no manual VM calls.");return;}
    manual_handle=s;
    command(s);
    if(!manual_nop_hook){log("BLOCKED: hook did not intercept the native NOP; no custom opcode executed.");manual_handle=nullptr;write_ip(s,terminate);original_command(s);return;}
    if(read_ip(s)!=script+2){log("FAIL: native NOP failed.");manual_handle=nullptr;write_ip(s,terminate);original_command(s);return;}
    log("PASS: native NOP advanced IP.");
    // Call the installed entry, not the hook directly, to verify real interception.
    command(s);
    manual_handle=nullptr;
    if(!manual_pass){log("FAIL: custom CLEO opcode was not successfully handled.");return;}
    if(read_ip(s)!=script+7){log("FAIL: unexpected IP after CLEO opcode.");write_ip(s,terminate);original_command(s);return;}
    original_command(s);
    if(*idle!=s){log("INCONCLUSIVE: termination did not restore idle head.");return;}
    log("PASS: native termination after CLEO opcode.");
    if(!process_stub||!original_process){log("BLOCKED: scheduler Process hook unavailable; WAIT test not queued.");return;}
    scheduled_handle=start_script(scheduled);
    if(!scheduled_handle){log("FAIL: scheduler test could not start.");return;}
    if(read_ip(scheduled_handle)!=scheduled){scheduled_handle=nullptr;log("INCONCLUSIVE: scheduler test IP mismatch.");return;}
    log(*active==scheduled_handle?"Scheduler test queued at active head; WAIT 500, WAIT 500, TERMINATE.":"Scheduler test queued; not at active head; WAIT 500, WAIT 500, TERMINATE.");
}
__attribute__((constructor)) void init(){
    const char* path=getenv("ML_PLUGIN_DIR");
    if(path&&*path){plugin_dir()=path;report_path()=std::string(path)+"/samm-cleo-test.log";if(FILE* f=fopen(report_path().c_str(),"w"))fclose(f);}
    log("SAMM CLEO ARM64 v1.2.2; batch static pack audit and native SCM bridge.");
    void* game=dlopen("libGame.so",RTLD_NOW|RTLD_NOLOAD);
    void* loader=dlopen("libmodloader.so",RTLD_NOW|RTLD_NOLOAD);
    if(!game||!loader){log("BLOCKED: game or Mod Loader not loaded.");return;}
    const uint8_t st[]={0x2a,0x21,0x00,0xf0,0xe8,0x03,0x00,0xaa,0x4a,0x0d,0x41,0xf9,0x40,0x01,0x40,0xf9};
    const uint8_t pc[]={0x28,0x21,0x00,0xf0,0x2b,0x21,0x00,0xf0,0x08,0xad,0x41,0xf9,0x09,0x10,0x40,0xf9};
    const uint8_t hd[]={0xfd,0x7b,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0xfd,0x03,0x00,0x91,0x28,0x19,0x00,0x90};
    start_script=checked<Start>(game,"_ZN11CTheScripts14StartNewScriptEPh",0x412130,st,sizeof(st));
    command=checked<Command>(game,"_ZN14CRunningScript17ProcessOneCommandEv",0x412f00,pc,sizeof(pc));
    const uint8_t gv[]={0x0a,0x10,0x40,0xf9,0xe8,0x03,0x1f,0xaa,0xeb,0x03,0x0a,0xaa,0x69,0x15,0x40,0x38};
    get_var=checked<Var>(game,"_ZN14CRunningScript26GetPointerToScriptVariableEh",0x410c5c,gv,sizeof(gv));
    auto hud=checked<Draw>(game,"_ZN4CHud4DrawEv",0x513f10,hd,sizeof(hd));
    active=checked<void**>(game,"_ZN11CTheScripts14pActiveScriptsE",0x994068,nullptr,0);
    idle=checked<void**>(game,"_ZN11CTheScripts12pIdleScriptsE",0x994070,nullptr,0);
    if(!start_script||!command||!get_var||!hud||!active||!idle)return;
    const char* text_name="_ZN5CText3GetEPKc";
    log(inspect_process_symbol(game,text_name)?"FXT ABI: CText::Get symbol found; engine text hook not enabled.":"FXT ABI: CText::Get symbol unavailable; menu dictionary only.");
    const char* jni_name="_Z24NVThreadGetCurrentJNIEnvv";
    if(inspect_process_symbol(game,jni_name))samm_menu::get_env=reinterpret_cast<samm_menu::EnvGetter>(dlsym(game,jni_name));
    else log("MENU: game JNI accessor not available.");
    // Reuse Mod Loader's initialized ShadowHook instance; do not install a second hook library.
    auto hook=reinterpret_cast<Hook>(dlsym(loader,"shadowhook_hook_sym_name"));
    if(!hook){log("BLOCKED: Mod Loader does not export shadowhook_hook_sym_name.");return;}
    void* cmd_hook=hook("libGame.so","_ZN14CRunningScript17ProcessOneCommandEv",reinterpret_cast<void*>(&hooked_command),reinterpret_cast<void**>(&original_command));
    if(!cmd_hook||!original_command){log("BLOCKED: could not install opcode hook.");return;}
    log("Opcode hook installed (only synthetic script is intercepted).");
    const char* running_name="_ZN14CRunningScript7ProcessEv";
    const uint8_t rp[]={0xfd,0x7b,0xba,0xa9,0xfc,0x6f,0x01,0xa9,0xfa,0x67,0x02,0xa9,0xf8,0x5f,0x03,0xa9};
    if(checked<Process>(game,running_name,0x41285c,rp,sizeof(rp))&&inspect_process_symbol(game,running_name)){
        process_stub=hook("libGame.so",running_name,reinterpret_cast<void*>(&hooked_process),reinterpret_cast<void**>(&original_process));
        log(process_stub&&original_process?"RunningScript::Process hook installed.":"OPTIONAL: RunningScript::Process hook not installed.");
    }
    const char* global_name="_ZN11CTheScripts7ProcessEv";
    const uint8_t gp[]={0xff,0x43,0x02,0xd1,0xea,0x13,0x00,0xfd,0xe9,0x23,0x03,0x6d,0xfd,0x7b,0x04,0xa9};
    if(checked<Draw>(game,global_name,0x41233c,gp,sizeof(gp))&&inspect_process_symbol(game,global_name)){
        scripts_process_stub=hook("libGame.so",global_name,reinterpret_cast<void*>(&hooked_scripts_process),reinterpret_cast<void**>(&original_scripts_process));
        log(scripts_process_stub&&original_scripts_process?"CTheScripts::Process hook installed.":"OPTIONAL: CTheScripts::Process hook not installed.");
    }
    hook_stub=hook("libGame.so","_ZN4CHud4DrawEv",reinterpret_cast<void*>(&draw),reinterpret_cast<void**>(&original_draw));
    if(!hook_stub||!original_draw){log("BLOCKED: could not install HUD test hook.");return;}
    log("HUD hook installed; open gameplay to run the synthetic test.");
}
}
