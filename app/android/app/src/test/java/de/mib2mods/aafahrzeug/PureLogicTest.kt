package de.mib2mods.aafahrzeug

import de.mib2mods.aafahrzeug.data.RadioValues
import de.mib2mods.aafahrzeug.obd.ElmParser
import de.mib2mods.aafahrzeug.obd.Formula
import de.mib2mods.aafahrzeug.obd.ObdCommand
import de.mib2mods.aafahrzeug.tools.CfgFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** JVM-Tests der Android-freien Logik (laufen im CI-Build mit). */
class PureLogicTest {
    @Test fun formula() {
        val b = intArrayOf(0x1A, 0xF8, 0x80, 0xFF)
        assertEquals(1726.0, Formula("u16(A,B)/4").eval(b), 1e-9)
        assertEquals(-14.0, Formula("A-40").eval(intArrayOf(26)), 1e-9)
        assertEquals(-128.0, Formula("s8(C)").eval(b), 1e-9)
        assertEquals(-1.0, Formula("s16(D,D)").eval(b), 1e-9)
        assertEquals(1.0, Formula("bit(C,7)").eval(b), 1e-9)
        assertEquals(12.6, Formula("V").eval(IntArray(0), 12.6), 1e-9)
        assertEquals(7.0, Formula("1+2*3").eval(b), 1e-9)
        assertEquals(9.0, Formula("(1+2)*3").eval(b), 1e-9)
        assertEquals(1.0, Formula("A>10").eval(b), 1e-9)
        assertEquals(0x0F.toDouble(), Formula("D & 0x0F").eval(b), 1e-9)
        assertEquals(3.0, Formula("D >> 6").eval(b), 1e-9)
        assertNull(Formula.check("u16(A,B)*0.1-40"))
        assertNotNull(Formula.check("u16(A"))
        assertNotNull(Formula.check("foo(A)"))
        try { Formula("E").eval(b); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun elmSingle() {
        assertEquals(listOf(0x1A, 0xF8), ElmParser.bytes("010C", "41 0C 1A F8 \r\r>").toList())
        assertEquals(listOf(0x7B), ElmParser.bytes("0105", "SEARCHING...\r41 05 7B\r>").toList())
    }

    @Test fun elmMulti() {
        val raw = "00B\r0: 62 F4 0C 12 34 56\r1: 78 9A BC DE 00 00 00\r>"
        assertEquals(listOf(0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC, 0xDE, 0, 0, 0), ElmParser.bytes("22F40C", raw).toList())
    }

    @Test fun elmErrors() {
        try { ElmParser.bytes("010C", "NO DATA\r>"); fail() } catch (e: ElmParser.NoData) { }
        try { ElmParser.bytes("22F40C", "7F 22 31\r>"); fail() } catch (e: ElmParser.NoData) { assertTrue(e.message!!.contains("31")) }
        assertEquals(12.4, ElmParser.number("12.4V\r>"), 1e-9)
    }

    @Test fun obdCommandRoundTrip() {
        for (c in ObdCommand.DEFAULTS) assertEquals(c, ObdCommand.parse(c.line()))
        assertTrue(ObdCommand.DEFAULTS.last().adapter)
        assertNull(ObdCommand.parse("x|y"))
        assertEquals("ab_c", ObdCommand.parse("Ab-C|L|7E0|010C|A|u|0|1")!!.key)
    }

    @Test fun radioValues() {
        val v = RadioValues.parse("ram/aaapp/values.txt", "ts=12\naacar=1\nv.oil=87\nv.cool=--\ncar.Foo=bar\nsnd.X=1\n")
        assertEquals(mapOf("ts" to "12", "aacar" to "1", "v.oil" to "87", "v.cool" to "--"), v)
        val c = RadioValues.parse("ram/aa_car", "pbrake=0\ntemp_c10=-35\nrange_km=512\n")
        assertEquals("-3.5", c["car.temp"]); assertEquals("512", c["car.range_km"])
        assertEquals("83", RadioValues.parse("ram/aa_battery", "83 7200 0\n")["phone.batt"])
        assertEquals(5.3, RadioValues.number("5,3 l/100km")!!, 1e-9)
        assertNull(RadioValues.number("--"))
    }

    @Test fun cfgFile() {
        val t = "# Kopf\n\n# Bildrate\n#  30 oder 60\nfps=60\n#copy=4\ncopy=3 # stabil\nlog=1\n"
        val c = CfgFile(t)
        assertEquals(listOf("fps", "copy", "log"), c.entries.map { it.key })
        assertEquals("Bildrate\n30 oder 60", c.entries[0].help)
        assertEquals("3", c.entries[1].value)
        assertTrue(c.entries[2].bool)
        val n = c.with(mapOf("copy" to "4", "log" to "0"))
        assertEquals("# Kopf\n\n# Bildrate\n#  30 oder 60\nfps=60\n#copy=4\ncopy=4 # stabil\nlog=0\n", n)
        assertEquals(t, c.with(emptyMap()))
    }
}
