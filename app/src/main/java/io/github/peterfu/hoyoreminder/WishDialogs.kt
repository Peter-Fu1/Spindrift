package io.github.peterfu.hoyoreminder

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

internal data class WishOption(val title:String, val detail:String="")

/** All text wraps at the user's font scale. Each card is a single focus target. */
internal fun Activity.wishOptions(title:String, items:List<WishOption>, note:String="", click:(Int)->Unit) {
    if(isFinishing || isDestroyed)return
    fun dp(n:Int)=(n*resources.displayMetrics.density).roundToInt()
    val night=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    fun color(day:String,dark:String)=Color.parseColor(if(night)dark else day)
    val list=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(20),dp(6),dp(20),dp(6))
    }
    if(note.isNotBlank())list.addView(TextView(this).apply {
        text=note
        textSize=13f
        setPadding(dp(3),dp(8),dp(3),dp(2))
    })
    val scroll=ScrollView(this).apply { addView(list) }
    val dialog=AlertDialog.Builder(this).setTitle(title).setView(scroll)
        .setNegativeButton("取消",null).create()
    items.forEachIndexed { index, item ->
        val outline=GradientDrawable().apply {
            cornerRadius=dp(12).toFloat()
            setColor(color("#F6FAFF","#192B3E"))
            setStroke(dp(1),color("#93B6DA","#678BB2"))
        }
        val card=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            background=RippleDrawable(ColorStateList.valueOf(0x332879D2),outline,null)
            setPadding(dp(15),dp(13),dp(15),dp(13))
            minimumHeight=dp(50)
            isFocusable=true
            contentDescription=listOf(item.title,item.detail).filter{it.isNotBlank()}.joinToString("，")
            setOnClickListener { dialog.dismiss();click(index) }
        }
        fun label(textValue:String,primary:Boolean)=TextView(this).apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            text=textValue
            textSize=if(primary)16f else 13f
            if(primary)setTypeface(typeface,Typeface.BOLD) else setPadding(0,dp(5),0,0)
            setTextColor(if(primary)color("#153653","#EDF5FF") else color("#48617A","#BED2E6"))
            setLineSpacing(0f,1.12f)
        }
        card.addView(label(item.title,true))
        if(item.detail.isNotBlank())card.addView(label(item.detail,false))
        list.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(10) })
    }
    dialog.show()
}
