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
internal val Game.code get()=biz.substringBefore('_')
internal val Game.title get()=when(this){
    Game.GENSHIN->"原神 · 祈愿"
    Game.STARRAIL->"崩坏：星穹铁道 · 跃迁"
    Game.ZENLESS->"绝区零 · 调频"
}
private val warpPools=linkedMapOf("11" to "角色活动","12" to "光锥活动","21" to "角色联动","22" to "光锥联动","1" to "群星跃迁","2" to "始发跃迁")
private val signalPools=linkedMapOf("2" to "独家频段","3" to "音擎频段","5" to "邦布频段","1" to "常驻频段","102" to "独家重映","103" to "音擎回响")
internal val Game.pools get()=when(this){
    Game.GENSHIN->wishPools
    Game.STARRAIL->warpPools
    Game.ZENLESS->signalPools
}
internal fun zoneFor(uid:String,game:Game=Game.GENSHIN)=if(game==Game.ZENLESS && uid.length==8)8 else when(uid.firstOrNull()){'6'->-5;'7'->1;else->8}
internal data class Pull(val uid:String,val zone:Int,val id:String,val pool:String,val time:String,
    val name:String,val item:String,val kind:String,val rank:String,val lang:String,val count:String="1",
    val game:Game=Game.GENSHIN,val banner:String="") {
    val group get()=if(game==Game.GENSHIN)poolOf(pool) else pool
    val tier get()=if(game==Game.ZENLESS)when(rank){"4"->"5";"3"->"4";"2"->"3";else->""}
        else rank.takeIf{it=="3"||it=="4"||it=="5"}.orEmpty()
    val pending get()=item.isBlank()||tier.isBlank()||kind.isBlank()||name.isBlank()||(game==Game.STARRAIL&&banner.isEmpty())
    fun json()=obj("uid" to uid,"id" to id,"time" to time,"name" to name,"item_id" to item,
        "gacha_type" to pool,"uigf_gacha_type" to group,"item_type" to kind,
        "rank_type" to rank,"count" to count,"lang" to lang).apply{
            if(game!=Game.GENSHIN)remove("uigf_gacha_type")
            if(banner.isNotEmpty())put("gacha_id",banner)
        }
}
private val stamp=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
private val digits=Regex("[1-9][0-9]{0,18}")
private fun JSONObject.field(key:String)=if(isNull(key)) "" else get(key).toString().trim()

