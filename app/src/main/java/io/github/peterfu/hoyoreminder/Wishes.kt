package io.github.peterfu.hoyoreminder

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal class WishError(val detail:String):Exception()
internal fun ensureWish(ok:Boolean, message:String) { if(!ok) throw WishError(message) }
internal fun poolOf(type:String)=if(type=="400") "301" else type
internal val wishPools=linkedMapOf("301" to "角色活动","302" to "武器活动","200" to "常驻","500" to "集录","100" to "新手")
internal fun zoneFor(uid:String)=when(uid.firstOrNull()){'6'->-5;'7'->1;else->8}
internal data class Pull(val uid:String,val zone:Int,val id:String,val pool:String,val time:String,
    val name:String,val item:String,val kind:String,val rank:String,val lang:String,val count:String="1") {
    val group get()=poolOf(pool)
    fun json()=obj("uid" to uid,"id" to id,"time" to time,"name" to name,"item_id" to item,
        "gacha_type" to pool,"uigf_gacha_type" to group,"item_type" to kind,
        "rank_type" to rank,"count" to count,"lang" to lang)
}
private val stamp=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
private val digits=Regex("[1-9][0-9]{0,18}")
private fun JSONObject.field(key:String)=if(isNull(key)) "" else getString(key).trim()

internal object WishCodec {
    fun decode(text:String):List<Pull> {
        val root=JSONObject(text.removePrefix("\uFEFF"))
        val info=root.getJSONObject("info")
        val version=info.field("version").ifEmpty{info.field("uigf_version")}.removePrefix("v")
        val legacy=version.matches(Regex("2\\.[2-9]|3\\.[0-9]+"))
        ensureWish(legacy||version.matches(Regex("4\\.[0-2]")),"暂不支持该 UIGF 版本")
        val blocks=if(legacy) JSONArray().put(info.copyJson().put("list",root.getJSONArray("list"))) else
            root.optJSONArray("hk4e")?:throw WishError("文件没有原神祈愿记录（hk4e）")
        val rows=ArrayList<Pull>()
        for(i in 0 until blocks.length()){
            val a=blocks.getJSONObject(i)
            val list=a.getJSONArray("list")
            for(j in 0 until list.length()){
                val r=list.getJSONObject(j)
                val uid=a.field("uid").ifBlank{r.field("uid")}
                val zone=a.optInt("timezone",a.optInt("region_time_zone",zoneFor(uid)))
                rows+=read(r,uid,zone,a.field("lang").ifBlank{"zh-cn"})
            }
        }
        ensureWish(rows.isNotEmpty(),"文件中没有原神祈愿记录")
        return rows
    }
    fun read(r:JSONObject,uid:String,zone:Int,lang:String="zh-cn"):Pull {
        val id=r.field("id")
        ensureWish(uid.matches(Regex("[1-9][0-9]{7,11}"))&&r.field("uid").let{it.isEmpty()||it==uid},"角色 UID 不一致")
        ensureWish(zone in -12..14 && id.matches(digits) && r.opt("id") !is Double,"记录编号或时区无效")
        val time=r.field("time")
        LocalDateTime.parse(time,stamp)
        val pool=r.field("gacha_type").ifBlank{r.field("uigf_gacha_type")}
        ensureWish(poolOf(pool) in wishPools,"包含未支持的卡池，未写入")
        val name=r.field("name")
        val item=r.field("item_id").takeIf{it.matches(digits)&&it.toIntOrNull()!=null}.orEmpty()
        ensureWish((name.isNotEmpty()||item.isNotEmpty())&&name.length<=120,"物品缺少可识别信息")
        val count=r.field("count").ifEmpty{"1"}
        ensureWish(count.matches(digits),"物品数量无效")
        return Pull(uid,zone,id,pool,time,name,item,r.field("item_type"),r.field("rank_type"),
            r.field("lang").ifEmpty{lang}.lowercase(),count)
    }
    fun encode(rows:List<Pull>):String {
        ensureWish(rows.isNotEmpty(),"请先选择有记录的 UID")
        ensureWish(rows.all{it.item.isNotBlank() && it.rank in setOf("3","4","5") && it.name.isNotBlank() && it.kind.isNotBlank()},"存在未补全的物品，请先更新字典或导入完整记录")
        val a=rows.first()
        val list=JSONArray()
        rows.forEach{list.put(it.json())}
        val block=obj("uid" to a.uid,"timezone" to a.zone,"list" to list)
        if(rows.all{it.lang==a.lang} && a.lang in "de-de en-us es-es fr-fr id-id it-it ja-jp ko-kr pt-pt ru-ru th-th tr-tr vi-vn zh-cn zh-tw".split(" "))block.put("lang",a.lang)
        return obj("info" to obj("export_app" to "Spindrift","export_app_version" to BuildConfig.VERSION_NAME,
            "export_timestamp" to System.currentTimeMillis()/1000,"version" to "v4.2"),"hk4e" to JSONArray().put(block)).toString()
    }
}

