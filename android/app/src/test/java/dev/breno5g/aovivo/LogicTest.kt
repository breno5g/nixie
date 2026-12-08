package dev.breno5g.aovivo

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
        Live.isLive(pkg, "dev.breno5g.aovivo", flags, category, progress, chrono, nowBar)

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
        assertFalse("ourselves", live(ongoing, pkg = "dev.breno5g.aovivo"))
    }

    @Test fun joinedText() {
        assertEquals("00:27 · Paused", Live.joinText("00:27", "Paused"))
        assertEquals("5 m / 22:41", Live.joinText("", "5 m / 22:41"))
        assertEquals("Chega em 12 min", Live.joinText("Chega em 12 min", ""))
        assertEquals("Paused", Live.joinText("Paused", "Paused"))
    }

    @Test fun clockText() {
        assertEquals(291L, Live.clockSeconds("04:51"))
        assertEquals(3723L, Live.clockSeconds("1:02:03"))
        assertEquals(5L, Live.clockSeconds("\u221200:05"))
        assertNull(Live.clockSeconds("Paused"))
        assertNull(Live.clockSeconds("5 m"))
    }

    private val fp = "1ab6663c525112cb14a27ed95b43792b80e1532ec2caab0eff9357b21bfe433a"
    private val token = "6556156b0e974fce942fe7122bfe0dd79edeb024c66346d0308c0b569ea8f090"

    @Test fun pairingLink() {
        val p = Pairing.parse("aovivo://pair?h=192.168.1.78%2C10.0.0.2&p=51776&fp=$fp&t=$token&n=breno%205g")!!
        assertEquals(listOf("192.168.1.78", "10.0.0.2"), p.hosts)
        assertEquals(51776, p.port)
        assertEquals("breno 5g", p.name)
    }

    @Test fun badPairingLinks() {
        assertNull(Pairing.parse("https://pair?h=1.2.3.4&p=1&fp=$fp&t=$token"))
        assertNull(Pairing.parse("aovivo://pair?h=1.2.3.4&p=0&fp=$fp&t=$token"))
        assertNull(Pairing.parse("aovivo://pair?h=1.2.3.4&p=1&fp=short&t=$token"))
        assertNull(Pairing.parse("aovivo://pair?h=1.2.3.4&p=1&fp=$fp"))
        assertNull(Pairing.parse("aovivo://pair?h=%3Cscript%3E&p=1&fp=$fp&t=$token"))
        assertNull(Pairing.parse("not a link at all"))
    }
}
