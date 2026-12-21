package cn.suiji.agenda
import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import android.net.Uri
import android.provider.*
import android.os.Build
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

const val wash=0xffe7f3ed.toInt()
const val line=0xffe3e9e6.toInt()
fun Main.ripple(c:Int,r:Int=12)=RippleDrawable(ColorStateList.valueOf(0x18005540),box(c,r),box(white,r))
fun Main.ic(key:String,color:Int=green,size:Int=20):Drawable{
    val id=resources.getIdentifier("ic_"+key,"drawable",packageName)
    return getDrawable(id)!!.mutate().apply{setTint(color);setBounds(0,0,dp(size),dp(size))}
}
fun Main.word(s:String,n:Int=15,c:Int=ink,bold:Boolean=false)=TextView(this).apply{
    text=s;textSize=n.toFloat();setTextColor(c);includeFontPadding=false
    if(bold)typeface=Typeface.create(Typeface.DEFAULT,600,false)
    setLineSpacing(dp(3).toFloat(),1f)
}
fun Main.row()=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
fun Main.cell(v:View,w:Int=-2,h:Int=-2,weight:Float=0f,gap:Int=0)=v.apply{
    layoutParams=LinearLayout.LayoutParams(if(w>0)dp(w) else w,if(h>0)dp(h) else h,weight).apply{marginStart=dp(gap)}
}
fun Main.iconButton(key:String,desc:String,click:()->Unit)=ImageButton(this).apply{
    contentDescription=desc;setImageDrawable(ic(key,ink,22));background=ripple(0,24);setOnClickListener{click()}
}
fun Main.entry(container:LinearLayout,key:String,name:String,hint:String,click:()->Unit):TextView{
    val r=container.add(row(),0)
    r.minimumHeight=dp(68);r.setPadding(dp(12),dp(12),dp(12),dp(12));r.background=ripple(0,16)
    val mark=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER;setImageDrawable(ic(key));background=box(wash,12)}
    r.addView(cell(mark,40,40))
    val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    r.addView(cell(col,0,-2,1f,12))
    col.add(word(name,16,ink,true),0)
    val detail=col.add(word(hint,13,muted),4)
    r.addView(cell(ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER;setImageDrawable(ic("next",muted))},24,32))
    r.setOnClickListener{click()}
    return detail
}
fun Main.tile()=LinearLayout(this).apply{
    orientation=LinearLayout.VERTICAL;background=box(white,20).apply{setStroke(1,line)}
    setPadding(dp(4),dp(4),dp(4),dp(4))
}
fun Main.preferences(){
    val block=tile()
    val d=Sheet(this).setTitle("设置").setView(block).create()
    entry(block,"calendar","开通指引与自动写入",if(direct())"已开启 · "+pref("targetName") else "选择默认日历与处理方式"){d.dismiss();guide()}
    entry(block,"tune","日程模型",pref("model").ifBlank{"选择服务商并填写密钥"}){d.dismiss();settings()}
    entry(block,"audio","图片与录音","跟随主密钥或分别调整"){d.dismiss();mediaSettings()}
    entry(block,"send","飞书纪要","授权、自动同步与待确认事项"){d.dismiss();syncMenu()}
    block.add(word("随记日程  1.4    ·    MyBrain 日历模块    ·    GPLv3",12,muted).apply{gravity=Gravity.CENTER;setPadding(0,dp(12),0,dp(16))})
    d.show()
}
fun Main.calendarAt(millis:Long=System.currentTimeMillis()){
    runCatching{startActivity(Intent(Intent.ACTION_VIEW,CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(millis.toString()).build()))}.onFailure{toast("请从桌面打开日历")}
}
fun Main.home(shared:String){
    val top=root.add(row(),0)
    top.addView(cell(word("随记日程",21,ink,true),0,-2,1f))
    top.addView(cell(iconButton("calendar","系统日历"){calendarAt()},48,48))
    top.addView(cell(iconButton("tune","设置"){preferences()},48,48))
    val landscape=root.add(FrameLayout(this),12)
    landscape.layoutParams.height=dp(128)
    landscape.background=box(0xffe5f0e9.toInt(),20);landscape.clipToOutline=true
    landscape.addView(ImageView(this).apply{
        scaleType=ImageView.ScaleType.FIT_XY
        setImageResource(resources.getIdentifier("lake","drawable",packageName))
    },-1,-1)
    val date=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(16),0,0)}
    landscape.addView(date)
    today=date.add(word("",26,ink,true),0)
    weekday=date.add(word("",14,green,true),4)
    landscape.contentDescription="查看今日日历";landscape.setOnClickListener{calendarAt()}
    val card=root.add(panel(),16)
    card.background=box(white,22).apply{setStroke(1,line)}
    card.setPadding(dp(16),dp(12),dp(16),dp(16))
    val title=card.add(row(),0)
    title.addView(cell(word("记一件事",19,ink,true),0,-2,1f))
    account=title.btn(accountName()){settings()}.apply{
        background=ripple(0);textSize=13f;setTextColor(green)
        minWidth=0;minimumWidth=0;setPadding(dp(4),0,0,0)
        maxWidth=dp(if(resources.configuration.screenWidthDp<370)104 else 136);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END
        setCompoundDrawables(null,null,ic("down",green,16),null)
    }
    cell(account,-2,48)
    input=card.field("粘贴群通知，或写下安排…\n比如明天下午三点在 201 开会",shared,4).apply{
        background=null;setPadding(0,dp(4),0,dp(12))
        setLineSpacing(dp(5).toFloat(),1f);textSize=17f;minLines=4
        setHintTextColor(0xff65746e.toInt())
    }
    card.add(View(this).apply{setBackgroundColor(line)},0).layoutParams.height=1
    val actions=card.add(row(),4)
    fun tool(key:String,s:String,click:()->Unit){
        val b=actions.btn(s,false,click).apply{
            background=ripple(0);setTextColor(ink);textSize=14f
            setPadding(dp(8),0,dp(4),0);setCompoundDrawables(ic(key,green),null,null,null);compoundDrawablePadding=dp(4)
        }
        cell(b,0,48,1f)
    }
    tool("image","图片"){pick(false)}
    tool("audio","录音"){audioLibrary()}
    tool("edit","手动"){showRows(org.json.JSONArray().put(org.json.JSONObject()))}
    go=card.btn("识别日程",true){recognize()}
    mode=card.add(word("",13,muted).apply{gravity=Gravity.CENTER;minimumHeight=dp(44);setOnClickListener{guide()}},4)
    status=root.add(word("",14,green),12)
    status.visibility=View.GONE
    status.addTextChangedListener(change{status.visibility=if(it.isEmpty())View.GONE else View.VISIBLE})
    review=root.add(LinearLayout(this).apply{orientation=LinearLayout.VERTICAL},0)
    val sync=root.add(tile(),16)
    syncText=entry(sync,"send","飞书纪要","连接飞书，自动整理待办"){syncMenu()}
    val heading=root.add(row(),16)
    heading.addView(cell(word("今天的安排",18,ink,true),0,-2,1f))
    val link=heading.btn("查看日历"){calendarAt()}.apply{background=ripple(0);textSize=14f;setPadding(dp(8),0,0,0);setCompoundDrawables(null,null,ic("next",green,16),null)}
    cell(link,-2,48)
    agenda=root.add(tile(),4)
}
fun change(fn:(String)->Unit)=object:android.text.TextWatcher{
    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){fn(s.toString())}
    override fun afterTextChanged(s:android.text.Editable?){}
}
fun Main.syncHint(){
    val store=fs()
    val n=runCatching{store.inbox().length()}.getOrDefault(0)
    syncText.text=when{
        n>0->"$n 条待确认"
        store.getBoolean("enabled",false)->store.s("state").ifEmpty{"正在连接"}
        store.contains("flow")->"继续完成授权"
        store.contains("access")->"已授权，点击设置同步"
        else->"连接飞书，自动整理会议待办"
    }
}
fun Main.refreshHome(){
    val day=LocalDate.now()
    today.text=day.format(DateTimeFormatter.ofPattern("M月d日"))
    weekday.text=day.format(DateTimeFormatter.ofPattern("EEEE  ·  yyyy",java.util.Locale.CHINA))
    syncHint()
    agenda.removeAllViews()
    if(checkSelfPermission(android.Manifest.permission.READ_CALENDAR)!=0){
        entry(agenda,"calendar","查看今日安排","允许读取本机日历后显示"){requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR),31)}
        return
    }
    thread{
        val items=runCatching{
            val zone=ZoneId.systemDefault()
            val lo=day.atStartOfDay(zone).toInstant().toEpochMilli()
            val hi=day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val uri=CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(uri,lo);ContentUris.appendId(uri,hi)
            val out=mutableListOf<Triple<Long,String,String>>()
            contentResolver.query(uri.build(),arrayOf("begin","title","allDay"),"visible=1 AND begin<? AND end>?",arrayOf(hi.toString(),lo.toString()),"begin ASC")?.use{c->
                while(c.moveToNext()&&out.size<5){
                    val start=c.getLong(0)
                    val time=if(c.getInt(2)==1)"全天" else if(start<lo)"进行中" else Instant.ofEpochMilli(start).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
                    out.add(Triple(start,time,c.getString(1)?:"未命名日程"))
                }
            }?:error("calendar")
            out
        }.getOrNull()
        runOnUiThread{
            if(isDestroyed)return@runOnUiThread
            agenda.removeAllViews()
            if(items.isNullOrEmpty())entry(agenda,"calendar",if(items==null)"打开系统日历" else "今天还没有安排","点击查看完整日历"){calendarAt()}
            else for((ms,time,title) in items){
                val r=agenda.add(row(),0)
                r.setPadding(dp(16),dp(12),dp(12),dp(12));r.minimumHeight=dp(56);r.background=ripple(0)
                r.addView(cell(word(time,14,green,true),64))
                r.addView(cell(View(this).apply{background=box(green,2)},3,20))
                r.addView(cell(word(title,15,ink),0,-2,1f,12))
                r.setOnClickListener{calendarAt(ms)}
            }
        }
    }
}