internal class WishStore(private val context:Context):SQLiteOpenHelper(context,"wish-history.db",null,1) {
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE pulls(game TEXT,uid TEXT,id TEXT,zone INTEGER,body TEXT,original TEXT,PRIMARY KEY(game,uid,id))")
        db.execSQL("CREATE TABLE dictionary(name TEXT PRIMARY KEY,item TEXT UNIQUE)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int)=error("Unsupported migration")
    private val base by lazy {JSONObject(context.assets.open("wish-items.json").bufferedReader().use{it.readText()})}
    fun uids()=readableDatabase.rawQuery("SELECT DISTINCT uid FROM pulls WHERE game='hk4e' ORDER BY uid",null).use{c->
        buildList {while(c.moveToNext())add(c.getString(0))}
    }
    fun load(uid:String)=readableDatabase.rawQuery("SELECT zone,body FROM pulls WHERE game='hk4e' AND uid=? ORDER BY length(id) DESC,id DESC",arrayOf(uid)).use{c->
        buildList {while(c.moveToNext())add(WishCodec.read(JSONObject(c.getString(1)),uid,c.getInt(0)))}
    }
    fun merge(input:List<Pull>,update:JSONObject?=null):String {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val ids=base.keys().asSequence().associateWith{base.getJSONArray(it).getString(0)}.toMutableMap()
            db.rawQuery("SELECT name,item FROM dictionary",null).use{while(it.moveToNext())ids[it.getString(0)]=it.getString(1)}
            if(update!=null){
                ensureWish(update.length()>=base.length(),"新版字典不完整")
                for(n in update.keys()){
                    val v=update.field(n)
                    ensureWish(n.length in 1..120 && v.matches(digits)&&v.toIntOrNull()!=null && (n !in ids||ids[n]==v),"字典与本地编号冲突")
                    ids[n]=v
                    db.execSQL("INSERT OR IGNORE INTO dictionary VALUES(?,?)",arrayOf(n,v))
                }
            }
            val names=ids.entries.associate{it.value to it.key}
            ensureWish(names.size==ids.size,"物品编号不唯一")
            var added=0
            var fixed=0
            var same=0
            var pending=0
            val groups=if(update==null)input.groupBy{it.uid} else uids().associateWith{load(it)}
            for((uid,rows) in groups){
                val history=load(uid).associateBy{it.id}.toMutableMap()
                val zone=history.values.firstOrNull()?.zone?:rows.first().zone
                for(r in rows){
                    if(Thread.currentThread().isInterrupted)throw InterruptedException()
                    val old=history[r.id]
                    val time=if(zone==r.zone)r.time else LocalDateTime.parse(r.time,stamp).plusHours((zone-r.zone).toLong()).format(stamp)
                    val nameId=ids[r.name]
                    val item=r.item.takeIf{it in names} ?: old?.item?.takeIf{it in names} ?: nameId ?: r.item.ifEmpty{old?.item.orEmpty()}
                    ensureWish(old==null || (old.pool==r.pool && old.time==time && (old.item.isEmpty()||old.item==item||old.item !in names && item in names) &&
                        (old.name==r.name||old.name.isBlank()||r.name.isBlank()||old.lang!=r.lang||old.item.isEmpty()&&r.item.isNotEmpty())),"同一抽卡编号信息冲突，已取消本批写入")
                    ensureWish(nameId==null||nameId==item,"物品名称和编号冲突，已取消本批写入")
                    val cn=names[item]
                    ensureWish(r.item.isEmpty() || r.item !in names || r.item==item,"物品编号冲突")
                    val name=cn?:old?.name?.takeIf{it.isNotEmpty()}?:r.name
                    val rank=cn?.let{base.optJSONArray(it)?.optString(1)}?:old?.rank?.takeIf{it.isNotEmpty()}?:r.rank
                    val kind=if(cn!=null)if(item.length==8)"角色" else "武器" else old?.kind?.takeIf{it.isNotBlank()}?:r.kind
                    val p=r.copy(zone=zone,time=time,item=item,name=name,kind=kind,rank=rank,lang=if(cn!=null)"zh-cn" else old?.lang?:r.lang)
                    if(item.isEmpty()||rank.isEmpty()||kind.isEmpty()||name.isEmpty())pending++
                    if(old==p){same++;continue}
                    if(old==null){
                        db.execSQL("INSERT INTO pulls VALUES('hk4e',?,?,?,?,?)",arrayOf(uid,p.id,zone,p.json().toString(),r.json().put("timezone",r.zone).toString()))
                        added++
                    }else{
                        db.execSQL("UPDATE pulls SET body=? WHERE game='hk4e' AND uid=? AND id=?",arrayOf(p.json().toString(),uid,p.id))
                        fixed++
                    }
                    history[p.id]=p
                }
            }
            db.setTransactionSuccessful()
            return "新增 $added · 更新 $fixed · 重复 $same · 待补全 $pending"
        } finally {db.endTransaction()}
    }
}
