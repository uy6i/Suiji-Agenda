package cn.suiji.agenda
import android.content.*
import android.view.*
import android.widget.*
import android.os.*
import org.json.*
import kotlin.concurrent.thread

fun directEvent(item:JSONObject,id:Long,now:Long):CalendarEvent?=runCatching{
    val title=item.str("title").trim()
    val start=instant(item.str("start").trim())
    val end=item.str("end").trim().takeIf{it.isNotBlank()}?.let{instant(it)}?:start+1800000L
    val minutes=item.optInt("minutes",15)
    require(title.length in 1..120 && start>now && end>start && minutes in -1..525600)
    require(!item.optBoolean("uncertain",false)&&!Regex("取消|已完成|待定|暂定").containsMatchIn(title))
    CalendarEvent(title,item.str("note").take(1500),start,end,item.str("location").take(180),id,minutes)
}.getOrNull()

fun Main.guide(){
    val p=panel()
    val d=Sheet(this).setTitle(if(prefs.getBoolean("guided",false))"自动记日程" else "欢迎使用随记日程")
        .setView(p).setNegativeButton("稍后设置"){_,_->prefs.edit().putBoolean("guided",true).apply()}
        .setPositiveButton("开启自动写入",null).create()
    p.label("设置一次，以后直接记到日历",19,ink)
    entry(p,"tune","1   连接日程模型",pref("model").ifBlank{"填一次密钥，图片和录音默认跟随"}){
        d.dismiss();profileEditor(""){guide()}
    }
    entry(p,"calendar","2   选择写入日历",pref("targetName").ifBlank{"授权并选择个人日历"}){
        d.dismiss();chooseTarget()
    }
    entry(p,"send","3   飞书同步（可选）",if(fs().getBoolean("enabled",false))"已开启，查看状态" else "在飞书完成授权后单独开启"){
        d.dismiss();syncMenu()
    }
    if(pref("key").isNotEmpty()){
        val photo=prefs.profile("picture")
        val voice=prefs.profile("audio")
        val audioLabel=if(voice.model=="local")"本机中文转写" else endpoint(voice.url).host
        p.label("文字与转写结果 → ${endpoint(pref("url")).host}\n图片 → ${endpoint(photo.url).host}\n录音 → $audioLabel",13)
    }
    p.label("文字停输 4 秒或选好文件后自动处理，含其他应用分享的内容。上方服务可能收费。",14)
    p.label("请只处理有权发送的内容。未来时间明确的日程直接写入，缺时间的留在预览。飞书按同步设置单独运行。",13)
    val info=p.label("",14,green)
    if(direct())p.btn("关闭文字、图片和录音自动写入"){
        cancelDirect();prefs.edit().putBoolean("direct",false).apply();d.dismiss();updateMode()
    }
    d.show()
    d.getButton(-1).setOnClickListener{
        if(pref("key").isBlank()){d.dismiss();profileEditor(""){guide()};return@setOnClickListener}
        if(pref("targetName").isEmpty()||permissions.any{checkSelfPermission(it)!=0}){d.dismiss();chooseTarget();return@setOnClickListener}
        if(!validTarget()){info.text="这个日历不可写，请重新选择";return@setOnClickListener}
        prefs.edit().putBoolean("direct",true).putBoolean("guided",true).apply()
        d.dismiss();updateMode()
        pending?.let{confirmMedia(it.first,it.second)}?:scheduleText()
    }
}
fun Main.chooseTarget(){
    if(permissions.any{checkSelfPermission(it)!=0}){requestPermissions(permissions,45);return}
    val list=runCatching{repo.getCalendars()}.getOrNull()
    if(list.isNullOrEmpty()){toast("请先在系统日历启用个人日历");guide();return}
    Sheet(this).setTitle("自动写入哪个日历？").setItems(list.map{it.second}.toTypedArray()){_,n->
        prefs.edit().putLong("target",list[n].first).putString("targetName",list[n].second).apply();guide()
    }.setNegativeButton("返回"){_,_->guide()}.show()
}
fun Main.direct()=prefs.getBoolean("direct",false)
fun Main.validTarget()=runCatching{repo.getCalendars().any{it.first==prefs.getLong("target",-1)&&it.second==pref("targetName")}}.getOrDefault(false)
fun Main.updateMode(){
    go.text=if(direct())"立即记入日历" else "识别日程"
    mode.text=if(direct())"自动写入已开启  ·  点此调整" else "设置自动写入  ·  仅识别时提交文字"
}
fun Main.cancelDirect(){
    generation++
    timer.removeCallbacksAndMessages(null)
    go.isEnabled=true;account.isEnabled=true
    status.setOnClickListener(null)
    updateMode()
}
fun Main.scheduleText(){
    if(!direct()||silent)return
    cancelDirect()
    val s=input.text.toString().trim()
    if(s.isEmpty()){status.text="";return}
    val seq=generation
    status.text="停输 4 秒自动识别并写入 · 点此取消"
    status.minimumHeight=dp(48);status.gravity=Gravity.CENTER_VERTICAL
    status.setOnClickListener{cancelDirect();status.text="已取消自动识别"}
    timer.postDelayed({
        if(seq!=generation||!direct())return@postDelayed
        if(!hasWindowFocus()){status.text="已暂停，可点立即记入日历";return@postDelayed}
        runInput(s)
    },4000)
}
fun Main.runInput(text:String,media:(()->String)?=null){
    cancelDirect()
    val auto=direct()
    val seq=generation
    if(pref("key").isBlank()){settings();return}
    if(text.isEmpty()&&media==null){toast("请输入文字或选择文件");return}
    val cfg=prefs.profile("")
    val previous=input.text.toString()
    val target=prefs.getLong("target",-1)
    account.isEnabled=false;go.isEnabled=false
    go.text=if(media==null)"正在识别…" else "正在转写…"
    status.text="正在处理 · 点此取消"
    status.setOnClickListener{cancelDirect();status.text="已取消后续处理"}
    thread{
        val unconfirmed=JSONArray()
        var added=0;var duplicates=0
        val result=runCatching{
            val s=media?.invoke()?:text
            if(seq!=generation)return@thread
            if(media!=null)runOnUiThread{
                if(seq==generation&&!isDestroyed){
                    silent=true;if(previous.isBlank())input.setText(s) else if(!auto)input.append("\n"+s);silent=false;go.text="正在识别…"
                }
            }
            val arr=extract(cfg.url,cfg.model,Vault.read(cfg.sealed),s)
            val allow=auto&&validTarget()
            for(i in 0 until arr.length()){
                if(seq!=generation||isDestroyed)return@thread
                val item=arr.getJSONObject(i)
                val e=if(allow&&direct()&&target==prefs.getLong("target",-1))directEvent(item,target,System.currentTimeMillis()) else null
                val saved=e?.let{runCatching{repo.addEvent(it)}.getOrNull()}
                when(saved){true->added++;false->duplicates++;null->unconfirmed.put(item)}
            }
            arr.length()
        }
        runOnUiThread{
            if(isDestroyed||seq!=generation)return@runOnUiThread
            cancelDirect()
            result.onSuccess{n->
                val note=when{
                    n==0->"没有识别到日程"
                    auto&&!validTarget()->"日历不可写，点此重新选择"
                    auto->"写入 $added 条 · 重复 $duplicates 条 · 待确认 ${unconfirmed.length()} 条"
                    else->"请核对时间后写入"
                }
                if(unconfirmed.length()>0)showRows(unconfirmed)
                status.text=note
                if(auto&&!validTarget())status.setOnClickListener{guide()}
                if(added+duplicates>0){
                    silent=true;if(media==null||previous.isBlank())input.setText("");silent=false;refreshHome()
                    toast(note)
                }
            }.onFailure{
                status.text=when(it){
                    is IllegalStateException->if(it.message?.startsWith("HTTP")==true)"${it.message}。请检查模型是否支持此输入" else "转写或识别未完成，请检查文件和模型"
                    else->it.friendly()
                }
                toast(status.text.toString())
            }
        }
    }
}
