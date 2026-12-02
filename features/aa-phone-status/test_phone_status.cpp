#include "phone_status.hpp"
#include <cassert>
#include <iostream>
#include <string>
#include <vector>
using namespace aa_phone;
typedef std::vector<uint8_t> Bytes;
// Synthetic encoder for tests only. Values are invented, not phone traces.
static void var(Bytes& b,uint64_t v){while(v>=128){b.push_back(uint8_t(v|128));v>>=7;}b.push_back(uint8_t(v));}
static void vfield(Bytes& b,unsigned f,uint64_t v){var(b,f<<3);var(b,v);}
static void lfield(Bytes& b,unsigned f,const Bytes& v){var(b,(f<<3)|2);var(b,v.size());b.insert(b.end(),v.begin(),v.end());}
static void sfield(Bytes& b,unsigned f,const std::string& s){lfield(b,f,Bytes(s.begin(),s.end()));}
static Bytes callmsg(unsigned state,uint32_t secs){Bytes c;vfield(c,1,state);vfield(c,2,secs);return c;}
static Bytes status(const Bytes& call){Bytes b;lfield(b,1,call);return b;}
static const uint8_t* P(const Bytes& b){return b.empty()?0:&b[0];}
int main(){
    Snapshot s;
    // --- decoder ---
    Bytes c1=callmsg(IN_CALL,65);
    sfield(c1,3,"+490000000");sfield(c1,4,"Test \xc3\x84");sfield(c1,5,"mobile");
    lfield(c1,6,Bytes(1000,0xab));
    Bytes full=status(c1);vfield(full,2,3);
    assert(decode(P(full),full.size(),s));
    assert(s.calls.size()==1&&s.has_signal&&s.signal_raw==3);
    const Call& c=s.calls[0];
    assert(c.state==IN_CALL&&c.duration_seconds==65);
    assert(c.has_number&&c.number=="+490000000"&&c.has_id&&c.id=="Test \xc3\x84");
    assert(c.has_number_type&&c.number_type=="mobile");
    assert(c.has_thumbnail&&c.thumbnail_bytes==1000);
    // empty payload: valid, no calls, signal unknown (not zero)
    assert(decode(0,0,s)&&s.calls.empty()&&!s.has_signal);
    // signal only
    Bytes sig;vfield(sig,2,0);
    assert(decode(P(sig),sig.size(),s)&&s.calls.empty()&&s.has_signal&&s.signal_raw==0);
    // all six receiver enum values, two calls (e.g. hold + incoming)
    for(unsigned st=1;st<=6;++st){Bytes b=status(callmsg(st,0));assert(decode(P(b),b.size(),s)&&s.calls[0].state==st);}
    Bytes two=status(callmsg(ON_HOLD,10));lfield(two,1,callmsg(INCOMING,0));
    assert(decode(P(two),two.size(),s)&&s.calls.size()==2&&s.calls[1].state==INCOMING);
    // optional strings absent stay absent
    Bytes minimal=status(callmsg(INCOMING,0));
    assert(decode(P(minimal),minimal.size(),s)&&!s.calls[0].has_number&&!s.calls[0].has_id&&!s.calls[0].has_thumbnail);
    // unknown fields are skipped (top-level and nested)
    Bytes ext=callmsg(MUTED,1);vfield(ext,9,7);Bytes extp=status(ext);sfield(extp,7,"x");
    assert(decode(P(extp),extp.size(),s)&&s.calls[0].state==MUTED);
    // rejections
    { Bytes b=status(callmsg(0,1)); assert(!decode(P(b),b.size(),s)&&s.calls.empty()); }
    { Bytes b=status(callmsg(7,1)); assert(!decode(P(b),b.size(),s)); }
    { Bytes cc;vfield(cc,1,~uint64_t(0));vfield(cc,2,1);Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }
    { Bytes cc;vfield(cc,1,1);Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }      // missing duration
    { Bytes cc;vfield(cc,2,1);Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }      // missing state
    { Bytes cc=callmsg(1,1);vfield(cc,1,2);Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); } // dup
    { Bytes cc=callmsg(1,0);vfield(cc,2,(uint64_t(1)<<32));Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }
    { Bytes b=sig;vfield(b,2,1);assert(!decode(P(b),b.size(),s)); }                      // dup signal
    { Bytes b;vfield(b,2,(uint64_t(1)<<32));assert(!decode(P(b),b.size(),s)); }
    { Bytes b;var(b,(2<<3)|2);var(b,0);assert(!decode(P(b),b.size(),s)); }                 // wrong wire
    { Bytes b;var(b,1<<3);var(b,1);assert(!decode(P(b),b.size(),s)); }                     // call as varint
    { Bytes cc=callmsg(1,1);sfield(cc,3,"\xc0\x80");Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }
    { Bytes cc=callmsg(1,1);sfield(cc,4,"a\nb");Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }
    { Bytes cc=callmsg(1,1);sfield(cc,4,std::string(257,'a'));Bytes b=status(cc);assert(!decode(P(b),b.size(),s)); }
    { Bytes cc=callmsg(1,1);sfield(cc,4,std::string(256,'a'));Bytes b=status(cc);assert(decode(P(b),b.size(),s)); }
    { const uint8_t t[]={10,8,8,1};assert(!decode(t,sizeof t,s)); }                      // truncated length
    { const uint8_t t[]={16,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0x7f};assert(!decode(t,sizeof t,s)); }
    { const uint8_t t[]={0,1};assert(!decode(t,sizeof t,s)); }                           // field 0
    { const uint8_t t[]={0x13};assert(!decode(t,sizeof t,s)); }                          // group wire type
    { Bytes b;for(unsigned i=0;i<9;++i)lfield(b,1,callmsg(3,0));assert(!decode(P(b),b.size(),s)); }
    { Bytes b;for(unsigned i=0;i<8;++i)lfield(b,1,callmsg(3,0));assert(decode(P(b),b.size(),s)&&s.calls.size()==8); }
    { Bytes huge(256*1024+1,0);assert(!decode(&huge[0],huge.size(),s)); }
    { const uint8_t t[]={8};assert(!decode(0,sizeof t,s)); }
    // --- session model ---
    Model m;
    assert(!m.begin(1,false)&&m.begin(1,true));
    assert(m.ingest(1,1,MSG_PHONE_STATUS,P(full),full.size())==IGNORED); // no owner yet
    assert(!m.snapshot(s));
    m.owner(1,true);
    assert(!m.snapshot(s)); // no data yet: unknown, not "no calls"
    assert(m.ingest(1,2,MSG_PHONE_STATUS,P(full),full.size())==ACCEPTED);
    assert(m.snapshot(s)&&s.calls.size()==1&&s.signal_raw==3);
    assert(m.ingest(1,2,MSG_PHONE_STATUS,P(minimal),minimal.size())==IGNORED); // replay
    assert(m.ingest(1,1,MSG_PHONE_STATUS,P(minimal),minimal.size())==IGNORED); // reorder
    assert(m.ingest(1,0,MSG_PHONE_STATUS,P(minimal),minimal.size())==IGNORED);
    assert(m.ingest(1,3,MSG_PHONE_STATUS_INPUT,P(minimal),minimal.size())==IGNORED);
    assert(m.ingest(1,4,0x8003,P(minimal),minimal.size())==IGNORED);
    assert(m.snapshot(s)&&s.calls[0].state==IN_CALL);
    // full replacement: absent signal becomes unknown
    assert(m.ingest(1,5,MSG_PHONE_STATUS,P(minimal),minimal.size())==ACCEPTED);
    assert(m.snapshot(s)&&s.calls[0].state==INCOMING&&!s.has_signal);
    assert(m.ingest(1,6,MSG_PHONE_STATUS,0,0)==ACCEPTED);
    assert(m.snapshot(s)&&s.calls.empty()&&!s.has_signal);
    // invalid payload clears cache (fail closed)
    assert(m.ingest(1,7,MSG_PHONE_STATUS,P(full),full.size())==ACCEPTED);
    Bytes bad=status(callmsg(9,0));
    assert(m.ingest(1,8,MSG_PHONE_STATUS,P(bad),bad.size())==INVALID);
    assert(!m.snapshot(s)&&s.calls.empty());
    // OEM telephony priority (active HFP call) suppresses and drops AA data
    assert(m.ingest(1,9,MSG_PHONE_STATUS,P(full),full.size())==ACCEPTED);
    m.oemPriority(1,true);
    assert(!m.snapshot(s));
    assert(m.ingest(1,10,MSG_PHONE_STATUS,P(full),full.size())==IGNORED);
    m.oemPriority(1,false);
    assert(!m.snapshot(s)); // nothing resurrected
    assert(m.ingest(1,11,MSG_PHONE_STATUS,P(full),full.size())==ACCEPTED&&m.snapshot(s));
    // source loss clears; regaining does not resurrect
    m.owner(1,false);assert(!m.snapshot(s));m.owner(1,true);assert(!m.snapshot(s));
    assert(m.ingest(1,12,MSG_PHONE_STATUS,P(full),full.size())==ACCEPTED);
    // events for other epochs ignored; stale end ignored
    m.oemPriority(2,true);m.owner(2,false);m.end(2);assert(m.snapshot(s));
    // new session: old epoch rejected, data cleared, epoch must grow
    assert(!m.begin(1,true));
    assert(m.begin(2,true));assert(!m.snapshot(s));
    m.owner(2,true);
    assert(m.ingest(1,99,MSG_PHONE_STATUS,P(full),full.size())==IGNORED);
    assert(m.ingest(2,1,MSG_PHONE_STATUS,P(two),two.size())==ACCEPTED);
    m.end(1);assert(m.snapshot(s)&&s.calls.size()==2);
    m.end(2);assert(!m.snapshot(s));
    assert(m.ingest(2,2,MSG_PHONE_STATUS,P(two),two.size())==IGNORED);
    std::cout<<"phone status host tests passed\n";
}
