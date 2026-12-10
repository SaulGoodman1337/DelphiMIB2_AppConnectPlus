/*
 * gstprobe - Machbarkeits- und Latenzprobe fuer GStreamer auf dem Delphi MIB2 (QNX 6.5, armv7, -marm).
 *
 *   gstprobe info                 Versionen und alle statisch eingebauten Elemente ausgeben
 *   gstprobe lat [n] [bytes]      Framework-Latenz messen: appsrc ! queue ! appsink, n Puffer (Standard 600)
 *                                 der Groesse bytes (Standard 32768, ~ ein AA-H.264-Frame), Ausgabe min/avg/max in us
 *   gstprobe launch "<pipeline>"  Pipeline wie gst-launch-1.0 starten, laeuft bis EOS oder Fehler
 *   gstprobe atomic [n]           Selbsttest der ldrex/strex-Atomics (2 Threads je n Inkremente + CAS-Zaehler),
 *                                 prueft das Endergebnis und misst ns pro Operation
 *
 * Alles statisch gelinkt: keine Plugin-Registry, kein dlopen, nichts im Dateisystem des Radios noetig.
 */
#include <gst/gst.h>
#include <gst/app/gstappsrc.h>
#include <gst/app/gstappsink.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

GST_PLUGIN_STATIC_DECLARE(coreelements);
GST_PLUGIN_STATIC_DECLARE(app);
GST_PLUGIN_STATIC_DECLARE(typefindfunctions);
GST_PLUGIN_STATIC_DECLARE(videotestsrc);
GST_PLUGIN_STATIC_DECLARE(videoconvert);
GST_PLUGIN_STATIC_DECLARE(audioconvert);
GST_PLUGIN_STATIC_DECLARE(audiotestsrc);
GST_PLUGIN_STATIC_DECLARE(videoparsersbad);

static void register_static(void)
{
	GST_PLUGIN_STATIC_REGISTER(coreelements);
	GST_PLUGIN_STATIC_REGISTER(app);
	GST_PLUGIN_STATIC_REGISTER(typefindfunctions);
	GST_PLUGIN_STATIC_REGISTER(videotestsrc);
	GST_PLUGIN_STATIC_REGISTER(videoconvert);
	GST_PLUGIN_STATIC_REGISTER(audioconvert);
	GST_PLUGIN_STATIC_REGISTER(audiotestsrc);
	GST_PLUGIN_STATIC_REGISTER(videoparsersbad);
}

static int cmd_info(void)
{
	GList *plugins, *p;
	gint n = 0;
	printf("gstreamer %s, glib %u.%u.%u\n", gst_version_string(), glib_major_version, glib_minor_version,
	       glib_micro_version);
	plugins = gst_registry_get_plugin_list(gst_registry_get());
	for (p = plugins; p; p = p->next) {
		GstPlugin *pl = GST_PLUGIN(p->data);
		GList *feats = gst_registry_get_feature_list_by_plugin(gst_registry_get(), gst_plugin_get_name(pl));
		GList *f;
		for (f = feats; f; f = f->next) {
			if (GST_IS_ELEMENT_FACTORY(f->data)) {
				printf("  %-20s %s\n", gst_plugin_get_name(pl), gst_plugin_feature_get_name(f->data));
				n++;
			}
		}
		gst_plugin_feature_list_free(feats);
	}
	gst_plugin_list_free(plugins);
	printf("elements: %d\n", n);
	return n > 0 ? 0 : 1;
}

static int cmd_lat(int n, int bytes)
{
	GError *err = NULL;
	GstElement *pipe = gst_parse_launch("appsrc name=src is-live=true do-timestamp=false format=time "
					     "! queue max-size-buffers=4 ! appsink name=sink sync=false max-buffers=4",
					     &err);
	GstElement *src, *sink;
	gint64 tmin = G_MAXINT64, tmax = 0, tsum = 0;
	int i, got = 0;
	if (!pipe) {
		printf("parse error: %s\n", err ? err->message : "?");
		return 1;
	}
	src = gst_bin_get_by_name(GST_BIN(pipe), "src");
	sink = gst_bin_get_by_name(GST_BIN(pipe), "sink");
	gst_element_set_state(pipe, GST_STATE_PLAYING);
	for (i = 0; i < n; i++) {
		GstBuffer *b = gst_buffer_new_allocate(NULL, (gsize)bytes, NULL);
		GstSample *s;
		gint64 t0 = g_get_monotonic_time();
		GST_BUFFER_OFFSET(b) = (guint64)t0;
		GST_BUFFER_PTS(b) = (GstClockTime)i * (GST_SECOND / 60);
		if (gst_app_src_push_buffer(GST_APP_SRC(src), b) != GST_FLOW_OK)
			break;
		s = gst_app_sink_pull_sample(GST_APP_SINK(sink));
		if (s) {
			gint64 d = g_get_monotonic_time() - (gint64)GST_BUFFER_OFFSET(gst_sample_get_buffer(s));
			if (d < tmin) tmin = d;
			if (d > tmax) tmax = d;
			tsum += d;
			got++;
			gst_sample_unref(s);
		}
	}
	gst_app_src_end_of_stream(GST_APP_SRC(src));
	gst_element_set_state(pipe, GST_STATE_NULL);
	gst_object_unref(src);
	gst_object_unref(sink);
	gst_object_unref(pipe);
	if (!got) {
		printf("lat: no samples\n");
		return 1;
	}
	printf("lat appsrc->queue->appsink: n=%d bytes=%d min=%lldus avg=%lldus max=%lldus\n", got, bytes,
	       (long long)tmin, (long long)(tsum / got), (long long)tmax);
	return 0;
}

