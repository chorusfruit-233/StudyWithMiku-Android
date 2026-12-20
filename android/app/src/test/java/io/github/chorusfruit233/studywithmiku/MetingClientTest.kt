package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class MetingClientTest {
    private val playlist = """[{"id":"123","title":"Track","url":"song","pic":"pic","lrc":"lyrics"}]"""

    @Test fun timeoutSwitchesSourcesAndKeepsRelativeUrlsAndOfflineKeysConsistent() = runTest {
        val requests = mutableListOf<String>()
        val client = MetingClient { url ->
            requests += url
            if (url.startsWith(DEFAULT_MUSIC_API)) throw SocketTimeoutException()
            playlist
        }
        val config = MusicConfig(platform = "tencent",id = "77",bitrate = "320")
        val (api,songs) = client.fetch(config)
        assertEquals(BACKUP_MUSIC_API,api)
        val song = songs.single()
        assertEquals(api+"song",song.uri)
        assertEquals(api+"pic",song.cover)
        assertEquals(api+"lyrics",song.lyrics)
        assertEquals(MusicProtocol.songs(playlist,config).single().cacheKey,song.cacheKey)
        client.fetch(config)
        assertEquals(listOf(DEFAULT_MUSIC_API,api,api).map { it+"?server=tencent&type=playlist&id=77" },requests)
    }

    @Test fun malformedEmptyAndUnplayableResponsesFailOverInBothDirections() = runTest {
        val responses = ArrayDeque(listOf("{}",playlist,"[]",playlist,"[{}]",playlist))
        val client = MetingClient { responses.removeFirst() }
        assertEquals(BACKUP_MUSIC_API,client.fetch(MusicConfig()).first)
        assertEquals(DEFAULT_MUSIC_API,client.fetch(MusicConfig()).first)
        assertEquals(BACKUP_MUSIC_API,client.fetch(MusicConfig()).first)
    }

    @Test fun customApiFailureDoesNotSendPlaylistToOtherHosts() = runTest {
        val calls = mutableListOf<String>()
        val client = MetingClient { calls += it; throw IOException("HTTP 503") }
        val custom = MusicConfig(api = "https://example.test/")
        assertTrue(runCatching { client.fetch(custom) }.exceptionOrNull() is IOException)
        assertEquals(listOf(MusicProtocol.playlistUrl(custom)),calls)
        assertTrue(runCatching { client.fetch(MusicConfig()) }.exceptionOrNull() is IOException)
        assertEquals(3,calls.size)
    }

    @Test fun cancellationStopsBeforeTryingBackup() = runTest {
        var calls = 0
        val client = MetingClient { calls++; throw CancellationException() }
        assertTrue(runCatching { client.fetch(MusicConfig()) }.exceptionOrNull() is CancellationException)
        assertEquals(1,calls)
    }
}
