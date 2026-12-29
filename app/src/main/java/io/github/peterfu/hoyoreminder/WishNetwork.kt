package io.github.peterfu.hoyoreminder

import android.net.Uri
import org.json.JSONObject
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal fun InputStream.wishText(limit:Int):String {
    val out=java.io.ByteArrayOutputStream()
    val buf=ByteArray(16384)
    while(true){
        val n=read(buf)
        if(n<0)break
        ensureWish(out.size()+n<=limit,"文件过大，请拆分后重试")
        out.write(buf,0,n)
    }
    return out.toString("UTF-8")
}
internal val Game.logPath get()=when(this){
    Game.GENSHIN->"/gacha_info/api/getGachaLog"
    Game.STARRAIL->"/common/hkrpg_gacha_record/api/getGachaLog"
    Game.ZENLESS->"/common/gacha_record/api/getGachaLog"
}
private fun Game.logHost(overseas:Boolean)="public-operation-"+code+if(overseas)"-sg.hoyoverse.com" else ".mihoyo.com"

internal class WishLink private constructor(val game:Game,val endpoint:Uri){
    companion object {
        fun parse(uri:Uri):WishLink {
            ensureWish(uri.scheme=="https" && uri.userInfo==null && uri.port==-1 && uri.encodedAuthority==uri.host &&
                uri.toString().length<16384,"请使用完整的官方 HTTPS 历史链接")
            val path=uri.path.orEmpty()
            val game=Game.entries.firstOrNull{g->
                val event=when(g){
                    Game.GENSHIN->"e20190909gacha"
                    Game.STARRAIL->"e20211215gacha"
                    Game.ZENLESS->"e20230424gacha"
                }
                (uri.host in setOf(g.logHost(false),g.logHost(true)) && (path==g.logPath||path==g.pathFor("21"))) ||
                    (uri.host in setOf("webstatic.mihoyo.com","webstatic.miyoushe.com","gs.hoyoverse.com","webstatic-sea.hoyoverse.com") &&
                    path.split('/').contains(event))
            }?:throw WishError("未识别到原神、星穹铁道或绝区零的官方历史链接")
            val overseas=uri.host!!.endsWith(".hoyoverse.com")
            val biz=game.code+if(overseas)"_global" else "_cn"
            ensureWish(uri.getQueryParameter("game_biz")?.let{it==biz}!=false,"链接游戏或区服不一致")
            val key=uri.getQueryParameters("authkey").singleOrNull().orEmpty()
            ensureWish(key.isNotBlank(),"链接缺少有效的历史记录授权")
            val base=Uri.Builder().scheme("https").authority(game.logHost(overseas)).path(game.logPath)
                .appendQueryParameter("authkey",key)
                .appendQueryParameter("auth_appid",uri.getQueryParameter("auth_appid")?:"webview_gacha")
                .appendQueryParameter("authkey_ver",uri.getQueryParameter("authkey_ver")?:"1")
                .appendQueryParameter("sign_type",uri.getQueryParameter("sign_type")?:"2")
                .appendQueryParameter("game_biz",biz).appendQueryParameter("lang","zh-cn")
            for(field in listOf("region","gacha_id","game_version","platform_type","auth_provider","device_type"))
                uri.getQueryParameter(field)?.let{base.appendQueryParameter(field,it)}
            return WishLink(game,base.build())
        }
    }
    override fun toString()=game.title
}

