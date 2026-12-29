package io.github.peterfu.hoyoreminder

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal fun Game.featuredPool(pool:String)=when(this){
    Game.GENSHIN->pool in setOf("301","302")
    Game.STARRAIL->pool in setOf("11","12","21","22")
    Game.ZENLESS->pool in setOf("2","3","102","103")
}
internal fun Game.limit(pool:String)=when{
    pool in setOf("302","12","22","3","5","103")->80
    this==Game.STARRAIL && pool=="2"->50
    else->90
}

// Predictions only for known items. A manual outcome always wins.
internal fun estimate(game:Game,pool:String,id:String):WishMark{
    if(!game.featuredPool(pool))return WishMark.UNKNOWN
    val n=id.toIntOrNull()?:return WishMark.UNKNOWN
    return when(game){
        Game.STARRAIL->when(n){
            1003,1004,1101,1104,1107,1209,1211,in 23000..23005,23013->WishMark.OFF
            1005,1006,1014,1102,1112,1203,1204,1205,1212,1213,1217,1218,
            1220,1221,1222,1225,1302,1303,1304,1305,1306,1307,1308,1309,
            1310,1313,1317,1321,1401,1402,1403,1404,1405,1406,1407,1408,
            1409,1410,1412,1413,1414,1415,1501,1502,1503,1504,1505,1506,
            1507,1508,1509,1510,1511,1512,1513,1514,1515,23006,23007,23008,
            23009,23010,23011,23012,23014,23015,23016,23017,23018,23019,23020,23021,
            23022,23023,23024,23025,23026,23027,23028,23029,23030,23031,23032,23033,
            23034,23035,23036,23037,23038,23039,23040,23041,23042,23043,23044,23045,
            23046,23047,23048,23049,23050,23051,23052,23053,23054,23055,23056,23057,
            23058,23059,23060,23061,23062,23063,23064,23065,23066,23067->WishMark.UP
            else->WishMark.UNKNOWN
        }
        Game.ZENLESS->when(n){
            1021,1041,1101,1141,1181,1211,14102,14104,14110,14114,14118,14121->WishMark.OFF
            1051,1071,1091,1161,1171,1191,1201,1221,1241,1251,1261,1291,
            1301,1311,1321,1331,1341,1361,1371,1381,1391,1401,1411,1431,
            1451,1461,1471,1481,1491,1501,1511,1521,1531,1541,1551,1561,
            1571,1581,1591,1601,1611,1621,1631,1641,1651,1661,1671,1691,
            14105,14107,14109,14116,14117,14119,14120,14122,14124,14125,14126,14129,
            14130,14131,14132,14133,14134,14136,14137,14138,14139,14140,14141,14143,
            14145,14146,14147,14148,14149,14150,14151,14152,14153,14154,14155,14156,
            14157,14158,14159,14160,14161,14162,14163,14164,14165,14166,14167,14169->WishMark.UP
            else->WishMark.UNKNOWN
        }
        else->WishMark.UNKNOWN
    }
}
internal data class Gold(val name:String,val item:String,val gap:Int,val anchor:String="",val flag:WishMark?=null){
    fun json()=obj("name" to name,"item_id" to item,"interval" to gap,"id" to anchor,"mark" to (flag?.name?:""))
}
internal data class Supplement(val pool:String,val pity:Int,val gold:List<Gold>){
    fun json()=obj("gacha_type" to pool,"pity" to pity,"high_rarity" to JSONArray().apply{gold.forEach{put(it.json())}})
}
internal data class WishBatch(val rows:List<Pull>,val extras:List<Supplement> = emptyList())
internal object Archive {
    const val format="Spindrift-ScreenshotArchive/1"
    fun decode(text:String):WishBatch{
        val root=JSONObject(text.removePrefix("\uFEFF"))
        if(root.optString("format")!=format)return WishBatch(WishCodec.decode(text))
        val rows=WishCodec.decode(root.getJSONObject("original").toString())
        val first=rows.first()
        ensureWish(rows.all{it.game==first.game&&it.uid==first.uid},"补录档案只能包含一个游戏和 UID")
        val originals=rows.associateBy{it.id}
        val blocks=root.getJSONArray("pools")
        val groups=List(blocks.length()){read(first.game,blocks.getJSONObject(it))}
        ensureWish(groups.distinctBy{it.pool}.size==groups.size,"补录卡池重复")
        for(group in groups){
            val linked=group.gold.takeWhile{it.anchor.isNotEmpty()}
            ensureWish(linked.distinctBy{it.anchor}.size==linked.size && group.gold.drop(linked.size).none{it.anchor.isNotEmpty()},"补录顺序错误")
            for(g in linked){
                val p=originals[g.anchor]
                ensureWish(p!=null&&p.group==group.pool&&p.tier=="5"&&(p.item.isEmpty()||p.item==g.item),"出金记录与原始编号不符")
            }
        }
        return WishBatch(rows,groups)
    }
    fun read(game:Game,p:JSONObject):Supplement{
        val pool=if(p.isNull("gacha_type"))game.pools.entries.firstOrNull{it.value==p.optString("pool")}?.key.orEmpty() else p.getString("gacha_type")
        val pity=p.getInt("pity")
        ensureWish(pool in game.pools && pity in 0..game.limit(pool),"补录卡池或垫抽无效")
        val list=p.getJSONArray("high_rarity")
        ensureWish(list.length()<=5000,"补录数量超限")
        val gold=List(list.length()){index->
            val r=list.getJSONObject(index)
            val name=r.getString("name").trim()
            val item=r.optString("item_id","")
            val gap=r.getInt("interval")
            val id=if(r.isNull("id"))"" else r.getString("id")
            ensureWish(name.length in 1..120 && item.matches(Regex("[0-9]{0,12}"))&&gap in 1..game.limit(pool),"补录物品或间隔无效")
            Gold(name,item,gap,id,r.optString("mark").takeIf{it.isNotBlank()}?.let{WishMark.valueOf(it)})
        }
        return Supplement(pool,pity,gold)
    }
    fun backup(rows:List<Pull>,groups:List<Supplement>):String{
        val base=WishCodec.backup(rows)
        if(groups.isEmpty())return base
        return obj("format" to format,"original" to JSONObject(base),"pools" to JSONArray().apply{groups.forEach{put(it.json())}}).toString()
    }
}

