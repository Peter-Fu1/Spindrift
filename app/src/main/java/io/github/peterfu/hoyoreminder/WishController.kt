package io.github.peterfu.hoyoreminder

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import java.util.concurrent.Executors
import org.json.JSONObject
import androidx.webkit.JavaScriptReplyProxy

/** Native boundary for the local web page. Links and document URIs never enter JS. */
internal class WishController(private val host:MainActivity): android.content.ContextWrapper(host) {
    private val isDestroyed get()=host.isDestroyed
    private val isFinishing get()=host.isFinishing
    private fun runOnUiThread(block:()->Unit)=host.runOnUiThread { if(!isDestroyed)block() }
    private var channel:JavaScriptReplyProxy?=null
    private var visible=false
    private var notice=""
    private fun send(data:JSONObject){
        if(visible && !isDestroyed)channel?.postMessage(data.toString())
    }
    private fun progress(value:String){
        notice=value
        send(obj("status" to notice,"busy" to busy))
    }
    private val worker=Executors.newSingleThreadExecutor()
    private val store by lazy { WishStore(applicationContext) }
    private val preferences by lazy {getSharedPreferences("wish-ui",android.content.Context.MODE_PRIVATE)}

    private var busy=false
    private var game=Game.GENSHIN
    private var exportGame=Game.GENSHIN
    private var backup=false
    private var pool="301"
    private val copy by lazy { org.json.JSONObject(assets.open("wish-text.json").bufferedReader().use{it.readText()}) }
    private fun textOf(key:String)=copy.getString(key)
    private val iconNames by lazy {
        Game.entries.associateWith{g->
            val path=if(g==Game.GENSHIN)"wish-items.json" else "wish-"+g.code+".json"
            val table=org.json.JSONObject(assets.open(path).bufferedReader().use{it.readText()})
            table.keys().asSequence().map{k->
                val v=table.getJSONArray(k).getString(0)
                if(g==Game.GENSHIN)k to v else v to k
            }.groupBy({it.first},{it.second}).mapValues{it.value.singleOrNull()}
        }
    }
    private var uid=""
    private var rows=listOf<Pull>()
    private var additions=emptyList<Supplement>()
    private var ids=listOf<String>()
    private val calendar by lazy { WishCalendar(assets) }
    private var outcomes=emptyMap<String,WishHit>()
    private var rank=""
    private var exportUid=""
    private val iconFiles by lazy { assets.list("icons").orEmpty().associateBy{it.substringBeforeLast('.')} }
    private val net=WishNetwork{msg->runOnUiThread{if(!isDestroyed)progress(msg)}}
    private val open=host.registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)work{
            val text=contentResolver.openInputStream(uri)?.use{it.wishText(24*1024*1024)}?:throw WishError("文件读取失败")
            val batch=Archive.decode(text)
            val input=batch.rows
            val result=store.merge(input,extras=batch.extras)
            reload(input.first().uid,result,input.first().game)
        }
    }
    private val save=host.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        val selected=exportUid
        if(uri==null)message("已取消导出")
        if(uri!=null && selected.isNotBlank())work{
            val data=store.load(selected,exportGame)
            val body=if(backup)Archive.backup(data,store.extras(selected,exportGame)) else WishCodec.encode(data)
            contentResolver.openOutputStream(uri,"wt")?.use{it.write(body.toByteArray())}?:throw WishError("写入失败")
            message("已导出 UID $selected · "+if(backup)"本地完整备份" else "UIGF v4.2")
        }
    }
    private fun message(s:String)=runOnUiThread{if(!isDestroyed)progress(s)}
    private fun work(action:()->Unit){
        if(busy)return
        busy=true
        progress("正在处理…")
        worker.execute{
            try{action()}
            catch(e:WishError){message(e.detail)}
            catch(e:java.io.IOException){message("连接或文件读写失败，请检查网络和文件权限")}
            catch(e:Exception){message("操作未完成，请检查文件格式、时间和授权状态")}
            finally{runOnUiThread{busy=false;progress(notice)}}
        }
    }
    private fun reload(preferred:String,msg:String,target:Game=game){
        val available=store.uids(target)
        val owner=preferred.takeIf{it in available}?:available.firstOrNull().orEmpty()
        val list=store.load(owner,target)
        val supplemental=store.extras(owner,target)
        val marks=if(target==Game.GENSHIN)calendar.classify(list) else emptyMap()
        runOnUiThread{
            if(!isDestroyed){
                ids=available
                if(game!=target||uid!=owner||pool !in target.pools){
                    pool=target.pools.keys.firstOrNull{g->list.any{it.group==g}}?:target.pools.keys.first()
                    rank=""

                }
                game=target
                uid=owner
                preferences.edit().putString("game",game.id).putString(game.code,owner).apply()
                rows=list
                additions=supplemental
                outcomes=marks
                progress(msg)
                page=0
                render()
            }
        }
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()

    fun restore(savedInstanceState:Bundle?){
        backup=savedInstanceState?.getBoolean("backup")?:false
        exportGame=Game.byId(savedInstanceState?.getString("exportGame").orEmpty())?:Game.GENSHIN
        exportUid=savedInstanceState?.getString("exportUid").orEmpty()

        visible=savedInstanceState?.getBoolean("wishVisible")==true
        pool=savedInstanceState?.getString("wishPool")?:"301"
    }
    private fun start(){
        val shared=WishShareActivity.take(host.intent.getStringExtra("share").orEmpty())
        host.intent.removeExtra("share")
        val preferred=shared?.game?:Game.byId(preferences.getString("game","").orEmpty())?:Game.GENSHIN
        work{
            val fallback=if(preferred==Game.GENSHIN)preferences.getString("uid","") else ""
            reload(preferences.getString(preferred.code,fallback).orEmpty(),preferred.title+"  /  本机档案",preferred)
            if(shared!=null)runOnUiThread{if(!isDestroyed&&!isFinishing)confirmShared(shared)}
        }
    }
    private fun confirmShared(shared:WishLink){
        val window=WishSync.links.start()
        AlertDialog.Builder(host).setTitle("导入 "+shared.game.title)
            .setMessage("按官方返回的 UID 分档合并。链接仅在本次运行中复用，最长 1 小时，官方授权可能提前失效。")
            .setNegativeButton("取消",null).setPositiveButton("选择更新范围"){_,_->useNewLink(shared,window)}.show()
    }
    private fun selectGame(target:Game)=work{
        val fallback=if(target==Game.GENSHIN)preferences.getString("uid","") else ""
        reload(preferences.getString(target.code,fallback).orEmpty(),target.title,target)
    }
    fun saveState(outState:Bundle){
        outState.putBoolean("wishVisible",visible)
        outState.putString("wishPool",pool)
        outState.putString("exportUid",exportUid)
        outState.putString("exportGame",exportGame.id)
        outState.putBoolean("backup",backup)

    }
    fun close(){
        visible=false
        channel=null
        worker.shutdownNow()
        Thread { worker.awaitTermination(60,java.util.concurrent.TimeUnit.SECONDS); store.close() }.start()

    }
    private fun choose(title:String,items:List<String>,click:(Int)->Unit)=
        host.wishOptions(title,items.map{WishOption(it)},click=click)
    private fun option(key:String,hint:String)=WishOption(textOf(key),textOf(hint))
    private fun options(){
        host.wishOptions(game.title+" · "+textOf("more"),listOf(
            WishOption("切换 UID",if(uid.isBlank())"尚未导入本机档案" else "当前 UID  $uid"),
            option("exportUigf","exportHint"),option("backup","backupHint"),option("catalog","catalogHint")
        )){i->
            when(i){
                0->switchUid()
                1,2->work{
                    val selected=uid
                    if(i==2)WishCodec.backup(rows) else WishCodec.encode(rows)
                    runOnUiThread{if(!isDestroyed){
                        progress("请选择导出位置")
                        exportUid=selected;exportGame=game;backup=i==2
                        val format=if(backup)"backup" else "UIGF_v4_2"
                        save.launch("Spindrift_${format}_${game.code}_$selected.json")
                    }}
                }
                else->work{val key="dict6-"+game.code;val msg=net.dictionary(store,game,preferences.getString(key,"").orEmpty()){preferences.edit().putString(key,it).apply()};reload(uid,msg)}
            }
        }
    }
    private fun switchUid(){
        if(ids.isEmpty()){message("请先导入抽卡记录");return}
        choose("选择本机档案",ids){i->work{reload(ids[i],"已切换档案")}}
    }
    private fun method(reason:String=""){
        if(!visible || isDestroyed || isFinishing)return
        progress(reason.ifBlank{textOf("method")})
        val link=option("link","linkHint")
        val file=option("importFile","fileHint")
        host.wishOptions(textOf("method"),listOf(link,file),reason){i->
            if(i==0)urlDialog()
            else open.launch(arrayOf("application/json","text/*","application/octet-stream"))
        }
    }
    private fun mode(title:String,alternatives:Boolean,click:(Boolean)->Unit){
        val options=mutableListOf(
            WishOption("增量更新","遇到已有记录时停止翻页，适合日常更新。"),
            WishOption("全部更新","获取官方当前可查的全部记录，保留已有档案。")
        )
        if(alternatives)options.add(WishOption("改用其他方式","粘贴新链接或从文件导入其他档案。"))
        host.wishOptions(title,options){if(it==2)method() else click(it==1)}
    }
    private fun urlDialog(){
        val field=EditText(host).apply{
            hint="粘贴官方历史记录 URL"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters=arrayOf(android.text.InputFilter.LengthFilter(16384))
        }
        val form=LinearLayout(host).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(22),dp(12),dp(22),dp(6))
            addView(TextView(host).apply{text=textOf("linkHint")+" 按实际返回的 UID 分档合并。";textSize=13f})
            addView(field)
        }
        val dialog=AlertDialog.Builder(host).setTitle(game.title+" · "+textOf("link"))
            .setView(ScrollView(host).apply{addView(form)})
            .setNeutralButton("粘贴",null).setNegativeButton("取消",null).setPositiveButton("下一步",null).show()
        dialog.setOnDismissListener{field.text.clear()}
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val raw=field.text.toString().trim()
            if(raw.length !in 1..16383){field.error="请输入完整的官方历史链接";return@setOnClickListener}
            val link=try{WishLink.parse(Uri.parse(raw))}
                catch(e:WishError){field.error=e.detail;return@setOnClickListener}
                catch(e:Exception){field.error="检查链接格式";return@setOnClickListener}
            if(link.game!=game){field.error="链接与当前游戏不符，请先切换游戏";return@setOnClickListener}
            dialog.dismiss()
            useNewLink(link,WishSync.links.start())
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{
            val clip=getSystemService(android.content.ClipboardManager::class.java).primaryClip
            val text=clip?.takeIf{it.itemCount>0}?.getItemAt(0)?.text
            if(text!=null&&text.length in 1..16383)field.setText(text.toString())
            else field.error="请先复制完整链接"
        }
    }
    private fun chooseRole(){
        val selected=uid
        val current=game
        if(WishSync.links.find(current,selected)!=null){
            mode("临时链接 · "+selected,true){all->
                val cached=WishSync.links.find(current,selected)
                if(cached==null)method("链接已到期，请重新选择")
                else work{updateByLink(cached,selected,all,null)}
            }
            return
        }
        if(current==Game.STARRAIL){method();return}
        work{
            val targets=AccountStore(applicationContext).use{db->
                WishSync.targets(db.load(),current).filter{selected.isBlank()||it.role.uid==selected}
            }
            runOnUiThread{
                if(!visible || isFinishing)return@runOnUiThread
                fun chooseTarget(t:WishTarget)=mode(current.title+" · "+t.role.uid,true){all->work{byAccount(t,all)}}
                progress(textOf("sync"))
                when(targets.size){
                    0->method()
                    1->chooseTarget(targets.first())
                    else->host.wishOptions("选择角色",targets.map{
                        WishOption(it.role.nickname,"UID "+it.role.uid)
                    }+WishOption("其他方式","使用链接或文件导入")){i->
                        if(i==targets.size)method() else chooseTarget(targets[i])
                    }
                }
            }
        }
    }
    private fun useNewLink(link:WishLink,window:WishSessions.Window){
        mode(link.game.title+" · 更新范围",false){all->
            if(!WishSync.links.valid(window))method("链接已到期，请重新选择")
            else work{updateByLink(link,null,all,window)}
        }
    }
    private fun updateByLink(link:WishLink,expected:String?,all:Boolean,window:WishSessions.Window?){
        val input=query {
            try{net.fetch(link,store,expected,all)}catch(e:WishError){
                if(expected!=null)WishSync.links.invalidate(link.game,expected,link)
                throw e
            }
        }?:return
        if(window!=null)ensureWish(WishSync.links.valid(window),"授权已清除或过期，请重新导入")
        else ensureWish(WishSync.links.find(link.game,expected!!)===link,"授权已变更，请重新选择")
        mergeFetched(input)
        if(window!=null && input.isNotEmpty())WishSync.remember(input.first().uid,link,window)
    }
    private fun query(fetch:()->List<Pull>):List<Pull>?{
        val reason=try{
            return fetch()
        }catch(e:WishError){e.detail}
        catch(e:java.io.IOException){"网络连接失败，可稍后重试或导入文件。"}
        catch(e:org.json.JSONException){"未取得有效记录，请重试或改用文件导入。"}
        runOnUiThread{method(reason)}
        return null
    }
    private fun byAccount(t:WishTarget,all:Boolean){
        val snapshot=AccountEpoch.snapshot()
        val input=query{
            val account=AccountStore(applicationContext).use{it.load().find{a->a.id==t.owner}}?:throw WishError("账号已移除")
            net.byRole(account,t.role,store,all)
        }?:return
        ensureWish(AccountEpoch.unchanged(t.owner,snapshot),"账号已变化，请重新选择")
        mergeFetched(input)
    }
    private fun mergeFetched(input:List<Pull>){
        if(input.isEmpty())message("官方接口当前没有可获取的记录")
        else reload(input.first().uid,store.merge(input),input.first().game)
    }
    private fun showHit(p:Pull,hit:WishHit){
                val reason=if(hit.featured.isEmpty())"内置日历没有覆盖该时间，未计入 UP 或歪。"
                    else "版本 ${hit.version}  ·  ${wishPools[p.group]}\n当期 ${p.rank} 星 UP\n${hit.featured}"+
                        if(hit.mark==WishMark.UNKNOWN)"\n物品与已知名单无法对应，暂不判定。" else ""
                AlertDialog.Builder(host).setTitle(p.name+"  ·  "+hit.mark.label)
                    .setMessage(p.time+"  ·  卡池 "+p.pool+"\n\n"+reason)
                    .setPositiveButton("知道了",null).show()
    }
    private fun saveHistory(before:Supplement?,after:Supplement?){
        val current=game
        val owner=uid
        val group=pool
        work{
            store.change(owner,current,group,before,after)
            reload(owner,"补录已保存，其他准确记录未改动",current)
        }
    }
    private fun editHistory(old:Supplement?,events:List<Moment>,pity:Int){
        val first=events.lastOrNull()
        if(first==null && rows.any{it.group==pool}){
            message("该池只有低星记录，无法确定衔接位置，请导入带出金间隔的合并档案")
            return
        }
        val bridge=first!=null&&first.gap==null
        val form=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),0,dp(20),0)}
        fun field(t:String,num:Boolean=true)=EditText(this).apply{
            hint=t
            if(num)inputType=InputType.TYPE_CLASS_NUMBER
            form.addView(this)
        }
        form.addView(TextView(host).apply{
            text="按从新到旧的顺序补录，仅用于统计。有更早的 UIGF 逐抽明细时，请优先导入。"
            textSize=13f
            setPadding(0,dp(12),0,dp(8))
        })
        val name=field("更早的物品名称",false)
        val interval=field("该物品的出金间隔（抽）")
        val previous=if(bridge)field("从它到"+first!!.name+"的间隔（抽）") else null
        val flag=Spinner(this)
        if(game.featuredPool(pool)){
            flag.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,WishMark.entries.map{it.label})
            flag.setSelection(WishMark.UNKNOWN.ordinal)
            form.addView(flag)
        }
        val dialog=AlertDialog.Builder(host).setTitle("补录更早出金 · "+game.pools[pool])
            .setView(ScrollView(host).apply{addView(form)}).setNegativeButton("取消",null).setPositiveButton("保存",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val title=name.text.toString().trim()
            if(title.length !in 1..120){name.error="请填写物品名称";return@setOnClickListener}
            val cap=game.limit(pool)
            val gap=interval.text.toString().toIntOrNull()?:0
            if(gap !in 1..cap){interval.error="填写 1–$cap";return@setOnClickListener}
            val history=old?.gold.orEmpty().toMutableList()
            if(previous!=null){
                val visible=rows.count{it.group==pool}-pity-events.mapNotNull{it.gap}.sum()
                val distance=previous.text.toString().toIntOrNull()?:0
                if(distance !in maxOf(1,visible)..cap){previous.error="至少 $visible 抽，最多 $cap 抽";return@setOnClickListener}
                val anchor=first!!.pull!!
                history.add(0,Gold(anchor.name.ifBlank{anchor.item},anchor.item,distance,anchor.id))
            }
            val result=if(game.featuredPool(pool))WishMark.entries[flag.selectedItemPosition] else WishMark.UNKNOWN
            history.add(Gold(title,iconNames[game]?.get(title).orEmpty(),gap,flag=result))
            dialog.dismiss()
            saveHistory(old,Supplement(pool,pity,history))
        }
    }

    private fun manage(saved:Supplement){
            val choices=saved.gold.mapIndexed{i,g->WishOption("${i+1}  ${g.name}","${g.gap} 抽"+(g.flag?.let{" · "+it.label}?:""))}+
                WishOption("清除本池补录","保留真实逐抽记录，清除该池全部补录和间隔修正。")
            host.wishOptions("修改判定或移除补录",choices){i->
                if(i==saved.gold.size){
                    AlertDialog.Builder(host).setMessage("清除此池全部补录和间隔修正？真实记录保留。")
                        .setNegativeButton("取消",null).setPositiveButton("清除"){_,_->saveHistory(saved,null)}.show()
                }else{
                    val options=mutableListOf("UP","歪","待核","恢复推定")
                    if(i==saved.gold.lastIndex&&saved.gold[i].anchor.isBlank())options.add("移除最早一条补录")
                    choose(saved.gold[i].name,options){n->
                        val changed=saved.gold.toMutableList()
                        if(n==4)changed.removeAt(i) else changed[i]=changed[i].copy(flag=WishMark.entries.getOrNull(n))
                        saveHistory(saved,saved.copy(gold=changed))
                    }
                }
            }

    }

    private var page=0
    private var revision=0
    fun receive(raw:String,reply:JavaScriptReplyProxy){
        if(raw.length>512)return
        val req=runCatching{JSONObject(raw)}.getOrNull()?:return
        val action=req.optString("action")
        val value=req.optString("value")
        channel=reply
        if(action=="ready"){
            if(visible || host.intent.hasExtra("share")) sendOpen()
            return
        }
        if(action=="leave"){visible=false;return}
        if(action=="open"){
            visible=true
            if(!busy)start() else {render();progress(notice)}
            return
        }
        if(!visible || busy || req.optInt("revision",-1)!=revision)return
        when(action){
            "game"->Game.byId(value)?.let{selectGame(it)}
            "sync"->chooseRole()
            "more"->options()
            "uid"->switchUid()
            "pool"->if(value in game.pools){pool=value;page=0;render()}
            "rank"->if(value in listOf("","3","4","5")){rank=value;page=0;render()}
            "page"->value.toIntOrNull()?.takeIf{it in 0..rows.size/40}?.let{page=it;render()}
            "append","manage"->if(rows.isNotEmpty()){
                val saved=additions.find{it.pool==pool}
                val t=Timeline(game,pool,rows.filter{it.group==pool},saved,outcomes)
                if(action=="manage")saved?.let{manage(it)}
                else if(!t.conflict)editHistory(saved,t.events,t.pity)
            }
            "hit"->rows.find{it.id==value&&it.group==pool}?.let{pull->
                outcomes[value]?.let{showHit(pull,it)}
            }
        }
    }
    private fun sendOpen(){channel?.postMessage(obj("open" to true).toString())}
    private fun render(){
        if(!visible)return
        val model=WishPage(game,uid,pool,rows,additions,outcomes,rank,page).json()
        fun resolve(record:JSONObject){
            val item=record.getString("item").ifBlank{iconNames[game]?.get(record.getString("name").trim()).orEmpty()}
            val key=when(game){Game.GENSHIN->"";Game.STARRAIL->"hsr";Game.ZENLESS->"zzz"}+item
            iconFiles[key]?.let{record.put("icon",it)}
        }
        for(key in listOf("history","details")){
            val list=model.getJSONArray(key)
            for(i in 0 until list.length())resolve(list.getJSONObject(i))
        }
        send(obj("model" to model,"revision" to ++revision,"status" to notice,"busy" to busy,"copy" to copy))
    }
}
