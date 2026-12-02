# AA metadata host prototype

Build/test: `c++ -std=c++98 -Wall -Wextra -Werror -pedantic metadata.cpp test_metadata.cpp -o metadata_test && ./metadata_test`.

Standalone model, accepts only already extracted protobuf payloads. Not a QNX target build, no OEM ABI, service registration, DSI bridge, UI or image decoding. See [research](../../docs/analysis/aa-media-metadata.md). Single-threaded; caller must serialize lifecycle/events. No deployment.
