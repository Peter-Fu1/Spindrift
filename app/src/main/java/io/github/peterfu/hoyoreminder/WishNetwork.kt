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
    fun dictionary(store:WishStore,previous:String,save:(String)->Unit):String {
        val url="https://api.uigf.org/dict/genshin/"
        val md5=JSONObject(request(url+"md5.json")).getString("chs").lowercase()
        ensureWish(md5.matches(Regex("[0-9a-f]{32}")),"字典版本信息无效")
        if(md5==previous)return "物品字典已是最新版本"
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
    private val global="public-operation-hk4e-sg.hoyoverse.com"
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
    fun fetch(uri:Uri,store:WishStore,expected:String?,all:Boolean):List<Pull> {
        val host=when(uri.host){
            cn,"webstatic.mihoyo.com","webstatic.miyoushe.com"->cn
            global,"gs.hoyoverse.com","webstatic-sea.hoyoverse.com"->global
            else->throw WishError("请使用原神官方祈愿历史链接")
        }
        ensureWish(uri.scheme=="https" && uri.userInfo==null && uri.port==-1 && uri.toString().length<16384 &&
            (uri.path?.contains("e20190909gacha")==true||uri.path=="/gacha_info/api/getGachaLog"),"祈愿链接格式不正确")
        val key=uri.getQueryParameter("authkey").orEmpty()
        ensureWish(key.isNotBlank(),"链接缺少祈愿授权信息")
        val base=Uri.Builder().scheme("https").authority(host).path("/gacha_info/api/getGachaLog")
            .appendQueryParameter("authkey",key).appendQueryParameter("auth_appid","webview_gacha")
            .appendQueryParameter("authkey_ver",uri.getQueryParameter("authkey_ver")?:"1")
            .appendQueryParameter("sign_type",uri.getQueryParameter("sign_type")?:"2")
            .appendQueryParameter("game_biz",if(host==cn)"hk4e_cn" else "hk4e_global")
            .appendQueryParameter("lang","zh-cn")
        uri.getQueryParameter("region")?.let{base.appendQueryParameter("region",it)}
        var uid=expected
        var seen:Set<String>?=null
        val pulls=ArrayList<Pull>()
        for((pool,label) in wishPools){
            var end="0"
            var page=1
            while(true){
                ensureWish(page<=1000,"分页数超限，未写入")
                progress("$label · 第 $page 页 · 已获取 ${pulls.size} 抽")
                val url=base.build().buildUpon().appendQueryParameter("gacha_type",pool)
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
                    if(seen==null)seen=if(all)emptySet() else store.load(owner).map{it.id}.toHashSet()
                    val p=WishCodec.read(row,owner,d.optInt("region_time_zone",zoneFor(owner)))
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
