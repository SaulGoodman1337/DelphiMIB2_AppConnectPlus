// Host tests for the OEM-callback entry points (status/turn/distance).
// Synthetic values only; no OEM binary, no target execution.
#include "navigation.hpp"
#include <cassert>
#include <iostream>
#include <string>
#include <vector>
using namespace aa_nav;
namespace {
void varint(std::vector<uint8_t>& o,uint64_t v){
    do{uint8_t b=static_cast<uint8_t>(v&127);v>>=7;if(v)b|=128;o.push_back(b);}while(v);
}
void put_int(std::vector<uint8_t>& o,unsigned field,int32_t v){
    varint(o,field<<3);
    varint(o,v<0?static_cast<uint64_t>(static_cast<int64_t>(v)):static_cast<uint64_t>(v));
}
// OEM protobuf-lite drops enum values rejected by *_IsValid (has-bit stays
// clear); the endpoint then passes 0. Side validator accepts 1..3. The event
// validator table for 0..19 is not fully recovered, so only out-of-range
// values are normalised here; the mapped events 3/4/5/14 are in range.
int32_t oem_side(bool present,int32_t v){return present&&v>=1&&v<=3?v:0;}
int32_t oem_event(bool present,int32_t v){return present&&v>=0&&v<=19?v:0;}
bool same(const Preview& a,const Preview& b){
    return a.arrow==b.arrow&&a.road==b.road&&a.distance_valid==b.distance_valid&&
           a.meters==b.meters&&a.seconds==b.seconds;
}
void start(Model& m,uint64_t epoch){
    assert(m.begin(epoch,true));m.owner(epoch,true);
}
}
int main(){
    // 1. Wire path and OEM-callback path yield identical previews for every
    //    side/event combination, including absent and rejected enum values.
    const int32_t sides[]={-2,-1,0,1,2,3,4,99};
    const int32_t events[]={-1,0,1,2,3,4,5,6,13,14,15,19,20,1000};
    unsigned compared=0;
    for(unsigned sp=0;sp<2;++sp)for(unsigned si=0;si<sizeof sides/sizeof sides[0];++si)
    for(unsigned ep=0;ep<2;++ep)for(unsigned ei=0;ei<sizeof events/sizeof events[0];++ei){
        Model wire,cb;start(wire,1);start(cb,1);
        const uint8_t active[]={8,1};
        assert(wire.ingest(1,1,1,0x8003,active,sizeof active)==ACCEPTED);
        assert(cb.status(1,1,1,1)==ACCEPTED);
        std::vector<uint8_t> pkt;pkt.push_back(10);pkt.push_back(1);pkt.push_back('R');
        if(sp)put_int(pkt,2,sides[si]);
        if(ep)put_int(pkt,3,events[ei]);
        assert(wire.ingest(1,2,2,0x8004,&pkt[0],pkt.size())==ACCEPTED);
        assert(cb.turn(1,2,2,"R",oem_side(sp!=0,sides[si]),oem_event(ep!=0,events[ei]),-1,-1)==ACCEPTED);
        Preview a,b;
        const bool va=wire.preview(2,a),vb=cb.preview(2,b);
        assert(va==vb&&same(a,b));
        if(va){
            const uint8_t dist[]={8,100,16,9,32,1};
            assert(wire.ingest(1,3,3,0x8005,dist,sizeof dist)==ACCEPTED);
            assert(cb.distance(1,3,3,100,9,0,1)==ACCEPTED);
            assert(wire.preview(3,a)&&cb.preview(3,b)&&same(a,b)&&a.distance_valid);
        }
        ++compared;
    }
    assert(compared==2*8*2*14);

    Model m;Preview p;
    // 2. Ownership, epoch and sequence gate is shared with ingest().
    assert(m.status(1,1,1,1)==IGNORED);           // not connected
    assert(m.begin(1,true));
    assert(m.status(1,1,1,1)==IGNORED);           // no ownership, seq 1 consumed
    m.owner(1,true);
    assert(m.status(1,1,2,1)==IGNORED);           // repeated sequence
    assert(m.status(2,2,2,1)==IGNORED);           // foreign epoch
    assert(m.status(1,2,2,1)==ACCEPTED);
    assert(m.turn(1,3,1,"A",1,4,-1,-1)==IGNORED); // time went backwards
    const uint8_t left[]={10,1,'W',16,1,24,4};
    assert(m.ingest(1,3,3,0x8004,left,sizeof left)==ACCEPTED);
    assert(m.turn(1,3,4,"A",2,4,-1,-1)==IGNORED); // mixed paths share sequence
    assert(m.preview(4,p)&&p.arrow==LEFT&&p.road=="W");

    // 3. OEM conventions: side 0 means absent, straight needs no side.
    assert(m.turn(1,4,5,"B",0,4,-1,-1)==ACCEPTED);
    assert(!m.preview(5,p));
    assert(m.turn(1,5,6,"C",0,14,-1,-1)==ACCEPTED);
    assert(m.preview(6,p)&&p.arrow==STRAIGHT&&p.road=="C");
    assert(m.turn(1,6,7,"D",3,4,-1,-1)==ACCEPTED); // UNSPECIFIED side
    assert(!m.preview(7,p));
    assert(m.turn(1,7,8,"E",2,5,45,2)==ACCEPTED);  // angle/number ignored
    assert(m.preview(8,p)&&p.arrow==SHARP_RIGHT&&p.road=="E");

    // 4. Distance values from the OEM callback.
    assert(m.distance(1,8,9,250,12,250000,1)==ACCEPTED);
    assert(m.preview(9,p)&&p.distance_valid&&p.meters==250&&p.seconds==12);
    assert(m.distance(1,9,10,250,12,0,0)==INVALID); // unit 0 never passes OEM guard
    assert(m.preview(10,p)&&!p.distance_valid&&p.meters==0);
    assert(m.distance(1,10,11,250,12,0,8)==INVALID);
    assert(m.distance(1,11,12,-1,12,0,1)==INVALID);
    assert(m.distance(1,12,13,1,-1,0,1)==INVALID);
    assert(m.distance(1,13,14,1,1,-5,1)==INVALID);
    assert(m.distance(1,14,15,1,1,0,7)==ACCEPTED);
    assert(m.preview(15,p)&&p.distance_valid);

    // 5. Distance without new callback stays only within the freshness window.
    //    OEM drops distance packets without unit before the callback, so the
    //    model gets no invalidation signal; freshness is the only bound.
    assert(m.turn(1,15,20,"F",1,4,-1,-1)==ACCEPTED);
    assert(m.distance(1,16,21,80,5,0,1)==ACCEPTED);
    assert(m.preview(10020,p)&&p.distance_valid);
    assert(!m.preview(10021,p));

    // 6. Road validation is applied to callback strings too.
    assert(m.turn(1,17,10022,"G",1,4,-1,-1)==ACCEPTED);
    assert(m.turn(1,18,10023,std::string("\xc0\x80",2),1,4,-1,-1)==INVALID);
    assert(!m.preview(10023,p));
    assert(m.status(1,19,10024,1)==ACCEPTED);
    assert(m.turn(1,20,10025,std::string(1025,'x'),1,4,-1,-1)==INVALID);
    assert(m.status(1,21,10026,1)==ACCEPTED);
    assert(m.turn(1,22,10027,std::string(1024,'x'),1,4,-1,-1)==ACCEPTED);
    assert(m.preview(10027,p)&&p.road.size()==1024);
    assert(m.turn(1,23,10028,std::string("a\0b",3),1,4,-1,-1)==INVALID);

    // 7. Status values: inactive/unavailable clear; distance before route ignored.
    assert(m.status(1,24,10029,1)==ACCEPTED);
    assert(m.turn(1,25,10030,"H",1,3,-1,-1)==ACCEPTED);
    assert(m.preview(10030,p)&&p.arrow==SLIGHT_LEFT);
    assert(m.status(1,26,10031,2)==ACCEPTED);
    assert(!m.preview(10031,p));
    assert(m.distance(1,27,10032,1,1,0,1)==IGNORED);
    assert(m.turn(1,28,10033,"I",1,4,-1,-1)==IGNORED);
    assert(m.status(1,29,10034,1)==ACCEPTED);
    assert(m.turn(1,30,10035,"J",1,4,-1,-1)==ACCEPTED);
    assert(m.status(1,31,10036,0)==ACCEPTED);
    assert(!m.preview(10036,p));

    // 8. Ownership loss and disconnect clear callback-fed state.
    assert(m.status(1,32,10037,1)==ACCEPTED);
    assert(m.turn(1,33,10038,"K",2,4,-1,-1)==ACCEPTED);
    m.owner(1,false);assert(!m.preview(10038,p));
    assert(m.turn(1,34,10039,"K",2,4,-1,-1)==IGNORED);
    m.owner(1,true);
    assert(m.turn(1,35,10040,"K",2,4,-1,-1)==IGNORED); // route must be re-announced
    m.end(1);
    assert(m.status(1,36,10041,1)==IGNORED);
    std::cout<<"navigation callback ABI host tests passed ("<<compared<<" wire/callback pairs)\n";
}
