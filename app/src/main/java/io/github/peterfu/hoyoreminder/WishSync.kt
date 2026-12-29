package io.github.peterfu.hoyoreminder

import android.content.Context
import android.os.SystemClock
import androidx.work.*


internal data class WishTarget(val owner:String,val role:Role)

internal fun canQuery(game:Game,verified:Boolean,hasWishSession:Boolean)=verified && when(game){
    Game.GENSHIN->hasWishSession
    Game.ZENLESS->true
    Game.STARRAIL->false
}

// Only a verified response binds a URL to an archive. Reuse never extends the deadline.
internal class WishSessions<T:Any>(private val clock:()->Long){
    private class Entry<T>(val value:T,val deadline:Long)
    private val cache=mutableMapOf<Pair<Game,String>,Entry<T>>()
    private var generation=0L
    data class Window(val generation:Long,val deadline:Long)
    @Synchronized fun start()=Window(generation,clock()+3600000L)
    @Synchronized fun valid(window:Window)=window.generation==generation && clock()<window.deadline
    @Synchronized fun remember(game:Game,uid:String,source:T,window:Window):Long{
        require(uid.isNotBlank())
        if(!valid(window))return 0
        cache[game to uid]=Entry(source,window.deadline)
        return (window.deadline-clock()).coerceAtLeast(1L)
    }
    @Synchronized fun sweep(){
        val now=clock()
        cache.entries.removeAll{it.value.deadline<=now}
    }
    @Synchronized fun find(game:Game,uid:String):T?{
        sweep()
        return cache[game to uid]?.value
    }
    @Synchronized fun invalidate(game:Game,uid:String,source:T){
        if(cache[game to uid]?.value===source)cache.remove(game to uid)
    }
    @Synchronized fun clear(){
        generation++
        cache.clear()
    }
}

internal object WishSync {
    private const val PERIODIC="wish-periodic-v1"
    private const val NOW="wish-refresh-v1"
    val links=WishSessions<WishLink>(SystemClock::elapsedRealtime)
    fun targets(accounts:List<Account>,game:Game):List<WishTarget> = accounts.flatMap{a->
        val secret=a.secret
        val verified=secret!=null && a.metadata.optString("auth")=="authenticated" &&
            runCatching{ApiClient.verifiedCookies(secret.getJSONObject("cookies"))==a.id}.getOrDefault(false)
        if(!canQuery(game,verified,!secret?.optString("wishSession").isNullOrBlank()))return@flatMap emptyList()
        a.metadata.optJSONArray("roles")?.objects().orEmpty().map{Role.fromSaved(it)}
            .filter{it.game==game}.map{WishTarget(a.id,it)}
    }
    fun remember(uid:String,link:WishLink,window:WishSessions.Window){
        val remaining=links.remember(link.game,uid,link,window)
        if(remaining>0)android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({links.sweep()},remaining)
    }

    // Only retire gacha jobs. Leave sign-in preferences and local wish data intact.
    fun retire(c:Context){
        val work=WorkManager.getInstance(c)
        work.cancelUniqueWork(PERIODIC)
        work.cancelUniqueWork(NOW)
        c.getSharedPreferences("wish-sync",Context.MODE_PRIVATE).edit().clear().apply()
    }
}

// Kept so WorkManager can safely resolve requests persisted before upgrading.
class WishSyncWorker(context:Context,params:WorkerParameters):Worker(context,params){
    override fun doWork():Result{
        WishSync.retire(applicationContext)
        return Result.success()
    }
}
