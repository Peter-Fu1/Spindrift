package io.github.peterfu.hoyoreminder

import org.json.JSONArray
import org.json.JSONObject

/** Public presentation fields only. Never send archive objects, accounts or links. */
internal class WishPage(
    private val game:Game, private val uid:String, private val pool:String,
    private val rows:List<Pull>, private val additions:List<Supplement>,
    private val outcomes:Map<String,WishHit>, private val rank:String, private val page:Int
){
    fun json():JSONObject{
        val groups=rows.groupBy{it.group}
        val summaries=game.pools.keys.associateWith{key->
            Timeline(game,key,groups[key].orEmpty(),additions.find{it.pool==key},outcomes)
        }
        val list=groups[pool].orEmpty()
        val s=WishStats(list,outcomes)
        val t=summaries.getValue(pool)
        val filtered=if(rank.isEmpty())list else list.filter{it.tier==rank}
        val start=page.coerceIn(0,(filtered.size-1).coerceAtLeast(0)/40)*40
        val details=filtered.drop(start).take(40).map{p->
            val hit=outcomes[p.id]
            obj("name" to p.name,"item" to p.item,"tier" to p.tier,"time" to p.time,
                "pending" to p.pending,"pool" to p.pool,"hit" to hit?.let{p.id},"mark" to hit?.mark?.label)
        }
        val history=t.events.map{e->
            val pull=e.pull
            val hit=pull?.id?.takeIf{it in outcomes && e.saved?.flag==null}
            obj("name" to e.name,"item" to (pull?.item?.ifBlank{null}?:e.saved?.item.orEmpty()),
                "mark" to e.mark.label,"hit" to hit,"date" to pull?.time?.take(10),
                "gap" to e.gap,"visible" to (list.size-(s.indexes.lastOrNull()?:0)))
        }
        return obj("game" to game.id,"uid" to uid,"pool" to pool,
            "pools" to JSONArray(game.pools.map{obj("key" to it.key,"name" to it.value)}),
            "from" to rows.minOfOrNull{it.time}?.take(10),"to" to rows.maxOfOrNull{it.time}?.take(10),
            "estimated" to additions.isNotEmpty(),"total" to summaries.values.sumOf{it.total},
            "high" to summaries.values.sumOf{it.events.size},"mid" to rows.count{it.tier=="4"},
            "pending" to rows.count{it.pending},"saved" to additions.any{it.pool==pool},
            "limited" to game.featuredPool(pool),"cap" to game.limit(pool),"conflict" to t.conflict,
            "count" to t.total,"real" to list.size,"extra" to t.events.count{it.pull==null},
            "pity" to t.pity,"mean" to t.mean,"ratio" to t.highRate,"up" to t.up,"off" to t.off,
            "upRate" to t.rate,"unknown" to t.unknown,"four" to s.four,"short" to t.gaps.minOrNull(),
            "long" to t.gaps.maxOrNull(),"gaps" to t.gaps.size,"upGap" to t.averageUp,"streak" to t.streak,
            "wins" to t.openRate,"loss" to t.losses,"openWins" to t.openWins,"openCount" to t.openCount,
            "fourUp" to s.fourUp,"fourOff" to s.fourOff,"rank" to rank,"start" to start,
            "size" to filtered.size,"details" to JSONArray(details),"history" to JSONArray(history))
    }
}
