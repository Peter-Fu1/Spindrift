package io.github.peterfu.hoyoreminder

import java.io.File
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.json.JSONObject

class ArchiveSixTest {
    private fun fixtures():File{
        val home=System.getenv("SPINDRIFT_FIXTURES")
        assumeTrue(home!=null)
        return File(home!!)
    }
    @Test fun unifiedSummary(){
        val rows=listOf(WishMark.UP,WishMark.UP,WishMark.OFF,WishMark.UP).map{Gold("example","",40,flag=it)}
        for((game,pool) in listOf(Game.GENSHIN to "301", Game.STARRAIL to "11", Game.ZENLESS to "2")){
            val t=Timeline(game,pool,emptyList(),Supplement(pool,0,rows),emptyMap())
            assertEquals(2,t.streak)
            assertEquals("60.0",t.averageUp)
            assertEquals("50.0%",t.openRate)
            assertEquals("2.5%",t.highRate)
            assertEquals(1,t.losses)
        }
    }
    @Test fun poolRoutes(){
        assertTrue(Game.STARRAIL.pathFor("21").endsWith("getLdGachaLog"))
        assertTrue(Game.STARRAIL.pathFor("22").endsWith("getLdGachaLog"))
        assertEquals(Game.STARRAIL.logPath,Game.STARRAIL.pathFor("11"))
        assertEquals(Game.GENSHIN.logPath,Game.GENSHIN.pathFor("301"))
    }
    @Test fun lossAndUnknown(){
        fun measure(vararg flags:WishMark):Timeline{
            val g=flags.map{Gold("item","",20,flag=it)}
            return Timeline(Game.STARRAIL,"11",emptyList(),Supplement("11",2,g),emptyMap())
        }
        val up=WishMark.UP;val off=WishMark.OFF
        assertEquals(2,measure(off,up,off).losses)
        assertEquals(1,measure(off,WishMark.UNKNOWN,off).losses)
        assertEquals("50.0%",measure(up,WishMark.UNKNOWN,off).rate)
    }
    @Test fun realArchives(){
        val samples=fixtures().listFiles()!!.filter{it.name.endsWith("-merged.json")||it.name.endsWith("-marked.json")}
        assertEquals(4,samples.size)
        for(file in samples){
            val b=Archive.decode(file.readText())
            val game=b.rows.first().game
            val sr=game==Game.STARRAIL
            val timelines=b.extras.map{e->
                val list=b.rows.filter{it.group==e.pool}.sortedByDescending{it.id.toBigInteger()}
                val t=Timeline(game,e.pool,list,e,emptyMap())
                assertFalse(t.conflict)
                assertEquals(e.gold.map{it.gap},t.gaps)
                if(list.isNotEmpty()){
                    val later=list.first().copy(id="9999999999999999999",rank=if(sr)"5" else "4")
                    val refreshed=Timeline(game,e.pool,listOf(later)+list,e,emptyMap())
                    assertEquals(t.total+1,refreshed.total)
                    assertEquals(t.events.size+1,refreshed.events.size)
                    assertTrue(Timeline(game,e.pool,list+later,e,emptyMap()).conflict)
                }
                println("${game.code} ${e.pool} ${t.events.size} ${t.total} mean=${t.mean} UP=${t.up} OFF=${t.off} losses=${t.losses}")
                t
            }
            assertEquals(if(sr)3372 else 3385,timelines.sumOf{it.total})
            assertEquals(if(sr)58 else 56,timelines.sumOf{it.events.size})
            assertEquals(if(sr)44 else 46,timelines.sumOf{it.events.count{e->e.pull==null}})
            assertEquals(b,Archive.decode(Archive.backup(b.rows,b.extras)))
            if(file.name.endsWith("-marked.json")){
                val plain=Archive.decode(File(file.parentFile,file.name.replace("-marked","-merged")).readText())
                assertEquals(plain.rows,b.rows)
                assertEquals(b.extras,plain.extras.zip(b.extras,::reconcile))
                assertEquals(b.extras,b.extras.zip(plain.extras,::reconcile))
                assertEquals(if(sr)27 else 21,timelines.first().up)
                assertEquals(3,timelines.first().losses)
            }
            val export=WishCodec.decode(WishCodec.encode(b.rows))
            assertEquals(b.rows.map{it.id},export.map{it.id})
            assertEquals(if(sr)727 else 550,export.size)
        }
    }
    @Test fun realDictionaries(){
        val base=fixtures()
        for(g in listOf(Game.STARRAIL,Game.ZENLESS)){
            val fresh=downloadCatalog(g){File(base,"check6"+it.substringAfterLast("/").replace("Id2Data","")).readText()}
            val bundled=JSONObject(File("src/main/assets/wish-"+g.code+".json").readText())
            println("${g.code} ${fresh.length()} items")
            for(id in bundled.keys())assertEquals(id,bundled.getJSONArray(id).toString(),fresh.getJSONArray(id).toString())
        }
    }
}
