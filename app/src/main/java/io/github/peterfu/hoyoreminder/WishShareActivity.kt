package io.github.peterfu.hoyoreminder

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/** Only forward a validated link to the native confirmation dialog. */
class WishShareActivity:Activity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val link=runCatching{
            val field=when(intent.action){
                Intent.ACTION_SEND->Intent.EXTRA_TEXT
                Intent.ACTION_PROCESS_TEXT->Intent.EXTRA_PROCESS_TEXT
                else->return@runCatching null
            }
            if(intent.type!="text/plain")return@runCatching null
            val text=intent.getCharSequenceExtra(field)?.toString()?.trim().orEmpty()
            if(text.length !in 1..16383)return@runCatching null
            val raw=Regex("https://[^\\s<>]+").findAll(text).singleOrNull()?.value?:return@runCatching null
            WishLink.parse(Uri.parse(raw))
        }.getOrNull()
        setIntent(Intent())
        if(link==null)Toast.makeText(this,"请分享一条完整的官方抽卡历史链接",Toast.LENGTH_LONG).show()
        else{
            val token=java.util.UUID.randomUUID().toString()
            pending[token]=link
            android.os.Handler(mainLooper).postDelayed({pending.remove(token)},60000L)
            startActivity(Intent(this,MainActivity::class.java).putExtra("share",token))
        }
        finish()
    }
    companion object{
        private val pending=mutableMapOf<String,WishLink>()
        internal fun take(token:String)=pending.remove(token)
    }
}
