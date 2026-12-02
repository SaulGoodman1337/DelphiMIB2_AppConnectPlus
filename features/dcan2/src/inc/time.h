struct timespec { long tv_sec; long tv_nsec; };
extern int nanosleep(const struct timespec *, struct timespec *);
