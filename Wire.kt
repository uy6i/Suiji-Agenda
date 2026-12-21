package cn.suiji.agenda
import java.io.ByteArrayOutputStream
import org.json.JSONObject

// Pbbp2 frame schema from the Feishu SDK. Preserve the original routing fields in replies.
class Wire{
    val bytes=ByteArrayOutputStream()
    fun number(v:Long){
        var x=v
        while(x and -128L!=0L){bytes.write((x.toInt() and 127) or 128);x=x ushr 7}
        bytes.write(x.toInt())
    }
    fun num(key:Int,v:Long){number(key*8L);number(v)}
    fun blob(key:Int,b:ByteArray){number(key*8L+2);number(b.size.toLong());bytes.write(b)}
    fun header(k:String,v:String){blob(5,Wire().apply{blob(1,k.toByteArray());blob(2,v.toByteArray())}.data())}
    fun data()=bytes.toByteArray()
}
fun ping(service:Long)=Wire().apply{num(1,0);num(2,0);num(3,service);num(4,0);header("type","ping")}.data()
class Fields(val b:ByteArray){
    var pos=0
    fun number():Long{
        var n=0L
        for(i in 0..63 step 7){
            require(pos<b.size)
            val x=b[pos++].toInt()
            n=n or ((x and 127).toLong() shl i)
            if(x>=0)return n
        }
        error("bad frame")
    }
    fun scan(fn:(Int,Long,ByteArray?)->Unit){
        require(b.size<=2097152)
        while(pos<b.size){
            val key=number().toInt()
            when(key and 7){
                0->fn(key ushr 3,number(),null)
                2->{
                    val count=number()
                    require(count in 0L..(b.size-pos).toLong())
                    val end=pos+count.toInt()
                    fn(key ushr 3,0,b.copyOfRange(pos,end));pos=end
                }
                else->error("unknown wire type")
            }
        }
    }
}
class Frame(raw:ByteArray){
    val route=Wire()
    val headers=mutableMapOf<String,String>()
    var method=-1
    var payload=byteArrayOf()
    init{
        Fields(raw).scan{k,n,b->
            if(k==4)method=n.toInt()
            if(k==8)payload=b!! else if(b==null)route.num(k,n) else route.blob(k,b)
            if(k==5){
                var key="";var value=""
                Fields(b!!).scan{i,_,s->if(i==1)key=String(s!!) else if(i==2)value=String(s!!)}
                headers[key]=value
            }
        }
    }
    fun ack(ok:Boolean):ByteArray{
        route.header("biz_rt","1")
        route.blob(8,"{\"code\":${if(ok)200 else 500}}".toByteArray())
        return route.data()
    }
}
class Pieces{
    private val parts=linkedMapOf<String,Array<ByteArray?>>()
    fun combine(f:Frame):ByteArray?{
        val total=f.headers["sum"]?.toIntOrNull()?:1
        if(total<=1)return f.payload
        val id=f.headers.getValue("message_id")
        require(total<=32 && f.payload.size<=131072)
        if(parts.size>=8 && id !in parts)parts.remove(parts.keys.first())
        val group=parts.getOrPut(id){arrayOfNulls(total)}
        group[f.headers.getValue("seq").toInt()]=f.payload
        if(group.any{it==null})return null
        parts.remove(id)
        return ByteArrayOutputStream().apply{group.forEach{write(it!!)}}.toByteArray()
    }
}
fun noteId(payload:ByteArray,app:String):String?{
    val j=JSONObject(String(payload))
    val h=j.getJSONObject("header")
    if(h.str("event_type")!=generated||(h.has("app_id")&&h.str("app_id")!=app))return null
    return j.getJSONObject("event").str("note_id").takeIf{it.validId()}
}
