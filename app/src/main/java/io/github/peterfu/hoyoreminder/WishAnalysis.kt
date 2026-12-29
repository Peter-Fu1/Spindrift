package io.github.peterfu.hoyoreminder

import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class WishMark(val label:String) { UP("UP"), OFF("歪"), UNKNOWN("待核") }

internal data class WishHit(val mark:WishMark,val version:String="",val featured:String="")

/** Each window is [pool group, start, end, five-star IDs, version, simultaneous start, four-star IDs].
 * Paimon.moe standard time is UTC+8 for simultaneous version starts, local server time otherwise.
 * Serialized draw timestamps are local to the UIGF block's offset.
 */
internal class WishCalendar(private val assets:AssetManager) {
    private val format=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT)
    private fun file(name:String)=assets.open(name).bufferedReader().use{it.readText()}
    private val names=JSONObject(file("wish-items.json")).let{json->
        json.keys().asSequence().associateBy{json.getJSONArray(it).getString(0)}
    }
    private val standard=setOf("10000003","10000016","10000035","10000041","10000042",
        "10000069","10000079","10000109","11501","11502","12501","12502","13501","13505",
        "14501","14502","15501","15502")
    private data class Window(val group:String,val from:LocalDateTime,val until:LocalDateTime,
        val five:List<String>,val four:List<String>,val version:String,val globalStart:Boolean)
    private fun JSONArray.ids()=List(length()){getString(it)}
    private val periods=JSONArray(file("wish-calendar.json")).let{all->
        List(all.length()){i->
            val a=all.getJSONArray(i)
            Window(a.getString(0),LocalDateTime.parse(a.getString(1),format),LocalDateTime.parse(a.getString(2),format),
                a.getJSONArray(3).ids(),a.getJSONArray(6).ids(),a.getString(4),a.getBoolean(5))
        }.groupBy{it.group}
    }

    fun classify(rows:List<Pull>):Map<String,WishHit> {
        val result=mutableMapOf<String,WishHit>()
        for(p in rows){
            if(p.rank!="5" && p.rank!="4")continue
            val windows=periods[p.group]?:continue
            val server=zoneFor(p.uid)
            val local=LocalDateTime.parse(p.time,format).plusHours((server-p.zone).toLong())
            val utc8=local.plusHours((8-server).toLong())
            val w=windows.singleOrNull{
                !(if(it.globalStart)utc8 else local).isBefore(it.from) && !local.isAfter(it.until)
            }
            if(w==null){result[p.id]=WishHit(WishMark.UNKNOWN);continue}
            val boost=if(p.rank=="5")w.five else w.four
            val mark=when{
                p.item !in names -> WishMark.UNKNOWN
                p.item in boost -> WishMark.UP
                p.rank=="4" -> WishMark.OFF
                (p.item.length==8)!=(p.group=="301") -> WishMark.UNKNOWN
                p.item in standard -> WishMark.OFF
                else -> WishMark.UNKNOWN
            }
            result[p.id]=WishHit(mark,w.version,boost.joinToString("、"){names[it]?:it})
        }
        return result
    }
}

internal class WishStats(val list:List<Pull>,private val hits:Map<String,WishHit>) {
    val indexes=list.indices.filter{list[it].tier=="5"}
    val pity=indexes.firstOrNull()?:list.size
    val four=list.count{it.tier=="4"}
    private val marks=indexes.map{hits[list[it].id]?.mark}
    val up=marks.count{it==WishMark.UP}
    val off=marks.count{it==WishMark.OFF}
    val unknown=marks.count{it==WishMark.UNKNOWN}
    private val spans=indexes.zipWithNext{recent,older->older-recent}
    val mean=average(spans)
    val shortest=spans.minOrNull()?.toString()?:"—"
    val longest=spans.maxOrNull()?.toString()?:"—"
    val averageUp=average(indexes.filter{hits[list[it].id]?.mark==WishMark.UP}.zipWithNext{a,b->b-a})
    val fiveRate=rate(indexes.size,list.size)
    val upRate=rate(up,up+off)
    val fourUp=list.count{it.tier=="4" && hits[it.id]?.mark==WishMark.UP}
    val fourOff=list.count{it.tier=="4" && hits[it.id]?.mark==WishMark.OFF}
    // Newest first. An immediately preceding non-UP guarantees the next UP.
    // Exclude the oldest outcome, unclassified pairs and obvious gaps from this estimate.
    private val openRolls=spans.indices.filter{i->
        marks[i+1]==WishMark.UP && marks[i] in setOf(WishMark.UP,WishMark.OFF) &&
            spans[i]<= (if(list.firstOrNull()?.group=="302")80 else 90)
    }
    val openWins=openRolls.count{marks[it]==WishMark.UP}
    val openCount=openRolls.size
    val openRate=rate(openWins,openCount)
    val streak=marks.fold(0 to 0){(run,best),mark->
        val next=if(mark==WishMark.UP)run+1 else 0
        next to maxOf(next,best)
    }.second
    // Read oldest first. The UP immediately after a miss is guaranteed and
    // must not interrupt a streak of losses on non-guaranteed rolls.
    val longestLoss:Int by lazy {
        var run=0
        var best=0
        var guaranteed=false
        val limit=if(list.firstOrNull()?.group=="302")80 else 90
        for(i in marks.indices.reversed()){
            if(i<spans.size && spans[i]>limit){run=0;guaranteed=false}
            when(marks[i]){
                WishMark.OFF -> {
                    // Adjacent losses imply a missing outcome. Start a new segment.
                    run=if(guaranteed)1 else run+1
                    best=maxOf(best,run)
                    guaranteed=true
                }
                WishMark.UP -> {if(!guaranteed)run=0;guaranteed=false}
                else -> {run=0;guaranteed=false}
            }
        }
        best
    }
    private fun average(v:List<Int>)=if(v.isEmpty())"—" else String.format(Locale.ROOT,"%.1f",v.average())
    private fun rate(n:Int,total:Int)=if(total==0)"—" else String.format(Locale.ROOT,"%.1f%%",100.0*n/total)
}