internal class WishNetwork(private val progress:(String)->Unit) {
    private fun request(url:String,headers:Map<String,String> = emptyMap(),body:JSONObject?=null):String {
        if(Thread.interrupted())throw InterruptedException()
        val c=URL(url).openConnection() as HttpsURLConnection
        try {
            c.instanceFollowRedirects=false
            c.useCaches=false
            c.connectTimeout=12000
            c.readTimeout=15000
            c.setRequestProperty("User-Agent",Protocol.USER_AGENT)
            headers.forEach{(k,v)->c.setRequestProperty(k,v)}
            if(body!=null){
                c.requestMethod="POST"
                c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use{it.write(body.toString().toByteArray())}
            }
            ensureWish(c.responseCode==200,"服务返回 HTTP "+c.responseCode+"，本地数据已保留")
            return c.inputStream.use{it.wishText(2048*1024)}
        }finally{c.disconnect()}
    }
    fun dictionary(store:WishStore,game:Game,previous:String,save:(String)->Unit):String {
        if(game!=Game.GENSHIN){
            val catalog=downloadCatalog(game){path->
                progress("检查物品字典 · "+path.substringAfterLast("/"))
                request("https://raw.githubusercontent.com/"+path)
            }
            val version=Protocol.md5(catalog.toString())
            if(version==previous)return "字典与本次下载一致 · "+catalog.length()+" 项"
            val result=store.merge(emptyList(),catalog,game)
            save(version)
            return "已校验 "+catalog.length()+" 项 · "+result
        }
        val url="https://api.uigf.org/dict/genshin/"
        val md5=JSONObject(request(url+"md5.json")).getString("chs").lowercase()
        ensureWish(md5.matches(Regex("[0-9a-f]{32}")),"字典版本信息无效")
        if(md5==previous)return "物品字典与服务器版本一致"
        val text=request(url+"chs.json")
        ensureWish(Protocol.md5(text)==md5,"字典校验失败，继续使用本地版本")
        val result=store.merge(emptyList(),JSONObject(text))
        save(md5)
        return "已更新字典 · "+result
    }
    private fun data(raw:String):JSONObject {
        val json=JSONObject(raw)
        val rc=json.getInt("retcode")
        ensureWish(rc==0,"官方返回 $rc，请重新打开祈愿历史获取链接或重新授权")
        return json.getJSONObject("data")
    }
    private val cn="public-operation-hk4e.mihoyo.com"
    fun authorize(account:Account,role:Role):Uri {
        val secret=account.secret?:throw WishError("登录已失效")
        ensureWish(role.game==Game.GENSHIN && Role.valid(role.game,role.uid,role.server) &&
            account.metadata.getJSONArray("roles").objects().any{Role.fromSaved(it).key()==role.key()},"角色与账号不匹配")
        val cookies=secret.getJSONObject("cookies")
        ensureWish(ApiClient.verifiedCookies(cookies)==account.id,"账号已变更")
        val token=secret.optString("wishSession")
        val mid=cookies.getString("account_mid_v2")
        ensureWish(token.isNotBlank() && token.none{it<=' '||it in ";,"} && mid.none{it<=' '||it in ";,"},
            "该登录未获得祈愿授权。可尝试重新登录，或通过游戏祈愿历史 URL 更新。")
        val t=System.currentTimeMillis()/1000
        val r=(1..6).map{"abcdefghijklmnopqrstuvwxyz0123456789"[Protocol.random.nextInt(36)]}.joinToString("")
        val signature=Protocol.md5("salt=d9200c846b10886e8c874fc33c8f308b&t=$t&r=$r")
        val headers=mutableMapOf("Cookie" to "stoken=$token; mid=$mid","Referer" to "https://app.mihoyo.com",
            "DS" to "$t,$r,$signature","x-rpc-app_version" to Protocol.VERSION,"x-rpc-client_type" to "5",
            "x-rpc-device_id" to secret.getString("deviceId"))
        DeviceFingerprint.formal(secret)?.let{headers["x-rpc-device_fp"]=it}
        val key=data(request("https://api-takumi.mihoyo.com/binding/api/genAuthKey",headers,
            obj("auth_appid" to "webview_gacha","game_biz" to role.game.biz,"game_uid" to role.uid.toLong(),"region" to role.server)))
        return Uri.Builder().scheme("https").authority(cn).path("/gacha_info/api/getGachaLog")
            .appendQueryParameter("authkey",key.getString("authkey")).appendQueryParameter("region",role.server)
            .appendQueryParameter("authkey_ver",key.optInt("authkey_ver",1).toString())
            .appendQueryParameter("sign_type",key.optInt("sign_type",2).toString()).build()
    }
    fun byRole(account:Account,role:Role,store:WishStore,all:Boolean):List<Pull>{
        ensureWish(account.metadata.optString("auth")=="authenticated" && account.secret!=null &&
            account.metadata.getJSONArray("roles").objects().any{Role.fromSaved(it).key()==role.key()},"请重新登录该角色所属账号")
        return when(role.game){
            Game.GENSHIN->fetch(WishLink.parse(authorize(account,role)),store,role.uid,all)
            Game.ZENLESS->signals(account,role,store,all)
            Game.STARRAIL->throw WishError("星铁需要游戏内跃迁历史 URL，或导入 UIGF / SRGF")
        }
    }
    private fun signals(account:Account,role:Role,store:WishStore,all:Boolean):List<Pull>{
        val secret=account.secret?:throw WishError("登录已失效")
        ensureWish(ApiClient.verifiedCookies(secret.getJSONObject("cookies"))==account.id,"账号已变更")
        val api=ApiClient(HttpTransport())
        val seen=if(all)emptySet() else store.load(role.uid,role.game).map{it.id}.toHashSet()
        val result=ArrayList<Pull>()
        for((pool,label) in role.game.pools){
            var end=""
            var page=1
            while(true){
                ensureWish(page<=1000,"分页数超限，未写入")
                progress("$label · 第 $page 页 · 已获取 ${result.size} 抽")
                val query="uid=${role.uid}&region=${role.server}&gacha_type=$pool"+if(end.isEmpty())"" else "&end_id=$end"
                val d=data(request("https://api-takumi-record.mihoyo.com/event/game_record_zzz/api/zzz/gacha_record?$query",
                    api.headers(secret,query,record=true)))
                val items=d.getJSONArray("gacha_item_list")
                if(items.length()==0)break
                var overlap=false
                for(i in 0 until items.length()){
                    val item=items.getJSONObject(i)
                    val date=item.getJSONObject("date")
                    val time=java.time.LocalDateTime.of(date.getInt("year"),date.getInt("month"),date.getInt("day"),
                        date.getInt("hour"),date.getInt("minute"),date.getInt("second"))
                    val rank=when(item.getString("rarity").uppercase()){
                        "S"->"4";"A"->"3";"B"->"2";else->""
                    }
                    val row=item.put("gacha_type",pool).put("rank_type",rank).put("name",item.optString("item_name"))
                        .put("time",time.format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")))
                    val p=WishCodec.read(row,role.uid,8,game=role.game)
                    result+=p
                    if(p.id in seen)overlap=true
                }
                if(overlap||!d.getBoolean("has_more"))break
                val next=result.last().id
                ensureWish(end.isEmpty()||next.toBigInteger()<end.toBigInteger(),"分页未推进，已停止")
                end=next
                page++
                Thread.sleep(350)
            }
        }
        return result
    }
    fun fetch(link:WishLink,store:WishStore,expected:String?,all:Boolean):List<Pull> {
        val game=link.game
        val field=if(game==Game.ZENLESS)"real_gacha_type" else "gacha_type"
        var uid=expected
        var seen:Set<String>?=null
        val pulls=ArrayList<Pull>()
        for((pool,label) in game.pools){
            var end="0"
            var page=1
            while(true){
                ensureWish(page<=1000,"分页数超限，未写入")
                progress("$label · 第 $page 页 · 已获取 ${pulls.size} 抽")
                val url=link.endpoint.buildUpon().path(game.pathFor(pool)).appendQueryParameter(field,pool)
                    .appendQueryParameter("page",page.toString()).appendQueryParameter("size","20")
                    .appendQueryParameter("end_id",end).build()
                val d=data(request(url.toString()))
                val list=d.getJSONArray("list")
                if(list.length()==0)break
                var overlap=false
                for(i in 0 until list.length()){
                    val row=list.getJSONObject(i)
                    val owner=row.getString("uid")
                    if(uid==null)uid=owner
                    ensureWish(owner==uid,"返回角色与所选 UID 不符，已停止")
                    if(seen==null)seen=if(all)emptySet() else store.load(owner,game).map{it.id}.toHashSet()
                    val p=WishCodec.read(row,owner,d.optInt("region_time_zone",zoneFor(owner,game)),game=game)
                    ensureWish(p.group==pool,"返回卡池不匹配")
                    pulls+=p
                    if(p.id in seen)overlap=true
                }
                if(overlap)break
                val next=pulls.last().id
                ensureWish(end=="0"||next.toBigInteger()<end.toBigInteger(),"分页未推进，已停止")
                end=next
                page++
                Thread.sleep(350)
            }
        }
        return pulls
    }
}

// Accept only an optional grant issued alongside a verified first-party login.
// The repository removes this transient field before invoking any web API.
internal fun attachWishGrant(cookies:JSONObject,headers:Map<String,List<String>>) {
    val issued=headers.filterKeys{it.equals("Set-Cookie",true)}.values.flatten()
        .mapNotNull{runCatching{java.net.HttpCookie.parse(it).single()}.getOrNull()}
        .filter{it.name in setOf("stoken","mid") && !it.hasExpired() &&
            (it.domain==null||it.domain.removePrefix(".").lowercase() in
                setOf("miyoushe.com","passport-api.miyoushe.com","mihoyo.com"))}
    val mid=issued.filter{it.name=="mid"}.map{it.value}.distinct()
    if(mid.isNotEmpty() && mid!=listOf(cookies.optString("account_mid_v2")))return
    val token=issued.filter{it.name=="stoken"}.map{it.value}.distinct().singleOrNull()?:return
    if(token.length in 1..8192 && token.none{it<=' '||it in ";,"})cookies.put("_wishGrant",token)
}


internal fun downloadCatalog(game:Game,fetch:(String)->String):JSONObject{
    val out=JSONObject()
    val sr=game==Game.STARRAIL
    val kinds=if(sr)mapOf("characters" to "角色","light_cones" to "光锥")
        else mapOf("Partner" to "代理人","Weapon" to "音擎","Bangboo" to "邦布")
    for((part,kind) in kinds){
        val path=if(sr)"Mar-7th/StarRailRes/master/index_new/cn/$part.json"
            else "ZZZure/ZZZ-Plugin/main/resources/map/${part}Id2Data.json"
        val source=JSONObject(fetch(path))
        val before=out.length()
        for(id in source.keys()){
            val v=source.getJSONObject(id)
            val name=v.getString(when(part){"Weapon"->"Name";"Bangboo"->"CHS";else->"name"}).trim()
            if(name=="{NICKNAME}"||part=="Partner"&&v.optString("Rarity").isBlank())continue
            val rank=when{
                sr->v.getInt("rarity")
                part=="Bangboo"->v.getInt("rank")
                else->when(v.getString("Rarity")){"S"->4;"A"->3;"B"->2;else->0}
            }
            ensureWish(id.matches(Regex("[1-9][0-9]{3,8}"))&&!out.has(id)&&name.length in 1..120 &&
                rank in (if(sr)3..5 else 2..4),"物品字典格式无效，保留本地版本")
            out.put(id,org.json.JSONArray().put(name).put(rank.toString()).put(kind))
        }
        ensureWish(out.length()>before,"未取得完整的物品分类")
    }
    return out
}

internal fun Game.pathFor(pool:String)=if(this==Game.STARRAIL&&pool in setOf("21","22"))
    logPath.replace("/getGachaLog","/getLdGachaLog") else logPath
