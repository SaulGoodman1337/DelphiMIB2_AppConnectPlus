#include "navigation.hpp"
namespace aa_nav {
namespace {
const size_t PACKET_MAX=256u*1024u, ROAD_MAX=1024u;
const uint64_t FRESH_MS=10000; // conservative prototype, not an OEM timeout
class Reader {
    const uint8_t* p; size_t n,i;
public:
    Reader(const uint8_t* a,size_t b):p(a),n(b),i(0){}
    bool done()const{return i==n;}
    bool var(uint64_t& v){
        v=0;
        for(unsigned j=0;j<10;++j){
            if(i==n)return false;
            uint8_t b=p[i++];
            if(j==9&&b>1)return false;
            v|=uint64_t(b&127)<<(7*j);
            if(!(b&128))return true;
        }
        return false;
    }
    bool bytes(const uint8_t*& b,size_t& k){
        uint64_t v;
        if(!var(v)||v>n-i)return false;
        k=static_cast<size_t>(v);b=p+i;i+=k;return true;
    }
    bool skip(unsigned wire){
        uint64_t v;const uint8_t* b;size_t k;
        if(wire==0)return var(v);
        if(wire==2)return bytes(b,k);
        k=wire==1?8:wire==5?4:0;
        if(!k||k>n-i)return false;
        i+=k;return true;
    }
};
bool text(const uint8_t* p,size_t n,std::string& out){
    if(n>ROAD_MAX)return false;
    for(size_t i=0;i<n;){
        unsigned c=p[i++],more=0,cp=0,min=0;
        if(c<128){if(c<32||c==127)return false;continue;}
        if(c>=0xc2&&c<=0xdf){more=1;cp=c&31;min=0x80;}
        else if(c>=0xe0&&c<=0xef){more=2;cp=c&15;min=0x800;}
        else if(c>=0xf0&&c<=0xf4){more=3;cp=c&7;min=0x10000;}
        else return false;
        if(more>n-i)return false;
        while(more--){c=p[i++];if((c&0xc0)!=0x80)return false;cp=(cp<<6)|(c&63);}
        if(cp<min||cp>0x10ffff||(cp>=0xd800&&cp<=0xdfff))return false;
    }
    out.assign(reinterpret_cast<const char*>(p),n);return true;
}
struct Fields{
    unsigned mask;
    int32_t v[7];
    std::string road;
    Fields():mask(0){for(unsigned i=0;i<7;++i)v[i]=-1;}
};
bool decode(uint16_t msg,const uint8_t* p,size_t n,Fields& f){
    if(!p||!n||n>PACKET_MAX)return false;
    Reader r(p,n);
    const unsigned max=msg==0x8003?1:msg==0x8004?6:4;
    while(!r.done()){
        uint64_t key,v;const uint8_t* b;size_t k;
        if(!r.var(key)||key<8||key>0xffffffffu)return false;
        unsigned field=static_cast<unsigned>(key>>3),wire=static_cast<unsigned>(key&7);
        if(field>max){if(!r.skip(wire))return false;continue;}
        unsigned bit=1u<<(field-1);
        if(f.mask&bit)return false; // reject ambiguous duplicates
        f.mask|=bit;
        if(msg==0x8004&&(field==1||field==4)){
            if(wire!=2||!r.bytes(b,k))return false;
            if(field==1&&!text(b,k,f.road))return false;
            // field 4 is opaque legacy image, never decoded or retained.
        }else{
            if(wire!=0||!r.var(v))return false;
            if(v<=0x7fffffffu)f.v[field]=static_cast<int32_t>(v);
            else if(v>=(uint64_t(0xffffffffu)<<32)+0x80000000u)
                f.v[field]=static_cast<int32_t>(-1-static_cast<int64_t>(~v));
            else return false;
        }
    }
    const unsigned required=msg==0x8005?3:1;
    return (f.mask&required)==required;
}
Arrow arrow(int32_t side,int32_t event){
    // Historical legacy mapping; never reuse these values as OEM BAP/DSI enums.
    // side/event 0 follows the OEM callback convention for absent fields.
    if(event==14)return STRAIGHT;
    if(side!=1&&side!=2)return NONE;
    if(event==4)return side==1?LEFT:RIGHT;
    if(event==3)return side==1?SLIGHT_LEFT:SLIGHT_RIGHT;
    if(event==5)return side==1?SHARP_LEFT:SHARP_RIGHT;
    return NONE;
}
}
void Model::clear(){route_=false;data_=Preview();turn_at_=distance_at_=0;}
bool Model::begin(uint64_t e,bool authorized){
    if(!authorized||!e||e<=epoch_)return false;
    epoch_=e;sequence_=clock_=0;connected_=true;owner_=false;clear();return true;
}
void Model::end(uint64_t e){
    if(connected_&&e==epoch_){connected_=owner_=false;clear();}
}
void Model::owner(uint64_t e,bool active){
    if(!connected_||e!=epoch_)return;
    if(owner_!=active)clear();
    owner_=active;
}
bool Model::gate(uint64_t e,uint64_t seq,uint64_t now){
    if(!connected_||e!=epoch_||!seq||seq<=sequence_||now<clock_)return false;
    sequence_=seq;clock_=now;return true;
}
Result Model::apply_status(int32_t status){
    if(status!=1){clear();return ACCEPTED;}
    if(!route_){clear();route_=true;}
    return ACCEPTED;
}
Result Model::apply_turn(uint64_t now,const std::string& road,int32_t side,int32_t event){
    if(!route_)return IGNORED;
    data_=Preview();distance_at_=0;turn_at_=now;
    data_.arrow=arrow(side,event);
    if(data_.arrow!=NONE)data_.road=road;
    return ACCEPTED;
}
Result Model::apply_distance(uint64_t now,int32_t meters,int32_t seconds,
                             int32_t display_e3,int32_t unit){
    if(!route_)return IGNORED;
    if(data_.arrow==NONE||now-turn_at_>FRESH_MS){data_=Preview();turn_at_=distance_at_=0;return IGNORED;}
    // Legacy units must be nonzero (matching the OEM callback guard).
    // Only physical distance/time are kept; display_distance_e3 is not mapped to OEM.
    if(unit<1||unit>7||meters<0||seconds<0||display_e3<0){
        data_.distance_valid=false;data_.meters=data_.seconds=0;distance_at_=0;return INVALID;
    }
    data_.meters=meters;data_.seconds=seconds;data_.distance_valid=true;
    distance_at_=now;return ACCEPTED;
}
Result Model::ingest(uint64_t e,uint64_t seq,uint64_t now,uint16_t msg,
                     const uint8_t* p,size_t n){
    if(msg<0x8003||msg>0x8005)return IGNORED;
    if(!gate(e,seq,now))return IGNORED;
    if(!owner_)return IGNORED;
    Fields f;
    if(!decode(msg,p,n,f)){clear();return INVALID;}
    if(msg==0x8003)return apply_status(f.v[1]);
    if(msg==0x8004)
        return apply_turn(now,f.road,(f.mask&2)?f.v[2]:0,(f.mask&4)?f.v[3]:0);
    // Wire path is stricter than OEM: a distance without unit (v[4]==-1)
    // invalidates the cached distance; OEM drops it before the callback.
    return apply_distance(now,f.v[1],f.v[2],(f.mask&4)?f.v[3]:0,f.v[4]);
}
Result Model::status(uint64_t e,uint64_t seq,uint64_t now,int32_t s){
    if(!gate(e,seq,now)||!owner_)return IGNORED;
    return apply_status(s);
}
Result Model::turn(uint64_t e,uint64_t seq,uint64_t now,const std::string& road,
                   int32_t side,int32_t event,int32_t angle,int32_t number){
    (void)angle;(void)number; // accepted for ABI parity, not evaluated
    if(!gate(e,seq,now)||!owner_)return IGNORED;
    std::string checked;
    if(!text(reinterpret_cast<const uint8_t*>(road.data()),road.size(),checked)){
        clear();return INVALID;
    }
    return apply_turn(now,checked,side,event);
}
Result Model::distance(uint64_t e,uint64_t seq,uint64_t now,int32_t meters,
                       int32_t seconds,int32_t display_e3,int32_t unit){
    if(!gate(e,seq,now)||!owner_)return IGNORED;
    return apply_distance(now,meters,seconds,display_e3,unit);
}
bool Model::preview(uint64_t now,Preview& out) const{
    out=Preview();
    if(!connected_||!owner_||!route_||data_.arrow==NONE||now<clock_||now-turn_at_>FRESH_MS)return false;
    out=data_;
    if(!out.distance_valid||now-distance_at_>FRESH_MS){out.distance_valid=false;out.meters=out.seconds=0;}
    return true;
}
}
