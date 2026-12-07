#pragma once
#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>
#include <map>

namespace samm {
constexpr size_t max_bytes=4096, max_ops=256, max_locals=32;
enum class Kind { Nop, Wait, Platform, Area, Weather, ReleaseWeather, Time, Name, SetLocal, If, Greater, GreaterEqual, NotGreater, NotGreaterEqual, JumpFalse, Jump, MutexSet, MutexGet, End };
struct Op { Kind kind; uint32_t arg; int32_t value=0; bool key_local=false,value_local=false; };
struct IntOperand { int32_t value=0; bool local=false; };
inline uint16_t u16(const uint8_t* p){return uint16_t(p[0])|(uint16_t(p[1])<<8);}
inline uint32_t u32(const uint8_t* p){return uint32_t(p[0])|(uint32_t(p[1])<<8)|(uint32_t(p[2])<<16)|(uint32_t(p[3])<<24);}
inline bool read_int(const uint8_t* p,size_t n,size_t& i,IntOperand& out){
    if(i>=n)return false;
    const auto type=p[i++];
    const size_t width=type==1?4:type==4?1:(type==5||type==3)?2:0;
    if(!width||n-i<width)return false;
    const uint32_t bits=width==1?p[i]:width==2?u16(p+i):u32(p+i);
    if(type==3){
        if(bits>=max_locals)return false;
        out={static_cast<int32_t>(bits),true};
    }else{
        const int64_t value=(p[i+width-1]&0x80)?int64_t(bits)-(int64_t(1)<<(width*8)):int64_t(bits);
        out={static_cast<int32_t>(value),false};
    }
    i+=width;return true;
}
using MutexStore=std::map<int32_t,int32_t>;
inline bool parse(const uint8_t* p,size_t n,std::vector<Op>& output,const char*& error){
    output.clear(); error="invalid size";
    if(!p||n<2||n>max_bytes)return false;
    std::vector<Op> tmp;std::vector<size_t> offsets;std::vector<bool> entry;size_t i=0;uint32_t wait_total=0;
    unsigned remaining=0;bool need_branch=false;
    while(i<n){
        if(tmp.size()>=max_ops||n-i<2){error="instruction limit or truncated opcode";return false;}
        offsets.push_back(i);entry.push_back(!remaining&&!need_branch);
        const uint16_t opcode=u16(p+i);i+=2;
        const bool cmp=opcode==0x0019||opcode==0x0029||opcode==0x8019||opcode==0x8029;
        if((remaining&&!cmp)||(need_branch&&!remaining&&opcode!=0x004d)||(!remaining&&cmp)||(!need_branch&&opcode==0x004d)){
            error="invalid structured IF sequence";return false;
        }
        if(opcode==0){tmp.push_back({Kind::Nop,0});}
        else if(opcode==0x0001){
            if(i>=n){error="WAIT operand missing";return false;}
            const uint8_t type=p[i++];
            const size_t width=type==1?4:type==4?1:type==5?2:0;
            if(!width||n-i<width){error="WAIT requires int8, int16 or int32 literal";return false;}
            // Reject negative signed literals before decoding as unsigned.
            if(p[i+width-1]&0x80){error="WAIT negative literal";return false;}
            const uint32_t ms=width==1?p[i]:width==2?u16(p+i):u32(p+i);
            i+=width;
            if(ms>10000||wait_total>30000-ms){error="WAIT exceeds bounds";return false;}
            wait_total+=ms;tmp.push_back({Kind::Wait,ms});
        }else if(opcode==0x03a4){
            if(i>=n){error="SCRIPT_NAME missing operand";return false;}
            const uint8_t type=p[i++];
            size_t length=8;
            if(type==14){
                if(i>=n){error="SCRIPT_NAME missing string length";return false;}
                length=p[i++];
                if(!length||length>64){error="SCRIPT_NAME length outside profile";return false;}
            }else if(type!=9){error="SCRIPT_NAME requires fixed or variable string literal";return false;}
            if(n-i<length){error="SCRIPT_NAME truncated";return false;}
            i+=length;tmp.push_back({Kind::Name,0});
        }else if(opcode==0x00d6){
            if(n-i<2||p[i]!=4){error="IF requires int8 mode";return false;}
            const unsigned mode=p[i+1];i+=2;
            if(mode>7&&(mode<21||mode>27)){error="IF mode outside supported range";return false;}
            remaining=mode<=7?mode+1:mode-19;need_branch=true;
            tmp.push_back({Kind::If,mode});
        }else if(opcode==0x004d||opcode==0x0002){
            if(n-i<5||p[i]!=1){error="jump requires int32 label";return false;}
            const uint32_t bits=u32(p+i+1);i+=5;
            if(!(bits&0x80000000u)){error="only negative script-local labels allowed";return false;}
            const uint32_t target=uint32_t(0)-bits;
            if(target>=n){error="jump target outside file";return false;}
            tmp.push_back({opcode==0x004d?Kind::JumpFalse:Kind::Jump,target});need_branch=false;
        }else if(opcode==0x0006||cmp){
            if(n-i<4||p[i]!=3){error="SET_LOCAL requires local destination";return false;}
            const uint16_t local=u16(p+i+1);i+=3;
            if(local>=max_locals){error="local index outside bounds";return false;}
            const uint8_t type=p[i++];
            const size_t width=type==1?4:type==4?1:type==5?2:0;
            if(!width||n-i<width){error="SET_LOCAL requires integer literal";return false;}
            const uint32_t bits=width==1?p[i]:width==2?u16(p+i):u32(p+i);
            const int64_t signed_value=(p[i+width-1]&0x80)?int64_t(bits)-(int64_t(1)<<(width*8)):int64_t(bits);
            i+=width;
            Kind kind=Kind::SetLocal;
            if(cmp){
                kind=opcode==0x0019?Kind::Greater:opcode==0x0029?Kind::GreaterEqual:
                    opcode==0x8019?Kind::NotGreater:Kind::NotGreaterEqual;
                --remaining;
            }
            tmp.push_back({kind,local,static_cast<int32_t>(signed_value)});
        }else if(opcode==0x0ddc||opcode==0x0ddd){
            IntOperand first,second;
            if(!read_int(p,n,i,first)||!read_int(p,n,i,second)){
                error="MUTEX requires local or integer operands";return false;
            }
            if(opcode==0x0ddd&&!first.local){error="GET_MUTEX requires local output";return false;}
            if(opcode==0x0ddc)
                tmp.push_back({Kind::MutexSet,static_cast<uint32_t>(first.value),second.value,first.local,second.local});
            else
                tmp.push_back({Kind::MutexGet,static_cast<uint32_t>(first.value),second.value,false,second.local});
        }else if(opcode==0x01b6||opcode==0x00c0){
            IntOperand a,b;
            if(!read_int(p,n,i,a)||a.local||a.value<0||a.value>(opcode==0x01b6?19:23)){
                error="invalid weather/hour literal";return false;
            }
            if(opcode==0x00c0){
                if(!read_int(p,n,i,b)||b.local||b.value<0||b.value>59){error="invalid minute literal";return false;}
                tmp.push_back({Kind::Time,static_cast<uint32_t>(a.value),b.value});
            }else tmp.push_back({Kind::Weather,static_cast<uint32_t>(a.value)});
        }else if(opcode==0x01b7){
            tmp.push_back({Kind::ReleaseWeather,0});
        }else if(opcode==0x0dd5||opcode==0x077e){
            if(n-i<3||p[i]!=3){error="get_platform requires local operand";return false;}
            const uint16_t local=u16(p+i+1);i+=3;
            if(local>=max_locals){error="local index outside bounds";return false;}
            tmp.push_back({opcode==0x077e?Kind::Area:Kind::Platform,local});
        }else if(opcode==0x004e){
            if(i!=n){error="trailing bytes after TERMINATE";return false;}
            tmp.push_back({Kind::End,0});
            for(auto& op:tmp)if(op.kind==Kind::Jump||op.kind==Kind::JumpFalse){
                size_t k=0;while(k<offsets.size()&&offsets[k]!=op.arg)++k;
                if(k==offsets.size()||!entry[k]){error="jump target not a safe instruction boundary";return false;}
                op.arg=static_cast<uint32_t>(k);
            }
            output.swap(tmp);error=nullptr;return true;
        }else{error="unsupported opcode";return false;}
    }
    error="missing TERMINATE";return false;
}
struct Vm {
    std::vector<Op> ops;
    std::array<int32_t,max_locals> locals{};
    size_t pc=0;uint64_t wake=0;unsigned yields=0,platforms=0,nops=0;
    bool done=false,waiting=false,fault=false,condition=false,or_mode=false;
    unsigned executed=0,branches=0,taken=0,mutex_reads=0,mutex_writes=0;uint64_t total_wait=0;
    MutexStore* shared=nullptr;
    bool (*read_area)(int32_t&)=nullptr;
    unsigned native_reads=0,native_writes=0;
    bool (*change_world)(Kind,uint32_t,int32_t)=nullptr;
    // A zero WAIT also yields until the next scheduler tick.
    void tick(uint64_t now){
        if(done)return;
        if(waiting){if(now<wake)return;waiting=false;}
        for(unsigned budget=0;budget<32&&pc<ops.size();++budget){
            if(++executed>4096){fault=true;done=true;return;}
            const Op op=ops[pc++];
            switch(op.kind){
                case Kind::Nop:++nops;break;
                case Kind::Name:break; // metadata only; never rename native game threads
                case Kind::SetLocal:locals[op.arg]=op.value;break;
                case Kind::Platform:locals[op.arg]=1;++platforms;break;
                case Kind::Area:{
                    int32_t value=0;
                    if(!read_area||native_reads>=16||!read_area(value)){fault=true;done=true;return;}
                    locals[op.arg]=value;++native_reads;break;
                }
                case Kind::Weather:case Kind::ReleaseWeather:case Kind::Time:
                    if(!change_world||native_writes>=8||!change_world(op.kind,op.arg,op.value)){fault=true;done=true;return;}
                    ++native_writes;break;
                case Kind::If:or_mode=op.arg>=21;condition=!or_mode;break;
                case Kind::Greater:case Kind::GreaterEqual:case Kind::NotGreater:case Kind::NotGreaterEqual:{
                    bool v=(op.kind==Kind::Greater||op.kind==Kind::NotGreater)?locals[op.arg]>op.value:locals[op.arg]>=op.value;
                    if(op.kind==Kind::NotGreater||op.kind==Kind::NotGreaterEqual)v=!v;
                    condition=or_mode?(condition||v):(condition&&v);break;
                }
                case Kind::JumpFalse:++branches;if(!condition){pc=op.arg;++taken;}break;
                case Kind::Jump:++branches;++taken;pc=op.arg;break;
                case Kind::MutexSet:{
                    if(!shared){fault=true;done=true;return;}
                    const int32_t key=op.key_local?locals[op.arg]:static_cast<int32_t>(int64_t(op.arg)-(op.arg>0x7fffffffu?0x100000000LL:0));
                    const int32_t value=op.value_local?locals[static_cast<size_t>(op.value)]:op.value;
                    if(shared->size()>=256&&shared->find(key)==shared->end()){fault=true;done=true;return;}
                    (*shared)[key]=value;++mutex_writes;break;
                }
                case Kind::MutexGet:{
                    if(!shared){fault=true;done=true;return;}
                    const int32_t key=op.value_local?locals[static_cast<size_t>(op.value)]:op.value;
                    const auto it=shared->find(key);
                    locals[op.arg]=it==shared->end()?0:it->second;++mutex_reads;break;
                }
                case Kind::Wait:total_wait+=op.arg;if(total_wait>30000){fault=true;done=true;return;}wake=now+op.arg;waiting=true;++yields;return;
                case Kind::End:done=true;return;
            }
        }
    }
};
}
