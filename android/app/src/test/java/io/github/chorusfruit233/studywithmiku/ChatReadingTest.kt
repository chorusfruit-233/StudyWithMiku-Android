package io.github.chorusfruit233.studywithmiku

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ChatReadingTest {
    private fun row(id: String,at: Long) = ChatMessage(id,"user","name","fixture",Instant.ofEpochMilli(at).toString())

    @Test fun readingPositionNeverMovesBackWhenHistoryArrives() {
        val marker = ChatReading().advance(row("b",12))
        assertEquals(marker,marker.advance(row("a",12)))
        assertEquals(marker,marker.advance(row("x",11)))
        assertEquals(1,marker.indexIn(listOf(row("a",12),row("b",12),row("c",12))))
        assertEquals(0,marker.indexIn(listOf(row("a",12),row("c",12))))
        assertEquals(-1,marker.indexIn(listOf(row("c",12))))
    }

    @Test fun duplicateHistoryIsMergedBeforeKeepingTheLatestFiveHundred() {
        val messages = (1..600).map { row(it.toString(),it.toLong()) }
        val merged = StudyProtocol.mergeMessages(messages,messages.takeLast(20))
        assertEquals(500,merged.size)
        assertEquals("101",merged.first().id)
        assertEquals("600",merged.last().id)
    }

    @Test fun retryPreservesClientIdAndLateAckRemovesOnlyItsOwnDraft() {
        var now = 1L
        val outbox = ChatOutbox(now = { now })
        assertTrue(outbox.enqueue("me","user","hello",""))
        val id = outbox.pending("me").single().clientId
        assertTrue(outbox.rejected("me",id,"unauthorized"))
        assertFalse(outbox.retry("other",id))
        now += 10000
        assertTrue(outbox.retry("me",id))
        assertEquals(id,outbox.pending("me").single().clientId)
        assertFalse(outbox.retry("me",id))
        assertNotNull(outbox.confirm("me",id))
        assertTrue(outbox.pending("me").isEmpty())
        assertTrue(outbox.failed("me").isEmpty())
    }
}
