package cn.suiji.agenda
import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.*
import kotlin.concurrent.thread
import org.json.*

fun <T> Main.loadFs(work:()->T,done:(T)->Unit){
    val dialog=Sheet(this).setMessage("正在处理…").setCancelable(false).show()
    thread{
        val result=runCatching(work)
        runOnUiThread{
            if(!isDestroyed&&!isFinishing){
                dialog.dismiss()
                result.onSuccess(done).onFailure{toast(it.friendly());syncMenu()}
            }
        }
    }
}
fun Main.syncMenu(){
    val p=fs();val f=Feishu(this)
    val connected=p.contains("access")
    val enabled=p.getBoolean("enabled",false)
    val panel=panel()
    val d=Sheet(this).setTitle("飞书纪要").setView(ScrollView(this).apply{addView(panel)})
        .setNegativeButton("关闭",null).create()
    with(panel){
        val count=runCatching{p.inbox().length()}.getOrDefault(0)
        val state=label(if(enabled)p.s("state").ifBlank{"正在连接"} else if(connected)"已授权 · 同步已暂停" else "登录后，手机可直接接收纪要。",16,green)
        if(enabled){
            val listener=SharedPreferences.OnSharedPreferenceChangeListener{sp,k->
                if(k=="state")state.text=sp.s("state")
                if(k=="enabled"&&!sp.getBoolean("enabled",false)&&d.isShowing)d.dismiss()
            }
            p.registerOnSharedPreferenceChangeListener(listener)
            d.setOnDismissListener{p.unregisterOnSharedPreferenceChangeListener(listener)}
        }
        if(p.s("last").isNotEmpty())label(p.s("last"),14)
        if(count>0)btn("待确认  ·  $count 条",true){d.dismiss();reviewNote()}
        if(enabled){
            label("本人：${p.s("name")}\n写入：${p.s("calendar")}\n模型：${p.s("approvedModel")}\n保持通知运行。离线期间可能漏收。",14)
            btn("暂停同步"){
                p.edit().putBoolean("enabled",false).commit()
                stopService(Intent(this@syncMenu,NoteService::class.java));d.dismiss();syncMenu()
            }
            btn("刷新连接状态"){d.dismiss();syncMenu()}
        }else{
            if(p.contains("flow")){
                label("请在飞书确认后返回。授权码：${p.s("hint")}",14)
                btn("已确认，完成此步",true){
                    d.dismiss();loadFs({f.finish()}){registered->
                        toast(if(registered)"应用已创建，请继续授权读取" else "飞书已授权")
                        syncMenu()
                    }
                }
                btn("取消本次申请"){p.edit().remove("flow").remove("hint").apply();d.dismiss();syncMenu()}
            }else if(f.app.isEmpty()){
                label("连接你的飞书",19,ink)
                label("建议为手机单独创建应用，避免电脑分走消息。凭证在本机加密保存。",14)
                btn("前往飞书创建个人应用",true){d.dismiss();startFlow(true)}
                btn("使用已有自建应用"){d.dismiss();manualApp()}
            }else{
                label("应用  ${f.app}",13)
                if(connected){
                    btn("设置并启动同步",true){d.dismiss();configureSync()}
                }
                label("申请纪要、文档和搜索只读权限，以及离线续期。授权确认后请返回此处。",14)
                val allow=add(CheckBox(this@syncMenu).apply{
                    text="同时申请飞书录音转写权限";isChecked=p.getBoolean("requestRecording",true);setTextColor(ink)
                })
                label("录音豆转写需要额外权限。仅使用普通会议纪要时可以取消。",13)
                btn(if(connected)"重新授权" else "授权读取飞书纪要",!connected){p.edit().putBoolean("requestRecording",allow.isChecked).apply();d.dismiss();startFlow(false)}
            }
            if(f.app.isNotEmpty())btn("清除本机飞书配置"){
                Sheet(this@syncMenu).setMessage("清除本机的飞书凭证、待确认和去重记录？已写入日历的安排会保留。飞书端授权可在飞书中撤销。")
                    .setPositiveButton("清除"){_,_->synchronized(authLock){p.edit().clear().commit()};d.dismiss();syncMenu()}.setNegativeButton("取消",null).show()
            }
        }
        if(connected)btn("手动补收一篇纪要"){
            d.dismiss();loadFs({f.recent()}){list->
                if(list.isEmpty()){toast("没找到标题含智能纪要的可读文档");return@loadFs}
                Sheet(this@syncMenu).setTitle("选择纪要 · 只放入待确认")
                    .setItems(list.map{it.first}.toTypedArray()){_,i->manualNote(list[i].second)}.show()
            }
        }
        btn("本机演示 · 不联网"){
            val name=p.s("name").ifBlank{"本人姓名"}
            val t=java.time.LocalDate.now().plusDays(1).atTime(15,0).format(fmt)
            val q="$name 负责 $t 提交项目报告"
            val e=obj("title" to "提交项目报告","owner" to "本人","start" to t,"quote" to q)
            val result=eligible(e,q,name,java.time.LocalDateTime.now())
            Sheet(this@syncMenu).setTitle("模拟纪要").setMessage("$q\n→ ${if(result)"符合自动写入条件" else "待确认"}\n\n下周提交资料\n→ 待确认\n\n仅演示本机筛选，不写日历。").setPositiveButton("知道了",null).show()
        }
        label("收不到消息？请检查飞书的纪要生成事件是否已开启。",13)
    }
    d.show()
}
fun Main.startFlow(register:Boolean){
    loadFs({Feishu(this).begin(register)}){url->
        syncMenu()
        runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{toast("无法打开授权页面，请检查浏览器")}
    }
}
fun Main.manualApp(){
    val panel=panel()
    val id=panel.field("App ID · cli_ 开头")
    val key=panel.field("App Secret")
    key.inputType=129;key.importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
    panel.label("仅限你独立管理的个人应用。请勿填入组织共享应用密钥。需支持设备授权。",14)
    Sheet(this).setTitle("自建应用").setView(panel).setPositiveButton("保存"){_,_->
        runCatching{Feishu(this).setApp(id.text.toString().trim(),key.text.toString().trim())}.onFailure{toast(it.friendly())}
        syncMenu()
    }.setNegativeButton("取消",null).show()
}
fun Main.configureSync(){
    if(pref("key").isEmpty()){toast("请先配置日程模型");settings();return}
    val required=permissions.toList()+if(Build.VERSION.SDK_INT>=33)listOf("android.permission.POST_NOTIFICATIONS") else emptyList()
    if(required.any{checkSelfPermission(it)!=0}){requestPermissions(required.toTypedArray(),27);return}
    val list=runCatching{repo.getCalendars()}.getOrNull()
    if(list.isNullOrEmpty()){toast("需要一个可写入的手机日历");return}
    val p=fs()
    val panel=panel()
    panel.label("纪要中的本人姓名")
    val name=panel.field("请输入全名",p.s("name"))
    panel.label("目标日历 · 请确认仅本人可见")
    val calendar=panel.add(Spinner(this))
    calendar.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,list.map{it.second})
    calendar.setSelection(list.indexOfFirst{it.first==p.getLong("cal",prefs.getLong("target",-1))}.coerceAtLeast(0))
    calendar.minimumHeight=dp(48)
    val auto=panel.add(CheckBox(this).apply{text="自动写入明确指派给我的日程";isChecked=p.getBoolean("auto",true);setTextColor(ink)})
    val recordings=panel.add(CheckBox(this).apply{
        text="自动处理飞书录音豆转写";isChecked=p.getBoolean("recording",true)&&p.getBoolean("recordAllowed",false)
        visibility=if(p.getBoolean("recordAllowed",false))View.VISIBLE else View.GONE;setTextColor(ink)
    })
    panel.label("开启后，新纪要正文、已启用的录音转写和本人姓名将发送到 ${endpoint(pref("url")).host} 的 ${pref("model")} 处理，可能收费。请确认可以发送。",14)
    panel.label("自动写入需原文同一行有本人姓名、具体日期和时间。每条默认 30 分钟，提前 15 分钟提醒。其他候选留待确认。",14)
    Sheet(this).setTitle("同步设置").setView(ScrollView(this).apply{addView(panel)})
        .setPositiveButton("同意并启动"){_,_->
            val who=name.text.toString().trim()
            if(who.length !in 2..40){toast("请填写本人全名");return@setPositiveButton}
            val item=list[calendar.selectedItemPosition]
            p.edit().putString("name",who).putLong("cal",item.first).putString("calendar",item.second)
                .putString("approvedUrl",pref("url")).putString("approvedModel",pref("model"))
                .putBoolean("recording",recordings.isChecked).putBoolean("auto",auto.isChecked).putBoolean("enabled",true).putString("state","正在连接").commit()
            runCatching{startForegroundService(Intent(this,NoteService::class.java))}.onFailure{
                p.edit().putBoolean("enabled",false).apply();toast("未能启动服务，请检查后台运行权限")
            }
            syncMenu()
        }.setNegativeButton("取消",null).show()
}
fun Main.manualNote(id:String){
    val p=fs()
    if(pref("key").isBlank()){toast("请先配置日程模型");settings();return}
    if(p.s("name").isBlank()){
        val page=panel()
        val field=page.field("请输入你在纪要中的姓名")
        Sheet(this).setTitle("识别本人的待办").setView(page).setPositiveButton("继续"){_,_->
            val name=field.text.toString().trim()
            if(name.length !in 2..40){toast("请填写本人全名");return@setPositiveButton}
            p.edit().putString("name",name).apply()
            manualNote(id)
        }.setNegativeButton("取消",null).show()
        return
    }
    val url=pref("url");val model=pref("model")
    if(p.getBoolean("enabled",false)&&(url!=p.s("approvedUrl")||model!=p.s("approvedModel"))){toast("请先暂停并重新确认同步设置");return}
    Sheet(this).setMessage("将所选纪要正文及本人姓名发送到 ${endpoint(url).host} 的 $model？可能收费。本次仅放入待确认。")
        .setPositiveButton("确认处理"){_,_->
            p.edit().putString("name",p.s("name")).putString("approvedUrl",url).putString("approvedModel",model).apply()
            loadFs({processNote(this,id,true){!isDestroyed}}){msg->toast(msg);syncMenu()}
        }.setNegativeButton("取消",null).show()
}
fun Main.reviewNote(){
    val p=fs();val items=p.inbox()
    val titles=(0 until items.length()).map{items.getJSONObject(it).str("title")}.toTypedArray()
    Sheet(this).setTitle("待确认 · 点选后可编辑").setItems(titles){_,i->
        val item=items.getJSONObject(i)
        Sheet(this).setTitle(item.str("title")).setMessage(item.str("note"))
            .setPositiveButton("编辑并预览"){_,_->showRows(JSONArray().put(item))}
            .setNegativeButton("返回"){_,_->reviewNote()}
            .setNeutralButton("忽略此条"){_,_->p.dismissItem(item.str("quote"),item.str("title"));syncMenu()}.show()
    }.show()
}
fun SharedPreferences.dismissItem(quote:String,title:String)=synchronized(inboxLock){
    val items=inbox()
    for(i in items.length()-1 downTo 0){
        val item=items.getJSONObject(i)
        if(item.str("quote")==quote&&item.str("title")==title)items.remove(i)
    }
    keep(items)
}
