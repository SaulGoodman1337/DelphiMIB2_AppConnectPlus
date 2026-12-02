# Cluster arbiter (host only)

Fail-closed takeover logic for showing AA maneuvers in the cluster. Owner rule exceptions of 30.11.2026 (#5): NAVSD lists 741/744/751/838 may be written and datapool 732 set to 1 only while the session is authorized, AA guidance (2910005) is active, 732 was observed 0, OEM WPM is inactive and a fresh maneuver exists. Every input starts unknown; unknown blocks. Takeover after 1 s of stable conditions; any violation releases immediately with exactly one `restore()`. An observed 732 value other than our 1 is an OEM write: release without touching 732. Destination distance/time is written only while owned (legacy AA provides none).

Not a target module: `ClusterSink` has no OEM binding yet (ASLNavBAPAPIImpl/ManeuverDescriptor semantics not exported). No device code, no BAP frames. Java 1.4 language level for J9.

Test: `javac -Xlint:all,-options -Werror --release 8 -d out src/aanav/*.java test/aanav/*.java && java -cp out aanav.ClusterArbiterTest`