internal object WishCodec {
    fun decode(text:String):List<Pull> {
        val root=JSONObject(text.removePrefix("\uFEFF"))
        val info=root.getJSONObject("info")
        if(info.optString("format")=="spindrift-1"){
            val list=root.getJSONArray("records")
            ensureWish(list.length()>0,"备份为空")
            return List(list.length()){i->
                val r=list.getJSONObject(i)
                read(r,r.getString("uid"),r.getInt("timezone"),game=Game.entries.first{it.code==r.getString("game")})
            }
        }
        val sr=info.has("srgf_version")
        val version=info.field("version").ifEmpty{info.field("uigf_version")}.removePrefix("v")
        val legacy=sr||version.matches(Regex("2\\.[2-9]|3\\.[0-9]+"))
        ensureWish(legacy||version.matches(Regex("4\\.[0-2]")),"暂不支持该 UIGF 版本")
        val rows=ArrayList<Pull>()
        fun account(game:Game,a:JSONObject,list:JSONArray){
            for(j in 0 until list.length()){
                val r=list.getJSONObject(j)
                val uid=a.field("uid").ifBlank{r.field("uid")}
                val zone=a.optInt("timezone",a.optInt("region_time_zone",zoneFor(uid,game)))
                rows+=read(r,uid,zone,a.field("lang").ifBlank{"zh-cn"},game)
            }
        }
        if(legacy){
            val game=when{
                sr->Game.STARRAIL
                info.field("game_biz").startsWith("nap")->Game.ZENLESS
                else->Game.GENSHIN
            }
            account(game,info,root.getJSONArray("list"))
        }else for(game in Game.entries){
            if(root.isNull(game.code))continue
            val blocks=root.getJSONArray(game.code)
            for(i in 0 until blocks.length()){
                val a=blocks.getJSONObject(i)
                account(game,a,a.getJSONArray("list"))
            }
        }
        ensureWish(rows.isNotEmpty(),"文件中没有可导入的三款游戏抽卡记录")
        return rows
    }
    fun read(r:JSONObject,uid:String,zone:Int,lang:String="zh-cn",game:Game=Game.GENSHIN):Pull {
        val id=r.field("id")
        ensureWish(uid.matches(Regex("[1-9][0-9]{7,11}"))&&r.field("uid").let{it.isEmpty()||it==uid},"角色 UID 不一致")
        ensureWish(zone in -12..14 && id.matches(digits) && r.opt("id") !is Double,"记录编号或时区无效")
        val time=r.field("time")
        LocalDateTime.parse(time,stamp)
        val pool=r.field("gacha_type").ifBlank{r.field("uigf_gacha_type")}
        ensureWish((if(game==Game.GENSHIN)poolOf(pool) else pool) in game.pools,"包含未支持的卡池，未写入")
        val name=r.field("name")
        val item=r.field("item_id").takeIf{it.matches(digits)&&it.toIntOrNull()!=null}.orEmpty()
        ensureWish((name.isNotEmpty()||item.isNotEmpty())&&name.length<=120,"物品缺少可识别信息")
        val banner=r.field("gacha_id")
        ensureWish(banner.length<=64,"卡池编号过长")
        val count=r.field("count").ifEmpty{"1"}
        ensureWish(count.matches(digits),"物品数量无效")
        return Pull(uid,zone,id,pool,time,name,item,r.field("item_type"),r.field("rank_type"),
            r.field("lang").ifEmpty{lang}.lowercase(),count,game,banner)
    }
    fun backup(rows:List<Pull>):String {
        ensureWish(rows.isNotEmpty(),"请先选择有记录的 UID")
        val records=JSONArray()
        for(p in rows)records.put(p.json().put("timezone",p.zone).put("game",p.game.code))
        return obj("info" to obj("format" to "spindrift-1"),"records" to records).toString()
    }
    fun encode(rows:List<Pull>):String {
        ensureWish(rows.isNotEmpty(),"请先选择有记录的 UID")
        val a=rows.first()
        ensureWish(rows.all{it.uid==a.uid&&it.game==a.game&&it.zone==a.zone},"请选择同一游戏和 UID")
        ensureWish(rows.all{it.item.isNotBlank()},"存在未补全的物品编号，请先补全")
        ensureWish(a.game!=Game.STARRAIL||rows.all{it.banner.isNotBlank()},"星穹铁道记录缺少 gacha_id，请补充完整记录")
        ensureWish(a.game!=Game.ZENLESS||rows.none{it.pool in setOf("102","103")},"UIGF v4.2 不含重映与回响频段，请使用完整备份")
        val list=JSONArray()
        rows.forEach{p->
            list.put(p.json().apply{
                remove("uid");remove("lang")
                for(k in listOf("rank_type","item_type","name"))if(optString(k).isEmpty())remove(k)
            })
        }
        val block=obj("uid" to a.uid,"timezone" to a.zone,"list" to list)
        if(rows.all{it.lang==a.lang} && a.lang in "de-de en-us es-es fr-fr id-id it-it ja-jp ko-kr pt-pt ru-ru th-th tr-tr vi-vn zh-cn zh-tw".split(" "))block.put("lang",a.lang)
        return obj("info" to obj("export_app" to "Spindrift","export_app_version" to BuildConfig.VERSION_NAME,
            "export_timestamp" to System.currentTimeMillis()/1000,"version" to "v4.2"),a.game.code to JSONArray().put(block)).toString()
    }
}

