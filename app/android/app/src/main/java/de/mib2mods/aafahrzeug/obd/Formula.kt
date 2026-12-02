package de.mib2mods.aafahrzeug.obd

/**
 * Kleine Formelsprache fuer eigene OBD-/UDS-Befehle (reines Kotlin, Host-Test
 * hosttest/ObdTest). Variablen A..Z = Datenbytes der Antwort (A = erstes Byte
 * nach Service-Echo und PID/DID), V = Zahl aus einer Textantwort (z. B. ATRV
 * "12.6V"). Operatoren + - * / % ( ), Vergleich > < >= <= == (1/0), bitweise &
 * | und Schiebung << >>. Funktionen:
 *   s8(A)        Byte vorzeichenbehaftet
 *   u16(A,B)     A*256+B          s16(A,B) vorzeichenbehaftet
 *   u32(A,B,C,D) 32 Bit
 *   bit(A,n)     Bit n (0 = niederwertigstes)
 *   min(x,y) max(x,y) abs(x) round(x)
 * Beispiele: Drehzahl 010C "u16(A,B)/4", Kuehlmittel 0105 "A-40".
 */
class Formula(private val src: String) {
    private var pos = 0
    private lateinit var vars: (Char) -> Double

    fun eval(bytes: IntArray, v: Double = Double.NaN): Double {
        vars = { c ->
            if (c == 'V') v
            else {
                val i = c - 'A'
                if (i < bytes.size) bytes[i].toDouble() else throw IllegalArgumentException("Byte $c fehlt in der Antwort")
            }
        }
        pos = 0
        val r = cmp()
        skip()
        if (pos < src.length) throw IllegalArgumentException("Unerwartet '${src[pos]}' an Stelle ${pos + 1}")
        return r
    }

    private fun skip() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun eat(s: String): Boolean {
        skip()
        if (src.startsWith(s, pos)) {
            pos += s.length; return true
        }
        return false
    }

    private fun cmp(): Double {
        var l = bits()
        while (true) {
            l = when {
                eat(">=") -> if (l >= bits()) 1.0 else 0.0
                eat("<=") -> if (l <= bits()) 1.0 else 0.0
                eat("==") -> if (l == bits()) 1.0 else 0.0
                eat(">") && !src.startsWith(">", pos) -> if (l > bits()) 1.0 else 0.0
                eat("<") && !src.startsWith("<", pos) -> if (l < bits()) 1.0 else 0.0
                else -> return l
            }
        }
    }

    private fun bits(): Double {
        var l = shift()
        while (true) {
            l = when {
                eat("&") -> (l.toLong() and shift().toLong()).toDouble()
                eat("|") -> (l.toLong() or shift().toLong()).toDouble()
                else -> return l
            }
        }
    }

    private fun shift(): Double {
        var l = add()
        while (true) {
            l = when {
                eat("<<") -> (l.toLong() shl add().toInt()).toDouble()
                eat(">>") -> (l.toLong() shr add().toInt()).toDouble()
                else -> return l
            }
        }
    }

    private fun add(): Double {
        var l = mul()
        while (true) {
            l = when {
                eat("+") -> l + mul()
                eat("-") -> l - mul()
                else -> return l
            }
        }
    }

    private fun mul(): Double {
        var l = unary()
        while (true) {
            l = when {
                eat("*") -> l * unary()
                eat("/") -> l / unary()
                eat("%") -> l % unary()
                else -> return l
            }
        }
    }

    private fun unary(): Double = if (eat("-")) -unary() else atom()

    private fun atom(): Double {
        skip()
        if (pos >= src.length) throw IllegalArgumentException("Formel endet zu frueh")
        val c = src[pos]
        if (eat("(")) {
            val r = cmp()
            if (!eat(")")) throw IllegalArgumentException("')' fehlt")
            return r
        }
        if (c.isDigit() || c == '.') {
            if (src.startsWith("0x", pos) || src.startsWith("0X", pos)) {
                val st = pos + 2
                var e = st
                while (e < src.length && src[e].isLetterOrDigit()) e++
                pos = e
                return src.substring(st, e).toLong(16).toDouble()
            }
            val st = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            return src.substring(st, pos).toDouble()
        }
        if (c.isLetter()) {
            val st = pos
            while (pos < src.length && src[pos].isLetterOrDigit()) pos++
            val name = src.substring(st, pos)
            if (eat("(")) {
                val args = ArrayList<Double>()
                if (!eat(")")) {
                    do args += cmp() while (eat(","))
                    if (!eat(")")) throw IllegalArgumentException("')' fehlt nach $name")
                }
                return call(name.lowercase(), args)
            }
            if (name.length == 1 && name[0] in 'A'..'Z') return vars(name[0])
            throw IllegalArgumentException("Unbekannt: $name")
        }
        throw IllegalArgumentException("Unerwartet '$c' an Stelle ${pos + 1}")
    }

    private fun call(n: String, a: List<Double>): Double {
        fun need(k: Int) {
            if (a.size != k) throw IllegalArgumentException("$n braucht $k Werte")
        }
        return when (n) {
            "s8" -> { need(1); val x = a[0].toInt() and 0xff; (if (x > 127) x - 256 else x).toDouble() }
            "u16" -> { need(2); ((a[0].toInt() and 0xff) * 256 + (a[1].toInt() and 0xff)).toDouble() }
            "s16" -> { need(2); val x = (a[0].toInt() and 0xff) * 256 + (a[1].toInt() and 0xff); (if (x > 32767) x - 65536 else x).toDouble() }
            "u32" -> { need(4); a.fold(0L) { s, b -> s * 256 + (b.toLong() and 0xff) }.toDouble() }
            "bit" -> { need(2); ((a[0].toLong() shr a[1].toInt()) and 1L).toDouble() }
            "min" -> { need(2); minOf(a[0], a[1]) }
            "max" -> { need(2); maxOf(a[0], a[1]) }
            "abs" -> { need(1); kotlin.math.abs(a[0]) }
            "round" -> { need(1); kotlin.math.round(a[0]) }
            else -> throw IllegalArgumentException("Unbekannte Funktion $n")
        }
    }

    companion object {
        /** Prueft eine Formel mit Testbytes; null = ok, sonst Fehlertext. */
        fun check(src: String): String? = try {
            Formula(src).eval(IntArray(26) { 1 }, 1.0); null
        } catch (e: Exception) {
            e.message
        }
    }
}
