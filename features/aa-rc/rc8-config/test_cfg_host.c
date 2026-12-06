/* Host test for the RC8 config parser and hooks (mocked OEM functions).
 * cc -std=c99 -Wall -Wextra -Werror -O2 test_cfg_host.c -o /tmp/tc && /tmp/tc */
#define _POSIX_C_SOURCE 200112L
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>

static const char *file_tmp, *file_sd; /* contents per path, NULL = missing */
static size_t pos;
static const char *cur;
static int opens;

static int m_open(const char *p, int f, ...)
{
    (void)f;
    ++opens;
    cur = !strcmp(p, "/ramdisk/sdmods/aa.cfg") ? file_tmp :
          !strcmp(p, "/sdc1/mods/aa/aa.cfg") ? file_sd : NULL;
    pos = 0;
    return cur ? 3 : -1;
}
static int m_read(int fd, void *b, unsigned n)
{
    size_t left = strlen(cur) - pos;
    (void)fd;
    if (n > 7) n = 7; /* force several reads */
    if (left < n) n = (unsigned)left;
    memcpy(b, cur + pos, n);
    pos += n;
    return (int)n;
}
static int m_close(int fd) { (void)fd; return 0; }

static int credits, add[8];
static char obj[0x100 + 0x1c][1];
static const char *assigned[0x200];
static void m_credits(void *s, int c) { (void)s; __atomic_store_n(&credits, c, __ATOMIC_SEQ_CST); }
static int m_add(void *s, int a, int b, int c, int d, int e, int f, int g)
{
    (void)s; add[0] = a; add[1] = b; add[2] = c; add[3] = d; add[4] = e; add[5] = f; add[6] = g;
    return 42;
}
static void m_car(void *o, void *a, void *b, void *c, void *d) { (void)o; (void)a; (void)b; (void)c; (void)d; }
static void *m_assign(void *dst, const char *s) { assigned[(char *)dst - (char *)obj] = s; return dst; }

#define CFG_HOST_TEST
#define OEM_OPEN m_open
#define OEM_READ m_read
#define OEM_CLOSE m_close
#define OEM_SET_CREDITS m_credits
#define OEM_ADD_CONFIG m_add
#define OEM_SET_CAR m_car
#define OEM_SET_HU m_car
#define OEM_ASSIGN m_assign
#include "cfg.c"
struct cfg cfg_state;

static int fails;
#define CHECK(c) do { if (!(c)) { printf("FAIL line %d: %s\n", __LINE__, #c); ++fails; } } while (0)

static void reset(const char *t, const char *s)
{
    memset(&cfg_state, 0, sizeof cfg_state);
    memset(assigned, 0, sizeof assigned);
    file_tmp = t; file_sd = s; opens = 0; credits = 0;
}
static void run(void)
{
    cfg_credits(obj, 4);
    CHECK(cfg_video(obj, 1, 60, 0, 0, 110, 0, 10000) == 42);
    cfg_car(obj, 0, 0, 0, 0);
    cfg_hu(obj, 0, 0, 0, 0);
}
static const char *at(int off) { return assigned[off]; }

static void *thr(void *a) { (void)a; cfg_credits(obj, 4); return NULL; }

int main(void)
{
    /* 1. no file: defaults, nothing assigned */
    reset(NULL, NULL);
    run();
    CHECK(opens == 2 && credits == 4);
    CHECK(add[0] == 1 && add[1] == 60 && add[4] == 110 && add[6] == 10000);
    { int i, any = 0; for (i = 0; i < 0x200; ++i) any |= assigned[i] != 0; CHECK(!any); }

    /* 2. full config, BOM, CRLF, blanks, comments, loaded once */
    reset("\xef\xbb\xbf# Kommentar\r\n dpi = 140 \r\ncredits=2\r\nfps=30\r\nresolution=800x480\r\n"
          "make=Google\r\nmodel=Desktop Headunit\r\nyear=2024\r\nvehicle_id=abc 123\r\n"
          "hu_make=Google\r\nhu_model=Desktop Headunit\r\nhu_sw_build=b1\r\nhu_sw_version=1.0", "dpi=200\n");
    run(); run();
    CHECK(opens == 1);
    CHECK(credits == 2 && add[0] == 1 && add[1] == 30 && add[4] == 140);
    CHECK(at(0x14) && !strcmp(at(0x14), "Google"));
    CHECK(at(0x30) && !strcmp(at(0x30), "Desktop Headunit"));
    CHECK(at(0x4c) && !strcmp(at(0x4c), "2024"));
    CHECK(at(0x68) && !strcmp(at(0x68), "abc 123"));
    CHECK(at(0x84) && !strcmp(at(0x84), "Google"));
    CHECK(at(0xa0) && !strcmp(at(0xa0), "Desktop Headunit"));
    CHECK(at(0xbc) && !strcmp(at(0xbc), "b1"));
    CHECK(at(0xd8) && !strcmp(at(0xd8), "1.0"));

    /* 3. SD fallback, invalid values keep defaults, unknown keys ignored */
    reset(NULL, "dpi=9999\ncredits=0\nfps=45\nresolution=1280x720\nfoo=bar\nmake=\n"
                "model=0123456789012345678901234567890123456789012345678901234567890123\n"
                "year=2020\ndpi=abc\n=x\nnoequals\n");
    run();
    CHECK(opens == 2 && credits == 4 && add[0] == 1 && add[1] == 60 && add[4] == 110);
    CHECK(!at(0x14) && !at(0x30) && at(0x4c) && !strcmp(at(0x4c), "2020"));

    /* 4. partial: only dpi */
    reset("dpi=120", NULL);
    run();
    CHECK(credits == 4 && add[1] == 60 && add[4] == 120 && !at(0x14));

    /* 5. file larger than the buffer is truncated safely */
    {
        static char big[6000];
        memset(big, '#', sizeof big - 1);
        memcpy(big, "fps=30\n", 7);
        reset(big, NULL);
        run();
        CHECK(add[1] == 30 && cfg_state.buf[BUF_SIZE - 1] == 0);
    }

    /* 6. concurrent first use: loaded exactly once */
    {
        pthread_t t[8]; int i;
        reset("credits=3\n", NULL);
        for (i = 0; i < 8; ++i) pthread_create(&t[i], NULL, thr, NULL);
        for (i = 0; i < 8; ++i) pthread_join(t[i], NULL);
        CHECK(opens == 1 && credits == 3);
    }

    if (!fails) printf("PASS defaults, full config, fallback/invalid, partial, oversize, concurrent\n");
    return fails != 0;
}
