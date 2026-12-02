#include "phone_status.hpp"
namespace aa_phone {
namespace {
// Prototype limits, not OEM limits.
const size_t PACKET_MAX=256u*1024u, TEXT_MAX=256u, CALLS_MAX=8u;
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
    bool key(unsigned& field,unsigned& wire){
        uint64_t k;
        if(!var(k)||k<8||k>0xffffffffu)return false;
        field=static_cast<unsigned>(k>>3);wire=static_cast<unsigned>(k&7);
        return true;
    }
};
bool text(const uint8_t* p,size_t n,std::string& out){
    if(n>TEXT_MAX)return false;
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
bool u32(Reader& r,unsigned wire,uint32_t& out){
    uint64_t v;
    if(wire!=0||!r.var(v)||v>0xffffffffu)return false;
    out=static_cast<uint32_t>(v);return true;
}
bool call(const uint8_t* p,size_t n,Call& c){
    Reader r(p,n);unsigned mask=0;
    while(!r.done()){
        unsigned field,wire;const uint8_t* b;size_t k;uint32_t v;
        if(!r.key(field,wire))return false;
        if(field>6){if(!r.skip(wire))return false;continue;}
        unsigned bit=1u<<(field-1);
        if(mask&bit)return false; // reject ambiguous duplicates
        mask|=bit;
        if(field==1){
            // Receiver validator 0xa65ac bounds 1..6. An unknown value leaves the
            // required field unset in protobuf-lite, so the OEM parse would fail.
            if(!u32(r,wire,v)||v<IN_CALL||v>MUTED)return false;
            c.state=static_cast<State>(v);
        }else if(field==2){
            if(!u32(r,wire,c.duration_seconds))return false;
        }else{
            if(wire!=2||!r.bytes(b,k))return false;
            if(field==3){if(!text(b,k,c.number))return false;c.has_number=true;}
            else if(field==4){if(!text(b,k,c.id))return false;c.has_id=true;}
            else if(field==5){if(!text(b,k,c.number_type))return false;c.has_number_type=true;}
            else{c.has_thumbnail=true;c.thumbnail_bytes=k;} // bytes never copied
        }
    }
    return (mask&3)==3; // required mask 3 (presence +0x20)
}
}
bool decode(const uint8_t* p,size_t n,Snapshot& out){
    out=Snapshot();
    // Empty payload is a valid protobuf (no calls, signal unknown).
    if(n>PACKET_MAX||(n&&!p))return false;
    Snapshot s;bool signal=false;
    Reader r(p,n);
    while(!r.done()){
        unsigned field,wire;const uint8_t* b;size_t k;
        if(!r.key(field,wire))return false;
        if(field==1){
            if(wire!=2||!r.bytes(b,k)||s.calls.size()>=CALLS_MAX)return false;
            Call c;
            if(!call(b,k,c))return false;
            s.calls.push_back(c);
        }else if(field==2){
            if(signal||!u32(r,wire,s.signal_raw))return false;
            signal=s.has_signal=true;
        }else if(!r.skip(wire))return false;
    }
    out=s;return true;
}
void Model::clear(){valid_=false;data_=Snapshot();}
bool Model::begin(uint64_t e,bool authorized){
    if(!authorized||!e||e<=epoch_)return false;
    epoch_=e;sequence_=0;connected_=true;owner_=oem_priority_=false;clear();return true;
}
void Model::end(uint64_t e){
    if(connected_&&e==epoch_){connected_=owner_=oem_priority_=false;clear();}
}
void Model::owner(uint64_t e,bool active){
    if(!connected_||e!=epoch_)return;
    if(owner_!=active)clear();
    owner_=active;
}
void Model::oemPriority(uint64_t e,bool active){
    if(!connected_||e!=epoch_)return;
    if(active)clear();
    oem_priority_=active;
}
Result Model::ingest(uint64_t e,uint64_t seq,uint16_t msg,const uint8_t* p,size_t n){
    if(!connected_||e!=epoch_||!seq||seq<=sequence_)return IGNORED;
    if(msg!=MSG_PHONE_STATUS)return IGNORED; // 0x8002 is outbound; never handled
    sequence_=seq;
    if(!owner_||oem_priority_)return IGNORED;
    Snapshot s;
    if(!decode(p,n,s)){clear();return INVALID;}
    // Each message replaces the full state: calls absent means none, signal
    // absent means unknown. Snapshot semantics require trace validation.
    data_=s;valid_=true;return ACCEPTED;
}
bool Model::snapshot(Snapshot& out) const{
    out=Snapshot();
    if(!connected_||!owner_||oem_priority_||!valid_)return false;
    out=data_;return true;
}
}