internal data class Moment(val name:String,val gap:Int?,val mark:WishMark,val pull:Pull?,val saved:Gold?)
internal class Timeline(game:Game,pool:String,list:List<Pull>,saved:Supplement?,hits:Map<String,WishHit>){
    private val positions=list.indices.filter{list[it].tier=="5"}
    private val links=saved?.gold.orEmpty().takeWhile{it.anchor.isNotBlank()}
    private val earlier=saved?.gold.orEmpty().drop(links.size)
    private val actual=positions.map{list[it].id}
    // An older official import may overlap a screenshot. Never count both on an uncertain boundary.
    val conflict=saved!=null && (if(links.isEmpty()) (list.isNotEmpty() && earlier.isNotEmpty())
        else actual.takeLast(links.size)!=links.map{it.anchor} || list.size-positions.last()>links.last().gap)
    val pity=positions.firstOrNull()?:if(list.isEmpty())saved?.pity?:0 else list.size
    private val lookup=if(conflict)emptyMap() else links.associateBy{it.anchor}
    val events=positions.mapIndexed{i,index->
        val p=list[index]
        val g=lookup[p.id]
        Moment(p.name,positions.getOrNull(i+1)?.minus(index)?:g?.gap,
            g?.flag?:hits[p.id]?.mark?:estimate(game,pool,p.item),p,g)
    } + (if(conflict)emptyList() else earlier.map{Moment(it.name,it.gap,it.flag?:estimate(game,pool,it.item),null,it)})
    val total=if(events.lastOrNull()?.gap!=null)pity+events.sumOf{it.gap?:0} else list.size
    val gaps=events.mapNotNull{it.gap}
    val mean=if(gaps.isEmpty())"—" else String.format(Locale.ROOT,"%.1f",gaps.average())
    val up=events.count{it.mark==WishMark.UP}
    val off=events.count{it.mark==WishMark.OFF}
    val rate=if(up+off==0)"—" else String.format(Locale.ROOT,"%.1f%%",100.0*up/(up+off))
    val highRate=percent(events.size,total)
    val unknown=events.size-up-off
    val streak:Int
    val openWins:Int
    val openCount:Int
    val averageUp:String
    val openRate get()=percent(openWins,openCount)
    private fun percent(n:Int,den:Int)=if(den==0)"—" else String.format(Locale.ROOT,"%.1f%%",100.0*n/den)
    init{
        var run=0;var max=0;var wins=0;var count=0
        var distance=0;var found=false;val spans=mutableListOf<Int>()
        var previous=WishMark.UNKNOWN
        for(e in events.asReversed()){
            if(e.gap==null||e.gap>game.limit(pool)){
                previous=WishMark.UNKNOWN;run=0;found=false
            }
            if(previous==WishMark.UP&&e.mark!=WishMark.UNKNOWN){
                count++
                if(e.mark==WishMark.UP)wins++
            }
            if(found)distance+=e.gap?:0
            if(e.mark==WishMark.UNKNOWN)found=false
            if(e.mark==WishMark.UP){
                if(found)spans+=distance
                found=true;distance=0;run++;max=maxOf(max,run)
            }else run=0
            previous=e.mark
        }
        streak=max;openWins=wins;openCount=count
        averageUp=if(spans.isEmpty())"—" else String.format(Locale.ROOT,"%.1f",spans.average())
    }
    val losses:Int
    init{
        var best=0;var run=0;var guarantee=false
        for(e in events.asReversed()){
            if((e.gap?:0)>game.limit(pool)){run=0;guarantee=false}
            when(e.mark){
                WishMark.OFF->{run=if(guarantee)1 else run+1;guarantee=true;best=maxOf(run,best)}
                WishMark.UP->{if(!guarantee)run=0;guarantee=false}
                else->{run=0;guarantee=false}
            }
        }
        losses=best
    }
}

internal fun reconcile(old:Supplement,incoming:Supplement):Supplement{
    ensureWish(old.pool==incoming.pool && old.pity==incoming.pity && old.gold.size==incoming.gold.size,
        "补录范围不同，未进行改动；请先备份并核对。")
    return old.copy(gold=old.gold.zip(incoming.gold){a,b->
        ensureWish(a.copy(flag=null)==b.copy(flag=null),"已有不同的补录内容，请先备份并核对")
        a.copy(flag=a.flag?:b.flag)
    })
}
