package cn.suiji.agenda
import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

val audioPermission get()=if(Build.VERSION.SDK_INT>=33)"android.permission.READ_MEDIA_AUDIO" else "android.permission.READ_EXTERNAL_STORAGE"
data class Recording(val uri:Uri,val title:String,val duration:Long,val modified:Long)
fun Main.audioLibrary(){
    val p=panel()
    val dialog=Sheet(this).setTitle("选择录音").setView(p).setNegativeButton("从文件选择"){_,_->pick(true)}.create()
    if(checkSelfPermission(audioPermission)!=0){
        p.label("想直接从这里选录音？",18,ink)
        p.label("允许后可在手机上按名称搜索音频。只有你确认的文件会上传。",14)
        p.btn("显示本机录音",true){dialog.dismiss();requestPermissions(arrayOf(audioPermission),32)}
    }else{
        val q=p.field("搜索录音名称")
        val result=p.label("正在读取本机音频…",13)
        val list=p.add(LinearLayout(this).apply{orientation=LinearLayout.VERTICAL})
        thread{
            val songs=runCatching{
                val out=mutableListOf<Recording>()
                val base=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                contentResolver.query(base,arrayOf("_id","_display_name","duration","date_modified"),null,null,"date_modified DESC")?.use{c->
                    while(c.moveToNext()){
                        out.add(Recording(ContentUris.withAppendedId(base,c.getLong(0)),c.getString(1)?:"音频",c.getLong(2),c.getLong(3)))
                    }
                }
                out
            }.getOrDefault(emptyList())
            runOnUiThread{
                if(isDestroyed||!dialog.isShowing)return@runOnUiThread
                fun render(term:String){
                    val match=songs.filter{it.title.contains(term.trim(),true)}
                    list.removeAllViews()
                    result.text=when{
                        match.isEmpty()->"没有找到录音，可以从文件中选择"
                        match.size>20->"显示最近 20 条，可搜索更多"
                        else->"共 ${match.size} 条 · 按时间排序"
                    }
                    for(song in match.take(20)){
                        val sec=song.duration/1000
                        val date=Instant.ofEpochSecond(song.modified).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("M月d日 HH:mm"))
                        val time=if(sec>0)"%d:%02d".format(sec/60,sec%60) else "时长未知"
                        val hint=entry(list,"audio",song.title,"$date   ·   $time"+if(sec>300)"   超过 5 分钟" else ""){
                            if(song.duration>300000)toast("请先裁剪到 5 分钟以内")
                            else{dialog.dismiss();confirmMedia(song.uri,true)}
                        }
                        ((hint.parent as LinearLayout).getChildAt(0) as TextView).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
                    }
                }
                q.addTextChangedListener(change{render(it)});render(q.text.toString())
            }
        }
    }

    dialog.show()
}
fun Main.dateField(p:LinearLayout,label:String,value:String,seed:EditText?=null):EditText{
    p.label(label,13,muted)
    val v=p.field(if(seed==null)"选择日期和时间" else "默认持续 30 分钟",value)
    v.isFocusable=false;v.isClickable=true;v.isCursorVisible=false
    v.setCompoundDrawables(ic("calendar"),null,ic("next",muted,16),null);v.compoundDrawablePadding=dp(8)
    v.setOnClickListener{
        val at=runCatching{LocalDateTime.parse(v.text.toString(),fmt)}.getOrNull()
            ?:runCatching{LocalDateTime.parse(seed?.text.toString(),fmt).plusMinutes(30)}.getOrNull()
            ?:LocalDateTime.now().plusHours(1).withMinute(0)
        val group=panel()
        var day=at.toLocalDate()
        val dayText=group.label("",18,ink)
        val days=group.add(row())
        fun refresh(){dayText.text=day.format(DateTimeFormatter.ofPattern("yyyy年M月d日  EEEE",java.util.Locale.CHINA))}
        refresh()
        for((i,s) in listOf("今天","明天","选日期").withIndex()){
            val btn=days.btn(s){
                if(i<2){day=LocalDate.now().plusDays(i.toLong());refresh()}
                else DatePickerDialog(this,{_,y,m,d->day=LocalDate.of(y,m+1,d);refresh()},day.year,day.monthValue-1,day.dayOfMonth).show()
            }
            btn.textSize=14f;cell(btn,0,48,1f,if(i==0)0 else 8)
        }
        val wheel=group.add(row(),12)
        fun num(max:Int,n:Int):NumberPicker{
            val picker=NumberPicker(this).apply{maxValue=max;minValue=0;setFormatter{it.toString().padStart(2,'0')};this.value=n;descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS}
            wheel.addView(cell(picker,0,156,1f));return picker
        }
        val h=num(23,at.hour)
        wheel.addView(word("时"))
        val m=num(59,at.minute)
        wheel.addView(word("分"))
        val sheet=Sheet(this).setTitle(label).setView(group).setPositiveButton("确定"){_,_->v.setText(day.atTime(h.value,m.value).format(fmt))}.setNegativeButton("取消",null)
        if(seed!=null)sheet.setNeutralButton("恢复默认时长"){_,_->v.setText("")}
        sheet.show()
    }
    return v
}
fun Main.reminder(p:LinearLayout,value:Int):EditText{
    val v=EditText(this).apply{setText(value.toString())}
    fun desc(n:Int)=when(n){-1->"不提醒";0->"准时提醒";60->"提前 1 小时";1440->"提前 1 天";else->"提前 $n 分钟"}
    val b=p.btn(desc(value)){}
    b.setCompoundDrawables(ic("bell"),null,ic("down"),null)
    val options=listOf(-1,0,5,10,15,30,60,1440)
    fun update(n:Int){v.setText(n.toString());b.text=desc(n)}
    b.setOnClickListener{
        Sheet(this).setTitle("提醒时间").setItems((options.map{desc(it)}+"自定义分钟数").toTypedArray()){_,i->
            if(i<options.size)update(options[i])
            else{
                val page=panel()
                val field=page.field("提前多少分钟").apply{inputType=2}
                Sheet(this).setTitle("自定义提醒").setView(page).setPositiveButton("确定"){_,_->
                    val n=field.text.toString().toIntOrNull()
                    if(n!=null&&n in 0..525600)update(n) else toast("请输入 0 到 525600 的分钟数")
                }.setNegativeButton("取消",null).show()
            }
        }.show()
    }
    return v
}
