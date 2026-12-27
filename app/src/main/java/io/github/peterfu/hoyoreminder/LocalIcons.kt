package io.github.peterfu.hoyoreminder

import android.content.Context
import org.json.JSONObject

/** Resolve only packaged assets. Never treat a server field as a file path. */
internal object LocalIcons {
    @Volatile private var catalog=JSONObject()
    fun initialize(context:Context) {
        if(catalog.length()==0) catalog=context.assets.open("icon-map.json").bufferedReader().use{JSONObject(it.readText())}
    }
    fun avatar(game:String,source:String):String {
        if(source.length !in 1..2048)return ""
        val name=source.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .substringBefore('.').lowercase()
        val table=catalog.optJSONObject(game)?:return ""
        return table.optString(name)
    }
    fun reward(game:String,name:String)=catalog.optJSONObject("rewards")?.optJSONObject(game)?.optString(name.trim()).orEmpty()
    fun localProfile(meta:JSONObject,roleKey:String):String {
        val role=if(roleKey.isEmpty())meta else meta.optJSONObject("roleProfiles")?.optJSONObject(roleKey)?:return ""
        return role.optString("iconKey").ifEmpty{avatar(roleKey.substringBefore(':',"passport"),role.optString("avatar"))}
    }
    fun decorate(meta:JSONObject):JSONObject {
        meta.put("iconKey",localProfile(meta,""))
        meta.optJSONObject("roleProfiles")?.let{all->
            for(key in all.keys())all.optJSONObject(key)?.put("iconKey",localProfile(meta,key))
        }
        return meta
    }
}
