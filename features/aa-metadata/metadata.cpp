#include "metadata.hpp"

namespace aa_meta {
namespace {
const size_t MAX_PACKET=1024u*1024u, MAX_TEXT=4096u, MAX_ART=512u*1024u;
class Reader {
    const uint8_t* p; size_t n,i;
public:
    Reader(const uint8_t* bytes,size_t length):p(bytes),n(length),i(0){}
    bool done() const { return i==n; }
    bool var(uint64_t& v) {
        v=0;
        for(unsigned j=0;j<10;++j) {
            if(i==n) return false;
            uint8_t b=p[i++];
            if(j==9 && b>1) return false;
            v|=uint64_t(b&127)<<(7*j);
            if(!(b&128)) return true;
        }
        return false;
    }
    bool bytes(const uint8_t*& out,size_t& len) {
        uint64_t k;
        if(!var(k)||k>n-i) return false;
        len=static_cast<size_t>(k);out=p+i;i+=len;return true;
    }
    bool skip(unsigned wire) {
        uint64_t v; const uint8_t* b; size_t k;
        if(wire==0)return var(v);
        if(wire==2)return bytes(b,k);
        k=wire==1?8:wire==5?4:0;
        if(!k||k>n-i)return false;
        i+=k;return true;
    }
};
bool text(const uint8_t* p,size_t n,std::string& out) {
    if(n>MAX_TEXT)return false;
    for(size_t i=0;i<n;) {
        unsigned c=p[i++], more=0, cp=0, min=0;
        if(c<128) { if(c<32 || c==127)return false; continue; }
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
bool parse(uint16_t message,const uint8_t* p,size_t n,Track& t,Status& s) {
    if(!p||!n||n>MAX_PACKET)return false;
    Reader r(p,n); bool recognized=false;
    while(!r.done()) {
        uint64_t key,v; const uint8_t* b; size_t len;
        if(!r.var(key)||key<8||key>0xffffffffu)return false;
        unsigned field=static_cast<unsigned>(key>>3), wire=static_cast<unsigned>(key&7);
        if(message==0x8003 && field>=1 && field<=4) {
            if(wire!=2||!r.bytes(b,len))return false;
            if(field==4){if(len>MAX_ART)return false;t.art_bytes=len;}
            else if(!text(b,len,field==1?t.title:field==2?t.artist:t.album))return false;
            recognized=true;
        } else if(message==0x8001 && field>=1 && field<=6) {
            if(field==2){if(wire!=2||!r.bytes(b,len)||!text(b,len,s.app))return false;}
            else {
                if(wire!=0||!r.var(v)||v>0xffffffffu)return false;
                if(field==1)s.state=(v>=1&&v<=3)?static_cast<int>(v-1):-1;
                if(field==3){s.has_position=true;s.position_seconds=static_cast<uint32_t>(v);}
                if(field>=4&&v>1)return false;
                if(field==4){s.has_shuffle=true;s.shuffle=v!=0;}
                if(field==5){s.has_repeat=true;s.repeat=v!=0;}
                if(field==6){s.has_repeat_one=true;s.repeat_one=v!=0;}
            }
            recognized=true;
        } else if(!r.skip(wire))return false;
    }
    return recognized;
}
}
bool Model::begin(uint64_t g,bool authorized) {
    if(!authorized||!g||g<=generation_)return false;
    generation_=g;last_seq_=0;connected_=true;source_active_=false;data_=Snapshot();
    return true;
}
void Model::end(uint64_t g){
    if(connected_&&g==generation_){connected_=false;source_active_=false;data_=Snapshot();}
}
void Model::setSourceActive(uint64_t g,bool active){
    if(connected_&&g==generation_)source_active_=active;
}
Result Model::ingest(uint64_t g,uint64_t seq,uint16_t message,const uint8_t* p,size_t n) {
    if(!connected_||g!=generation_||!seq||seq<=last_seq_)return IGNORED;
    if(message!=0x8001&&message!=0x8003)return IGNORED;
    Track t;Status s;
    if(!parse(message,p,n,t,s))return INVALID;
    if(message==0x8003) {
        if(!data_.has_track||t.title!=data_.track.title||t.artist!=data_.track.artist||t.album!=data_.track.album)
            data_.status.has_position=false;
        data_.track=t;data_.has_track=true;
    } else {
        if(data_.has_status && data_.status.app!=s.app) {
            data_.track=Track();data_.has_track=false;
        }
        data_.status=s;data_.has_status=true;
    }
    last_seq_=seq;return ACCEPTED;
}
bool Model::snapshot(Snapshot& out)const{
    out=Snapshot();
    if(!connected_||!source_active_)return false;
    out=data_;return true;
}
}
