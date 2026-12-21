package cn.suiji.agenda

import android.app.*
import android.content.*
import android.os.*
import java.util.concurrent.*
import java.time.LocalDateTime
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString

val subscriptionLock=Any()
class NoteService:Service(){
    companion object { @Volatile var running=false }
    val p by lazy{fs()}
    val network=ScheduledThreadPoolExecutor(1)
    val jobs=ScheduledThreadPoolExecutor(1)
    @Volatile var alive=false
    @Volatile var socket:WebSocket?=null
    private var beat:ScheduledFuture<*>?=null
    private var retry=5
    @Volatile var subscribed=false
    @Volatile var audioEvents=false
    val scheduled=mutableMapOf<String,ScheduledFuture<*>>()
    private var lastReceived=0L
    private val nm by lazy{getSystemService(NotificationManager::class.java)}
    fun notice(line:String):Notification{
        val tap=PendingIntent.getActivity(this,7,Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,8,Intent(this,NoteService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"notes").setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle("随记日程 · 飞书纪要").setContentText(line).setContentIntent(tap)
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null,"暂停",stop).build()).build()
    }
    fun active()=alive&&p.getBoolean("enabled",false)
    fun status(line:String,field:String="state"){
        if(!active())return
        p.edit().putString(field,line).apply()
        nm.notify(81,notice(line))
    }
    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop")p.edit().putBoolean("enabled",false).apply()
        if(!p.getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY}
        if(alive)return START_STICKY
        nm.createNotificationChannel(NotificationChannel("notes","飞书连接状态",NotificationManager.IMPORTANCE_LOW))
        startForeground(81,notice("正在连接"))
        alive=true;running=true
        status("正在连接飞书")
        network.execute{connect()}
        if(p.getBoolean("recording",false))synchronized(recordLock){
            p.all.keys.filter{it.startsWith("clip.")}.forEach{flushLater(it,p.s(it),60)}
        }
        p.all.keys.filter{it.startsWith("pending.")}.forEach{enqueue(it.removePrefix("pending."),0)}
        return START_STICKY
    }
    override fun onDestroy(){
        if(subscribed&&!p.getBoolean("enabled",false)){
            val app=p.s("app")
            kotlin.concurrent.thread{
                synchronized(subscriptionLock){
                    if(!p.getBoolean("enabled",false)&&p.s("app")==app){
                        val api=Feishu(applicationContext)
                        runCatching{api.subscribe(false)}
                        if(audioEvents)for(event in listOf(transcriptEvent,endEvent))runCatching{api.recording(false,event)}
                    }
                }
            }
        }
        alive=false;running=false
        socket?.cancel();socket=null
        network.shutdownNow();jobs.shutdownNow()
        p.edit().putString("state","已停止").apply()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    fun dispatch(action:()->Unit){
        if(active())runCatching{network.execute{if(active())action()}}
    }
    fun reconnect(reason:String){
        beat?.cancel(false)
        socket?.cancel();socket=null
        if(!active())return
        status("$reason · $retry 秒后重连")
        network.schedule({connect()},retry.toLong(),TimeUnit.SECONDS)
        retry=minOf(300,retry*2)
    }
    fun connect(){
        if(!active())return
        try{
            val info=Feishu(this).endpointInfo()
            if(!active())return
            val url=info.getString("URL")
            require(url.startsWith("wss://"))
            val req=Request.Builder().url(url).build()
            val service=req.url.queryParameter("service_id")!!.toLong()
            val interval=(info.optJSONObject("ClientConfig")?.optLong("PingInterval",90)?:90).coerceIn(10,300)
            val pieces=Pieces()
            socket=client.newWebSocket(req,object:WebSocketListener(){
                override fun onOpen(webSocket:WebSocket,response:Response)=dispatch{
                    if(socket!==webSocket)return@dispatch
                    retry=5;lastReceived=SystemClock.elapsedRealtime()
                    status("正在订阅纪要生成事件")
                    if(!subscribed){
                        try{
                            synchronized(subscriptionLock){
                                if(!active())return@dispatch
                                Feishu(this@NoteService).subscribe(true)
                                subscribed=true
                                if(p.getBoolean("recording",false)){
                                    val api=Feishu(this@NoteService)
                                    audioEvents=runCatching{api.recording(true,transcriptEvent)}.isSuccess
                                    if(audioEvents)runCatching{api.recording(true,endEvent)}
                                }
                            }
                        }catch(e:Exception){
                            if(e is java.io.IOException){reconnect("订阅时网络中断");return@dispatch}
                            status("订阅失败 · "+e.friendly()+"，暂停后重试")
                            socket?.cancel();socket=null
                            return@dispatch
                        }
                    }
                    status(when{
                        audioEvents->"已连接 · 纪要和录音转写"
                        p.getBoolean("recording",false)->"纪要已订阅 · 录音转写未开通"
                        else->"已连接 · 已订阅纪要生成事件"
                    })
                    beat=network.scheduleWithFixedDelay({
                        if(active()&&socket===webSocket){
                            if(SystemClock.elapsedRealtime()-lastReceived>interval*2500 ||
                                !webSocket.send(ping(service).toByteString()))reconnect("连接中断")
                        }
                    },0,interval,TimeUnit.SECONDS)
                }
                override fun onMessage(webSocket:WebSocket,bytes:ByteString)=dispatch{
                    if(socket!==webSocket)return@dispatch
                    lastReceived=SystemClock.elapsedRealtime()
                    try{
                        val f=Frame(bytes.toByteArray())
                        if(f.method!=1||f.headers["type"]!="event")return@dispatch
                        val data=pieces.combine(f)?:return@dispatch
                        val id=noteId(data,p.s("app"))
                        var ok=if(id==null&&audioEvents)recordingPart(data,p.s("app"))?.let{stage(it)}?:true else true
                        if(id!=null&&!p.contains("seen.$id")&&!p.contains("pending.$id")){
                            ok=p.edit().putLong("pending.$id",System.currentTimeMillis()).commit()
                            if(ok)enqueue(id,0)
                        }
                        webSocket.send(f.ack(ok).toByteString())
                    }catch(e:Exception){status("事件解析未完成，请手动补收","last")}
                }
                override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?)=dispatch{
                    if(socket===webSocket)reconnect("网络或握手失败")
                }
                override fun onClosing(webSocket:WebSocket,code:Int,reason:String)=dispatch{
                    if(socket===webSocket)reconnect("飞书连接关闭")
                }
                override fun onClosed(webSocket:WebSocket,code:Int,reason:String)=dispatch{
                    if(socket===webSocket)reconnect("连接已关闭")
                }
            })
            if(!active())socket?.cancel()
        }catch(e:Exception){if(active())reconnect(e.friendly())}
    }
    fun enqueue(id:String,attempt:Int){
        if(!active())return
        jobs.schedule({
            if(!active()||!p.contains("pending.$id"))return@schedule
            try{
                status("收到纪要 · 正在处理","last")
                val line=processNote(this,id,false){active()}
                if(!active())return@schedule
                p.edit().remove("pending.$id").putBoolean("seen.$id",true).commit()
                status(LocalDateTime.now().format(fmt)+" · "+line,"last")
            }catch(e:Exception){
                if(!active())return@schedule
                if(attempt<2 && (e is java.io.IOException||e is Problem&&e.reason.startsWith("纪要尚未"))){
                    status("纪要未就绪或网络暂断，稍后重试此条","last")
                    enqueue(id,attempt+1)
                }else status(e.friendly()+" · 已保留，暂停后重启可重试","last")
            }
        },listOf(0L,15L,90L)[attempt],TimeUnit.SECONDS)
    }
}