internal class WishStore(private val context:Context):SQLiteOpenHelper(context,"wish-history.db",null,2) {
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE pulls(game TEXT,uid TEXT,id TEXT,zone INTEGER,body TEXT,original TEXT,PRIMARY KEY(game,uid,id))")
        db.execSQL("CREATE TABLE dictionary(name TEXT PRIMARY KEY,item TEXT UNIQUE)")
        extraTables(db)
    }
    private fun extraTables(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE supplements(game TEXT,uid TEXT,pool TEXT,body TEXT,PRIMARY KEY(game,uid,pool))")
        db.execSQL("CREATE TABLE catalogs(game TEXT PRIMARY KEY,body TEXT)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
        if(oldVersion<2)extraTables(db)
    }
    fun extras(uid:String,game:Game)=readableDatabase.rawQuery("SELECT body FROM supplements WHERE game=? AND uid=?",arrayOf(game.code,uid)).use{c->
        buildList{while(c.moveToNext())add(Archive.read(game,JSONObject(c.getString(0))))}
    }
    fun change(uid:String,game:Game,pool:String,before:Supplement?,after:Supplement?){
        val db=writableDatabase
        db.beginTransaction()
        try{
            ensureWish(extras(uid,game).find{it.pool==pool}==before,"补录已变化，请刷新重试")
            if(after==null)db.execSQL("DELETE FROM supplements WHERE game=? AND uid=? AND pool=?",arrayOf(game.code,uid,pool))
            else writeGroup(db,game,uid,after)
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    private fun writeGroup(db:SQLiteDatabase,game:Game,uid:String,g:Supplement){
        db.execSQL("INSERT OR REPLACE INTO supplements VALUES(?,?,?,?)",arrayOf(game.code,uid,g.pool,g.json().toString()))
    }
    private val base by lazy {JSONObject(context.assets.open("wish-items.json").bufferedReader().use{it.readText()})}
    fun uids(game:Game=Game.GENSHIN)=readableDatabase.rawQuery("SELECT DISTINCT uid FROM pulls WHERE game=? ORDER BY uid",arrayOf(game.code)).use{c->
        buildList {while(c.moveToNext())add(c.getString(0))}
    }
    fun load(uid:String,game:Game=Game.GENSHIN)=readableDatabase.rawQuery("SELECT zone,body FROM pulls WHERE game=? AND uid=? ORDER BY length(id) DESC,id DESC",arrayOf(game.code,uid)).use{c->
        buildList {while(c.moveToNext())add(WishCodec.read(JSONObject(c.getString(1)),uid,c.getInt(0),game=game))}
    }
    private class Catalog(val data:JSONObject){
        val unique=data.keys().asSequence().groupBy{data.getJSONArray(it).getString(0)}.mapValues{it.value.singleOrNull()}
    }
    private fun catalog(game:Game):Catalog{
        val data=JSONObject(context.assets.open("wish-"+game.code+".json").bufferedReader().use{it.readText()})
        readableDatabase.rawQuery("SELECT body FROM catalogs WHERE game=?",arrayOf(game.code)).use{c->
            if(c.moveToFirst()){
                val additions=JSONObject(c.getString(0))
                for(id in additions.keys())if(!data.has(id))data.put(id,additions.getJSONArray(id))
            }
        }
        return Catalog(data)
    }
    fun merge(input:List<Pull>,update:JSONObject?=null,target:Game=Game.GENSHIN,extras:List<Supplement> = emptyList()):String {
        val db=writableDatabase
        db.beginTransaction()
        try {
            val ids=base.keys().asSequence().associateWith{base.getJSONArray(it).getString(0)}.toMutableMap()
            db.rawQuery("SELECT name,item FROM dictionary",null).use{while(it.moveToNext())ids[it.getString(0)]=it.getString(1)}
            if(update!=null && target!=Game.GENSHIN){
                val combined=catalog(target).data
                ensureWish(update.length()>=combined.length()*9/10,"字典内容不完整，已保留旧版")
                for(id in update.keys()){
                    val row=update.getJSONArray(id)
                    if(combined.has(id)){
                        val current=combined.getJSONArray(id)
                        ensureWish(current.getString(1)==row.getString(1)&&current.getString(2)==row.getString(2),"物品类型或星级冲突，已保留旧版")
                    }else combined.put(id,row)
                }
                db.execSQL("INSERT OR REPLACE INTO catalogs VALUES(?,?)",arrayOf(target.code,combined.toString()))
            }else if(update!=null){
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
            val groups=if(update==null)input.groupBy{it.game to it.uid} else uids(target).associate{(target to it) to load(it,target)}
            for((key,rows) in groups){
                val (game,uid)=key
                val catalog=if(game==Game.GENSHIN)null else catalog(game)
                val history=load(uid,game).associateBy{it.id}.toMutableMap()
                val zone=history.values.firstOrNull()?.zone?:rows.first().zone
                for(r in rows){
                    if(Thread.currentThread().isInterrupted)throw InterruptedException()
                    val old=history[r.id]
                    val time=if(zone==r.zone)r.time else LocalDateTime.parse(r.time,stamp).plusHours((zone-r.zone).toLong()).format(stamp)
                    val nameId=if(catalog==null)ids[r.name] else catalog.unique[r.name]
                    val item=r.item.ifEmpty{old?.item.orEmpty()}.ifEmpty{nameId.orEmpty()}
                    ensureWish(old==null || (old.pool==r.pool && old.time==time &&
                        (old.item.isEmpty()||old.item==item) &&
                        (old.banner.isEmpty()||r.banner.isEmpty()||old.banner==r.banner) &&
                        (item.isNotEmpty()||old.name==r.name||old.lang!=r.lang)),"同一抽卡编号信息冲突，已取消本批写入")
                    ensureWish(nameId==null||nameId==item,"物品名称和编号冲突，已取消本批写入")
                    val entry=catalog?.data?.optJSONArray(item)
                    val cn=if(catalog==null)names[item] else entry?.getString(0)
                    val name=cn?:old?.name?.takeIf{it.isNotEmpty()}?:r.name
                    val rank=if(catalog!=null)entry?.getString(1) else cn?.let{base.optJSONArray(it)?.optString(1)}
                    val resolvedRank=rank?:old?.rank?.takeIf{it.isNotEmpty()}?:r.rank
                    val kind=entry?.getString(2)?:if(cn!=null)if(item.length==8)"角色" else "武器" else old?.kind?.takeIf{it.isNotBlank()}?:r.kind
                    val p=r.copy(zone=zone,time=time,item=item,name=name,kind=kind,rank=resolvedRank,lang=if(cn!=null)"zh-cn" else old?.lang?:r.lang,
                        banner=r.banner.ifEmpty{old?.banner.orEmpty()})
                    if(p.pending)pending++
                    if(old==p){same++;continue}
                    if(old==null){
                        db.execSQL("INSERT INTO pulls VALUES(?,?,?,?,?,?)",arrayOf<Any>(game.code,uid,p.id,zone,p.json().toString(),r.json().put("timezone",r.zone).toString()))
                        added++
                    }else{
                        db.execSQL("UPDATE pulls SET body=? WHERE game=? AND uid=? AND id=?",arrayOf(p.json().toString(),game.code,uid,p.id))
                        fixed++
                    }
                    history[p.id]=p
                }
            }
            if(extras.isNotEmpty()){
                val p=input.first()
                val existing=this.extras(p.uid,p.game).associateBy{it.pool}
                for(g in extras){
                    val old=existing[g.pool]
                    val result=if(old==null)g else reconcile(old,g)
                    if(old!=result)writeGroup(db,p.game,p.uid,result)
                }
            }
            db.setTransactionSuccessful()
            return (if(extras.isEmpty())"" else "补录档案 "+extras.sumOf{it.gold.count{e->e.anchor.isBlank()}}+" 条 · ")+"新增 $added · 更新 $fixed · 重复 $same · 待补全 $pending"
        } finally {db.endTransaction()}
    }
}
