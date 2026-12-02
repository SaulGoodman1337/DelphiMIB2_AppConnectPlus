#include "metadata.hpp"
#include <cassert>
#include <iostream>
#include <vector>
using namespace aa_meta;
static void check(Result actual,Result expected){assert(actual==expected);}
int main(){
    Model m;Snapshot s;
    const uint8_t track[]={0x0a,4,'T','e','s','t',0x12,2,0xc3,0xa4,0x1a,1,'A',0x22,3,0,1,2};
    const uint8_t status[]={8,2,18,3,'A','p','p',24,80,32,1,40,0,48,0};
    const uint8_t pause[]={8,3,18,3,'A','p','p'};
    const uint8_t other[]={8,1,18,1,'B'};
    const uint8_t next[]={0x0a,1,'N'};
    const uint8_t invalid[]={0x0a,5,'X'};
    const uint8_t malformed[]={0x0a,2,0xc0,0x80};
    const uint8_t unknown_state[]={8,4};
    const uint8_t unknown_only[]={0x30,9};
    const uint8_t bad_bool[]={32,2};
    const uint8_t unknown_extra[]={0x0a,1,'Z',0x40,42};
    const uint8_t zero[]={0x0a,1,0};
    const uint8_t overflow[]={0x18,0xff,0xff,0xff,0xff,0x10};
    assert(!m.begin(1,false));check(m.ingest(1,1,0x8003,track,sizeof track),IGNORED);
    assert(m.begin(1,true));assert(!m.snapshot(s));assert(!m.begin(1,true));
    check(m.ingest(1,1,0x8003,track,sizeof track),ACCEPTED);
    assert(!m.snapshot(s));m.setSourceActive(1,true);assert(m.snapshot(s));
    assert(s.track.title=="Test"&&s.track.artist=="\xc3\xa4"&&s.track.album=="A"&&s.track.art_bytes==3);
    check(m.ingest(1,2,0x8001,status,sizeof status),ACCEPTED);m.snapshot(s);
    assert(s.status.state==1&&s.status.position_seconds==80&&s.status.has_position&&s.status.shuffle);
    check(m.ingest(1,2,0x8003,next,sizeof next),IGNORED);
    check(m.ingest(1,3,0x8003,invalid,sizeof invalid),INVALID);
    check(m.ingest(1,3,0x8003,malformed,sizeof malformed),INVALID);
    check(m.ingest(1,3,0x8003,zero,sizeof zero),INVALID);
    check(m.ingest(1,3,0x8003,unknown_only,sizeof unknown_only),INVALID);
    check(m.ingest(1,3,0x8001,bad_bool,sizeof bad_bool),INVALID);
    check(m.ingest(1,3,0x8001,overflow,sizeof overflow),INVALID);
    const uint8_t bad_varint[]={0x08,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0x02};
    const uint8_t unsupported_wire[]={0x0b};
    check(m.ingest(1,3,0x8001,bad_varint,sizeof bad_varint),INVALID);
    check(m.ingest(1,3,0x8003,unsupported_wire,sizeof unsupported_wire),INVALID);
    std::vector<uint8_t> oversized_art(512*1024+1,0x01);
    oversized_art.insert(oversized_art.begin(),0x20);
    oversized_art.insert(oversized_art.begin(),0x80);
    oversized_art.insert(oversized_art.begin(),0x81);
    oversized_art.insert(oversized_art.begin(),0x22);
    check(m.ingest(1,3,0x8003,&oversized_art[0],oversized_art.size()),INVALID);
    std::vector<uint8_t> huge(1024*1024+1,0);
    check(m.ingest(1,3,0x8003,&huge[0],huge.size()),INVALID);
    assert(m.snapshot(s)&&s.track.title=="Test"&&s.status.position_seconds==80);
    check(m.ingest(1,3,0x8003,next,sizeof next),ACCEPTED);m.snapshot(s);
    assert(s.track.title=="N"&&s.track.artist.empty()&&s.track.art_bytes==0&&!s.status.has_position);
    check(m.ingest(1,4,0x8001,pause,sizeof pause),ACCEPTED);m.snapshot(s);
    assert(s.status.state==2&&!s.status.has_position);
    check(m.ingest(1,5,0x8001,other,sizeof other),ACCEPTED);m.snapshot(s);
    assert(!s.has_track&&s.status.state==0);
    check(m.ingest(1,6,0x8003,unknown_extra,sizeof unknown_extra),ACCEPTED);
    check(m.ingest(1,7,0x8001,unknown_state,sizeof unknown_state),ACCEPTED);
    m.snapshot(s);assert(s.status.state==-1);
    m.setSourceActive(1,false);assert(!m.snapshot(s)&&!s.has_track);
    m.setSourceActive(1,true);m.end(1);assert(!m.snapshot(s));
    assert(m.begin(2,true));m.setSourceActive(2,true);
    check(m.ingest(1,99,0x8003,track,sizeof track),IGNORED);
    m.end(1);assert(m.snapshot(s)&&!s.has_track&&!s.has_status);
    check(m.ingest(2,1,0x8003,track,sizeof track),ACCEPTED);
    std::cout<<"metadata host test: all assertions passed\n";
}
