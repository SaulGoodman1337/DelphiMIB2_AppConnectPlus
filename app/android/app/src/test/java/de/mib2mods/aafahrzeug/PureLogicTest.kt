package de.mib2mods.aafahrzeug

import de.mib2mods.aafahrzeug.data.RadioModel
import de.mib2mods.aafahrzeug.data.RadioValues
import de.mib2mods.aafahrzeug.data.SoundModel
import de.mib2mods.aafahrzeug.data.SetupModel
import de.mib2mods.aafahrzeug.obd.ElmParser
import de.mib2mods.aafahrzeug.obd.Formula
import de.mib2mods.aafahrzeug.obd.ObdCommand
import de.mib2mods.aafahrzeug.tools.CfgFile
import de.mib2mods.aafahrzeug.vze.BapSign
import de.mib2mods.aafahrzeug.vze.GatewayRouting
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

    // Prüfbyte = unterstes CRC-32-Byte (FUN_000b4718), am Auto bestätigt (oberes Byte -> NRC 31)
    @Test fun gatewayRouting() {
        val r0 = GatewayRouting.rule(true, 0x10, 0x17332110, 0x12, 0x17332110)
        assertEquals("01 10 17 33 21 10 12 17 33 21 10 0D", GatewayRouting.hex(r0, " "))
        val r1 = GatewayRouting.rule(true, 0x12, 0x17332101, 0x10, 0x17332101)
        assertEquals("01 12 17 33 21 01 10 17 33 21 01 D1", GatewayRouting.hex(r1, " "))
        assertEquals("2E05F0" + GatewayRouting.hex(r0), GatewayRouting.hex(GatewayRouting.writeRequest(0, r0)))
        assertEquals(0x1234A4FFL, GatewayRouting.key(0x12345678L))
        assertEquals(0x12345678L, GatewayRouting.seedFromBytes(intArrayOf(0x12, 0x34, 0x56, 0x78)))
        val rules = GatewayRouting.parseRules(GatewayRouting.DEFAULT_RULES)
        assertEquals(2, rules.size)
        assertEquals(0x12, rules[0].dst)
        assertTrue(GatewayRouting.describe(r0).startsWith("aktiv: diag 0x17332110 -> kombi"))
        try { GatewayRouting.rule(true, 0x10, 1, 0x10, 1); fail() } catch (e: IllegalArgumentException) { }
    }

    @Test fun bapSign() {
        val f = BapSign.build(BapSign.DEFAULT_TEMPLATE, 50)
        assertEquals(2 + 1 + 17, f.size)   // ANTWORT-Zeilen erzeugen keine Frames; 0x10 = 120 Byte -> 18 Frames
        assertEquals("STPX h:17332110, d:484F00, r:0", f[0].stpx())      // Status, LSG 0x21, Fkt 0x0F
        assertEquals("STPX h:17332110, d:38440A, r:0", f[1].stpx())      // HeartbeatStatus, Fkt 0x04
        assertEquals("80 78 48 50 01 32 00 00", f[2].dataHex())   // RoadSigns 120 Byte, Schild 1 = Tempo 50
        assertEquals("CF 00 00 00 00 00 00 00", f[18].dataHex())
        assertEquals("C0 00 00 00 00", f[19].dataHex())               // Folgezaehler laeuft ueber; 116 = 16*7 + 4
        // Mehrteiler: 10 Nutzbytes -> Start (Laenge, Header, 4 Daten) + 1 Folgeframe (6 Daten)
        val m = BapSign.bapFrames(BapSign.VZA_FSG, 4, 0x21, 0x10, IntArray(10) { it })
        assertEquals(2, m.size)
        assertEquals("80 0A 48 50 00 01 02 03", m[0].dataHex())
        assertEquals("C0 04 05 06 07 08 09", m[1].dataHex())
        // echte Kombi-Anfrage (Daniel 04.12. 20:46): Get BAP_Config, LSG 0x21
        val rx = BapSign.parseRx("17 33 21 01 18 42")!!
        assertEquals(0x17332101L, rx.first)
        assertEquals(1, rx.second.op); assertEquals(0x21, rx.second.lsg); assertEquals(0x02, rx.second.fct)
        assertEquals("78 07 F0 00 00 00 00 00", BapSign.functionList(BapSign.SUPPORTED_FCTS).joinToString(" ") { "%02X".format(it) })
        assertEquals("48 42 03 00 21 00 03 04", BapSign.bapFrames(BapSign.VZA_FSG, 4, 0x21, 2, BapSign.CONFIG_CANDIDATES[0])[0].dataHex())
        assertEquals(43, BapSign.CONFIG_CANDIDATES.size)
        val ans = BapSign.answers(BapSign.DEFAULT_TEMPLATE, 60)
        assertEquals(listOf(0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x12, 0x13), BapSign.props(ans))
        assertEquals(120, ans.getValue(0x10).size)
        assertEquals(0x3C, ans.getValue(0x10)[1])
        assertEquals(127, BapSign.statusAll(ans).size)
        assertEquals(141, BapSign.getAllVariant(1, ans)!!.size)
        assertEquals(128, BapSign.getAllVariant(2, ans)!!.size)
        assertEquals(144, BapSign.getAllVariant(3, ans)!!.size)
        assertNull(BapSign.getAllVariant(4, ans))
        assertEquals(1, BapSign.getAllFromTemplate(BapSign.DEFAULT_TEMPLATE))
        assertNull(BapSign.getAllFromTemplate("ANTWORT 0F 00"))
        assertEquals("0D 01 01 0E 01 00", BapSign.getAllVariant(1, ans)!!.copyOfRange(0, 6).joinToString(" ") { "%02X".format(it) })
        assertNull(BapSign.check(BapSign.DEFAULT_TEMPLATE))
        assertNotNull(BapSign.check("17332110 ZZ"))
        assertNotNull(BapSign.check("17332110 00 00 00 00 00 00 00 00 00"))
        assertEquals("7E0", BapSign.build("7E0 01", 0)[0].idHex())
    }

    // echte Antwort des Gateways (Daniel, 03.12. 21:36): leere Regel, Fuellbytes AA
    @Test fun udsParse() {
        val raw = "00F\n0: 62 05 F0 00 00 00\n1: 00 00 00 00 00 00 00\n2: 00 00 AA AA AA AA AA"
        val r = GatewayRouting.parseUds(raw, 0x22)
        assertEquals(15, r.size)
        assertEquals(12, r.drop(3).size)
        assertTrue(r.drop(3).all { it == 0 })
        // auch als eine Zeile zusammengefuegt
        assertEquals(15, GatewayRouting.parseUds(raw.replace('\n', ' '), 0x22).size)
        assertEquals(listOf(0x6E, 0x05, 0xF0), GatewayRouting.parseUds("6E 05 F0", 0x2E).toList())
        assertEquals(listOf(0x67, 0x03, 0x12, 0x34, 0x56, 0x78), GatewayRouting.parseUds("67 03 12 34 56 78", 0x27).toList())
        try { GatewayRouting.parseUds("7F 27 35", 0x27); fail() } catch (e: GatewayRouting.UdsError) { assertTrue(e.message!!.contains("NRC 35")) }
        try { GatewayRouting.parseUds("NO DATA", 0x22); fail() } catch (e: GatewayRouting.UdsError) { }
        // responsePending vor der endgueltigen Antwort
        assertEquals(listOf(0x6E, 0x05, 0xF0), GatewayRouting.parseUds("7F 2E 78\n6E 05 F0", 0x2E).toList())
        try { GatewayRouting.parseUds("7F 2E 78", 0x2E); fail() } catch (e: GatewayRouting.UdsError) { assertTrue(e.message!!.contains("NRC 78")) }
        try { GatewayRouting.parseUds("7F 2E 78 7F 2E 31", 0x2E); fail() } catch (e: GatewayRouting.UdsError) { assertTrue(e.message!!.contains("NRC 31")) }
    }

    @Test fun setup() {
        val m = RadioValues.parse("ram/aaapp/setup.txt", "cs.ok=1\ncs.light.drl=1\ncs.light.drl.a=1\nsnd.bass=2\ncs.sia=2 120 2 9500 0\n")
        assertEquals("1", m["cs.light.drl"])
        assertEquals("1", m["cs.light.drl.a"])
        assertNull(m["snd.bass"])
        assertNull(RadioValues.parse("ram/aaapp/values.txt", "cs.light.drl=1\n")["cs.light.drl"])
        val home = SetupModel.item("light.chome")!!
        assertEquals(15, SetupModel.step(home, 10, 1))
        assertEquals(5, SetupModel.step(home, 10, -1))
        assertNull(SetupModel.step(home, 30, 1))
        assertNull(SetupModel.step(home, null, 1))
        assertEquals(10, SetupModel.step(home, 7, 1))
        assertEquals("15 s", SetupModel.text(home, 15))
        assertEquals("Mittel", SetupModel.text(SetupModel.item("light.sens")!!, 1))
        assertEquals("an", SetupModel.text(SetupModel.item("light.drl")!!, 1))
        assertEquals("car light.drl 0", SetupModel.cmd("light.drl", 0))
        assertEquals("car bc.reset1", SetupModel.cmd("bc.reset1"))
        assertEquals("in 120 Tagen oder in 9500 km", SetupModel.service("2 120 2 9500 0"))
        assertEquals("seit 3 Tagen überfällig", SetupModel.service("3 3 0 0 0"))
        assertEquals("noch nicht berechnet", SetupModel.service("1 0 1 0 0"))
        assertNull(SetupModel.service("x"))
        // Schluessel eindeutig, Auswahl-Bereiche passen zu den Optionen
        val keys = SetupModel.GROUPS.flatMap { g -> g.items.map { it.key } }
        assertEquals(keys.size, keys.toSet().size)
        for (g in SetupModel.GROUPS) for (it in g.items) if (it.kind == SetupModel.Kind.CHOICE) assertEquals(it.options.size - 1, it.max)
        // Radio-SETUP (1.0.48 Nachtrag): Uhr zweistellig, Zeitzonen 0..34, Zeitquelle ohne Wert 1
        assertEquals("09", SetupModel.text(SetupModel.item("time.h")!!, 9))
        assertEquals("2026", SetupModel.text(SetupModel.item("date.y")!!, 2026))
        assertEquals(35, SetupModel.ZONES.size)
        assertEquals("UTC+1 (MEZ)", SetupModel.text(SetupModel.item("time.zone")!!, 16))
        assertEquals("GPS", SetupModel.text(SetupModel.item("time.src")!!, 2))
        assertEquals("1", SetupModel.text(SetupModel.item("time.src")!!, 1))
        assertEquals("Meilen", SetupModel.text(SetupModel.item("unit.dist")!!, 1))
        assertEquals("car time.h -1", SetupModel.cmd("time.h", -1))
        assertEquals("car reset.factory", SetupModel.cmd("reset.factory"))
        assertEquals(SetupModel.Kind.ACTION, SetupModel.item("reset.oil")!!.kind)
    }

    @Test fun sound() {
        val m = RadioValues.parse("ram/aaapp/sound.txt", "snd.ok=1\nsnd.bass=2\nsnd.bass.r=-9 9\nv.oil=90\n")
        assertEquals("2", m["snd.bass"])
        assertEquals("-9 9", m["snd.bass.r"])
        assertNull(RadioValues.parse("ram/aaapp/values.txt", "snd.updateBass=1 2\n")["snd.updateBass"])
        val bass = SoundModel.TONES[1]
        assertEquals(-9..9, SoundModel.range(bass, "-9 9"))
        assertEquals(-9..9, SoundModel.range(bass, null))
        assertEquals(0..30, SoundModel.range(SoundModel.VOLUMES[0], "0 30"))
        assertEquals(-6..6, SoundModel.range(bass, " -6  6 "))
        assertEquals(3, SoundModel.step(2, 1, -9..9))
        assertNull(SoundModel.step(9, 1, -9..9))
        assertNull(SoundModel.step(null, 1, -9..9))
        assertEquals("snd balfad -3 4", SoundModel.cmd("balfad", -3, 4))
        assertEquals("snd navcall", SoundModel.cmd("navcall"))
        assertEquals("+2", SoundModel.signed(2))
        assertEquals("--", SoundModel.signed(null))
        // SOUND-Taste (aakeys v4.2): ram/aaapp/open.txt
        assertEquals("sound", SoundModel.parseOpen("1733731200000 sound\n"))
        assertEquals("sound", SoundModel.parseOpen(" 42 SOUND "))
        assertNull(SoundModel.parseOpen(""))
        assertNull(SoundModel.parseOpen(null))
        assertNull(SoundModel.parseOpen("sound"))
        assertNull(SoundModel.parseOpen("x sound"))
        assertNull(SoundModel.parseOpen("1 ../etc"))
        assertEquals(4, SoundModel.characterCurve(3).size)
        assertEquals(0 to 0, SoundModel.focusPoint(2))
    }

    @Test fun aaFlagsParse() {
        val l = de.mib2mods.aafahrzeug.tools.PhenotypeFlags.parse("# Kommentar\nCarWidgets__enabled\nFoo__bar=false  # x\nx=1\nnum.flag=42\nbad name=1\nCarWidgets__enabled=false\n")
        org.junit.Assert.assertEquals(listOf("CarWidgets__enabled", "Foo__bar", "num.flag"), l.map { it.name })
        org.junit.Assert.assertEquals("true", l[0].value)
        org.junit.Assert.assertTrue(l[1].isBool)
        org.junit.Assert.assertTrue(l[2].isInt)
    }

    @Test fun aaFlagsDefaultList() {
        val l = de.mib2mods.aafahrzeug.tools.PhenotypeFlags.parse(de.mib2mods.aafahrzeug.tools.PhenotypeFlags.DEFAULT_LIST)
        org.junit.Assert.assertEquals(listOf("CieloFeature__earth_enabled", "CieloFeature__earth_status"), l.map { it.name })
        org.junit.Assert.assertEquals("CAR.SYS", l[1].value)
    }

    @Test fun navCardSlots() {
        val s = de.mib2mods.aafahrzeug.navkarte.NavCard.slots(listOf(
            Triple("Motoröl", "92", "°C"), Triple("Kühlmittel", null, "°C"), Triple("Getriebeöl", "85", "°C"),
            Triple("Bordspannung", "14,2", "V"), Triple("Limit", "50", "")))
        org.junit.Assert.assertEquals(3, s.size)
        org.junit.Assert.assertEquals(de.mib2mods.aafahrzeug.navkarte.NavSlot("Motoröl", "92 °C"), s[0])
        org.junit.Assert.assertEquals("Getriebeöl", s[1].name)
        org.junit.Assert.assertEquals("14,2 V", s[2].tta)
        org.junit.Assert.assertTrue(de.mib2mods.aafahrzeug.navkarte.NavCard.slots(listOf(Triple("x", null, ""))).isEmpty())
    }

    @Test fun writeCheck() {
        var t = 0L
        val vals = HashMap<String, Int>()
        val c = de.mib2mods.aafahrzeug.data.WriteCheck({ vals[it] }, { t })
        vals["a"] = 0
        c.start("a", 1)
        assertEquals("wird gesetzt …", c.status("a")!!.text)
        c.sent("a", "OK car a 1")
        assertEquals(de.mib2mods.aafahrzeug.data.WriteCheck.Phase.PENDING, c.status("a")!!.phase)
        vals["a"] = 1; t = 1000
        assertEquals("✓ übernommen", c.status("a")!!.text)
        t = 1000 + de.mib2mods.aafahrzeug.data.WriteCheck.HOLD_MS + 1
        assertNull(c.status("a"))
        // Fehler vom Radio
        c.start("b", 2); c.sent("b", "ERR gerade nicht verfuegbar: b")
        assertEquals("✗ gerade nicht verfuegbar: b", c.status("b")!!.text)
        // Zeitueberschreitung: OK, aber Ist-Wert bleibt
        vals["d"] = 0; c.start("d", 1); c.sent("d", "OK"); t += de.mib2mods.aafahrzeug.data.WriteCheck.TIMEOUT_MS + 1
        assertEquals("✗ nicht übernommen (Ist: 0)", c.status("d")!!.text)
        // Aktion ohne Zielwert
        c.start("r", null); c.sent("r", "OK car r")
        assertEquals("✓ vom Radio ausgeführt", c.status("r")!!.text)
        // Schritt: Erfolg, sobald sich der Ist-Wert aendert
        vals["h"] = 9; c.start("h", null, step = true); c.sent("h", "OK"); assertEquals(de.mib2mods.aafahrzeug.data.WriteCheck.Phase.PENDING, c.status("h")!!.phase)
        vals["h"] = 10; assertEquals("✓ übernommen", c.status("h")!!.text)
        c.start("u", 1); c.sent("u", "OK unveraendert u 1"); assertEquals("✓ war schon so", c.status("u")!!.text)
    }

    @Test fun radio() {
        val txt = "rad.ok=1\nrad.play=1\nrad.khz=98400\nrad.name=SWR3\nrad.ln=3\nrad.l.0=98400 SWR3\nrad.l.1=101300 Bayern 3\nrad.l.2=1440 RTL\n" +
            "rad.pn.1=3\nrad.p.1.0=101300 Bayern 3\nrad.p.1.1=-\nrad.p.1.2=98400 \nrad.pn.0=1\nrad.p.0.0=-\ncs.x=1\n"
        val m = RadioValues.parse("ram/aaapp/radio.txt", txt)
        assertEquals("98400", m["rad.khz"]); assertNull(m["cs.x"])
        assertNull(RadioValues.parse("mods/config/radio.txt", "radio=3\n")["radio"])
        val list = RadioModel.list { m[it] }
        assertEquals(listOf(RadioModel.Station(98400, "SWR3"), RadioModel.Station(101300, "Bayern 3"), RadioModel.Station(1440, "RTL")), list)
        val p = RadioModel.presets(1) { m[it] }
        assertEquals(3, p.size); assertTrue(p[1].empty); assertEquals(98400, p[2].khz); assertEquals("", p[2].name)
        assertEquals(1, RadioModel.firstFree(p)); assertEquals(0, RadioModel.presetOf(p, 101300)); assertEquals(-1, RadioModel.presetOf(p, 1440))
        assertEquals(-1, RadioModel.firstFree(listOf(RadioModel.Preset(1, 0, 98400, ""))))
        assertEquals("98,4", RadioModel.freqText(98400)); assertEquals("98,45", RadioModel.freqText(98450)); assertEquals("101,0", RadioModel.freqText(101000))
        assertEquals("1440", RadioModel.freqText(1440)); assertEquals("--", RadioModel.freqText(0))
        assertEquals(98400, RadioModel.snap(1, 98430f)); assertEquals(108000, RadioModel.snap(1, 120000f)); assertEquals(87500, RadioModel.snap(1, 80000f))
        assertEquals(540, RadioModel.snap(0, 541f))
        assertEquals(101300, RadioModel.neighbour(list, 98400, 1)!!.khz)
        assertEquals(98400, RadioModel.neighbour(list, 101300, 1)!!.khz) // zyklisch, MW bleibt aussen vor
        assertEquals(101300, RadioModel.neighbour(list, 98400, -1)!!.khz)
        assertEquals(1440, RadioModel.neighbour(list, 1440, 1)!!.khz)
        assertEquals("1,2,0,3,4", RadioModel.moveOrder(5, 0, 2).joinToString(","))
        assertEquals("0,3,1,2,4", RadioModel.moveOrder(5, 3, 1).joinToString(","))
        assertEquals("3,0,1,2", RadioModel.moveOrder(4, 3, 0).joinToString(","))
        assertEquals(RadioModel.nameHash("Mein Sender"), RadioModel.nameHash("  Mein\tSender "))
        assertEquals("a b", RadioModel.clean("a=b"))
        assertEquals("rad pname 1 2 Mein Sender", RadioModel.cmdName(1, 2, "Mein Sender"))
        assertEquals("rad pset 0 3 1440", RadioModel.cmdSet(0, 3, 1440))
        assertEquals("rad pmove 1 0 2", RadioModel.cmdMove(1, 0, 2))
    }
}
