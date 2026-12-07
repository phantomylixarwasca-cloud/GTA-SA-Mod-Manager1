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
    std::puts("PASS: reachable SCM control flow, native delegation, embedded data and unsupported memory rejection");
}
