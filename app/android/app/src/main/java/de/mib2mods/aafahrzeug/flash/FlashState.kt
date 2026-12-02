package de.mib2mods.aafahrzeug.flash

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Fortschritt eines Paket-Vorgangs, fuer Benachrichtigung, Handy-UI und AA-Seite. */
data class FlashProgress(
    val running: Boolean = false,
    val title: String = "",
    val phase: String = "",
    /** 0..100, -1 = unbestimmt. */
    val percent: Int = -1,
    val detail: String = "",
    val done: Boolean = false,
    val error: String? = null,
    val startedAt: Long = 0,
)

object FlashState {
    private val _p = MutableStateFlow(FlashProgress())
    val progress: StateFlow<FlashProgress> = _p

    /** Waehrend true ruhen Statusfrage und Werte-Abruf (LinkManager). */
    val busy: Boolean get() = _p.value.running

    @Volatile var cancel = false

    fun set(p: FlashProgress) {
        _p.value = p
    }

    fun update(f: (FlashProgress) -> FlashProgress) {
        _p.value = f(_p.value)
    }

    fun clear() {
        if (!_p.value.running) _p.value = FlashProgress()
    }
}

class FlashCancelled : RuntimeException("abgebrochen")
