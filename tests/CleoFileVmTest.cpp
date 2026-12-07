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
    const uint8_t flow[]={213,13,3,0,0,214,0,4,21,41,0,3,0,0,4,2,25,0,3,0,0,4,0,77,0,1,221,255,255,255,213,13,3,1,0,1,0,5,244,1,78,0};
    Vm f;assert(parse(flow,sizeof flow,f.ops,err));f.tick(0);assert(!f.done&&f.locals[1]==1&&f.branches==1&&f.taken==0);f.tick(500);assert(f.done&&!f.fault);
    std::vector<uint8_t> falseFlow(flow,flow+sizeof flow);falseFlow[22]=5;
    Vm ff;assert(parse(falseFlow.data(),falseFlow.size(),ff.ops,err));ff.tick(0);assert(ff.locals[1]==0&&ff.taken==1);ff.tick(500);assert(ff.done&&!ff.fault);
    falseFlow[26]=0xf7; // target 9: comparison interior
    assert(!parse(falseFlow.data(),falseFlow.size(),out,err));
    const uint8_t loop[]={0,0,0,0,2,0,1,0xfe,0xff,0xff,0xff,0x4e,0};
    Vm l;assert(parse(loop,sizeof loop,l.ops,err));for(int i=0;i<200&&!l.done;i++)l.tick(i);assert(l.done&&l.fault);
    const uint8_t writer[]={220,13,4,7,5,210,4,1,0,4,0,78,0};
    const uint8_t reader[]={221,13,3,0,0,4,7,221,13,3,1,0,4,8,78,0};
    MutexStore shared;Vm w,r;w.shared=&shared;r.shared=&shared;
    assert(parse(writer,sizeof writer,w.ops,err)&&parse(reader,sizeof reader,r.ops,err));
    w.tick(0);assert(!w.done&&w.mutex_writes==1);r.tick(0);
    assert(r.done&&r.locals[0]==1234&&r.locals[1]==0&&r.mutex_reads==2);
    w.tick(1);assert(w.done);
    Vm noStore;assert(parse(writer,sizeof writer,noStore.ops,err));noStore.tick(0);assert(noStore.fault);
    const uint8_t invalidGet[]={0xdd,0x0d,4,1,4,2,0x4e,0};
    assert(!parse(invalidGet,sizeof invalidGet,out,err));
    const uint8_t variableName[]={0xa4,3,14,3,'A','B','C',0x4e,0};
    Vm vn;assert(parse(variableName,sizeof variableName,vn.ops,err));vn.tick(0);assert(vn.done&&!vn.fault);
    const uint8_t badName[]={0xa4,3,14,20,'A',0x4e,0};
    assert(!parse(badName,sizeof badName,out,err));
    const uint8_t zero[]={1,0,1,0,0,0,0,0x4e,0};
    Vm z;assert(parse(zero,sizeof zero,z.ops,err));z.tick(1);assert(!z.done);z.tick(1);assert(z.done);
}
