#pragma once
#include <array>
#include <cstdint>
#include <cstddef>
#include <cstring>
#include <cstdio>
#include <cmath>
#include <map>
#include <vector>
#include <string>
#include <utility>
#include <algorithm>

// Native SCM bridge: no external pointer, address, or arbitrary machine-code opcode.
namespace scm {
constexpr size_t max_file=1024*1024,max_instructions=32768,local_count=34;
struct Spec { uint16_t opcode; uint8_t argc; bool cond; uint16_t local_required; uint16_t globals; uint16_t strings=0,players=0,groups=0; };
inline const Spec* spec(uint16_t op){
    // argc, condition flag, required local positions, allowed read-only global positions.
    static constexpr Spec table[]={
      {0x0256,1,true,0,1,0,1},{0x00df,1,true,0,1},{0x00dd,2,true,0,1},
      {0x047a,1,true,0,1},{0x04c8,1,true,0,1},{0x04a7,1,true,0,1},
      {0x03c0,2,false,2,1},{0x02e3,2,false,2,0},{0x0011,2,false,1,0},
      {0x0092,2,false,3,0},{0x0029,2,true,1,0},{0x0019,2,true,1,0},
      {0x0039,2,true,1,0},{0x0006,2,false,1,0},{0x0007,2,false,1,0},
      {0x000a,2,false,1,0},{0x000e,2,false,1,0},{0x000b,2,false,1,0},
      {0x000f,2,false,1,0},{0x0013,2,false,1,0},
      {0x0922,4,false,0,0},{0x067c,9,false,0,1},{0x04c4,7,false,112,1},
      {0x0936,8,false,0,0},{0x02eb,0,false,0,0},
      {0x0247,1,false,0,0},{0x0248,1,true,0,0},
      {0x0611,2,true,0,1,2},{0x0a52,1,true,0,0},
      {0x0819,2,false,2,1},{0x077e,1,false,1,0},{0x00a0,4,false,14,1},
      {0x01b6,1,false,0,0},{0x01b7,0,false,0,0},{0x00c0,2,false,0,0},
      {0x03ee,1,true,0,1,0,1,0},
      {0x0107,5,false,16,0,0,0,0},
      {0x0108,1,false,0,0,0,0,0},
      {0x015f,6,false,0,0,0,0,0},
      {0x0160,4,false,0,0,0,0,0},
      {0x02d8,2,true,0,1,0,0,0},
      {0x0400,7,false,112,0,0,0,0},
      {0x070a,10,false,0,1,384,0,0},
      {0x001b,2,true,2,0,0,0,0},
      {0x01b4,2,false,0,1,0,1,0},
      {0x0373,0,false,0,0,0,0,0},
      {0x0a51,1,true,0,0,0,0,0},
      {0x0a5a,2,false,2,0,0,0,0},
      {0x0a69,1,false,0,0,1,0,0},
      {0x0a6a,2,false,0,0,1,0,0},
      {0x0a6b,1,false,0,0,0,0,0},
      {0x0085,2,false,3,0,0,0,0},
      {0x0087,2,false,3,0,0,0,0},
      {0x005a,2,false,3,0,0,0,0},
      {0x0012,2,false,1,0,0,0,0},
      {0x0023,2,true,2,0,0,0,0},
      {0x003b,2,true,3,0,0,0,0},
      {0x00a1,4,false,0,1,0,0,0},
      {0x00a5,5,false,16,0,0,0,0},
      {0x00a6,1,false,0,0,0,0,0},
      {0x0117,1,true,0,1,0,1,0},
      {0x0172,2,false,2,1,0,0,0},
      {0x0175,2,false,0,0,0,0,0},
      {0x01c3,1,false,0,0,0,0,0},
      {0x01e5,4,false,0,0,1,0,0},
      {0x020a,2,false,0,0,0,0,0},
      {0x0249,1,false,0,0,0,0,0},
      {0x033e,3,false,0,0,4,0,0},
      {0x033f,2,false,0,0,0,0,0},
      {0x0340,4,false,0,0,0,0,0},
      {0x0342,1,false,0,0,0,0,0},
      {0x038b,0,false,0,0,0,0,0},
      {0x03d5,1,false,0,0,1,0,0},
      {0x03e5,1,false,0,0,1,0,0},
      {0x03e6,0,false,0,0,0,0,0},
      {0x03f0,1,false,0,0,0,0,0},
      {0x0575,2,false,0,1,0,0,0},
      {0x0741,1,true,0,1,0,0,0},
      {0x07e4,7,false,126,0,0,0,0},
      {0x081f,1,true,0,0,0,0,0},
      {0x092b,3,false,4,1,0,0,1},
      {0x056d,1,true,0,0,0,0,0},
      {0x0860,2,false,0,1,0,0,0},
      {0x0a0c,1,true,0,1,0,1,0},
      {0x08d4,9,false,256,0,1,0,0},
      {0x08da,1,false,0,0,0,0,0},
      {0x08db,15,false,0,0,32764,0,0},
      {0x090e,2,false,0,0,0,0,0},
      {0x0512,1,false,0,0,1,0,0},
      {0x0021,2,true,1,0,0,0,0},
      {0x001d,2,true,3,0,0,0,0},
      {0x015a,0,false,0,0,0,0,0},
      {0x016f,10,false,0,0,0,0,0},
      {0x0173,2,false,0,1,0,0,0},
      {0x01c2,1,false,0,1,0,0,0},
      {0x0208,3,false,4,0,0,0,0},
      {0x023c,2,false,0,0,2,0,0},
      {0x023d,1,true,0,0,0,0,0},
      {0x0296,1,false,0,0,0,0,0},
      {0x04ad,1,true,0,1,0,0,0},
      {0x0665,2,false,2,1,0,0,0},
      {0x09c7,2,false,0,1,0,1,0},
      {0x070d,1,false,0,1,0,1,0},
      {0x075d,1,false,0,0,1,0,0},
      {0x075e,1,false,0,0,1,0,0},
      {0x075f,1,false,1,0,0,0,0},
      {0x0760,2,false,2,0,0,0,0},
      {0x0783,3,false,4,0,0,0,0},
      {0x0793,0,false,0,0,0,0,0},
      {0x0794,0,false,0,0,0,0,0},
      {0x087c,0,false,0,0,0,0,0},
      {0x08d7,2,false,2,0,0,0,0},
      {0x02a9,2,false,0,1,0,0,0},
      {0x0063,2,false,3,0,0,0,0},
      {0x0818,1,true,0,1,0,0,0},
      {0x083c,4,false,0,1,0,0,0},
      {0x083d,4,false,14,1,0,0,0},
      {0x00e1,2,true,0,0,0,0,0},
      {0x009a,6,false,32,0,0,0,0},
      {0x04a3,2,true,1,0},{0x001a,2,true,2,0},{0x008e,2,false,3,0},
      {0x00fe,8,true,0,1},{0x016a,2,false,0,0},{0x04bb,1,false,0,0},
      {0x04ed,1,false,0,0,1},{0x04ee,1,true,0,0,1},{0x04ef,1,false,0,0,1},
      {0x0118,1,true,0,1},{0x0784,4,false,0,1,0,1},
      {0x08b7,2,true,1,0},{0x08bd,2,false,1,0},{0x08c3,2,false,1,0}
    };
    for(const auto& v:table)if(v.opcode==op)return &v;
    return nullptr;
}
inline uint16_t u16(const uint8_t* p){return uint16_t(p[0])|(uint16_t(p[1])<<8);}
inline uint32_t u32(const uint8_t* p){return uint32_t(p[0])|(uint32_t(p[1])<<8)|(uint32_t(p[2])<<16)|(uint32_t(p[3])<<24);}
struct Operand {uint8_t type=0;int32_t value=0;};
struct Instruction {
    uint16_t raw=0,op=0; size_t offset=0,next=0,target=0;
    bool native=false,condition=false;
    std::vector<Operand> args;
    std::vector<uint8_t> bytes;
};
inline bool operand(const std::vector<uint8_t>& b,size_t& p,Operand& out){
    if(p>=b.size())return false;
    const uint8_t t=b[p++];out.type=t;
    size_t n=0;
    switch(t){case 1:case 6:n=4;break;case 2:case 3:case 5:n=2;break;case 4:n=1;break;case 9:n=8;break;case 14:if(p>=b.size())return false;n=b[p++];if(!n||n>96)return false;break;default:return false;}
    if(n>b.size()-p)return false;
    if(t<=6){
        uint32_t raw=n==1?b[p]:n==2?u16(b.data()+p):u32(b.data()+p);
        if(t==2||t==3)out.value=static_cast<int32_t>(raw);
        else if(t==6){float f=0;std::memcpy(&f,&raw,4);if(!std::isfinite(f))return false;std::memcpy(&out.value,&raw,4);}
        else{const int64_t v=(b[p+n-1]&128)?int64_t(raw)-(int64_t(1)<<(8*n)):int64_t(raw);out.value=static_cast<int32_t>(v);}
    }
    p+=n;return true;
}
inline bool literal(const Operand& a){return a.type==1||a.type==4||a.type==5;}
inline bool local(const Operand& a){return a.type==3&&a.value>=0&&size_t(a.value)<local_count;}
inline bool integer(const Operand& a){return literal(a)||local(a);}
struct Program{
    std::map<size_t,Instruction> code;
    std::array<int32_t,local_count> regs{};
    std::vector<size_t> stack;
    std::string name,error;
    size_t pc=0;
    uint64_t wake=0,last=0;
    unsigned remaining=0,steps=0;
    bool or_mode=false,condition=false,done=false,fault=false,camera=false,player_control=false,shop=false;
};
inline bool parse(const std::vector<uint8_t>& b,Program& output,std::string& error){
    if(b.size()<2||b.size()>max_file){error="invalid size";return false;}
    Program tmp;std::vector<size_t> pending{0};std::vector<int32_t> owner(b.size(),-1);
    auto fail=[&](size_t at,const char* why){char msg[128];snprintf(msg,sizeof(msg),"offset 0x%zX: %s",at,why);error=msg;return false;};
    while(!pending.empty()){
        const size_t at=pending.back();pending.pop_back();
        if(tmp.code.count(at))continue;
        if(at>=b.size()||b.size()-at<2||owner[at]>=0||tmp.code.size()>=max_instructions)return fail(at,"invalid or overlapping instruction");
        size_t p=at+2;Instruction ins;ins.offset=at;ins.raw=u16(b.data()+at);ins.op=ins.raw&0x7fff;
        const uint16_t op=ins.op;const Spec* s=spec(op);
        unsigned n=0;
        if(s){n=s->argc;ins.native=true;ins.condition=s->cond;}
        else if(op==0x0000||op==0x004e||op==0x0051)n=0;
        else if(op==0x0001||op==0x0002||op==0x004d||op==0x0050||op==0x00d6||op==0x03a4||op==0x0dd5)n=1;
        else if(op==0x0ddc||op==0x0ddd)n=2;
        else if(op==0x0de0)n=3;
        else if(op==0x0de2)n=1;
        else{char msg[48];snprintf(msg,sizeof(msg),"unsupported opcode %04X",unsigned(ins.raw));return fail(at,msg);}
        if((ins.raw&0x8000)&&!ins.condition)return fail(at,"negated non-condition");
        for(unsigned k=0;k<n;k++){
            Operand a;if(!operand(b,p,a))return fail(at,"invalid operand");
            if(a.type==3&&!local(a))return fail(at,"local index outside range");
            if(s){
                if((s->local_required&(1u<<k))&&!local(a))return fail(at,"expected local variable");
                const bool string_arg=a.type==9||a.type==14;
                if(a.type==2&&(!(s->globals&(1u<<k))||(a.value!=8&&a.value!=12&&!(a.value==44&&(s->groups&(1u<<k))))))return fail(at,"global outside player/group read profile");
                if(string_arg!=bool(s->strings&(1u<<k)))return fail(at,"string operand shape outside native profile");
            }
            ins.args.push_back(a);
        }
        if((op==0x0011||op==0x0013||op==0x0092)&&!(local(ins.args[1])||ins.args[1].type==6))return fail(at,"invalid float source");
        if(op==0x0001&&(!integer(ins.args[0])||(literal(ins.args[0])&&(ins.args[0].value<0||ins.args[0].value>60000))))return fail(at,"invalid WAIT");
        if(op==0x00d6&&(!literal(ins.args[0])||ins.args[0].value<0||(ins.args[0].value>7&&(ins.args[0].value<21||ins.args[0].value>27))))return fail(at,"invalid IF");
        if(op==0x03a4&&(ins.args[0].type!=9&&ins.args[0].type!=14))return fail(at,"invalid script name");
        if((op==0x0de0||op==0x0de2)&&!local(ins.args[0]))return fail(at,"touch output must be local");
        if(op==0x0de0&&(!integer(ins.args[1])||!integer(ins.args[2])))return fail(at,"invalid touch arguments");
        if((op==0x04a3&&!literal(ins.args[1]))||(op==0x001a&&!literal(ins.args[0])))return fail(at,"local comparison requires literal");
        if((op==0x08b7||op==0x08bd||op==0x08c3)&&(!literal(ins.args[1])||ins.args[1].value<0||ins.args[1].value>31))return fail(at,"invalid bit index");
        if(op==0x0dd5&&!local(ins.args[0]))return fail(at,"platform output must be local");
        if(op==0x0ddc&&(!integer(ins.args[0])||!integer(ins.args[1])))return fail(at,"invalid shared variable");
        if(op==0x0ddd&&(!local(ins.args[0])||!integer(ins.args[1])))return fail(at,"invalid shared variable output");
        if(op==2||op==0x4d||op==0x50){
            const auto& a=ins.args[0];
            if(a.type!=1||a.value>=0||-int64_t(a.value)>=int64_t(b.size()))return fail(at,"external or invalid branch");
            ins.target=size_t(-int64_t(a.value));pending.push_back(ins.target);
        }
        if(p-at>192)return fail(at,"instruction too long");
        for(size_t k=at;k<p;k++){if(owner[k]>=0)return fail(at,"overlapping code and branch");owner[k]=static_cast<int32_t>(at);}
        ins.next=p;ins.bytes.assign(b.begin()+at,b.begin()+p);
        if(op!=2&&op!=0x4e&&op!=0x51){if(p>=b.size())return fail(at,"fallthrough outside file");pending.push_back(p);}
        if(op==0x0922||op==0x067c||op==0x0936||op==0x015f||op==0x0160)tmp.camera=true;
        if(op==0x01b4)tmp.player_control=true;
        if(op==0x0a69||op==0x0a6a)tmp.shop=true;
        tmp.code.emplace(at,std::move(ins));
    }
    output=std::move(tmp);error.clear();return true;
}

// Full arity metadata is for diagnostics ONLY, not native execution authorization.
// Source: Sanny Builder Library sa_mobile metadata; no command descriptions embedded.
inline int audit_arity(uint16_t op){
    static constexpr char arity[]=
        "0111222222222222222222222222222222222222222222222222222222222000002222200000010210650000222222222222"
        "2222222222222222222222222222222222222222222222221111116100004406851411440222680000000033300223400000"
        "0000000000000011020202010230000000006666665550000000008888886665122202221100300111000000001000000400"
        "0000000000020000000000000000000D20210100200033030106440012062320554A00222222020300001000222220424511"
        "1100000000000000066666888886866880302110020441002111110150000000000000000000000000044406622120001001"
        "1202091200000055566633214100000611230002000002022022036600000000032400022100012032011100000900000010"
        "0000000000000000000000000000000000000000000000000000000000012011310500001001000552266000000000000100"
        "0001664000000011104611041060200205001622100010003160002000222220050600770000900011000000000010000220"
        "0102022600170000222001022B00003241111100110004812000007000005202114620100020050000000040000000000420"
        "4000006049821023151200002023042110011032010111000061006051022003340101133112111701140000201010011101"
        "0000021110031200000002207000000700000100000020012030011000020200200612203232000000001000020000202101"
        "0000000430022145000020038121100022602555666300100000200020001212300102005120000000000062246101010122"
        "222222225C21020070007100100000502167091222100202212326810682011111008004D210702032060030157000210012"
        "0005622222100000002000002000000000000000006201000002002010112000020000000222230214202000111050102200"
        "00000010012200022060100000002011000021140441584422200220A0000010022322133211220112430205094620033464"
        "6410002000000202111002222677777799999916394000220512023331102231071005222222222000322211539822000000"
        "002200212006101110222322000412222112220557A7A7A00024202409779772285851114321133000000003228800000042"
        "0209551222222911853200437B232AB521041170000112200911600022211642232321112222210104008010120200554221"
        "29A21134400A2271002000220002304402231687221101120002206801260133029A23322810050000611111221100020022"
        "3300224000111033221052234070213420021010002241000000410433611202200214022000000221121105555402022600"
        "1002072200440214240072263000002451140532300251320101E020005100209290G4231220521110140112152000006001"
        "2232033044422224111100000120232205203242002021004051110110000II12280210402220203200324B2460020020002"
        "3001205270312232110114020111222222222222222222242104000003219032231F41155117952122172156242210041222"
        "010212005222220010211032102222107662804120203503004111000086082201202210122352225121401100124441C143"
        "2200912211100311004101112042220041212702211332300120302110213012A21160121222111420325222811241017106"
        "210202622002111006521033011052E117112102121402102122000112130120001132241010233011226192221222431202"
        "2110117112120501012121715100112010200000011111121123352322220014412122214504121122222222222222222387"
        "01101"
    ;
    if(op<sizeof(arity)-1){char c=arity[op];return c>='0'&&c<='9'?c-'0':c>='A'&&c<='Z'?c-'A'+10:-1;}
    switch(op){
        case 0x0dd0:case 0x0dd1:case 0x0dd3:case 0x0dd4:case 0x0ddc:case 0x0ddd:case 0x0de3:case 0x0df2:case 0x0df4:return 2;
        case 0x0dd2:case 0x0dd5:case 0x0dd6:case 0x0dd7:case 0x0de2:case 0x0df5:case 0x0df6:return 1;
        case 0x0dd8:return 4;case 0x0dd9:case 0x0de1:return 5;
        case 0x0dda:case 0x0ddb:case 0x0de0:return 3;case 0x0df3:return 0;
        default:return -1;
    }
}
inline bool skip_audit_operand(const std::vector<uint8_t>& b,size_t& p){
    if(p>=b.size())return false;
    auto t=b[p++];size_t n=0;
    switch(t){case 1:case 6:n=4;break;case 2:case 3:case 5:case 10:case 11:case 16:case 17:n=2;break;case 4:n=1;break;case 7:case 8:case 12:case 13:case 18:case 19:n=6;break;case 9:n=8;break;case 15:n=16;break;case 14:if(p>=b.size())return false;n=b[p++];break;default:return false;}
    if(n>b.size()-p)return false;
    p+=n;return true;
}
inline bool supported_opcode(uint16_t op){
    return spec(op)||op==0||op==1||op==2||op==0x4d||op==0x4e||op==0x50||op==0x51||op==0xd6||op==0x3a4||op==0xdd5||op==0xddc||op==0xddd||op==0xde0||op==0xde2;
}
inline std::string audit_missing(const std::vector<uint8_t>& b){
    std::vector<size_t> pending{0};
    std::vector<uint8_t> seen(b.size()),owned(b.size());
    std::map<uint16_t,unsigned> missing;
    unsigned unresolved=0,decoded=0;
    while(!pending.empty()&&decoded<max_instructions){
        size_t at=pending.back();pending.pop_back();
        if(at>=b.size()||b.size()-at<2){++unresolved;continue;}
        if(seen[at])continue;
        seen[at]=1;
        if(owned[at]){++unresolved;continue;}
        uint16_t op=u16(b.data()+at)&0x7fff;
        if(!supported_opcode(op))++missing[op];
        const int n=audit_arity(op);
        if(n<0){++unresolved;continue;}
        size_t p=at+2;bool valid=true;
        for(int k=0;k<n;k++)if(!skip_audit_operand(b,p)){valid=false;break;}
        if(!valid){++unresolved;continue;}
        for(size_t k=at;k<p;k++)if(owned[k]){valid=false;break;}
        if(!valid){++unresolved;continue;}
        for(size_t k=at;k<p;k++)owned[k]=1;
        ++decoded;
        if(op==2||op==0x4d||op==0x50){
            if(p==at+7&&b[at+2]==1){
                uint32_t v=u32(b.data()+at+3);
                if(v&0x80000000u)pending.push_back(size_t(uint32_t(0)-v));else ++unresolved;
            }else ++unresolved;
        }
        if(op!=2&&op!=0x4e&&op!=0x51)pending.push_back(p);
    }
    char buf[96];snprintf(buf,sizeof(buf),"decoded=%u unresolved=%u missing=",decoded,unresolved);
    std::string report(buf);
    for(const auto& item:missing){snprintf(buf,sizeof(buf),"%04X(%u) ",unsigned(item.first),item.second);report+=buf;}
    if(missing.empty())report+="none by opcode; operand/runtime checks still apply";
    return report;
}

using Dispatch=bool(*)(const Instruction&,std::array<int32_t,local_count>&,bool&);
inline int32_t value(const Program& p,const Operand& a){return a.type==3?p.regs[size_t(a.value)]:a.value;}
using Input=bool(*)(unsigned point,unsigned min_ms,bool& state);
inline void tick(Program& p,uint64_t now,Dispatch dispatch,std::map<int32_t,int32_t>& shared,Input input=nullptr){
    if(p.done||now<p.wake)return;
    if(p.last){uint32_t dt=static_cast<uint32_t>(std::min<uint64_t>(now-p.last,1000));for(size_t i=32;i<34;i++){uint32_t v=0;std::memcpy(&v,&p.regs[i],4);v+=dt;std::memcpy(&p.regs[i],&v,4);}}
    p.last=now;
    auto stop=[&](const char* msg){p.fault=true;p.done=true;p.error=msg;};
    for(unsigned budget=0;budget<24&&!p.done;budget++){
        auto it=p.code.find(p.pc);if(it==p.code.end()){stop("IP outside validated code");return;}
        const Instruction& ins=it->second;p.pc=ins.next;++p.steps;
        if(p.remaining&&!ins.condition){stop("incomplete IF");return;}
        // Preserve legacy scripts' local arithmetic without delegating a
        // global-variable opcode whose operand is encoded as a local.
        if(ins.op==0x04a3||ins.op==0x001a||ins.op==0x08b7){
            if(!p.remaining){stop("condition without IF");return;}
            bool cond=ins.op==0x04a3?value(p,ins.args[0])==value(p,ins.args[1]):ins.op==0x001a?value(p,ins.args[0])>value(p,ins.args[1]):(uint32_t(value(p,ins.args[0]))&(uint32_t(1)<<unsigned(ins.args[1].value)))!=0;
            if(ins.raw&0x8000)cond=!cond;
            p.condition=p.or_mode?(p.condition||cond):(p.condition&&cond);--p.remaining;continue;
        }
        if(ins.op==0x08bd||ins.op==0x08c3){
            uint32_t bits=uint32_t(value(p,ins.args[0])),mask=uint32_t(1)<<unsigned(ins.args[1].value);
            bits=ins.op==0x08bd?bits|mask:bits&~mask;std::memcpy(&p.regs[size_t(ins.args[0].value)],&bits,4);continue;
        }
        if(ins.op==0x0011||ins.op==0x0013||ins.op==0x0092||ins.op==0x008e){
            if(!local(ins.args[0])||!(local(ins.args[1])||ins.args[1].type==6)){stop("invalid local float arithmetic");return;}
            size_t dst=size_t(ins.args[0].value);
            int32_t rhs=value(p,ins.args[1]);float a=0,b=0;
            std::memcpy(&a,&p.regs[dst],4);std::memcpy(&b,&rhs,4);
            if(ins.op==0x0092||ins.op==0x008e){
                if(!std::isfinite(b)||double(b)<-2147483648.0||double(b)>=2147483648.0){stop("float conversion outside int32");return;}
                p.regs[dst]=static_cast<int32_t>(b);
            }else{
                float r=a*b;if(!std::isfinite(r)){stop("nonfinite float result");return;}
                std::memcpy(&p.regs[dst],&r,4);
            }
            continue;
        }
        if(ins.native){
            bool cond=false;
            if(ins.condition&&!p.remaining){stop("condition without IF");return;}
            if(!dispatch||!dispatch(ins,p.regs,cond)){stop("native dispatcher rejected instruction");return;}
            if(ins.condition){p.condition=p.or_mode?(p.condition||cond):(p.condition&&cond);--p.remaining;}
            continue;
        }
        switch(ins.op){
            case 0:case 0x03a4:break;
            case 1:{int32_t ms=value(p,ins.args[0]);if(ms<0||ms>60000){stop("WAIT outside range");return;}p.wake=now+uint32_t(ms);return;}
            case 0x00d6:{unsigned mode=unsigned(ins.args[0].value);p.or_mode=mode>=21;p.condition=!p.or_mode;p.remaining=p.or_mode?mode-19:mode+1;break;}
            case 2:p.pc=ins.target;break;
            case 0x4d:if(!p.condition)p.pc=ins.target;break;
            case 0x50:if(p.stack.size()>=16){stop("call stack exhausted");return;}p.stack.push_back(p.pc);p.pc=ins.target;break;
            case 0x51:if(p.stack.empty()){stop("RETURN without call");return;}p.pc=p.stack.back();p.stack.pop_back();break;
            case 0x0de0:case 0x0de2:{
                int32_t point=ins.op==0x0de0?value(p,ins.args[1]):0,ms=ins.op==0x0de0?value(p,ins.args[2]):0;bool state=false;
                if((ins.op==0x0de0&&(point<1||point>9))||ms<0||ms>60000||!input||!input(unsigned(point),unsigned(ms),state)){stop("touch input unavailable or invalid");return;}
                p.regs[size_t(ins.args[0].value)]=state?1:0;break;
            }
            case 0x0dd5:p.regs[size_t(ins.args[0].value)]=1;break;
            case 0x0ddc:{int32_t k=value(p,ins.args[0]);if(shared.size()>=256&&!shared.count(k)){stop("shared store full");return;}shared[k]=value(p,ins.args[1]);break;}
            case 0x0ddd:{auto x=shared.find(value(p,ins.args[1]));p.regs[size_t(ins.args[0].value)]=x==shared.end()?0:x->second;break;}
            case 0x4e:p.done=true;break;
            default:stop("unhandled instruction");return;
        }
    }
}
}
