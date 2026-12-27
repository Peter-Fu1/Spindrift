package io.github.peterfu.hoyoreminder

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.Executors

class WishActivity:ComponentActivity() {
    private val worker=Executors.newSingleThreadExecutor()
    private val store by lazy { WishStore(applicationContext) }
    private val preferences by lazy {getSharedPreferences("wish-ui",MODE_PRIVATE)}
    private var busy=false
    private var pool="301"
    private var uid=""
    private var rows=listOf<Pull>()
    private var ids=listOf<String>()
    private var detail=false
    private var expandedStats=false
    private val calendar by lazy { WishCalendar(assets) }
    private var outcomes=emptyMap<String,WishHit>()
    private var shown=40
    private var rank=""
    private var exportUid=""
    private lateinit var main:LinearLayout
    private lateinit var status:TextView
    private lateinit var content:LinearLayout
    private val blue="#1976DC"
    private val gold="#A86104"
    private val gray="#60758D"
    private val ink="#17283C"
    private val iconCache=android.util.LruCache<String,android.graphics.Bitmap>(96)
    private val iconWorker=Executors.newSingleThreadExecutor()
    private val iconFiles by lazy { assets.list("icons").orEmpty().associateBy{it.substringBeforeLast('.')} }
    private fun LinearLayout.itemIcon(p:Pull){
        val tint=when(p.rank){"5"->"#FDE5B9";"4"->"#E9E1FC";else->"#DCEAF9"}
        val badge=FrameLayout(this@WishActivity).apply{background=bg(tint,10);clipToOutline=true}
        val glyph=TextView(this@WishActivity).apply{
            text=p.name.take(1).ifBlank{"✦"};gravity=Gravity.CENTER;setTextColor(Color.parseColor(ink))
        }
        badge.addView(glyph,FrameLayout.LayoutParams(-1,-1))
        val img=ImageView(this@WishActivity).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
        badge.addView(img,FrameLayout.LayoutParams(-1,-1))
        addView(badge,LinearLayout.LayoutParams(dp(44),dp(44)).apply{marginEnd=dp(8)})
        fun show(bitmap:android.graphics.Bitmap){glyph.visibility=View.GONE;img.setImageBitmap(bitmap)}
        if(p.item.isBlank())return
        iconCache.get(p.item)?.let{show(it);return}
        iconWorker.execute{
            val file=iconFiles[p.item]?:return@execute
            val bitmap=iconCache.get(p.item)?:runCatching{
                assets.open("icons/$file").use{android.graphics.BitmapFactory.decodeStream(it)}
            }.getOrNull()?.also{iconCache.put(p.item,it)}?:return@execute
            runOnUiThread{if(!isDestroyed)show(bitmap)}
        }
    }
    private fun LinearLayout.rowCard()=line().apply{
        background=bg("#FFFFFF",12).apply{setStroke(dp(1),Color.parseColor("#DFE8F3"))}
        setPadding(dp(10),dp(6),dp(10),dp(6))
    }
    private val net=WishNetwork{msg->runOnUiThread{if(!isDestroyed)status.text=msg}}
    private val open=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)work{
            val text=contentResolver.openInputStream(uri)?.use{it.wishText(24*1024*1024)}?:throw WishError("文件读取失败")
            val input=WishCodec.decode(text)
            val result=store.merge(input)
            reload(input.first().uid,result)
        }
    }
    private val save=registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        val selected=exportUid
        if(uri==null)message("已取消导出")
        if(uri!=null && selected.isNotBlank())work{
            val body=WishCodec.encode(store.load(selected))
            contentResolver.openOutputStream(uri,"wt")?.use{it.write(body.toByteArray())}?:throw WishError("写入失败")
            message("已导出 UID $selected 的 UIGF v4.2 文件")
        }
    }
    private fun message(s:String)=runOnUiThread{if(!isDestroyed)status.text=s}
    private fun work(action:()->Unit){
        if(busy)return
        busy=true
        status.text="正在处理…"
        worker.execute{
            try{action()}
            catch(e:WishError){message(e.detail)}
            catch(e:java.io.IOException){message("连接或文件读写失败，请检查网络和文件权限")}
            catch(e:Exception){message("操作未完成，请检查文件格式、时间和授权状态")}
            finally{runOnUiThread{busy=false}}
        }
    }
    private fun reload(preferred:String,msg:String){
        val available=store.uids()
        val owner=preferred.takeIf{it in available}?:available.firstOrNull().orEmpty()
        val list=store.load(owner)
        val marks=calendar.classify(list)
        runOnUiThread{
            if(!isDestroyed){
                ids=available
                if(uid!=owner){pool=wishPools.keys.firstOrNull{g->list.any{it.group==g}}?:"301";detail=false;rank=""}
                uid=owner
                preferences.edit().putString("uid",owner).apply()
                rows=list
                outcomes=marks
                status.text=msg
                shown=40
                render()
            }
        }
    }
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun bg(hex:String,radius:Int=12)=GradientDrawable().apply{setColor(Color.parseColor(hex));cornerRadius=dp(radius).toFloat()}
    private fun LinearLayout.line(vertical:Boolean=false)=LinearLayout(this@WishActivity).also{
        it.orientation=if(vertical)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        it.gravity=Gravity.CENTER_VERTICAL
        addView(it,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(7)})
    }
    private fun LinearLayout.label(s:String,size:Int=14,color:String=ink,weight:Float=0f)=TextView(this@WishActivity).also{
        it.text=s;it.textSize=size.toFloat();it.setTextColor(Color.parseColor(color))
        it.setPadding(dp(4),dp(6),dp(4),dp(6))
        if(size>=17)it.setTypeface(null,Typeface.BOLD)
        addView(it,LinearLayout.LayoutParams(if(weight>0)0 else -2,-2,weight))
    }
    private fun LinearLayout.action(s:String,active:Boolean=false,click:()->Unit)=label(s,13,if(active)"#FFFFFF" else "#1767BC",1f).apply{
        gravity=Gravity.CENTER
        minHeight=dp(44)
        background=bg(if(active)blue else "#E9F1FD",9)
        (layoutParams as LinearLayout.LayoutParams).setMargins(dp(2),0,dp(2),0)
        setOnClickListener{if(!busy)click()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        exportUid=savedInstanceState?.getString("exportUid").orEmpty()
        main=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.parseColor("#F7F9FC"))}
        setContentView(main)
        ViewCompat.setOnApplyWindowInsetsListener(main){v,insets->
            val b=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left,b.top,b.right,b.bottom);insets
        }
        main.line().apply{
            background=bg(blue,0);minimumHeight=dp(58);setPadding(dp(10),0,dp(10),0)
            label("‹  返回",16,"#FFFFFF").setOnClickListener{finish()}
            label("祈愿记录",20,"#FFFFFF",1f).gravity=Gravity.CENTER
            label("更多 ⋯",15,"#FFFFFF").setOnClickListener{if(!busy)options()}
        }
        main.line().apply{
            setPadding(dp(10),dp(4),dp(10),0)
            action("米游社同步",true){chooseRole()}
            action("通过 URL"){urlDialog()}
            action("导入 UIGF"){open.launch(arrayOf("application/json","text/*","application/octet-stream"))}
        }
        status=main.label("",13,gray).apply{setPadding(dp(16),0,dp(16),dp(8));accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        val scroll=ScrollView(this)
        content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),0,dp(12),dp(12))}
        scroll.addView(content,FrameLayout.LayoutParams(-1,-2))
        main.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        work{reload(preferences.getString("uid","").orEmpty(),"原神  /  本机档案")}
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putString("exportUid",exportUid);super.onSaveInstanceState(outState)}
    override fun onDestroy(){
        iconWorker.shutdownNow()
        worker.shutdownNow()
        Thread { worker.awaitTermination(60,java.util.concurrent.TimeUnit.SECONDS); store.close() }.start()
        super.onDestroy()
    }
    private fun choose(title:String,items:List<String>,click:(Int)->Unit){
        if(isFinishing||isDestroyed)return
        AlertDialog.Builder(this).setTitle(title).setItems(items.toTypedArray()){_,i->click(i)}.setNegativeButton("取消",null).show()
    }
    private fun options()=choose("祈愿档案",listOf("导出当前 UID · UIGF v4.2","更新物品字典并补全","切换 UID")){i->
        when(i){
            0->work{
                val selected=uid
                WishCodec.encode(rows)
                runOnUiThread{if(!isDestroyed){status.text="请选择导出位置";exportUid=selected;save.launch("Spindrift_UIGF_v4_2_$selected.json")}}
            }
            1->work{val msg=net.dictionary(store,preferences.getString("md5","").orEmpty()){preferences.edit().putString("md5",it).apply()};reload(uid,msg)}
            else->switchUid()
        }
    }
    private fun switchUid(){
        if(ids.isEmpty()){message("请先导入祈愿记录");return}
        choose("选择本机档案",ids){i->work{reload(ids[i],"已切换档案")}}
    }
    private fun mode(click:(Boolean)->Unit)=choose("更新范围",listOf("增量 · 遇到已有记录停止","全部 · 获取官方当前可查记录")){click(it==1)}
    private fun urlDialog(){
        val field=EditText(this).apply{
            hint="粘贴游戏内祈愿历史链接"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false;importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        AlertDialog.Builder(this).setTitle("通过 URL 更新").setView(field)
            .setMessage("链接包含临时授权，仅用于本次查询。将按接口返回的 UID 合并。")
            .setNegativeButton("取消",null).setPositiveButton("下一步"){_,_->
                val uri=Uri.parse(field.text.toString().trim());field.text.clear()
                mode{all->work{sync(uri,null,all)}}
            }.show()
    }
    private fun chooseRole()=work{
        val targets=AccountStore(applicationContext).use{db->db.load().flatMap{a->
            a.metadata.optJSONArray("roles")?.objects().orEmpty().map{Role.fromSaved(it)}
                .filter{it.game==Game.GENSHIN}.map{a.id to it}
        }}
        ensureWish(targets.isNotEmpty(),"请先在账号管理中登录绑定原神角色的米游社账号")
        runOnUiThread{
            status.text="选择米游社角色"
            choose("选择原神角色",targets.map{(_,role)->"${role.nickname}  ·  ${role.uid}  ${role.region}"}){i->
                val (owner,role)=targets[i]
                mode{all->work{
                    val account=AccountStore(applicationContext).use{it.load().find{a->a.id==owner}}?:throw WishError("账号已移除")
                    sync(net.authorize(account,role),role.uid,all)
                }}
            }
        }
    }
    private fun sync(uri:Uri,expected:String?,all:Boolean){
        val input=net.fetch(uri,store,expected,all)
        if(input.isEmpty())message("官方接口当前没有可获取的记录")
        else reload(input.first().uid,store.merge(input))
    }
    private fun LinearLayout.rateBadge(p:Pull){
        val hit=outcomes[p.id]?:return
        val (fg,fill)=when(hit.mark){
            WishMark.UP->"#087955" to "#DDF6EA"
            WishMark.OFF->"#B53747" to "#FFE6E8"
            WishMark.UNKNOWN->"#546679" to "#ECF0F6"
        }
        label(hit.mark.label,12,fg).apply{
            background=bg(fill,6)
            gravity=Gravity.CENTER
            minWidth=dp(34)
            setTypeface(null,Typeface.BOLD)
            setPadding(dp(6),dp(3),dp(6),dp(3))
            (layoutParams as LinearLayout.LayoutParams).marginEnd=dp(4)
            contentDescription="查看"+p.name+"的概率提升判定"
            setOnClickListener{
                val reason=if(hit.featured.isEmpty())"内置日历没有覆盖该时间，未计入 UP 或歪。"
                    else "版本 ${hit.version}  ·  ${wishPools[p.group]}\n当期 ${p.rank} 星 UP\n${hit.featured}"+
                        if(hit.mark==WishMark.UNKNOWN)"\n物品与已知名单无法对应，暂不判定。" else ""
                AlertDialog.Builder(this@WishActivity).setTitle(p.name+"  ·  "+hit.mark.label)
                    .setMessage(p.time+"  ·  卡池 "+p.pool+"\n\n"+reason)
                    .setPositiveButton("知道了",null).show()
            }
        }
    }
    private fun showStats(s:WishStats){
        val limited=pool=="301"||pool=="302"
        val box=content.line(true).apply{
            background=bg("#FFFFFF").apply{setStroke(dp(1),Color.parseColor("#DFE8F3"))}
            setPadding(dp(8),dp(6),dp(8),dp(4))
        }
        fun metrics(vararg pairs:Pair<String,Any>){
            box.line().apply{
                for((caption,value) in pairs){
                    val cell=LinearLayout(this@WishActivity).apply{orientation=LinearLayout.VERTICAL}
                    addView(cell,LinearLayout.LayoutParams(0,-2,1f))
                    cell.label(value.toString(),17,when(caption){"歪"->"#B53747";"UP"->"#087955";else->blue}).apply{
                        gravity=Gravity.CENTER;setPadding(0,dp(4),0,0);layoutParams.width=LinearLayout.LayoutParams.MATCH_PARENT
                    }
                    cell.label(caption,12,gray).apply{gravity=Gravity.CENTER;setPadding(0,dp(2),0,dp(2));layoutParams.width=LinearLayout.LayoutParams.MATCH_PARENT}
                }
            }
        }
        metrics("距上次五星" to (if(s.indexes.isEmpty())"—" else s.pity),"五星平均间隔" to s.mean,"五星占比" to s.fiveRate)
        if(limited)metrics("UP" to s.up,"歪" to s.off,"五星 UP 占比" to s.upRate)
        if(limited&&s.unknown>0)box.label("另有 ${s.unknown} 个五星待核，未计入 UP 占比",12,gray)
        if(expandedStats){
            metrics("四星数" to s.four,"最短间隔" to s.shortest,"最长间隔" to s.longest)
            if(limited){
                metrics("UP 平均间隔" to s.averageUp,"最多连续 UP" to s.streak,"小保底命中" to s.openRate)
                box.line().apply{
                    label("最长连歪记录",14,ink,1f)
                    label(if(s.up+s.off==0)"—" else "${s.longestLoss} 次",16,"#B53747")
                }
                box.label("按连续小保底未命中计算，跳过歪后必出的 UP。待核结果和明显断档会中断计数。",12,gray)
                box.label("小保底估算  ${s.openWins} / ${s.openCount}   ·   四星 UP  ${s.fourUp} / ${s.fourUp+s.fourOff}",13,ink)
                box.label("小保底只统计上一个五星为 UP、且本次可判定的记录。最早的五星及明显超出保底的间隔不计。",12,gray)
                box.label(if(pool=="302")"两把当期五星武器都算 UP。祈愿记录无法确认定轨目标。" else "角色活动 Ⅰ / Ⅱ 共享统计，无法单独识别捕获明光。",12,gray)
            }
            box.label("五星与 UP 的间隔只取两次已知结果之间的抽数。缺失历史会影响统计。",12,gray)
        }
        box.line().action(if(expandedStats)"收起统计  ▴" else "更多统计  ▾"){expandedStats=!expandedStats;render()}
    }
    private fun render(){
        content.removeAllViews()
        if(rows.isEmpty()){
            content.label("导入你的第一份祈愿记录",20,blue)
            content.label("已有小助手或 Moonward 备份？先导入 JSON，再同步近期记录。重复抽卡编号会自动合并。",15,gray)
            content.label("支持原神 UIGF v2.2 至 v4.2。多游戏文件仅读取原神祈愿，多个 UID 独立保存。",13,gray)
            return
        }
        val five=rows.count{it.rank=="5"}
        val missing=rows.count{it.item.isBlank()||it.rank.isBlank()||it.kind.isBlank()||it.name.isBlank()}
        content.line(true).apply{
            background=bg("#FFFFFF").apply{setStroke(dp(1),Color.parseColor("#DFE8F3"))};setPadding(dp(10),dp(6),dp(10),dp(6))
            label("UID  $uid   ▾",17,blue).setOnClickListener{switchUid()}
            label(rows.minOf{it.time}.take(10)+"   —   "+rows.maxOf{it.time}.take(10),12,gray)
            line().apply{
                listOf("总抽数" to rows.size,"五星" to five,"四星" to rows.count{it.rank=="4"},"待补全" to missing).forEach{(key,value)->
                    label("$value\n$key",16,blue,1f).gravity=Gravity.CENTER
                }
            }
        }
        content.line().apply{
            for((key,title) in wishPools)action(title.take(2),pool==key){pool=key;shown=40;render()}
        }
        val list=rows.filter{it.group==pool}
        val stats=WishStats(list,outcomes)
        val indexes=stats.indexes
        val pity=stats.pity
        content.label("${wishPools[pool]}  ·  ${list.size} 抽  /  ${indexes.size} 个五星",17)
        if(list.isNotEmpty())showStats(stats)
        else content.label("本卡池暂无记录",14,gray)
        content.line().apply{
            action("出金历史",!detail){detail=false;shown=40;render()}
            action("逐抽明细",detail){detail=true;shown=40;render()}
        }
        if(detail){
            content.line().apply{for(v in listOf("","5","4","3"))action(if(v=="")"全部" else "$v 星",v==rank){rank=v;shown=40;render()}}
            val filtered=list.filter{rank==""||rank==it.rank}
            val first=(shown-40).coerceAtMost(((filtered.size-1)/40)*40).coerceAtLeast(0)
            val slice=filtered.drop(first).take(40)
            slice.forEach{p->
                content.rowCard().apply{
                    itemIcon(p)
                    label(p.name.ifBlank{p.item}+"  ·  "+p.rank.ifBlank{"?"}+"★  "+(if(p.item.isBlank())"待补全" else "")+
                        "\n"+p.time,14,when(p.rank){"5"->gold;"4"->"#7154AC";else->ink},1f)
                    rateBadge(p)
                    label(p.pool,12,gray)
                }
            }
            if(filtered.isEmpty())content.label("暂无符合条件的记录",14,gray)
            else content.line().apply{
                fun change(newSize:Int){shown=newSize;render();(content.parent as ScrollView).scrollTo(0,0)}
                if(first>0)action("上一页"){change(first)}
                label("${first+1}–${first+slice.size} / ${filtered.size}",13,gray)
                if(first+40<filtered.size)action("下一页"){change(first+80)}
            }
        }else{
            val cap=if(pool=="302")80 else 90
            fun bar(title:String,n:Int,color:String,suffix:String,item:Pull?=null){
                content.rowCard().apply{
                    if(item!=null)itemIcon(item)
                    val info=LinearLayout(this@WishActivity).apply{orientation=LinearLayout.VERTICAL}
                    addView(info,LinearLayout.LayoutParams(0,-2,1f))
                    info.line().apply{
                        label(title,15,ink,1f)
                        if(item!=null)rateBadge(item)
                        label(if(item!=null&&suffix=="起点未知")"≥$n 抽" else "$n 抽",15,blue)
                    }
                    val track=info.line().apply{background=bg("#EAF0F8",4)}
                    track.weightSum=cap.toFloat()
                    track.addView(View(this@WishActivity).apply{background=bg(color,4)},LinearLayout.LayoutParams(0,dp(6),n.coerceIn(1,cap).toFloat()))
                    if(suffix.isNotBlank())info.label(suffix,12,gray)
                }
            }
            if(pity>0)bar("当前累计",pity,blue,if(indexes.isEmpty())"· 仅可见范围" else "")
            indexes.take(shown).forEachIndexed{i,index->
                val next=indexes.getOrNull(i+1)
                val n=(next?:list.size)-index
                bar(list[index].name,n,when{next==null->"#8996AD";n<=45->"#39BE9C";n<=70->"#D9AB51";else->"#E16A78"},
                    if(next==null)"起点未知" else list[index].time.take(10),list[index])
            }
            if(indexes.size>shown)content.line().action("更早的五星"){shown+=40;render()}
            if(pool=="301"||pool=="302")content.label("点按 UP、歪或待核标签，可查看当期名单。",12,gray)
        }
    }
}
