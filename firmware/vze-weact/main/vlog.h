/* Log: RAM-Ring (16 KiB, ueber /api/log abrufbar) + Anhaengen an vze.log auf der microSD (alle 10 s) */
#pragma once
#include <stddef.h>
void vlog_init(void);
void vlog(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
/* Ringinhalt (aelteste zuerst) nach out kopieren; Rueckgabe Laenge */
size_t vlog_dump(char *out, size_t n);
/* Neue Zeilen auf die Karte schreiben (falls eingehaengt) */
void vlog_flush(void);
