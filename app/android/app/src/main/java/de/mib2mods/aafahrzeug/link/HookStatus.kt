package de.mib2mods.aafahrzeug.link

/**
 * Statuszeile des Dongles (WASM-Hook mib2link oder aa-proxy-rs plain_link), z. B.
 * "ok aa=0 q=0 rx=12 tx=12 old=0 md=5310 hu=12 bq=0 btx=88 ob=0 brx=88 blost=0 pl=1 pr=1 ss=3".
 *
 * Befund 10.12. (Daniel: "Radio Connection instabil", Startseite "Dongle bereit, Android Auto laeuft nicht
 * ueber den Dongle", obwohl AA lief): aa=1 heisst nur "das Handy hat in den letzten 3 s einen verschluesselten
 * Dienst-Frame geschickt" (plain_link LIVE_MS = 3000, on_phone_frame). Zeigt das Radio das VW-Menue (kein
 * AA-Video) und laeuft kein Ton, schickt das Handy nur Pings auf Kanal 0, die nicht zaehlen -> aa=0. Der
 * Seitenkanal ist dann aber weiter offen: der Dongle schreibt wartende Anfragen auch ohne Handy-Frame ans
 * Radio (notify), solange die Sitzung laeuft (session/ready). Die App hielt aa=0 bis 1.0.51 fuer "kein
 * Tunnel" und liess Werte, Tempolimit-Weg und Befehle fallen.
 *
 * Ab 1.0.52 gilt der Tunnel als offen, wenn aa=1 ODER das Radio in derselben Sitzung (ss gleich) in den
 * letzten [QUIET_MS] geantwortet hat (brx oder hu gestiegen) bzw. eine aktive Pruefung (RadioFiles INFO)
 * gelang. pl=1 pr=0 = Radio hat den Klartextkanal in dieser Sitzung noch nicht bestaetigt -> keine Pruefung.
 * Ab Dongle-4 (aa-proxy-rs Patch 0010) steht am Ende "rd=1", solange eine Sitzung laeuft und bereit ist; ist das
 * Feld da, entscheidet es allein (keine aktive Pruefung), sonst gilt die brx/hu-Logik.
 * Reines Kotlin (JVM-Test PureLogicTest.hookStatus).
 */
data class HookStatus(
    val ok: Boolean, val aa: Boolean, val brx: Long, val hu: Long, val ss: Long,
    /** plain_link (pl=1); false = WASM-Hook. */
    val plain: Boolean,
    /** Radio hat plain=1 in dieser Sitzung bestaetigt (nur plain_link, sonst true). */
    val ack: Boolean,
    val direct: Boolean,
    /** Dongle-4 (Patch 0010): rd=1 = Sitzung laeuft und ist bereit (unabhaengig vom 3-s-Fenster von aa); null = Feld fehlt. */
    val ready: Boolean? = null,
) {
    companion object {
        const val QUIET_MS = 20_000L

        fun parse(r: String): HookStatus? {
            if (!r.startsWith("ok") && !r.startsWith("err")) return null
            val f = HashMap<String, String>()
            for (t in r.split(' ')) {
                val e = t.indexOf('=')
                if (e > 0) f[t.substring(0, e)] = t.substring(e + 1)
            }
            val plain = f["pl"] == "1"
            return HookStatus(
                ok = r.startsWith("ok"), aa = f["aa"] == "1",
                brx = f["brx"]?.toLongOrNull() ?: -1, hu = f["hu"]?.toLongOrNull() ?: -1, ss = f["ss"]?.toLongOrNull() ?: -1,
                plain = plain, ack = !plain || f["pr"] == "1", direct = r.contains(" direct"),
                ready = f["rd"]?.let { it == "1" },
            )
        }
    }

    /**
     * Verfolgt Antworten des Radios ueber mehrere Statuszeilen. [note] je Antwort des Dongles,
     * [up] = Tunnel benutzbar. Uhr injizierbar fuer den Test.
     */
    class Tracker(private val now: () -> Long = System::currentTimeMillis) {
        @Volatile var radioAt = 0L
            private set
        private var lastBrx = -1L
        private var lastHu = -1L
        private var lastSs = Long.MIN_VALUE
        @Volatile var last: HookStatus? = null
            private set

        @Synchronized
        fun note(h: HookStatus) {
            if (h.ss != lastSs) {
                // neue AA-Sitzung am Dongle: alte Antworten zaehlen nicht
                if (lastSs != Long.MIN_VALUE) radioAt = 0
                lastSs = h.ss
            } else if ((h.brx >= 0 && lastBrx >= 0 && h.brx > lastBrx) || (h.hu >= 0 && lastHu >= 0 && h.hu > lastHu)) {
                radioAt = now()
            }
            lastBrx = h.brx; lastHu = h.hu
            last = h
        }

        /** Aktive Pruefung (Antwort des Radios auf INFO) gelungen. */
        fun radioAnswered() { radioAt = now() }

        fun quietOk(): Boolean = now() - radioAt < QUIET_MS

        fun up(): Boolean {
            val h = last ?: return false
            // Dongle meldet rd: das ist die Wahrheit (bereit = Seitenkanal offen); sonst brx/hu-Logik
            h.ready?.let { return h.ok && (h.aa || h.direct || it) }
            return h.ok && (h.aa || h.direct || quietOk())
        }

        /** Lohnt eine aktive Pruefung? Dongle antwortet, aa=0, Radio laenger still, Klartextkanal bestaetigt. */
        fun needCheck(): Boolean {
            val h = last ?: return false
            val t = now()
            if (h.ready != null || !h.ok || h.aa || h.direct || !h.ack || t - radioAt <= 8_000 || t - checkAt < 10_000) return false
            checkAt = t
            return true
        }

        @Volatile private var checkAt = Long.MIN_VALUE / 2
    }
}
