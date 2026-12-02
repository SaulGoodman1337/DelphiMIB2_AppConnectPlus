#ifndef AA_PHONE_STATUS_HPP
#define AA_PHONE_STATUS_HPP
#include <stdint.h>
#include <stddef.h>
#include <string>
#include <vector>

namespace aa_phone {
// Host model only. No OEM ABI, transport, DSI, Bluetooth/HFP or hardware calls.
// Receiver enum values from libautoreceiver ELF symbols (PhoneStatus::State).
// They are NOT org.dsi.ifc.androidauto2.CallState.status values.
enum State { UNKNOWN=0, IN_CALL=1, ON_HOLD=2, INACTIVE=3, INCOMING=4, CONFERENCED=5, MUTED=6 };
enum Result { ACCEPTED, IGNORED, INVALID };
const uint16_t MSG_PHONE_STATUS=0x8001;       // RX, routeMessage 0x820b8 (ELF VA)
const uint16_t MSG_PHONE_STATUS_INPUT=0x8002; // TX, never produced by this model
struct Call {
    State state;                      // field 1, required
    uint32_t duration_seconds;        // field 2, required
    bool has_number, has_id, has_number_type;
    std::string number, id, number_type; // fields 3,4,5: private, never logged
    bool has_thumbnail;               // field 6: opaque, never decoded or retained
    size_t thumbnail_bytes;
    Call():state(UNKNOWN),duration_seconds(0),has_number(false),has_id(false),
        has_number_type(false),has_thumbnail(false),thumbnail_bytes(0){}
};
struct Snapshot {
    std::vector<Call> calls;          // PhoneStatus field 1, repeated
    bool has_signal;                  // field 2 optional; absent means unknown, not 0
    uint32_t signal_raw;              // scale unproven: raw value, never mapped
    Snapshot():has_signal(false),signal_raw(0){}
};
// Isolated decoder for one already demultiplexed 0x8001 payload.
// On failure out is reset to an empty snapshot.
bool decode(const uint8_t* bytes,size_t size,Snapshot& out);

class Model {
    uint64_t epoch_, sequence_;
    bool connected_, owner_, oem_priority_, valid_;
    Snapshot data_;
    void clear();
public:
    Model():epoch_(0),sequence_(0),connected_(false),owner_(false),
        oem_priority_(false),valid_(false){}
    // Epoch comes from the authorized OEM session owner, never from wire data.
    bool begin(uint64_t epoch,bool authorized);
    void end(uint64_t epoch);
    // Caller-confirmed OEM source assignment of phone status to this AA session.
    void owner(uint64_t epoch,bool active);
    // OEM telephony (e.g. active HFP call) has priority: cache dropped, input ignored.
    void oemPriority(uint64_t epoch,bool active);
    Result ingest(uint64_t epoch,uint64_t seq,uint16_t msg,const uint8_t* bytes,size_t size);
    bool snapshot(Snapshot& out) const;
};
}
#endif