static int cmd_launch(const char *desc)
{
	GError *err = NULL;
	GstElement *pipe = gst_parse_launch(desc, &err);
	GstBus *bus;
	GstMessage *m;
	int rc = 0;
	if (!pipe) {
		printf("parse error: %s\n", err ? err->message : "?");
		return 1;
	}
	gst_element_set_state(pipe, GST_STATE_PLAYING);
	bus = gst_element_get_bus(pipe);
	m = gst_bus_timed_pop_filtered(bus, GST_CLOCK_TIME_NONE, GST_MESSAGE_EOS | GST_MESSAGE_ERROR);
	if (m && GST_MESSAGE_TYPE(m) == GST_MESSAGE_ERROR) {
		GError *e = NULL;
		gchar *dbg = NULL;
		gst_message_parse_error(m, &e, &dbg);
		printf("error: %s (%s)\n", e ? e->message : "?", dbg ? dbg : "");
		g_clear_error(&e);
		g_free(dbg);
		rc = 1;
	} else {
		printf("eos\n");
	}
	if (m)
		gst_message_unref(m);
	gst_object_unref(bus);
	gst_element_set_state(pipe, GST_STATE_NULL);
	gst_object_unref(pipe);
	return rc;
}


static volatile gint at_counter;
static volatile gint at_cas;
static gint at_n;

static gpointer at_worker(gpointer d)
{
	gint i;
	(void)d;
	for (i = 0; i < at_n; i++) {
		gint old;
		g_atomic_int_inc(&at_counter);
		do {
			old = g_atomic_int_get(&at_cas);
		} while (!g_atomic_int_compare_and_exchange(&at_cas, old, old + 1));
	}
	return NULL;
}

static int cmd_atomic(int n)
{
	GThread *a, *b;
	gint64 t0, t1;
	gint i;
	volatile gint solo = 0;
	at_n = n;
	at_counter = 0;
	at_cas = 0;
	t0 = g_get_monotonic_time();
	for (i = 0; i < n; i++)
		g_atomic_int_inc(&solo);
	t1 = g_get_monotonic_time();
	printf("atomic solo: %d inc in %lld us = %.1f ns/op (lock-free=%s)\n", n, (long long)(t1 - t0),
	       n ? (double)(t1 - t0) * 1000.0 / n : 0.0,
#ifdef G_ATOMIC_LOCK_FREE
	       "ja"
#else
	       "nein"
#endif
	);
	t0 = g_get_monotonic_time();
	a = g_thread_new("at1", at_worker, NULL);
	b = g_thread_new("at2", at_worker, NULL);
	g_thread_join(a);
	g_thread_join(b);
	t1 = g_get_monotonic_time();
	printf("atomic 2 Threads: counter=%d cas=%d soll=%d, %lld us -> %s\n", at_counter, at_cas, 2 * n,
	       (long long)(t1 - t0), (at_counter == 2 * n && at_cas == 2 * n && solo == n) ? "OK" : "FEHLER");
	return (at_counter == 2 * n && at_cas == 2 * n && solo == n) ? 0 : 1;
}

int main(int argc, char **argv)
{
	gst_init(&argc, &argv);
	register_static();
	if (argc >= 2 && !strcmp(argv[1], "info"))
		return cmd_info();
	if (argc >= 2 && !strcmp(argv[1], "lat"))
		return cmd_lat(argc > 2 ? atoi(argv[2]) : 600, argc > 3 ? atoi(argv[3]) : 32768);
	if (argc >= 2 && !strcmp(argv[1], "atomic"))
		return cmd_atomic(argc > 2 ? atoi(argv[2]) : 1000000);
	if (argc >= 3 && !strcmp(argv[1], "launch"))
		return cmd_launch(argv[2]);
	printf("usage: gstprobe info | lat [n] [bytes] | atomic [n] | launch \"<pipeline>\"\n");
	return 2;
}
