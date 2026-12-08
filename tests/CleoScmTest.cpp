#include <cassert>
#include <cstdio>
#include "../native/cleo_scm.h"
static bool fake(const scm::Instruction& i,std::array<int32_t,scm::local_count>& regs,bool& result){
    if(i.op==0x0256){result=true;return true;}
    if(i.op==0x0006){regs[i.args[0].value]=i.args[1].value;return true;}
    return false;
}
int main(){
    // IF player, branch to terminate, assign local, jump over embedded bytes.
    std::vector<uint8_t> b={0xd6,0,4,0,0x56,2,2,8,0,0x4d,0,1,0xdc,255,255,255,6,0,3,0,0,4,42,2,0,1,0xdc,255,255,255,0xfe,0xff,0xaa,0xbb,0xcc,0xdd,0x4e,0};
    scm::Program p;std::string error;assert(scm::parse(b,p,error));
    assert(p.code.size()==6);
    std::map<int32_t,int32_t> shared;scm::tick(p,100,&fake,shared);assert(p.done&&!p.fault&&p.regs[0]==42);
    b[12]=0xe7;assert(!scm::parse(b,p,error)); // jump into instruction
    std::vector<uint8_t> mem={0xd8,0x0d,3,0,0,4,0,4,4,4,0,0x4e,0};
    assert(!scm::parse(mem,p,error));
    std::vector<uint8_t> badGlobal={0x56,2,2,0xff,0xff,0x4e,0};assert(!scm::parse(badGlobal,p,error));
    std::vector<uint8_t> mission={0xd6,0,4,0,0xee,3,2,8,0,0x4d,0,1,0xf0,255,255,255,0x4e,0};
    assert(scm::parse(mission,p,error));
    std::vector<uint8_t> widget={0x69,0x0a,9,'W','E','A','T','H','E','R',0,0x6a,0x0a,9,'S','U','N',0,0,0,0,0,4,0,0x6b,0x0a,5,0x01,0x00,0x4e,0};
    assert(scm::parse(widget,p,error));
    assert(scm::audit_missing(mem).find("0DD8")!=std::string::npos);
    assert(scm::audit_missing(widget).find("missing=none")!=std::string::npos);
    std::vector<uint8_t> touch={0xe0,0x0d,3,0,0,4,5,4,0,0x4e,0};
    assert(scm::parse(touch,p,error));
    scm::tick(p,100,nullptr,shared,[](unsigned point,unsigned ms,bool& state){state=point==5&&ms==0;return true;});
    assert(p.done&&!p.fault&&p.regs[0]==1);
    std::vector<uint8_t> compare={0xd6,0,4,0,0xa3,4,3,2,0,4,0,0x4d,0,1,0xee,255,255,255,0x4e,0};
    assert(scm::parse(compare,p,error));scm::tick(p,100,nullptr,shared);assert(p.done&&!p.fault&&p.condition);
    std::puts("PASS: reachable SCM control flow, native delegation, embedded data and unsupported memory rejection");
}
