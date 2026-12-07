/* Wird per -include vor jeder C-Datei geladen.
 * QNX 6.5 definiert in <sys/target_nto.h> "#ifndef _NULL / #define _NULL 0", also NULL als Ganzzahl 0.
 * GStreamer setzt NULL in Makros wie GST_ELEMENT_ERROR(..., NULL) direkt hinter einen Funktionsnamen
 * ("_gst_element_error_printf NULL"), was mit 0 nicht uebersetzt. Als Zeiger ist es auch fuer
 * Vararg-Sentinels (g_object_new(..., NULL)) korrekt. */
#ifndef __cplusplus
#define _NULL ((void *)0)
#endif
