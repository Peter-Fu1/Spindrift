package io.github.peterfu.hoyoreminder

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray

class WishCodecTest {
    private val id="9123456789012345678"
    private val uid="123456789"
    private fun entry(pool:String,item:String,rank:String)=obj("gacha_type" to pool,"id" to id,
        "item_id" to item,"rank_type" to rank,"time" to "2026-01-12 10:00:01")
    private fun block(row:JSONObject)=JSONArray().put(obj("uid" to uid,"timezone" to 8,"list" to JSONArray().put(row)))
    private fun mixed()=WishCodec.decode(obj("info" to obj("version" to "v4.2"),
        "hk4e" to block(entry("400","10000003","5")),
        "hkrpg" to block(entry("11","1001","4").put("gacha_id","1211")),
        "nap" to block(entry("2","1021","4"))).toString())

    @Test fun isolateGamesWithIdenticalUidAndId(){
        val data=mixed()
        assertEquals(Game.entries.toList(),data.map{it.game})
        assertEquals(listOf("301","11","2"),data.map{it.group})
        assertEquals("400",data.first().pool)
        assertEquals("1211",data[1].banner)
        assertThrows(WishError::class.java){WishCodec.encode(data)}
        for(p in data){
            val copy=WishCodec.decode(WishCodec.encode(listOf(p))).single()
            assertEquals(id,copy.id)
            assertEquals(p,copy)
        }
    }
    @Test fun zenlessRanksArePreserved(){
        val p=mixed().last()
        val rows=listOf("2","3","4","3","4").map{p.copy(rank=it)}
        val stats=WishStats(rows,emptyMap())
        assertEquals(listOf(2,4),stats.indexes)
        assertEquals(2,stats.pity)
        assertEquals(2,stats.four)
        assertEquals("4",WishCodec.decode(WishCodec.encode(listOf(p))).single().rank)
    }
    @Test fun localBackupRetainsExtendedOrIncompleteRows(){
        val data=mixed()
        for(p in listOf(data[2].copy(pool="102"),data[2].copy(pool="103"),data[1].copy(banner=""),data[0].copy(item="",name="测试"))){
            assertThrows(WishError::class.java){WishCodec.encode(listOf(p))}
            assertEquals(p,WishCodec.decode(WishCodec.backup(listOf(p))).single())
        }
    }
    @Test fun srgfAndLegacy(){
        fun file(k:String,v:String,e:JSONObject)=obj("info" to obj(k to v,"uid" to 123456789),"list" to JSONArray().put(e)).toString()
        val sr=WishCodec.decode(file("srgf_version","v1.0",entry("22","20000","3").put("gacha_id","7"))).single()
        assertEquals(Game.STARRAIL,sr.game)
        assertEquals("7",sr.banner)
        for(v in listOf("v2.2","v3.0")){
            val p=WishCodec.decode(file("uigf_version",v,entry("301","11301","3"))).single()
            assertEquals(Game.GENSHIN,p.game)
            assertEquals(id,p.id)
        }
    }
    @Test fun rejectWrongGameAndUid(){
        assertThrows(WishError::class.java){WishCodec.read(entry("301","1001","5"),uid,8,game=Game.STARRAIL)}
        assertThrows(WishError::class.java){WishCodec.read(entry("11","1001","4").put("uid","123456780"),uid,8,game=Game.STARRAIL)}
    }
}
