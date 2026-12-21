package cn.suiji.agenda
import android.app.*
import android.net.Uri
import android.os.Bundle
import android.content.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import android.Manifest.permission.*
import android.provider.CalendarContract
import java.time.*
import org.json.*
import kotlin.concurrent.thread

class Main:Activity(){
    val prefs by lazy{getSharedPreferences("local",0)}
    val repo by lazy{CalendarRepositoryImpl(this)}
    val green=0xff106450.toInt()
    val ink=0xff192e2a.toInt()
    val muted=0xff506862.toInt()
    val paper=0xfff5f7f5.toInt()
    val white=-1
    lateinit var root:LinearLayout
    lateinit var scroll:ScrollView
    lateinit var input:EditText
    lateinit var status:TextView
    lateinit var account:Button
    lateinit var go:Button
    lateinit var review:LinearLayout
    lateinit var today:TextView
    lateinit var weekday:TextView
    lateinit var agenda:LinearLayout
    lateinit var syncText:TextView
    val syncChange=SharedPreferences.OnSharedPreferenceChangeListener{_,_->if(::syncText.isInitialized)syncHint()}
    override fun onPause(){
        fs().unregisterOnSharedPreferenceChangeListener(syncChange)
        super.onPause()
    }
    lateinit var mode:TextView
    @Volatile var generation=0
    var silent=false
    val timer=android.os.Handler(android.os.Looper.getMainLooper())
    override fun onDestroy(){
        generation++
        timer.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
    val rows=mutableListOf<Row>()
    val permissions=arrayOf(READ_CALENDAR,WRITE_CALENDAR)
    val providers=listOf(
        listOf("DeepSeek","https://api.deepseek.com/chat/completions","deepseek-flash"),
        listOf("通义千问 · 北京","https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions","qwen-plus"),
        listOf("OpenAI","https://api.openai.com/v1/chat/completions","gpt-4.1-mini"),
        listOf("Gemini","https://generativelanguage.googleapis.com/v1beta/openai/chat/completions","gemini-2.5-flash"),
        listOf("豆包 · 火山方舟","https://ark.cn-beijing.volces.com/api/v3/chat/completions",""),
        listOf("自定义兼容接口","",""),
        listOf("Anthropic Claude",claudeUrl,""))
    fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    fun box(c:Int,r:Int)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    fun <T:View> LinearLayout.add(v:T,gap:Int=8):T{
        addView(v,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(gap)})
        return v
    }
    fun panel()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(8),dp(16),dp(16));background=box(white,20)}
    fun LinearLayout.label(s:String,size:Int=15,c:Int=muted)=add(TextView(this@Main).apply{
        text=s;textSize=size.toFloat();setTextColor(c);if(size>=19) setTypeface(typeface,1)
    })
    fun LinearLayout.field(h:String,s:String="",lines:Int=1)=add(EditText(this@Main).apply{
        hint=h;setText(s);setTextColor(ink);setHintTextColor(muted);textSize=16f
        background=box(paper,12);setPadding(dp(12),dp(12),dp(12),dp(12))
        gravity=Gravity.TOP;minLines=lines;minHeight=dp(50);isSingleLine=lines==1
    })
    fun LinearLayout.btn(s:String,primary:Boolean=false,click:()->Unit)=add(Button(this@Main).apply{
        stateListAnimator=null;isAllCaps=false;text=s;textSize=if(primary)17f else 15f
        minWidth=0;minimumWidth=0;minimumHeight=dp(48);minHeight=dp(if(primary)52 else 48)
        setPadding(dp(12),dp(8),dp(12),dp(8))
        typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,if(primary)600 else 500,false)
        setTextColor(if(primary) white else green);background=ripple(if(primary)green else wash,14)
        setOnClickListener{click()}
    })
    fun toast(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
    fun pref(k:String)=prefs.getString(k,"")!!
    fun accountName()=pref("model").ifBlank{"选择模型"}
    override fun onResume(){
        super.onResume()
        fs().registerOnSharedPreferenceChangeListener(syncChange)
        refreshHome()
        val store=fs()
        if(store.getBoolean("enabled",false)&&!NoteService.running){
            store.edit().putString("state","正在恢复飞书连接").apply()
            runCatching{startForegroundService(Intent(this,NoteService::class.java))}.onFailure{
                store.edit().putBoolean("enabled",false).putString("last","请重新启动同步").apply()
            }
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        scroll=ScrollView(this)
        root=panel().apply{background=box(paper,0);setPadding(dp(20),dp(8),dp(20),dp(40))}
        scroll.setBackgroundColor(paper)
        scroll.addView(root)
        setContentView(scroll)
        if(android.os.Build.VERSION.SDK_INT>=35) scroll.setOnApplyWindowInsetsListener{v,i->
            val b=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left,b.top,b.right,b.bottom);i
        }
        if(android.os.Build.VERSION.SDK_INT>=30){
            val light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(light,light)
        }else{
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        root.isFocusableInTouchMode=true;root.requestFocus()
        val shared=when(intent.action){
            Intent.ACTION_SEND->intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT->intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            else->null
        }
        migrateKeys()
        home(shared?.toString().orEmpty())
        input.addTextChangedListener(change{scheduleText()})
        updateMode()
        val first=!prefs.getBoolean("guided",false)
        if(intent.action==Intent.ACTION_SEND && (intent.type?.startsWith("image/")==true||intent.type?.startsWith("audio/")==true)){
            @Suppress("DEPRECATION")
            val uri=(intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)
                ?:intent.clipData?.takeIf{it.itemCount>0}?.getItemAt(0)?.uri
            if(uri!=null && uri.scheme=="content" && checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)==0){
                pending=uri to intent.type!!.startsWith("audio/")
                if(!first)confirmMedia(uri,pending!!.second)
            }else toast("未获得所分享文件的访问权，请手动选择")
        }else if(!first&&!shared.isNullOrBlank()){
            input.post{scheduleText()}
        }
        if(first)guide()
    }
    fun mediaSettings()=mediaProfiles()
    var pending:Pair<Uri,Boolean>?=null
    fun pick(audio:Boolean){
        if(!audio&&android.os.Build.VERSION.SDK_INT>=33){
            val photos=Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            if(runCatching{startActivityForResult(photos,101)}.isSuccess)return
        }
        val request=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if(audio)"audio/*" else "image/*")
        runCatching{startActivityForResult(request,if(audio)102 else 101)}.onFailure{toast("无法打开文件选择器，请从文件管理器分享")}
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(result==RESULT_OK && code in 101..102)data?.data?.let{confirmMedia(it,code==102)}
    }
    fun confirmMedia(uri:Uri,audio:Boolean){
        if(uri.scheme!="content"){toast("请用系统文件选择器重新选择");return}
        pending=uri to audio
        val cfg=prefs.profile(if(audio)"audio" else "picture")
        if(cfg.sealed.isEmpty()){profileEditor(""){confirmMedia(uri,audio)};return}
        val url=cfg.url;val key=cfg.sealed;val model=cfg.model
        val name=runCatching{contentResolver.query(uri,arrayOf("_display_name"),null,null,null)?.use{
            if(it.moveToFirst())it.getString(0) else null
        }}.getOrNull().orEmpty().takeLast(128)
        val kind=if(audio)"录音" else "图片"
        val local=audio&&model=="local"
        fun read():String=if(local)localVoice(this,uri) else mediaText(this,uri,audio,name,url,Vault.read(key),model)
        if(direct()){
            pending=null
            runInput(""){read()}
            return
        }
        Sheet(this).setTitle("将$kind"+"转成文字？")
            .setMessage(if(local)"$name\n中文录音在手机上转写，最长 5 分钟。" else "$name\n文件将上传到 ${endpoint(url).host}，模型 $model，可能收费。")
            .setNegativeButton("取消"){_,_->pending=null}.setOnCancelListener{pending=null}
            .setPositiveButton(if(local)"本机转写" else "上传并转写"){_,_->
                pending=null
                val wait=Sheet(this).setMessage("正在转写$kind…").setCancelable(false).show()
                thread{
                    val result=runCatching{read()}
                    runOnUiThread{
                        if(isDestroyed)return@runOnUiThread
                        wait.dismiss()
                        result.onSuccess{
                            if(input.text.isNotBlank())input.append("\n")
                            input.append(it);input.setSelection(input.length())
                            status.text="已追加转写文字，核对后请点「识别日程」。"
                        }.onFailure{
                            Sheet(this).setTitle("转写失败").setMessage(if(it is Problem)it.reason else "请检查格式、模型与密钥。").setPositiveButton("知道了",null)
                                .setNeutralButton("媒体设置"){_,_->mediaSettings()}.show()
                        }
                    }
                }
            }.show()
    }
    fun openFeishu(row:Row){
        val title=row.title.text.toString().trim()
        val link=runCatching{
            val start=instant(row.start.text.toString().trim())
            val end=if(row.end.text.isBlank())start+1800000 else instant(row.end.text.toString().trim())
            feishuLink(title,start,end)
        }.getOrElse{toast("请检查标题和起止时间");return}
        Sheet(this).setTitle("前往飞书创建日程？")
            .setMessage("$title\n${row.start.text}\n\n将通过飞书链接传递标题和起止时间。请在飞书中补充地点、提醒并保存。此操作不会写入手机日历。")
            .setNegativeButton("取消",null).setPositiveButton("打开飞书"){_,_->
                val view=Intent(Intent.ACTION_VIEW,Uri.parse(link))
                runCatching{startActivity(view.setPackage("com.ss.android.lark"))}.onFailure{
                    Sheet(this).setMessage("未能直接打开飞书。改用系统打开链接？浏览器可能记录日程标题和时间。")
                        .setNegativeButton("取消",null).setPositiveButton("继续"){_,_->
                            runCatching{startActivity(view.setPackage(null))}.onFailure{toast("请检查飞书安装和链接打开设置")}
                        }.show()
                }
            }.show()
    }

    fun settings()=profileEditor()
    fun recognize()=runInput(input.text.toString().trim())
    inner class Row(card:LinearLayout,o:JSONObject,n:Int,expanded:Boolean){
        val source=o.str("quote");val origTitle=o.str("title")
        val header=card.add(row(),0)
        val check=CheckBox(this@Main).apply{
            isChecked=true;contentDescription="选择日程 $n";setTextColor(green)
            buttonTintList=android.content.res.ColorStateList.valueOf(green)
        }
        val body=LinearLayout(this@Main).apply{orientation=LinearLayout.VERTICAL}
        val summary=word("",16,ink,true)
        val secondary=word("",13,muted)
        val arrow=iconButton("down","展开或收起日程 $n"){toggle()}
        val p=card.add(LinearLayout(this@Main).apply{orientation=LinearLayout.VERTICAL},0)
        val title=p.field("事项名称",o.optString("title",""))
        val start=dateField(p,"开始时间",o.optString("start",""))
        val end=dateField(p,"结束时间",o.optString("end",""),start)
        val location=p.field("地点（选填）",o.optString("location",""))
        val note=p.field("备注（选填）",o.optString("note",""),2)
        val minutes=reminder(p,o.optInt("minutes",15))
        fun toggle(){
            p.visibility=if(p.visibility==View.VISIBLE)View.GONE else View.VISIBLE
            arrow.animate().rotation(if(p.visibility==View.VISIBLE)180f else 0f).setDuration(150).start()
        }
        fun update(){
            summary.text=title.text.toString().ifBlank{"新日程"}
            secondary.text=start.text.toString().ifBlank{"请补充开始时间"} + if(location.text.isBlank())"" else "  ·  "+location.text
        }
        init{
            header.minimumHeight=dp(64)
            header.addView(cell(check,48,48))
            header.addView(cell(body,0,-2,1f))
            header.addView(cell(arrow,48,48))
            body.add(summary,0);body.add(secondary,4)
            body.setOnClickListener{toggle()};body.minimumHeight=dp(52);body.gravity=Gravity.CENTER_VERTICAL
            secondary.maxLines=2;secondary.ellipsize=android.text.TextUtils.TruncateAt.END
            listOf(title,start,location).forEach{it.addTextChangedListener(change{update()})}
            update()
            p.visibility=if(expanded)View.VISIBLE else View.GONE
            arrow.rotation=if(expanded)180f else 0f
            p.btn("在飞书中创建这条日程"){openFeishu(this@Row)}
        }
        fun event(id:Long):CalendarEvent{
            val a=instant(start.text.toString().trim())
            val b=if(end.text.isBlank())a+1800000 else instant(end.text.toString().trim())
            val delay=minutes.text.toString().trim().toInt()
            require(title.text.isNotBlank()&&b>a&&delay in -1..525600)
            return CalendarEvent(title.text.toString().trim(),note.text.toString(),a,b,location.text.toString(),id,delay)
        }
    }
    fun showRows(arr:JSONArray){
        if(rows.isNotEmpty()){
            Sheet(this).setMessage("替换当前预览？尚未保存的修改将丢失。").setPositiveButton("替换"){_,_->render(arr)}.setNegativeButton("取消",null).show()
        }else render(arr)
    }
    fun render(arr:JSONArray){
        review.removeAllViews();rows.clear()
        status.text="核对 ${arr.length()} 条安排 · 点选日期和时间"
        for(i in 0 until arr.length())rows.add(Row(review.add(panel()),arr.getJSONObject(i),i+1,arr.length()==1))
        review.btn("选择日历并写入",true){
            if(permissions.any{checkSelfPermission(it)!=0})requestPermissions(permissions,1) else select()
        }
        review.btn("收起预览"){
            review.visibility=View.GONE
            status.text="展开预览  ·  ${rows.size} 条日程"
            status.minimumHeight=dp(48);status.gravity=Gravity.CENTER_VERTICAL
            status.setOnClickListener{
                review.visibility=View.VISIBLE;status.text="核对 ${rows.size} 条安排"
                status.setOnClickListener(null)
            }
        }
        review.visibility=View.VISIBLE
        status.setOnClickListener(null)
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(input.windowToken,0)
        input.clearFocus()
        scroll.post{scroll.smoothScrollTo(0,status.top)}
    }
    override fun onRequestPermissionsResult(code:Int,p:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,p,results)
        if(code==45){
            if(permissions.all{checkSelfPermission(it)==0})chooseTarget() else {toast("未授权日历，仍可预览");guide()}
            return
        }
        if(code==31){refreshHome();return}
        if(code==32){if(checkSelfPermission(audioPermission)==0)audioLibrary() else pick(true);return}
        if(code==27){
            if(results.isNotEmpty()&&results.all{it==0})configureSync() else toast("请允许日历和通知权限再启动")
            return
        }
        if(permissions.all{checkSelfPermission(it)==0})select() else toast("请在应用权限中允许读写日历")
    }
    fun select(){
        val list=runCatching{repo.getCalendars()}.getOrNull()
        if(list.isNullOrEmpty()){toast("未找到可写日历，请先在系统日历启用个人日历，并检查权限");return}
        Sheet(this).setTitle("写入哪个日历？").setItems(list.map{it.second}.toTypedArray()){_,i->
            val events=mutableListOf<Pair<Row,CalendarEvent>>()
            for((n,row) in rows.withIndex())if(row.check.isChecked){
                try{events.add(row to row.event(list[i].first))}
                catch(e:Exception){if(row.p.visibility!=View.VISIBLE)row.toggle();scroll.post{scroll.smoothScrollTo(0,review.top+(row.p.parent as View).top)};toast("第 ${n+1} 条请检查标题、起止时间和提醒分钟数");return@setItems}
            }
            if(events.isEmpty()){toast("请勾选要写入的安排");return@setItems}
            val warning=if(events.any{it.second.start<System.currentTimeMillis()})"含过去的时间，请确认。\n" else ""
            Sheet(this).setTitle("确认写入 ${events.size} 条？").setMessage(warning+list[i].second+"\n同标题且同一开始时间的日程将跳过。")
                .setPositiveButton("写入"){_,_->save(events)}.setNegativeButton("返回",null).show()
        }.show()
    }
    fun save(events:List<Pair<Row,CalendarEvent>>){
        val dialog=Sheet(this).setMessage("正在写入日历…").setCancelable(false).show()
        thread{
            val results=events.map{(row,e)->row to runCatching{repo.addEvent(e)}.getOrNull()}
            runOnUiThread{
                if(isDestroyed)return@runOnUiThread
                dialog.dismiss()
                refreshHome()
                results.forEach{(row,r)->if(r!=null){if(row.source.isNotEmpty())fs().dismissItem(row.source,row.origTitle);row.check.isChecked=false;row.p.visibility=View.GONE;row.arrow.rotation=0f;row.secondary.text=if(r)"已写入" else "重复，已跳过"}}
                val msg="已写入 ${results.count{it.second==true}} 条，重复 ${results.count{it.second==false}} 条，失败 ${results.count{it.second==null}} 条"
                status.text=msg
                Sheet(this).setMessage(msg+if(results.any{it.second==null})"\n失败项仍勾选，请检查日历权限，或将提醒改为 -1 后重试。" else "").setPositiveButton("知道了",null).show()
            }
        }
    }
}

