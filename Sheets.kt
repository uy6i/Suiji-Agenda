package cn.suiji.agenda
import android.app.*
import android.content.*
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.widget.*

typealias Tap=(DialogInterface,Int)->Unit
class Tray(a:Main):Dialog(a,android.R.style.Theme_Material_Light_Dialog_NoActionBar){
    val buttons=mutableMapOf<Int,Button>()
    fun getButton(n:Int)=buttons.getValue(n)
}
class Sheet(val a:Main){
    private var title=""
    private var msg=""
    private var child:View?=null
    private var can=true
    private val actions=linkedMapOf<Int,Pair<String,Tap?>>()
    private val tray=Tray(a)
    fun setTitle(s:String)=apply{title=s}
    fun setMessage(s:String)=apply{msg=s}
    fun setView(v:View)=apply{child=v}
    fun setCancelable(v:Boolean)=apply{can=v}
    fun setOnCancelListener(fn:(DialogInterface)->Unit)=apply{tray.setOnCancelListener{fn(it)}}
    fun setPositiveButton(s:String,fn:Tap?)=apply{actions[-1]=s to fn}
    fun setNegativeButton(s:String,fn:Tap?)=apply{actions[-2]=s to fn}
    fun setNeutralButton(s:String,fn:Tap?)=apply{actions[-3]=s to fn}
    fun setItems(items:Array<String>,fn:Tap)=apply{
        with(a){
            val group=panel()
            items.forEachIndexed{i,s->
                val choice=group.add(word(s,16),0)
                choice.setPadding(dp(8),dp(16),dp(8),dp(16))
                choice.minimumHeight=dp(56);choice.gravity=Gravity.CENTER_VERTICAL
                choice.background=ripple(0)
                choice.setCompoundDrawables(null,null,ic("next",muted,18),null)
                choice.compoundDrawablePadding=dp(8)
                choice.setOnClickListener{tray.dismiss();fn(tray,i)}
                if(i<items.lastIndex)group.add(View(a).apply{setBackgroundColor(line)},0).layoutParams.height=1
            }
            child=group
        }
    }
    fun create():Tray=with(a){
        val group=LinearLayout(a).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(4),dp(8),dp(4),dp(12))
            background=box(white,28).apply{cornerRadii=floatArrayOf(28f,28f,28f,28f,0f,0f,0f,0f).map{it*resources.displayMetrics.density}.toFloatArray()}
        }
        if(can){
            val bar=group.add(row(),0);bar.setPadding(dp(16),0,dp(8),0)
            val text=if(this@Sheet.title.isNotEmpty())this@Sheet.title else if(child!=null)"选择一项" else "请确认"
            bar.addView(cell(word(text,20,ink,true),0,-2,1f))
            bar.addView(cell(iconButton("close","关闭"){tray.cancel()},48,48))
        }
        val content=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
        if(msg.isNotEmpty()){
            val r=content.add(row(),0);r.setPadding(dp(16),dp(12),dp(16),dp(16))
            if(!can)r.addView(cell(ProgressBar(a),28,28))
            r.addView(cell(word(msg,16,if(can)muted else ink),0,-2,1f,if(can)0 else 12))
        }
        child?.let{v->
            val inner=if(v is ScrollView)v.getChildAt(0).also{v.removeAllViews()} else v
            content.add(inner,0)
        }
        val sc=ScrollView(a).apply{addView(content);isFillViewport=false}
        group.addView(sc,LinearLayout.LayoutParams(-1,-2,1f))
        fun button(target:LinearLayout,n:Int){
            val (name,fn)=actions.getValue(n)
            val b=target.btn(name,n==-1){tray.dismiss();fn?.invoke(tray,n)}
            if(n==-3){
                b.background=ripple(0)
                if(name.contains("清除")||name.contains("忽略"))b.setTextColor(0xffaa4035.toInt())
                b.textSize=14f
            }
            if(n==-2&&actions.containsKey(-1))cell(b,0,-2,1f)
            if(n==-1&&actions.containsKey(-2))cell(b,0,-2,1.65f,12)
            tray.buttons[n]=b
        }
        if(actions.containsKey(-3))button(content,-3)
        if(actions.containsKey(-1)||actions.containsKey(-2)){
            val footer=group.add(row(),8)
            footer.setPadding(dp(16),0,dp(16),dp(4))
            if(actions.containsKey(-2))button(footer,-2)
            if(actions.containsKey(-1))button(footer,-1)
        }
        tray.setContentView(group)
        tray.setCanceledOnTouchOutside(can);tray.setCancelable(can)
        val win=tray.window!!
        win.setBackgroundDrawable(ColorDrawable(0))
        win.setGravity(Gravity.BOTTOM);win.setDimAmount(.32f)
        @Suppress("DEPRECATION")
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val screen=resources.displayMetrics
        win.setLayout(minOf(screen.widthPixels,dp(560)),-2)
        tray.setOnShowListener{
            val maxH=(screen.heightPixels*.88f).toInt()
            if(group.height>maxH)win.setLayout(minOf(screen.widthPixels,dp(560)),maxH)
            group.translationY=dp(20).toFloat()
            group.animate().translationY(0f).setDuration(180).start()
        }
        tray
    }
    fun show()=create().also{it.show()}
}
