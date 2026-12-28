package io.github.chorusfruit233.studywithmiku

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlaylistImportTest {
    private val id = "5MikuFixtureForTests12"
    private val spotify = MusicConfig(platform = "spotify",id = id)
    private val bili = MusicConfig(platform = "bilibili",id = "12345")
    private val meting = MetingClient { url ->
        val track = url.toHttpUrl().queryParameter("id")
        """[{"title":"fixture","url":"https://media.test/?type=url&id=$track","lrc":"https://media.test/?type=lrc&id=$track"}]"""
    }

    @Test fun importWorkerUsesSiteOriginWithoutAccountOrCustomSourceHeaders() {
        val worker = MusicHttp.metadataRequest("$STUDY_WORKER/import/spotify?id=$id")
        assertEquals(STUDY_SITE,worker.header("Origin"))
        assertEquals("$STUDY_SITE/",worker.header("Referer"))
        assertNull(worker.header("Authorization"))
        assertNull(worker.header("Cookie"))
        assertNull(MusicHttp.metadataRequest("$STUDY_WORKER.example.org/import/spotify").header("Origin"))
    }

    @Test fun publicLinksIdsAndBookmarksRoundTrip() {
        for (text in listOf("spotify:playlist:$id",id,"https://open.spotify.com/intl-zh/playlist/$id?si=x"))
            assertEquals(PlaylistPaste(id,"spotify"),playlistPaste(text))
        for (text in listOf("ml12345","https://space.bilibili.com/44/favlist?fid=12345","https://www.bilibili.com/list/ml12345"))
            assertEquals(PlaylistPaste("12345","bilibili"),playlistPaste(text))
        assertNull(playlistPaste("https://b23.tv/12345?id=99999").id)
        assertNull(playlistPaste("https://open.spotify.com/album/$id?si=5").id)
        assertNull(playlistLinkPlatform("https://open.spotify.com.example.org/playlist/$id"))
        for (config in listOf(spotify,bili)) {
            MusicProtocol.validate(config)
            assertEquals(config.id,playlistPaste(MusicProtocol.webUrl(config.platform,config.id)).id)
            val saved = NetworkPlaylistCatalog.add(emptyList(),config.platform,config.id,"fixture")
            assertEquals(saved,NetworkPlaylistCatalog.read(NetworkPlaylistCatalog.write(saved)))
        }
    }

    @Test fun syncReusesMatchesButRematchRefreshesAllAndMaintainsOrder() = runTest {
        val requests = mutableListOf<String>()
        var added = false
        val service = PlaylistImport(meting) { raw ->
            val url = raw.toHttpUrl()
            assertEquals("online.study.mikumods.com",url.host)
            requests += raw
            if (url.encodedPath == "/import/spotify") {
                val extra = if (added) """,{"title":"B"}""" else ""
                """{"name":"test","tracks":[{"title":"A","artist":"x","durationMs":1000}$extra]}"""
            } else {
                assertEquals("/match/netease",url.encodedPath)
                val name = url.queryParameter("q")
                """{"match":{"id":${if (name == "A") 11 else 22},"name":"$name"}}"""
            }
        }
        val first = service.load(spotify,null,false,false)
        assertTrue(requests.last().contains("duration=1000"))
        requests.clear()
        service.load(spotify.copy(bitrate = "320"),first.matches,false,false)
        assertTrue(requests.isEmpty())
        added = true
        val synced = service.load(spotify,first.matches,true,false)
        assertEquals(2,requests.size)
        assertTrue(requests.first().contains("refresh=1"))
        assertEquals(listOf("A","B"),synced.songs.map { it.title })
        assertTrue(synced.songs.last().uri.endsWith("id=22"))
        assertTrue(synced.songs.last().lyrics.endsWith("id=22"))
        assertNull(StudyProtocol.songShare(synced.songs.first()))
        requests.clear()
        service.load(spotify,synced.matches,true,true)
        assertEquals(3,requests.size)
    }

    @Test fun pagedBilibiliRequestsSendBvidAndNeverReuseSignedUrls() = runTest {
        val single = MetingClient { raw ->
            val id = raw.toHttpUrl().queryParameter("id")
            """[{"name":"fixture","url":"https://media.test/?type=url&id=$id&auth=signature$id"}]"""
        }
        val service = PlaylistImport(single) { raw ->
            val query = raw.toHttpUrl()
            val page = query.queryParameter("pn")
            if (page != null) """{"total":2,"hasMore":${page == "1"},"tracks":[{"title":"track$page","bvid":"BV$page","artistHint":"author"}]}"""
            else {
                assertEquals("author",query.queryParameter("artist"))
                """{"match":{"id":"${query.queryParameter("bvid")!!.last()}"}}"""
            }
        }
        val result = service.load(bili,null,false,false)
        assertEquals(listOf("signature1","signature2"),result.songs.map { it.uri.toHttpUrl().queryParameter("auth") })
        assertTrue(result.matches.getBoolean("signed"))
        assertTrue(PlaylistImport.isFresh(result.matches))
        assertFalse(PlaylistImport.isFresh(result.matches,result.matches.getLong("time") + 604800000L))
    }

    @Test fun partialPageFailureKeepsPriorGoodSnapshotAndCancellationPropagates() = runTest {
        val service = PlaylistImport(meting) { raw ->
            when {
                "pn=2" in raw -> throw IOException()
                "pn=1" in raw -> """{"hasMore":true,"tracks":[{"title":"A"}]}"""
                else -> """{"match":{"id":1}}"""
            }
        }
        val first = service.load(bili,null,false,false)
        assertTrue(first.matches.getBoolean("partial"))
        assertFalse(PlaylistImport.isFresh(first.matches,first.matches.getLong("time") + 300000))
        assertTrue(runCatching { service.load(bili,first.matches,true,false) }.exceptionOrNull() is IOException)
        val cancelled = PlaylistImport(meting) { throw CancellationException() }
        assertTrue(runCatching { cancelled.load(bili,null,false,false) }.exceptionOrNull() is CancellationException)
    }
}
