#ifndef AA_CLUSTER_NAVIGATION_HPP
#define AA_CLUSTER_NAVIGATION_HPP
#include <stdint.h>
#include <stddef.h>
#include <string>

namespace aa_nav {
// Host preview only. These are NOT OEM BAP/DSI values.
enum Arrow { NONE, LEFT, RIGHT, STRAIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT };
enum Result { ACCEPTED, IGNORED, INVALID };
struct Preview {
    Arrow arrow;
    std::string road;
    bool distance_valid;
    int32_t meters, seconds;
    Preview():arrow(NONE),distance_valid(false),meters(0),seconds(0){}
};
class Model {
    uint64_t epoch_, sequence_, clock_, turn_at_, distance_at_;
    bool connected_, owner_, route_;
    Preview data_;
    void clear();
    bool gate(uint64_t epoch,uint64_t seq,uint64_t now);
    Result apply_status(int32_t status);
    Result apply_turn(uint64_t now,const std::string& road,int32_t side,int32_t event);
    Result apply_distance(uint64_t now,int32_t meters,int32_t seconds,
                          int32_t display_e3,int32_t unit);
public:
    Model():epoch_(0),sequence_(0),clock_(0),turn_at_(0),distance_at_(0),
      connected_(false),owner_(false),route_(false){}
    bool begin(uint64_t epoch,bool authorized);
    void end(uint64_t epoch);
    // Source ownership is supplied by caller, never inferred from wire data.
    void owner(uint64_t epoch,bool active);
    // Already demultiplexed LEGACY navigation payloads only; monotonic ms.
    Result ingest(uint64_t epoch,uint64_t seq,uint64_t now,uint16_t msg,
                  const uint8_t* bytes,size_t size);
    // Callback entry points with the argument values that the OEM
    // libautoreceiver NavigationStatusEndpoint passes to its callback object
    // (vtable +0x08 status, +0x0c next turn, +0x10 distance; see
    // docs/analysis/aa-cluster-navigation.md). OEM conventions are kept:
    // side/event 0 = field absent or rejected enum, angle/number -1 = absent.
    // The OEM image argument is intentionally not accepted (never retained).
    // Same epoch/sequence/time gate and ownership rules as ingest().
    Result status(uint64_t epoch,uint64_t seq,uint64_t now,int32_t status);
    Result turn(uint64_t epoch,uint64_t seq,uint64_t now,const std::string& road,
                int32_t side,int32_t event,int32_t angle,int32_t number);
    Result distance(uint64_t epoch,uint64_t seq,uint64_t now,int32_t meters,
                    int32_t seconds,int32_t display_e3,int32_t unit);
    bool preview(uint64_t now,Preview& out) const;
};
}
#endif
