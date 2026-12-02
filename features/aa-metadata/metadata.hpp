#ifndef AA_METADATA_HPP
#define AA_METADATA_HPP
#include <stdint.h>
#include <stddef.h>
#include <string>

namespace aa_meta {
// Host-side model. No OEM ABI, transport, DSI or hardware calls.
enum Result { ACCEPTED, IGNORED, INVALID };
struct Track {
    std::string title, artist, album;
    size_t art_bytes;
    Track():art_bytes(0){}
};
struct Status {
    std::string app;
    int state; // -1 unknown; candidate DSI mapping: stopped=0 playing=1 paused=2
    bool has_position, has_shuffle, has_repeat, has_repeat_one;
    uint32_t position_seconds;
    bool shuffle, repeat, repeat_one;
    Status():state(-1),has_position(false),has_shuffle(false),has_repeat(false),
        has_repeat_one(false),position_seconds(0),shuffle(false),repeat(false),repeat_one(false){}
};
struct Snapshot {
    Track track;
    Status status;
    bool has_track, has_status;
    Snapshot():has_track(false),has_status(false){}
};
class Model {
    uint64_t generation_, last_seq_;
    bool connected_, source_active_;
    Snapshot data_;
public:
    Model():generation_(0),last_seq_(0),connected_(false),source_active_(false){}
    // Generation is assigned by the authorized OEM session owner, not by phone data.
    bool begin(uint64_t generation, bool authorized);
    void end(uint64_t generation);
    void setSourceActive(uint64_t generation, bool active);
    Result ingest(uint64_t generation,uint64_t sequence,uint16_t message,
                  const uint8_t* payload,size_t length);
    bool snapshot(Snapshot& out) const;
};
}
#endif
