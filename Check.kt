package cn.suiji.agenda
fun main(){
    check(instant("2027-01-01 00:10")-instant("2026-12-31 23:40")==1800000L)
    check(instant("2028-02-29 14:30")>0)
    listOf("", "2027-02-29 12:00","2027-01-01 25:30","明天").forEach{check(runCatching{instant(it)}.isFailure)}
    check(endpoint("https://api.deepseek.com/chat/completions").host=="api.deepseek.com")
    listOf("http://example.com","https://a@b.com","https://a.com?key=test").forEach{check(runCatching{endpoint(it)}.isFailure)}
    check(feishuLink("会议 A&B",100000,200000)=="https://applink.feishu.cn/client/calendar/event/create?startTime=100&endTime=200&summary=%E4%BC%9A%E8%AE%AE%20A%26B")
    check(runCatching{feishuLink("x",200,100)}.isFailure)
    check(audioType("audio/mp4","会议.M4A")=="mp4")
    check(audioType("audio/mpeg","")=="mpeg")
    check(audioType("audio/x-wav","xx")=="wav")
    check(runCatching{audioType("application/octet-stream","voice.silk")}.isFailure)
    check(readLimited("123".byteInputStream(),3).size==3)
    check(runCatching{readLimited("1234".byteInputStream(),3)}.isFailure)
    check(runCatching{readLimited("".byteInputStream())}.isFailure)
    check(adts(100,44100,2).contentEquals(byteArrayOf(-1,-15,80,-128,13,127,-4)))
    check(runCatching{adts(9000,44100,2)}.isFailure)
    println("21 checks passed")
    val now=java.time.LocalDateTime.parse("2026-12-21 09:00",fmt)
    val owner="林青"
    val source="林青负责2026年12月25日下午3点半提交报告"
    val e=obj("owner" to "本人","quote" to source,"title" to "提交报告","start" to "2026-12-25 15:30")
    val result=parseNotes(source,owner,now){body->
        check(body.getJSONArray("messages").getJSONObject(1).getString("content")==source)
        obj("events" to org.json.JSONArray().put(e)).toString()
    }
    check(eligible(result.getJSONObject(0),source,owner,now))
    check(!eligible(e,"无关通知",owner,now))
    check(!eligible(e,source,"王强",now))
    check(!eligible(e,source,owner,now.plusDays(6)))
    check(!eligible(e.put("owner","他人"),source,owner,now))
    check(!eligible(e.put("owner","待确认"),source,owner,now))
    e.put("owner","本人")
    listOf("2026-12-25 15:00","2026-12-24 15:30","","明天","2026-12-25 03:30").forEach{
        check(!eligible(e.put("start",it),source,owner,now))
    }
    e.put("start","2026-12-25 15:30")
    listOf("已取消","可能","延期","待定","；另一个人负责").forEach{
        check(!eligible(e.put("quote",source+it),source+it,owner,now))
    }
    val row=asEvent(e.put("quote",source),9)
    check(row.calendarId==9L&&row.end-row.start==1800000L&&row.minutes==15)
    val line="林青 负责 2026-12-25 15:30 提交报告"
    check(eligible(e.put("quote",line),line,owner,now))
    val sample=obj("header" to obj("event_type" to generated,"app_id" to "cli_test"),"event" to obj("note_id" to "42"))
    val raw=sample.toString().toByteArray()
    check(noteId(raw,"cli_test")=="42")
    check(noteId(raw,"cli_another")==null)
    check(noteId(sample.toString().replace(generated,"other").toByteArray(),"cli_test")==null)
    check(noteId(sample.toString().replace("42","../a").toByteArray(),"cli_test")==null)
    val ph=ping(123)
    check(ph.contentEquals(byteArrayOf(8,0,16,0,24,123,32,0,42,12,10,4,116,121,112,101,18,4,112,105,110,103)))
    check(Frame(ph).headers["type"]=="ping")
    fun part(i:Int,payload:ByteArray)=Frame(Wire().apply{
        num(1,99);num(2,Long.MAX_VALUE);num(3,75);num(4,1)
        header("sum","2");header("seq",i.toString());header("type","event");header("message_id","abc");blob(8,payload)
    }.data())
    val pieces=Pieces()
    val f=part(0,raw.copyOfRange(0,10))
    check(pieces.combine(part(1,raw.copyOfRange(10,raw.size)))==null)
    check(pieces.combine(f)!!.contentEquals(raw))
    val ack=Frame(f.ack(true))
    check(ack.method==1&&ack.headers["message_id"]=="abc"&&org.json.JSONObject(String(ack.payload)).getInt("code")==200)
    check(runCatching{Frame(byteArrayOf(42,127,0))}.isFailure)
    check(runCatching{Frame(byteArrayOf(-128))}.isFailure)
    println("Feishu event, calendar and source checks passed")

    val modelIds=ids(obj("data" to org.json.JSONArray().put(obj("id" to "embed")).put(obj("id" to "claude-sonnet-example"))))
    check(modelListUrl(claudeUrl)=="https://api.anthropic.com/v1/models")
    check(modelListUrl("https://example.com/compatible-mode/v1/chat/completions")=="https://example.com/compatible-mode/v1/models")
    check(recommend(modelIds,"")=="claude-sonnet-example")
    check(recommend(modelIds,"audio")=="")
    check(defaultMedia(claudeUrl,"claude-test","audio",modelIds)=="local")
    check(defaultMedia(claudeUrl,"claude-test","picture",modelIds)=="claude-test")
    check(defaultMedia("https://api.openai.com/v1/chat/completions","test","audio",emptyList())=="gpt-4o-mini-transcribe")
    val pic=obj("type" to "image_url","image_url" to obj("url" to "data:image/jpeg;base64,SGk="))
    val body=claudeBody(obj("model" to "x","messages" to org.json.JSONArray().put(obj("role" to "system","content" to "rule")).put(obj("role" to "user","content" to org.json.JSONArray().put(pic)))))
    check(body.getString("system")=="rule")
    check(body.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(0).getJSONObject("source").getString("data")=="SGk=")
    check(claudeText(obj("content" to org.json.JSONArray().put(obj("type" to "text","text" to "ok"))))=="ok")
    val event=obj("title" to "会议","start" to "2027-01-01 12:00","minutes" to 5)
    check(directEvent(event,3,0)!!.calendarId==3L)
    check(directEvent(event,3,Long.MAX_VALUE)==null)
    check(directEvent(event.put("uncertain",true),3,0)==null)
    check(directEvent(event.put("uncertain",false).put("start",""),3,0)==null)
    val payload=obj("header" to obj("event_type" to transcriptEvent,"app_id" to "cli_test","event_id" to "batch1"),
        "event" to obj("unique_key" to "rec1","source" to "recording_bean","transcript_items" to org.json.JSONArray().put(obj("text" to "开会"))))
    check(recordingPart(payload.toString().toByteArray(),"cli_test")!!.lines==listOf("开会"))
    check(recordingPart(payload.toString().toByteArray(),"cli_other")==null)
    check(recordingPart(payload.toString().replace("recording_bean","unknown").toByteArray(),"cli_test")==null)
    check(recordingPart(payload.toString().replace(transcriptEvent,endEvent).toByteArray(),"cli_test")!!.end)
    val samples=java.nio.ByteBuffer.wrap(byteArrayOf(0,64,0,64))
    check(monoPcm(samples,2,false).single()==0.5f)
    check(sourceTime("明天下午三点半",now.plusDays(1).withHour(15).withMinute(30),now,now.toLocalDate()))
    check(!sourceTime("明天下午三点半",now.plusDays(1).withHour(15).withMinute(30),now))
    check(spokenDigits("十二月二十五日下午三点半")=="12月25日下午3点半")
    println("Claude, discovery, direct entry, PCM and Feishu transcript checks passed")

    val map=mutableMapOf("key" to "sealed-main","url" to claudeUrl,"model" to "claude-sonnet-example")
    val prefs=java.lang.reflect.Proxy.newProxyInstance(android.content.SharedPreferences::class.java.classLoader,arrayOf(android.content.SharedPreferences::class.java)){_,method,args->
        when(method.name){
            "getString"->map[args!![0]]?:args[1]
            "contains"->map.containsKey(args!![0])
            else->error(method.name)
        }
    } as android.content.SharedPreferences
    check(prefs.profile("audio").sealed=="sealed-main"&&prefs.profile("audio").model=="local")
    check(prefs.profile("picture").url==claudeUrl&&prefs.profile("picture").sealed=="sealed-main")
    map["picturekey"]="picture-only";map["pictureurl"]="https://example.org/v1/chat/completions";map["picturemodel"]="vision"
    map["key"]="rotated"
    check(prefs.profile("picture").sealed=="picture-only"&&prefs.profile("audio").sealed=="rotated")
    map.remove("picturekey")
    check(prefs.profile("picture").sealed=="rotated"&&prefs.profile("picture").url==claudeUrl)
    println("Profile inheritance and key rotation passed")
}
