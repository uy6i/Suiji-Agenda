package cn.suiji.agenda
import android.content.SharedPreferences
import okhttp3.Request
import org.json.*
import java.net.URI
const val claudeUrl="https://api.anthropic.com/v1/messages"
fun isClaude(url:String)=endpoint(url).path.trimEnd('/').endsWith("/messages")
fun modelListUrl(url:String):String{
    val u=endpoint(url)
    val path=u.path.trimEnd('/')
    val suffix=listOf("/chat/completions","/messages","/audio/transcriptions").firstOrNull{path.endsWith(it)}?:fail("此接口请手动填写模型名")
    return "${u.scheme}://${u.rawAuthority}${path.removeSuffix(suffix)}/models"
}
fun ids(j:JSONObject):List<String>{
    val a=j.optJSONArray("data")?:j.optJSONArray("models")?:return emptyList()
    return (0 until a.length()).mapNotNull{i->
        val o=a.optJSONObject(i)
        val id=if(o!=null)o.str("id").ifEmpty{o.str("name")} else a.optString(i,"")
        id.removePrefix("models/").takeIf{it.isNotBlank()&&it.length<180}
    }.distinct()
}
fun findModels(url:String,key:String):List<String>{
    val base=modelListUrl(url)
    val out=mutableListOf<String>()
    var next=base
    for(page in 1..6){
        val req=Request.Builder().url(next).apply{
            if(isClaude(url))header("x-api-key",key).header("anthropic-version","2023-06-01")
            else header("Authorization","Bearer $key")
        }.build()
        val result=client.newCall(req).execute().use{
            if(!it.isSuccessful)fail("模型列表 HTTP ${it.code}，请核对密钥或手动填模型")
            JSONObject(it.body!!.string())
        }
        out.addAll(ids(result))
        val last=result.str("last_id")
        if(!result.optBoolean("has_more")||!last.validId())break
        next="$base?after_id=$last"
    }
    if(out.isEmpty())fail("厂商没有返回模型，请手动填写")
    return out.distinct()
}
fun recommend(all:List<String>,kind:String,preferred:String=""):String{
    val audio=Regex("asr|transcrib|whisper",RegexOption.IGNORE_CASE)
    val visual=Regex("claude-|gpt-4o|gpt-4\\.1|gpt-5|gemini|[-_]vl|vision|qwen3[.][56]|omni|doubao-seed",RegexOption.IGNORE_CASE)
    val blocked=Regex("embed|rerank|moderation|image-gen|text-to-image|dall-e|tts|sora|realtime|audio-preview|gpt-image|computer-use|codex",RegexOption.IGNORE_CASE)
    val possible=all.filter{!blocked.containsMatchIn(it)&&when(kind){
        "audio"->audio.containsMatchIn(it)
        "picture"->visual.containsMatchIn(it)&&!audio.containsMatchIn(it)
        else->!audio.containsMatchIn(it)
    }}
    if(preferred in possible)return preferred
    val hints=when(kind){
        "audio"->listOf("qwen3-asr-flash","gpt-4o-mini-transcribe","whisper-1")
        "picture"->listOf("qwen3-vl-plus","qwen-vl-plus","gpt-4.1-mini","gpt-4o-mini","gemini-2.5-flash")
        else->listOf("deepseek-flash","deepseek-chat","qwen-plus","gpt-4.1-mini","gpt-4o-mini","gemini-2.5-flash")
    }
    return hints.firstOrNull{it in possible}?:possible.firstOrNull{it.contains("sonnet",true)}
        ?:possible.firstOrNull{it.contains("haiku",true)}?:possible.firstOrNull().orEmpty()
}
fun claudeBody(source:JSONObject):JSONObject{
    val dest=obj("model" to source.getString("model"),"max_tokens" to 4096)
    val messages=JSONArray()
    val a=source.getJSONArray("messages")
    for(i in 0 until a.length()){
        val msg=a.getJSONObject(i)
        if(msg.str("role")=="system"){dest.put("system",msg.getString("content"));continue}
        val parts=msg.optJSONArray("content")
        if(parts==null){messages.put(msg);continue}
        val translated=JSONArray()
        for(k in 0 until parts.length()){
            val part=parts.getJSONObject(k)
            when(part.str("type")){
                "text"->translated.put(part)
                "image_url"->{
                    val data=part.getJSONObject("image_url").getString("url")
                    require(data.startsWith("data:image/jpeg;base64,"))
                    translated.put(obj("type" to "image","source" to obj("type" to "base64","media_type" to "image/jpeg","data" to data.substringAfter(','))))
                }
                else->fail("Claude 不接收此录音，请选择本机转写")
            }
        }
        messages.put(obj("role" to "user","content" to translated))
    }
    return dest.put("messages",messages)
}
fun claudeText(j:JSONObject):String{
    val content=j.getJSONArray("content")
    return (0 until content.length()).map{content.getJSONObject(it)}.filter{it.str("type")=="text"}.joinToString("\n"){it.str("text")}
}
data class Profile(val url:String,val model:String,val sealed:String)
fun defaultMedia(url:String,primary:String,kind:String,all:List<String>):String{
    if(kind=="picture"){
        if(isClaude(url))return primary
        return recommend(all,kind).ifBlank{if(endpoint(url).host.contains("aliyuncs.com"))"qwen3-vl-plus" else primary}
    }
    if(isClaude(url))return "local"
    if(endpoint(url).host=="api.openai.com")return recommend(all,kind).ifBlank{"gpt-4o-mini-transcribe"}
    if(endpoint(url).host.endsWith(".aliyuncs.com"))return "qwen3-asr-flash"
    return "local"
}
fun SharedPreferences.profile(kind:String):Profile{
    val main=Profile(s("url"),s("model"),s("key"))
    if(kind=="")return main
    if(contains(kind+"key"))return Profile(s(kind+"url"),s(kind+"model"),s(kind+"key"))
    if(main.url.isBlank())return main
    return Profile(main.url,s(kind+"Choice").ifBlank{defaultMedia(main.url,main.model,kind,emptyList())},main.sealed)
}
