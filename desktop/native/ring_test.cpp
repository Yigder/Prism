#include "PcmRing.hpp"
#include <thread>
#include <cstdlib>
#include <iostream>
void check(bool x){if(!x)std::abort();}
int main(){
 PcmRing r(7);float in[14],out[16];for(int i=0;i<14;i++)in[i]=float(i+1);
 check(r.write(in,7)==7);check(r.write(in,1)==0);check(r.read(out,3)==3);
 check(r.write(in,3)==3);check(r.read(out,8)==7);for(int i=0;i<8;i++)check(out[i]==in[i+6]);for(int i=0;i<6;i++)check(out[i+8]==in[i]);check(out[14]==0&&out[15]==0);
 PcmRing q(257);constexpr int total=200000;std::thread producer([&]{for(int i=0;i<total;){float a[2]={float(i),-float(i)};if(q.write(a,1))i++;else std::this_thread::yield();}});
 for(int i=0;i<total;){float a[2];if(q.read(a,1)){check(a[0]==float(i)&&a[1]==-float(i));i++;}else std::this_thread::yield();}producer.join();check(q.queued()==0&&q.consumed()==total);std::cout<<"Ring wrap, full/empty, stereo order and concurrent 200000-frame transfer passed\n";
}
