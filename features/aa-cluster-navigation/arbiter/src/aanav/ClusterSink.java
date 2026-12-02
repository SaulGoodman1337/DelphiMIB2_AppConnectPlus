package aanav;

/**
 * Write target for the NAVSD inputs. The binding to the OEM ASL lists
 * 741/744/751/838 and datapool 732 is NOT implemented yet; host tests use a
 * recording fake. See docs/analysis/aa-cluster-navigation-hmi.md sections 7-10.
 */
public interface ClusterSink {
    /** Datapool 732 RouteGuidanceState := 1 (active). The arbiter never writes 2. */
    void guidanceActive();

    /** Show one maneuver (lists 751/838, 744, 741). Values are host-preview values, not OEM enums. */
    void show(int arrow, String road, boolean distanceValid, int meters);

    /** Distance/time to destination; valid=false means "no data", the sink writes the empty state. */
    void destination(boolean valid, int meters, int seconds);

    /**
     * Hand everything back exactly once per release: write the OEM empty state
     * (descriptor 0/0/0/"", empty TurnToInfo, no distance, no destination) and,
     * if resetGuidance, set 732 back to 0. resetGuidance is false when the OEM
     * navigation itself has written 732 meanwhile; its value must stay.
     */
    void restore(boolean resetGuidance);
}
