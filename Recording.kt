package cn.suiji.agenda
import org.json.*
import java.util.concurrent.TimeUnit

const val transcriptEvent="vc.recording.recording_transcript_generated_v1"
const val endEvent="vc.recording.recording_ended_v1"
data class Part(val id:String,val session:String,val lines:List<String>,val end:Boolean)
fun recordingPart(bytes:ByteArray,app:String):Part?{
    val obj=JSONObject(String(bytes))
    val header=obj.getJSONObject("header")
    val type=header.str("event_type")
    if(type!=transcriptEvent&&type!=endEvent)return null
    if(header.has("app_id")&&header.str("app_id")!=app)return null
    val e=obj.getJSONObject("event")
    val session=e.str("unique_key")
    val id=header.str("event_id")
    if(e.str("source")!="recording_bean"||session.isBlank()||id.isBlank())return null
    val items=e.optJSONArray("transcript_items")?:JSONArray()
    val lines=(0 until items.length()).mapNotNull{items.optJSONObject(it)?.str("text")?.trim()?.takeIf{it.isNotBlank()}}
    return Part(id,session,lines,type==endEvent)
}
fun NoteService.stage(part:Part):Boolean=synchronized(recordLock){
    if(!p.getBoolean("recording",false))return true
    val mark="batch."+part.id
    if(p.contains(mark))return true
    val k="clip."+part.session
    val old=if(p.contains(k))p.secret(k) else ""
    val content=(old.lines()+part.lines).filter{it.isNotBlank()}.distinct().joinToString("\n")
    if(content.isBlank())return true
    if(content.length>45000){status("录音文本过长，请从纪要补收","last");return true}
    val encoded=Vault.seal(content)
    val stored=p.edit().putString(k,encoded).putBoolean(mark,true)
        .putString("day."+k,p.s("day."+k).ifBlank{java.time.LocalDate.now().toString()}).commit()
    if(stored)flushLater(k,encoded,if(part.end)4 else 60)
    return stored
}
val recordLock=Any()
fun NoteService.flushLater(k:String,stamp:String,seconds:Long){
    scheduled.remove(k)?.cancel(false)
    scheduled[k]=jobs.schedule({
        if(!active()||!p.getBoolean("recording",false)||p.s(k)!=stamp)return@schedule
        try{
            val text=Vault.read(stamp)
            val result=processSource(this,text,false,java.time.LocalDate.parse(p.s("day."+k))){active()&&p.s(k)==stamp&&p.getBoolean("recording",false)}
            synchronized(recordLock){
                if(p.s(k)==stamp)p.edit().remove(k).remove("day."+k).commit()
            }
            status("飞书录音 · $result","last")
        }catch(e:Exception){
            if(p.s(k)==stamp)status("录音已保留 · "+e.friendly(),"last")
        }
    },seconds,TimeUnit.SECONDS)
}
