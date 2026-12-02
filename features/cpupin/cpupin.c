/* cpupin: bind all threads of other processes to CPU cores (QNX 6.5, SMP).
 *
 *   cpupin <mask> <pid> [<pid> ...]     mask: 1 = first core, 2 = second, 3 = both
 *
 * For every thread of each process: devctl(DCMD_PROC_THREADCTL) on
 * /proc/<pid>/as with _NTO_TCTL_RUNMASK_GET_AND_SET_INHERIT (run mask and
 * inherit mask, so threads created later stay on the core as well). If the
 * kernel refuses that command, plain _NTO_TCTL_RUNMASK is tried. Nothing is
 * signalled, stopped or written into the process. One line per process:
 *   cpupin pid=<pid> mask=<m> threads=<n> ok=<n> old=<first old mask> err=<last errno>
 * Exit status 0 when every thread of every process was set.
 * Build: ntoarmv7-gcc -marm -O2 -Wall -o cpupin cpupin.c */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>
#include <devctl.h>
#include <sys/procfs.h>
#include <sys/neutrino.h>

static int set_thread(int fd, unsigned tid, unsigned mask, unsigned *old)
{
    procfs_threadctl tc;
    struct { int size; unsigned run; unsigned inherit; } rm;
    memset(&tc, 0, sizeof tc);
    tc.tid = tid;
    tc.cmd = _NTO_TCTL_RUNMASK_GET_AND_SET_INHERIT;
    rm.size = 1; rm.run = mask; rm.inherit = mask;
    memcpy(tc.data, &rm, sizeof rm);
    if (devctl(fd, DCMD_PROC_THREADCTL, &tc, sizeof tc, 0) == EOK) {
        memcpy(&rm, tc.data, sizeof rm);
        *old = rm.run;
        return 0;
    }
    memset(&tc, 0, sizeof tc);
    tc.tid = tid;
    tc.cmd = _NTO_TCTL_RUNMASK;
    memcpy(tc.data, &mask, sizeof mask);
    return devctl(fd, DCMD_PROC_THREADCTL, &tc, sizeof tc, 0);
}

int main(int argc, char **argv)
{
    unsigned mask;
    int i, bad = 0;
    if (argc < 3 || (mask = (unsigned)strtoul(argv[1], 0, 0)) == 0 || mask > 3) {
        fprintf(stderr, "usage: cpupin <mask 1..3> <pid> ...\n");
        return 2;
    }
    for (i = 2; i < argc; ++i) {
        char path[64];
        procfs_status st;
        unsigned n = 0, ok = 0, old = 0, first_old = 0;
        int fd, err = 0, rc;
        snprintf(path, sizeof path, "/proc/%s/as", argv[i]);
        fd = open(path, O_RDWR);
        if (fd < 0) fd = open(path, O_RDONLY);
        if (fd < 0) {
            printf("cpupin pid=%s open failed errno=%d\n", argv[i], errno);
            bad = 1;
            continue;
        }
        memset(&st, 0, sizeof st);
        for (st.tid = 1; devctl(fd, DCMD_PROC_TIDSTATUS, &st, sizeof st, 0) == EOK; ++st.tid) {
            ++n;
            rc = set_thread(fd, st.tid, mask, &old);
            if (rc == 0) { if (!ok) first_old = old; ++ok; } else err = rc;
        }
        close(fd);
        printf("cpupin pid=%s mask=%u threads=%u ok=%u old=%u err=%d\n", argv[i], mask, n, ok, first_old, err);
        if (!n || ok != n) bad = 1;
    }
    return bad;
}
