package io.github.peterfu.hoyoreminder

import org.junit.Test
import org.junit.Assert.*

class WishPageTest {
    @Test fun pagesAndStringIds(){
        val data=(0..81).map{
            Pull("123456789",8,(9123456789012345678L-it).toString(),if(it%2==0)"400" else "301",
                "2026-01-12 10:00:01","test","111","武器",if(it%10==0)"5" else "3","zh-cn")
        }
        fun view(rank:String,page:Int)=WishPage(Game.GENSHIN,"123456789","301",data,emptyList(),mapOf(data.first().id to WishHit(WishMark.UP)),rank,page).json()
        assertEquals(82,view("",0).getInt("total"))
        assertEquals(40,view("",1).getJSONArray("details").length())
        assertEquals(2,view("",2).getJSONArray("details").length())
        assertEquals(9,view("5",0).getInt("size"))
        assertEquals(0,view("4",0).getInt("size"))
        assertEquals("9123456789012345678",view("",0).getJSONArray("history").getJSONObject(0).getString("hit"))
    }
    @Test fun emptyAndSupplement(){
        for(game in Game.entries){
            val pool=game.pools.keys.first()
            fun view(extras:List<Supplement>)=WishPage(game,"",pool,emptyList(),extras,emptyMap(),"",0).json()
            assertEquals(0,view(emptyList()).getInt("total"))
            val result=view(listOf(Supplement(pool,3,listOf(Gold("item","111",25,flag=WishMark.UP)))))
            assertEquals(28,result.getInt("total"))
            assertEquals(0,result.getJSONArray("details").length())
            assertEquals("111",result.getJSONArray("history").getJSONObject(0).getString("item"))
        }
    }
}
