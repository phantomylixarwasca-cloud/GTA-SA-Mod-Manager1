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
struct Spec { uint16_t opcode; uint8_t argc; bool cond; uint16_t local_required; uint16_t globals; };
inline const Spec* spec(uint16_t op){
    // argc, condition flag, required local positions, allowed read-only global positions.
    static constexpr Spec table[]={
      {0x0256,1,true,0,1},{0x00df,1,true,0,1},{0x00dd,2,true,0,1},
      {0x047a,1,true,0,1},{0x04c8,1,true,0,1},{0x04a7,1,true,0,1},
      {0x03c0,2,false,2,1},{0x02e3,2,false,2,0},{0x0011,2,false,1,0},
      {0x0092,2,false,3,0},{0x0029,2,true,1,0},{0x0019,2,true,1,0},
      {0x0039,2,true,1,0},{0x0006,2,false,1,0},{0x0007,2,false,1,0},
      {0x000a,2,false,1,0},{0x000e,2,false,1,0},{0x000b,2,false,1,0},
      {0x000f,2,false,1,0},{0x000d,2,false,1,0},{0x0013,2,false,1,0},
      {0x0922,4,false,0,0},{0x067c,9,false,0,1},{0x04c4,7,false,112,1},
      {0x0936,8,false,0,0},{0x02eb,0,false,0,0},
      {0x0247,1,false,0,0},{0x0248,1,true,0,0},
      {0x0611,2,true,0,1},{0x0a52,1,true,0,0},
      {0x0819,2,false,2,1},{0x077e,1,false,1,0},{0x00a0,4,false,14,1},
      {0x01b6,1,false,0,0},{0x01b7,0,false,0,0},{0x00c0,2,false,0,0}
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
    bool or_mode=false,condition=false,done=false,fault=false,camera=false;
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
        else{char msg[48];snprintf(msg,sizeof(msg),"unsupported opcode %04X",unsigned(ins.raw));return fail(at,msg);}
        if((ins.raw&0x8000)&&!ins.condition)return fail(at,"negated non-condition");
        for(unsigned k=0;k<n;k++){
            Operand a;if(!operand(b,p,a))return fail(at,"invalid operand");
            if(a.type==3&&!local(a))return fail(at,"local index outside range");
            if(s){
                if((s->local_required&(1u<<k))&&!local(a))return fail(at,"expected local variable");
                if(a.type==2&&(!(s->globals&(1u<<k))||(a.value!=8&&a.value!=12)))return fail(at,"global outside player read profile");
                if((a.type==9||a.type==14)&&op!=0x0611)return fail(at,"string outside native profile");
            }
            ins.args.push_back(a);
        }
        if((op==0x0011||op==0x0013||op==0x0092)&&!(local(ins.args[1])||ins.args[1].type==6))return fail(at,"invalid float source");
        if(op==0x0001&&(!integer(ins.args[0])||(literal(ins.args[0])&&(ins.args[0].value<0||ins.args[0].value>60000))))return fail(at,"invalid WAIT");
        if(op==0x00d6&&(!literal(ins.args[0])||ins.args[0].value<0||(ins.args[0].value>7&&(ins.args[0].value<21||ins.args[0].value>27))))return fail(at,"invalid IF");
        if(op==0x03a4&&(ins.args[0].type!=9&&ins.args[0].type!=14))return fail(at,"invalid script name");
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
        if(op==0x0922||op==0x067c||op==0x0936)tmp.camera=true;
        tmp.code.emplace(at,std::move(ins));
    }
    output=std::move(tmp);error.clear();return true;
}
using Dispatch=bool(*)(const Instruction&,std::array<int32_t,local_count>&,bool&);
inline int32_t value(const Program& p,const Operand& a){return a.type==3?p.regs[size_t(a.value)]:a.value;}
inline void tick(Program& p,uint64_t now,Dispatch dispatch,std::map<int32_t,int32_t>& shared){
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
        if(ins.op==0x0011||ins.op==0x0013||ins.op==0x0092){
            if(!local(ins.args[0])||!(local(ins.args[1])||ins.args[1].type==6)){stop("invalid local float arithmetic");return;}
            size_t dst=size_t(ins.args[0].value);
            int32_t rhs=value(p,ins.args[1]);float a=0,b=0;
            std::memcpy(&a,&p.regs[dst],4);std::memcpy(&b,&rhs,4);
            if(ins.op==0x0092){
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
            case 0x0dd5:p.regs[size_t(ins.args[0].value)]=1;break;
            case 0x0ddc:{int32_t k=value(p,ins.args[0]);if(shared.size()>=256&&!shared.count(k)){stop("shared store full");return;}shared[k]=value(p,ins.args[1]);break;}
            case 0x0ddd:{auto x=shared.find(value(p,ins.args[1]));p.regs[size_t(ins.args[0].value)]=x==shared.end()?0:x->second;break;}
            case 0x4e:p.done=true;break;
            default:stop("unhandled instruction");return;
        }
    }
}
}
