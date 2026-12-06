#pragma once
#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace samm {
constexpr size_t max_bytes=4096, max_ops=256, max_locals=32;
enum class Kind { Nop, Wait, Platform, Name, SetLocal, End };
struct Op { Kind kind; uint32_t arg; int32_t value=0; };
inline uint16_t u16(const uint8_t* p){return uint16_t(p[0])|(uint16_t(p[1])<<8);}
inline uint32_t u32(const uint8_t* p){return uint32_t(p[0])|(uint32_t(p[1])<<8)|(uint32_t(p[2])<<16)|(uint32_t(p[3])<<24);}
inline bool parse(const uint8_t* p,size_t n,std::vector<Op>& output,const char*& error){
    output.clear(); error="invalid size";
    if(!p||n<2||n>max_bytes)return false;
    std::vector<Op> tmp;size_t i=0;uint32_t wait_total=0;
    while(i<n){
        if(tmp.size()>=max_ops||n-i<2){error="instruction limit or truncated opcode";return false;}
        const uint16_t opcode=u16(p+i);i+=2;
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
            if(n-i<9||p[i]!=9){error="SCRIPT_NAME requires fixed 8-byte label";return false;}
            i+=9;tmp.push_back({Kind::Name,0});
        }else if(opcode==0x0006){
            if(n-i<4||p[i]!=3){error="SET_LOCAL requires local destination";return false;}
            const uint16_t local=u16(p+i+1);i+=3;
            if(local>=max_locals){error="local index outside bounds";return false;}
            const uint8_t type=p[i++];
            const size_t width=type==1?4:type==4?1:type==5?2:0;
            if(!width||n-i<width){error="SET_LOCAL requires integer literal";return false;}
            const uint32_t bits=width==1?p[i]:width==2?u16(p+i):u32(p+i);
            const int64_t signed_value=(p[i+width-1]&0x80)?int64_t(bits)-(int64_t(1)<<(width*8)):int64_t(bits);
            i+=width;tmp.push_back({Kind::SetLocal,local,static_cast<int32_t>(signed_value)});
        }else if(opcode==0x0dd5){
            if(n-i<3||p[i]!=3){error="get_platform requires local operand";return false;}
            const uint16_t local=u16(p+i+1);i+=3;
            if(local>=max_locals){error="local index outside bounds";return false;}
            tmp.push_back({Kind::Platform,local});
        }else if(opcode==0x004e){
            if(i!=n){error="trailing bytes after TERMINATE";return false;}
            tmp.push_back({Kind::End,0});output.swap(tmp);error=nullptr;return true;
        }else{error="unsupported opcode";return false;}
    }
    error="missing TERMINATE";return false;
}
struct Vm {
    std::vector<Op> ops;
    std::array<int32_t,max_locals> locals{};
    size_t pc=0;uint64_t wake=0;unsigned yields=0,platforms=0,nops=0;
    bool done=false,waiting=false;
    // A zero WAIT also yields until the next scheduler tick.
    void tick(uint64_t now){
        if(done)return;
        if(waiting){if(now<wake)return;waiting=false;}
        for(unsigned budget=0;budget<32&&pc<ops.size();++budget){
            const Op op=ops[pc++];
            switch(op.kind){
                case Kind::Nop:++nops;break;
                case Kind::Name:break; // metadata only; never rename native game threads
                case Kind::SetLocal:locals[op.arg]=op.value;break;
                case Kind::Platform:locals[op.arg]=1;++platforms;break;
                case Kind::Wait:wake=now+op.arg;waiting=true;++yields;return;
                case Kind::End:done=true;return;
            }
        }
    }
};
}
