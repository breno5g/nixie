package dev.breno5g.nixie

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val ongoing = Notification.FLAG_ONGOING_EVENT
    private val fgs = Notification.FLAG_FOREGROUND_SERVICE or ongoing
    private fun live(flags: Int, category: String? = null, progress: Boolean = false, chrono: Boolean = false,
                     pkg: String = "br.com.brainweb.ifood", nowBar: Boolean = false) =
        Live.isLive(pkg, "dev.breno5g.nixie", flags, category, progress, chrono, nowBar)

    @Test fun liveNotifications() {
        assertTrue("plain ongoing (delivery tracking)", live(ongoing))
        assertTrue("Android 16 Live Update", live(Notification.FLAG_PROMOTED_ONGOING))
        assertTrue("One UI Now Bar (Clock timer)", live(Notification.FLAG_FOREGROUND_SERVICE, nowBar = true))
        assertTrue("service with progress", live(fgs, progress = true))
        assertTrue("service with timer", live(fgs, chrono = true))
        assertTrue("navigation service", live(fgs, Notification.CATEGORY_NAVIGATION))
    }

    @Test fun notLive() {
        assertFalse("regular notification", live(0))
        assertFalse("service just running", live(fgs))
        assertFalse("media player", live(ongoing, Notification.CATEGORY_TRANSPORT, progress = true))
        assertFalse("system service", live(ongoing, Notification.CATEGORY_SYSTEM))
        assertFalse("group summary", live(ongoing or Notification.FLAG_GROUP_SUMMARY))
        assertFalse("System UI", live(ongoing, pkg = "com.android.systemui"))
        assertFalse("ourselves", live(ongoing, pkg = "dev.breno5g.nixie"))
    }

    @Test fun joinedText() {
        assertEquals("00:27 · Paused", Live.joinText("00:27", "Paused"))
        assertEquals("5 m / 22:41", Live.joinText("", "5 m / 22:41"))
        assertEquals("Chega em 12 min", Live.joinText("Chega em 12 min", ""))
        assertEquals("Paused", Live.joinText("Paused", "Paused"))
    }

    @Test fun cardValues() {
        assertEquals("04:51", Values.clock(291_999))
        assertEquals("1:02:03", Values.clock(3_723_000))
        assertEquals("00:00", Values.clock(-5_000))
        assertEquals("04:51", Values.timer(1_000_000 + 291_000, true, 1_000_000))
        assertEquals("01:15", Values.timer(1_000_000 - 75_000, false, 1_000_000))
        assertEquals(50, Values.percent(2, 4))
        assertNull(Values.percent(1, 0))
        assertEquals("350" to "m", Values.numberParts("350 m"))
        assertNull(Values.numberParts("Chega em 12 min"))
        assertEquals("04:51", Values.card("04:51", "350 m", 50))
        assertEquals("350 m", Values.card(null, "350 m", 50))
        assertEquals("50%", Values.card(null, "Chega em 12 min", 50))
        assertNull(Values.card(null, "", null))
    }

    // The layouts as iFood and Mercado Livre actually sent them (2026-12-08).
    private val ifoodCollapsed = listOf("Pedido sendo preparado", "Previsão de entrega:", "11:57 - 12:07")
    private val ifoodExpanded = listOf("Previsão de entrega", "11:57 - 12:07", "Pedido sendo preparado", "Tempeiro Mineiro • Pedido 39")

    @Test fun customLayouts() {
        assertEquals(listOf("Pedido sendo preparado", "Previsão de entrega: 11:57 - 12:07"), Layouts.joinLabels(ifoodCollapsed))
        assertEquals("Previsão de entrega: 11:57 - 12:07\nTempeiro Mineiro • Pedido 39",
            Layouts.text("Pedido sendo preparado", ifoodCollapsed.drop(1), ifoodExpanded))
        val ifoodBars = listOf(Layouts.Bar(100, 100, false), Layouts.Bar(0, 100, true), Layouts.Bar(0, 100, false))
        assertEquals(3 to 6, Layouts.steps(ifoodBars))
        assertEquals(3 to 4, Layouts.steps(listOf(Layouts.Bar(100, 100, false), Layouts.Bar(0, 100, true))))
        assertEquals(40 to 100, Layouts.steps(listOf(Layouts.Bar(40, 100, false))))
        assertNull(Layouts.steps(emptyList()))
        assertEquals("12:07", Layouts.deadline(ifoodCollapsed))
        assertEquals("11:25", Layouts.deadline(listOf("Estamos chegando! Chegará até as 11:25 h")))
        assertNull(Layouts.deadline(listOf("Pedido sendo preparado")))
    }

    @Test fun dotColumns() {
        assertEquals(5 + 5 + 1 + 5 + 5 + 4, Glyphs.columns("04:51"))
        assertEquals(0, Glyphs.columns(""))
    }

    @Test fun clockText() {
        assertEquals(291L, Live.clockSeconds("04:51"))
        assertEquals(3723L, Live.clockSeconds("1:02:03"))
        assertEquals(5L, Live.clockSeconds("\u221200:05"))
        assertNull(Live.clockSeconds("Paused"))
        assertNull(Live.clockSeconds("5 m"))
    }

    @Test fun chronometerBase() {
        // The Clock's timer showing 07:40 with 461.3 s left by its base: follow the text.
        val base = Live.chronoBase(460, 48_714_660, 48_253_349, 1_000_000, down = true)!!
        assertEquals("07:40", Values.timer(base, true, 1_000_000))
        // Counting up, already in step.
        assertEquals(1_000_000 - 65_000L, Live.chronoBase(65, 1_000, 66_000, 1_000_000, down = false))
        // Paused: frozen at 05:00 while the base says 07:41.
        assertNull(Live.chronoBase(300, 48_714_660, 48_253_349, 1_000_000, down = true))
    }

    private val fp = "1ab6663c525112cb14a27ed95b43792b80e1532ec2caab0eff9357b21bfe433a"
    private val token = "6556156b0e974fce942fe7122bfe0dd79edeb024c66346d0308c0b569ea8f090"

    @Test fun pairingLink() {
        val p = Pairing.parse("nixie://pair?h=192.168.1.78%2C10.0.0.2&p=51776&fp=$fp&t=$token&n=breno%205g")!!
        assertEquals(listOf("192.168.1.78", "10.0.0.2"), p.hosts)
        assertEquals(51776, p.port)
        assertEquals("breno 5g", p.name)
    }

    @Test fun badPairingLinks() {
        assertNull(Pairing.parse("https://pair?h=1.2.3.4&p=1&fp=$fp&t=$token"))
        assertNull(Pairing.parse("nixie://pair?h=1.2.3.4&p=0&fp=$fp&t=$token"))
        assertNull(Pairing.parse("nixie://pair?h=1.2.3.4&p=1&fp=short&t=$token"))
        assertNull(Pairing.parse("nixie://pair?h=1.2.3.4&p=1&fp=$fp"))
        assertNull(Pairing.parse("nixie://pair?h=%3Cscript%3E&p=1&fp=$fp&t=$token"))
        assertNull(Pairing.parse("not a link at all"))
    }

    @Test fun appLanguage() {
        assertEquals("pt-BR", AppLanguage.resolve("pt"))
        assertEquals("en", AppLanguage.resolve("en"))
        assertEquals("en", AppLanguage.resolve("es"))  // no Spanish: English
        assertTrue(AppLanguage.speaks("pt"))
        assertFalse(AppLanguage.speaks("es"))
        assertEquals("Português", AppLanguage.nameOf("pt-BR"))
        assertEquals("English", AppLanguage.nameOf("en"))
        assertEquals("Español", AppLanguage.nameOf("es"))
    }
}
