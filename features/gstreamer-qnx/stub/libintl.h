/* Minimaler libintl-Ersatz fuer QNX 6.5 (keine Uebersetzungen, gibt den Text unveraendert zurueck).
 * GLib/GStreamer brauchen nur die Symbole; auf dem Radio gibt es keine .mo-Kataloge. */
#ifndef QNX_STUB_LIBINTL_H
#define QNX_STUB_LIBINTL_H
#ifdef __cplusplus
extern "C" {
#endif
char *gettext(const char *msgid);
char *dgettext(const char *domain, const char *msgid);
char *dcgettext(const char *domain, const char *msgid, int category);
char *ngettext(const char *s, const char *p, unsigned long n);
char *dngettext(const char *domain, const char *s, const char *p, unsigned long n);
char *dcngettext(const char *domain, const char *s, const char *p, unsigned long n, int category);
char *textdomain(const char *domain);
char *bindtextdomain(const char *domain, const char *dir);
char *bind_textdomain_codeset(const char *domain, const char *codeset);
#ifdef __cplusplus
}
#endif
#endif
