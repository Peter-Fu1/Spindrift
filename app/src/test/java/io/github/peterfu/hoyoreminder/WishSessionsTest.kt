package io.github.peterfu.hoyoreminder

import org.junit.Assert.*
import org.junit.Test

class WishSessionsTest {
    private var now=100L
    private val links=WishSessions<Any>{now}
    private val g=Game.GENSHIN
    private val uid="100000001"
    private val token=Any()

    @Test fun fixedHourIncludesTimeSpentChoosingAndFetching(){
        val window=links.start()
        now+=5000
        assertEquals(3595000L,links.remember(g,uid,token,window))
        now+=3594999
        assertSame(token,links.find(g,uid))
        now++
        assertNull(links.find(g,uid))
        assertEquals(0L,links.remember(g,uid,token,window))
    }
    @Test fun scopedToGameAndReturnedUid(){
        links.remember(g,uid,token,links.start())
        assertNull(links.find(Game.ZENLESS,uid))
        assertNull(links.find(g,"100000002"))
        assertSame(token,links.find(g,uid))
    }
    @Test fun oldFailureAndTimerCannotRemoveReplacement(){
        links.remember(g,uid,token,links.start())
        now+=60000
        val newer=Any()
        links.remember(g,uid,newer,links.start())
        links.invalidate(g,uid,token)
        now+=3540000
        links.sweep()
        assertSame(newer,links.find(g,uid))
        links.invalidate(g,uid,newer)
        assertNull(links.find(g,uid))
    }
    @Test fun logoutCancelsPendingLinks(){
        val pending=links.start()
        links.remember(g,uid,token,pending)
        links.clear()
        assertNull(links.find(g,uid))
        assertFalse(links.valid(pending))
        assertEquals(0L,links.remember(g,uid,token,pending))
    }
    @Test fun onlyUsableCredentialsSkipTheImportPrompt(){
        Game.entries.forEach{assertFalse(canQuery(it,false,true))}
        assertFalse(canQuery(g,true,false))
        assertTrue(canQuery(g,true,true))
        assertFalse(canQuery(Game.STARRAIL,true,true))
        assertTrue(canQuery(Game.ZENLESS,true,false))
    }
}
