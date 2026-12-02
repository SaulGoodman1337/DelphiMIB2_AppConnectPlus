package aanav;
/** Host stub: the real Probe needs the OEM NAVSD classes. */
final class Probe {
    static String last;
    static int resends;
    void run(String why, boolean rg, boolean info, boolean log, boolean again) { last = why + " rg=" + rg + " info=" + info; if (again) resends++; }
}
