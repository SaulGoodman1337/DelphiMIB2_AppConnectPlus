#include "navigation.hpp"
#include <cassert>
#include <iostream>
#include <vector>
using namespace aa_nav;
int main(){
    Model m;Preview p;
    const uint8_t active[]={8,1},inactive[]={8,2},unknown_status[]={8,3};
    const uint8_t left[]={10,3,'A','B','C',16,1,24,4};
    const uint8_t right[]={10,2,0xc3,0xa4,16,2,24,4};
    const uint8_t straight[]={10,0,24,14};
    const uint8_t unknown[]={10,1,'X',16,1,24,13};
    const uint8_t distance[]={8,0xac,2,16,20,24,0xac,2,32,1};
    const uint8_t no_unit[]={8,20,16,2};
    const uint8_t neg[]={8,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,0xff,1,16,2,32,1};
    const uint8_t dup[]={8,1,8,2};
    const uint8_t bad_text[]={10,2,0xc0,0x80,16,1,24,4};
    const uint8_t bad_len[]={10,8,'A'};
    const uint8_t overflow[]={8,0xff,0xff,0xff,0xff,0x10};
    const uint8_t opaque[]={10,0,16,1,24,4,34,2,0,0,0x40,42};
    assert(!m.begin(1,false));assert(m.begin(1,true));
    assert(m.ingest(1,1,1,0x8003,active,sizeof active)==IGNORED);
    m.owner(1,true);
    assert(m.ingest(1,2,2,0x8004,left,sizeof left)==IGNORED);
    assert(!m.preview(2,p));
    assert(m.ingest(1,3,3,0x8003,active,sizeof active)==ACCEPTED);
    assert(m.ingest(1,4,4,0x8005,distance,sizeof distance)==IGNORED);
    assert(m.ingest(1,5,5,0x8004,left,sizeof left)==ACCEPTED);
    assert(m.preview(5,p)&&p.arrow==LEFT&&p.road=="ABC"&&!p.distance_valid);
    assert(m.ingest(1,6,6,0x8005,distance,sizeof distance)==ACCEPTED);
    assert(m.preview(6,p)&&p.distance_valid&&p.meters==300&&p.seconds==20);
    assert(m.ingest(1,6,7,0x8004,right,sizeof right)==IGNORED);
    assert(m.ingest(1,7,5,0x8004,right,sizeof right)==IGNORED);
    assert(m.ingest(1,7,7,0x8004,right,sizeof right)==ACCEPTED);
    assert(m.preview(7,p)&&p.arrow==RIGHT&&p.road=="\xc3\xa4"&&!p.distance_valid);
    assert(m.ingest(1,8,8,0x8005,no_unit,sizeof no_unit)==INVALID);
    assert(m.preview(8,p)&&!p.distance_valid);
    assert(m.ingest(1,9,9,0x8005,neg,sizeof neg)==INVALID);
    assert(m.ingest(1,10,10,0x8004,straight,sizeof straight)==ACCEPTED);
    assert(m.preview(10,p)&&p.arrow==STRAIGHT);
    assert(m.ingest(1,11,11,0x8004,unknown,sizeof unknown)==ACCEPTED);
    assert(!m.preview(11,p));
    assert(m.ingest(1,12,12,0x8004,opaque,sizeof opaque)==ACCEPTED);
    assert(m.preview(12,p)&&p.arrow==LEFT);
    assert(m.ingest(1,13,8000,0x8005,distance,sizeof distance)==ACCEPTED);
    assert(m.preview(10012,p)&&p.distance_valid);
    assert(!m.preview(10013,p)); // distance cannot extend turn lifetime
    assert(!m.preview(15000,p));
    assert(!m.preview(18001,p));
    assert(m.ingest(1,14,18001,0x8005,distance,sizeof distance)==IGNORED);
    assert(m.ingest(1,15,18002,0x8003,inactive,sizeof inactive)==ACCEPTED);
    assert(!m.preview(18002,p));
    assert(m.ingest(1,16,18003,0x8003,active,sizeof active)==ACCEPTED);
    assert(m.ingest(1,17,18004,0x8004,left,sizeof left)==ACCEPTED);
    assert(m.ingest(1,18,18005,0x8003,unknown_status,sizeof unknown_status)==ACCEPTED);
    assert(!m.preview(18005,p));
    assert(m.ingest(1,19,18006,0x8003,active,sizeof active)==ACCEPTED);
    assert(m.ingest(1,20,18007,0x8004,bad_text,sizeof bad_text)==INVALID);
    assert(!m.preview(18007,p));
    assert(m.ingest(1,21,18008,0x8004,bad_len,sizeof bad_len)==INVALID);
    assert(m.ingest(1,22,18009,0x8003,dup,sizeof dup)==INVALID);
    assert(m.ingest(1,23,18010,0x8003,overflow,sizeof overflow)==INVALID);
    std::vector<uint8_t> huge(256*1024+1,0);
    assert(m.ingest(1,24,18011,0x8004,&huge[0],huge.size())==INVALID);
    assert(m.ingest(1,25,18012,0x8003,active,sizeof active)==ACCEPTED);
    assert(m.ingest(1,26,18013,0x8004,left,sizeof left)==ACCEPTED);
    assert(m.ingest(1,27,18014,0x8007,distance,sizeof distance)==IGNORED);
    m.owner(1,false);assert(!m.preview(18014,p));m.owner(1,true);
    assert(m.ingest(1,28,18015,0x8004,left,sizeof left)==IGNORED);
    m.end(1);assert(!m.preview(18015,p));
    assert(m.begin(2,true));m.owner(2,true);
    assert(m.ingest(1,99,1,0x8003,active,sizeof active)==IGNORED);
    assert(m.ingest(2,1,1,0x8003,active,sizeof active)==ACCEPTED);
    assert(m.ingest(2,2,2,0x8004,right,sizeof right)==ACCEPTED);
    m.end(1);assert(m.preview(2,p)&&p.arrow==RIGHT);
    // Fresh turn and repeated distance messages never prolong the arrow.
    assert(m.ingest(2,3,9000,0x8005,distance,sizeof distance)==ACCEPTED);
    assert(m.preview(10002,p)&&p.distance_valid);
    assert(!m.preview(10003,p));
    assert(m.ingest(2,4,10003,0x8005,distance,sizeof distance)==IGNORED);
    assert(!m.preview(10003,p));
    assert(m.ingest(2,5,10004,0x8004,left,sizeof left)==ACCEPTED);
    assert(m.preview(10004,p)&&!p.distance_valid);
    assert(m.ingest(2,6,10005,0x8005,distance,sizeof distance)==ACCEPTED);
    assert(m.ingest(2,7,10006,0x8005,no_unit,sizeof no_unit)==INVALID);
    assert(m.preview(10006,p)&&!p.distance_valid&&p.meters==0&&p.seconds==0);
    m.end(2);assert(!m.preview(10006,p));
    std::cout<<"navigation host tests passed\n";
}
