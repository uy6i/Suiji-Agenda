package cn.suiji.agenda
import android.app.*
import android.widget.*
import android.view.*
import android.content.*
import android.os.*
import kotlin.concurrent.thread

fun Main.migrateKeys(){
    if(!prefs.contains("mediaKey"))return
    val edit=prefs.edit()
    if(pref("mediaUrl")==pref("url")&&pref("mediaKey")==pref("key")&&pref("key").isNotEmpty()){
        edit.putString("pictureChoice",pref("vision")).putString("audioChoice",pref("asr"))
        edit.remove("mediaKey").remove("mediaUrl").remove("vision").remove("asr").apply()
        return
    }
    for(kind in listOf("picture","audio")){
        edit.putString(kind+"url",pref("mediaUrl")).putString(kind+"key",pref("mediaKey"))
            .putString(kind+"model",pref(if(kind=="picture")"vision" else "asr"))
    }
    edit.remove("mediaKey").remove("mediaUrl").remove("vision").remove("asr").apply()
}
fun Main.profileEditor(kind:String="",after:()->Unit={}){
    val primary=kind.isEmpty()
    val current=prefs.profile(kind)
    var idx=providers.indexOfFirst{current.url.isNotBlank()&&it[1]==current.url}
    if(idx<0&&current.url.isNotBlank())idx=5
    val panel=panel()
    val select=panel.btn(if(idx<0)"选择服务商" else providers[idx][0]){}
    val url=panel.field("完整 HTTPS 接口地址",current.url,2)
    url.visibility=if(idx==5)View.VISIBLE else View.GONE
    val key=panel.field(if(current.sealed.isNotBlank())"留空沿用已保存的密钥" else "粘贴 API Key")
    key.inputType=129;key.importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
    val info=panel.label("只向选定的服务商查询模型，密钥加密保存在本机",13)
    val fetch=panel.btn("获取可用模型"){}
    val model=panel.field("模型 ID，可手动填写",current.model)
    val use=panel.btn("从列表选择"){}
    use.visibility=View.GONE
    if(kind=="audio")panel.btn("使用本机中文转写"){model.setText("local")}
    if(primary)panel.label("图片和录音默认沿用此配置。可以在设置里分别调整。更换主模型后请重新开启飞书同步。",14)
    else panel.label("可单独设置密钥。接口地址相同且密钥留空时沿用当前配置。",14)
    val name=when(kind){"audio"->"录音转写";"picture"->"图片识别";else->"日程模型"}
    val sheet=Sheet(this).setTitle(name).setView(panel).setPositiveButton("保存",null).setNegativeButton("取消",null)
    if(primary&&current.sealed.isNotBlank())sheet.setNeutralButton("清除日程配置"){_,_->
        cancelDirect()
        if(fs().getBoolean("enabled",false)){
            fs().edit().putBoolean("enabled",false).apply()
            stopService(Intent(this,NoteService::class.java))
        }
        prefs.edit().remove("key").remove("url").remove("model").remove("index").remove("pictureChoice").remove("audioChoice").putBoolean("direct",false).apply()
        account.text=accountName();updateMode();after()
    }
    if(!primary)sheet.setNeutralButton("恢复跟随日程配置"){_,_->
        prefs.edit().remove(kind+"url").remove(kind+"key").remove(kind+"model").apply();after()
    }
    val d=sheet.show()
    val handler=Handler(Looper.getMainLooper())
    var generation=0
    var models=emptyList<String>()
    var pendingLookup=false
    var modelUrl=""
    fun address()=url.text.toString().trim().trimEnd('/')
    fun token():String{
        val newKey=key.text.toString().trim()
        if(newKey.isNotEmpty())return newKey
        if(address()==current.url&&current.sealed.isNotBlank())return Vault.read(current.sealed)
        return ""
    }
    fun reset(){
        pendingLookup=false;generation++;models=emptyList();modelUrl="";use.visibility=View.GONE
        fetch.text="获取可用模型";fetch.isEnabled=true;handler.removeCallbacksAndMessages(null)
    }
    fun discover(){
        pendingLookup=false
        val u=address()
        if(idx<0||runCatching{endpoint(u)}.isFailure){info.text="先选择服务商或检查接口地址";return}
        val t=runCatching{token()}.getOrDefault("")
        if(t.isBlank()){info.text="请输入对应服务商的密钥";return}
        val seq=++generation
        info.text="正在查询 ${endpoint(u).host}";fetch.isEnabled=false
        val old=model.text.toString()
        thread{
            val r=runCatching{findModels(u,t)}
            runOnUiThread{
                if(!d.isShowing||seq!=generation)return@runOnUiThread
                fetch.isEnabled=true
                r.onSuccess{
                    models=it;modelUrl=u
                    val choice=if(kind=="audio")defaultMedia(u,"",kind,it) else recommend(it,kind,old)
                    if(model.text.toString()==old&&choice.isNotBlank())model.setText(choice)
                    info.text="发现 ${it.size} 个模型 · 推荐结果可修改"
                    use.visibility=View.VISIBLE
                }.onFailure{info.text=if(it is Problem)it.reason else "查询失败，可手动填写模型 ID"}
            }
        }
    }
    fun choose(n:Int){
        reset();idx=n;select.text=providers[n][0]
        url.setText(providers[n][1]);url.visibility=if(n==5)View.VISIBLE else View.GONE
        model.setText(if(primary)providers[n][2] else "")
        info.text=if(n==5)"填写完整接口，再点获取模型" else "密钥只发往 ${endpoint(address()).host}"
    }
    select.setOnClickListener{
        Sheet(this).setTitle("选择服务商").setItems(providers.map{it[0]}.toTypedArray()){_,n->
            if(idx>=0&&idx!=n)key.setText("")
            choose(n)
            key.hint=if(address()==current.url&&current.sealed.isNotBlank())"留空沿用已保存的密钥" else "粘贴 API Key"
            if(key.text.isNotBlank()&&idx!=5)discover()
        }.show()
    }
    url.addTextChangedListener(change{reset()})
    key.addTextChangedListener(change{value->
        reset()
        if(value.trim().startsWith("sk-ant-")&&idx!=5&&idx!=6)choose(6)
        if(value.trim().startsWith("sk-proj-")&&idx!=5&&idx!=2)choose(2)
        if(idx<0&&value.isNotBlank())info.text="这种密钥可能属于多家厂商，请先选服务商"
        if(idx>=0&&idx!=5&&value.trim().length>=12){
            pendingLookup=true;info.text="即将查询 "+endpoint(address()).host
            handler.postDelayed({if(d.isShowing)discover()},1000)
        }
    })
    fetch.setOnClickListener{handler.removeCallbacksAndMessages(null);discover()}
    use.setOnClickListener{
        val options=panel()
        val filter=options.field("搜索模型")
        val list=options.add(LinearLayout(this).apply{orientation=LinearLayout.VERTICAL})
        val menu=Sheet(this).setTitle("选择模型").setView(options).create()
        fun draw(q:String){
            list.removeAllViews()
            for(id in models.filter{it.contains(q.trim(),true)}.take(60))list.btn(id){model.setText(id);menu.dismiss()}
            if(list.childCount==0)list.label("没有匹配项")
        }
        filter.addTextChangedListener(change{draw(it)});draw("");menu.show()
    }
    d.setOnDismissListener{reset()}
    d.getButton(-1).setOnClickListener{
        val u=address();val m=model.text.toString().trim()
        if(idx<0||runCatching{endpoint(u)}.isFailure){info.text="请选择服务商并核对地址";return@setOnClickListener}
        if(pendingLookup){handler.removeCallbacksAndMessages(null);discover();return@setOnClickListener}
        if(!fetch.isEnabled){info.text="正在查询，请稍候保存";return@setOnClickListener}
        val t=runCatching{token()}.getOrDefault("")
        if(t.isBlank()||m.isBlank()){info.text="请填写密钥与模型，或点获取可用模型";return@setOnClickListener}
        val sealed=runCatching{Vault.seal(t)}.getOrElse{toast("密钥保存失败");return@setOnClickListener}
        val edit=prefs.edit().putString(kind+"url",u).putString(kind+"model",m).putString(kind+"key",sealed)
        if(primary){
            val list=if(u==modelUrl)models else emptyList()
            edit.putInt("index",idx)
            for(role in listOf("picture","audio"))edit.putString(role+"Choice",defaultMedia(u,m,role,list))
            if(fs().getBoolean("enabled",false)&&(u!=pref("url")||m!=pref("model"))){
                fs().edit().putBoolean("enabled",false).apply()
                stopService(Intent(this,NoteService::class.java))
                toast("模型已变更，请在飞书同步设置重新启动")
            }
        }
        edit.apply();account.text=accountName();d.dismiss();after()
    }
}
fun Main.mediaProfiles(){
    val page=tile()
    val d=Sheet(this).setTitle("图片与录音").setView(page).create()
    for(kind in listOf("picture","audio")){
        val cfg=prefs.profile(kind)
        val same=!prefs.contains(kind+"key")
        val model=when(cfg.model){"local"->"本机中文转写";""->"请先设置日程模型";else->cfg.model}
        entry(page,if(kind=="audio")"audio" else "image",if(kind=="audio")"录音文件" else "图片识别",
            (if(same)"跟随日程配置" else "独立配置")+" · "+model){
            d.dismiss();profileEditor(kind){if(pending!=null)pending?.let{confirmMedia(it.first,it.second)} else mediaProfiles()}
        }
    }
    page.label("找不到可用的语音模型时默认在本机转写中文。纯文字模型无法识别图片，请改用视觉模型。",14)
    d.show()
}
