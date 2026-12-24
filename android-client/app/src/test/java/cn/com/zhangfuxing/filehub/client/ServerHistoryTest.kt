package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.util.ServerHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerHistoryTest {

    @Test
    fun addNormalizesAndMovesExistingToFront() {
        var history = emptyList<String>()
        history = ServerHistory.add(history, "http://192.168.1.10:22222")
        history = ServerHistory.add(history, "http://z.pc.com:22222/file-hub/")
        history = ServerHistory.add(history, "http://192.168.1.10:22222")
        assertEquals(
            listOf("http://192.168.1.10:22222/", "http://z.pc.com:22222/file-hub/"),
            history
        )
    }

    @Test
    fun addDeduplicatesIgnoringCaseAndSchemeDefaults() {
        val history = ServerHistory.add(
            listOf("https://Example.com:8443/"),
            "HTTPS://example.com:8443"
        )
        assertEquals(listOf("HTTPS://example.com:8443/"), history)
    }

    @Test
    fun addKeepsMostRecentWithinLimit() {
        var history = emptyList<String>()
        for (i in 1..(ServerHistory.MAX_ITEMS + 3)) {
            history = ServerHistory.add(history, "http://10.0.0.$i:22222")
        }
        assertEquals(ServerHistory.MAX_ITEMS, history.size)
        assertEquals("http://10.0.0.${ServerHistory.MAX_ITEMS + 3}:22222/", history.first())
        assertEquals("http://10.0.0.4:22222/", history.last())
    }

    @Test
    fun blankInputDoesNotChangeHistory() {
        val current = listOf("http://a.example:22222/")
        assertEquals(current, ServerHistory.add(current, "   "))
    }

    @Test
    fun removeDropsMatchingEntry() {
        val current = listOf(
            "http://192.168.1.10:22222/",
            "http://z.pc.com:22222/file-hub/"
        )
        assertEquals(
            listOf("http://z.pc.com:22222/file-hub/"),
            ServerHistory.remove(current, "HTTP://192.168.1.10:22222")
        )
        assertEquals(current, ServerHistory.remove(current, "http://unknown:22222"))
    }
}
