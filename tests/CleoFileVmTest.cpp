#include "../native/cleo_file_vm.h"
#include <cassert>
int main(){
    using namespace samm;
    const uint8_t sample[]={0xd5,0x0d,3,0,0,1,0,1,0xf4,1,0,0,0xd5,0x0d,3,1,0,0x4e,0};
    Vm vm;const char* err=nullptr;
    assert(parse(sample,sizeof(sample),vm.ops,err));
    vm.tick(100);assert(vm.locals[0]==1&&vm.locals[1]==0&&vm.waiting&&!vm.done);
    vm.tick(599);assert(!vm.done&&vm.locals[1]==0);
    vm.tick(600);assert(vm.done&&vm.locals[0]==1&&vm.locals[1]==1&&vm.yields==1);
    std::vector<Op> out;
    const uint8_t unknown[]={0xff,0x7f,0x4e,0};
    const uint8_t local[]={0xd5,0x0d,3,32,0,0x4e,0};
    const uint8_t truncated[]={1,0,1,0};
    const uint8_t trailing[]={0x4e,0,0,0};
    const uint8_t missing[]={0,0};
    const uint8_t negative[]={1,0,1,0xff,0xff,0xff,0xff,0x4e,0};
    for(auto p:{unknown,local,truncated,trailing,missing,negative}){(void)p;}
    assert(!parse(unknown,sizeof unknown,out,err)&&out.empty());
    assert(!parse(local,sizeof local,out,err)&&out.empty());
    assert(!parse(truncated,sizeof truncated,out,err)&&out.empty());
    assert(!parse(trailing,sizeof trailing,out,err)&&out.empty());
    assert(!parse(missing,sizeof missing,out,err)&&out.empty());
    assert(!parse(negative,sizeof negative,out,err)&&out.empty());
    const uint8_t mixed[]={1,0,4,0,1,0,5,0xf4,1,1,0,4,5,0x4e,0};
    Vm m;assert(parse(mixed,sizeof mixed,m.ops,err));
    m.tick(0);assert(m.yields==1&&!m.done);
    m.tick(0);assert(m.yields==2&&m.wake==500);
    m.tick(499);assert(m.yields==2&&!m.done);
    m.tick(500);assert(m.yields==3&&m.wake==505);
    m.tick(505);assert(m.done);
    const uint8_t neg8[]={1,0,4,0xff,0x4e,0};
    const uint8_t neg16[]={1,0,5,0,0x80,0x4e,0};
    const uint8_t cut16[]={1,0,5,0};
    assert(!parse(neg8,sizeof neg8,out,err));
    assert(!parse(neg16,sizeof neg16,out,err));
    assert(!parse(cut16,sizeof cut16,out,err));
    const uint8_t named[]={0xa4,3,9,'T','E','S','T',0,0,0,0,6,0,3,0,0,4,0xff,6,0,3,1,0,5,0xf4,1,0x4e,0};
    Vm namedVm;assert(parse(named,sizeof named,namedVm.ops,err));namedVm.tick(0);
    assert(namedVm.done&&namedVm.locals[0]==-1&&namedVm.locals[1]==500);
    const uint8_t badSet[]={6,0,2,0,0,4,1,0x4e,0};
    assert(!parse(badSet,sizeof badSet,out,err));
    const uint8_t zero[]={1,0,1,0,0,0,0,0x4e,0};
    Vm z;assert(parse(zero,sizeof zero,z.ops,err));z.tick(1);assert(!z.done);z.tick(1);assert(z.done);
}
