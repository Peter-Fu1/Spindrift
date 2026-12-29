package io.github.peterfu.hoyoreminder
import java.io.File
import org.junit.Test
import org.junit.Assert.*
class LocalArchiveTest {
 @Test fun roundTrip(){
    val dir=System.getenv("SPINDRIFT_MARKED_FIXTURES")
    org.junit.Assume.assumeTrue(!dir.isNullOrBlank())
    for(f in File(dir!!).listFiles()!!.filter{it.name.endsWith("-marked.json")}.also{assertEquals(2,it.size)}){
        val a=Archive.decode(f.readText())
        val r=a.rows.first()
        val z=r.game==Game.ZENLESS
        val b=Archive.decode(Archive.backup(a.rows,a.extras))
        assertEquals(a.rows.map{it.id},b.rows.map{it.id})
        // WishStore.load orders decimal string IDs by length and then lexically.
        val ordered=b.rows.sortedWith(compareByDescending<Pull>{it.id.length}.thenByDescending{it.id})
        for(pool in r.game.pools.keys){
            val j=WishPage(r.game,r.uid,pool,ordered,b.extras,emptyMap(),"",0).json()
            assertEquals(if(z)3385 else 3372,j.getInt("total"))
            assertEquals(if(z)56 else 58,j.getInt("high"))
            if(pool==r.game.pools.keys.first())assertEquals(3,j.getInt("loss"))
        }
        assertEquals(if(z)550 else 727,WishCodec.decode(WishCodec.encode(a.rows)).size)
    }
 }
}
