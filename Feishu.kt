package cn.suiji.agenda
import android.content.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.util.concurrent.TimeUnit
import java.net.URI

const val open="https://open.feishu.cn"
const val accounts="https://accounts.feishu.cn"
const val scopes="vc:note:read docx:document:readonly search:docs:read offline_access"
const val generated="vc.note.generated_v1"
class Problem(val reason:String):Exception(reason)
fun fail(msg:String):Nothing=throw Problem(msg)
fun Throwable.friendly()=when(this){
    is Problem->reason
    is java.io.IOException->"网络连接失败，请检查网络"
    is SecurityException->"请检查日历权限"
    is JSONException->"返回格式异常，请核对模型或飞书接口"
    else->"操作未完成，请检查授权、模型和日历设置"
}
fun String.validId()=matches(Regex("[A-Za-z0-9_-]{1,150}"))
fun JSONObject.str(k:String)=if(isNull(k))"" else optString(k,"")
fun obj(vararg fields:Pair<String,Any>)=JSONObject().apply{for((k,v) in fields)put(k,v)}
fun JSONObject.body()=toString().toRequestBody("application/json".toMediaType())
fun form(vararg fields:Pair<String,String>)=FormBody.Builder().apply{fields.forEach{add(it.first,it.second)}}.build()
val client by lazy{OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .connectTimeout(15,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS).retryOnConnectionFailure(false).build()}
fun request(url:String,body:RequestBody?=null,auth:String=""):JSONObject{
    val req=Request.Builder().url(url).apply{
        if(auth.isNotEmpty())header("Authorization",auth)
        if(body!=null)post(body)
    }.build()
    client.newCall(req).execute().use{r->
        val str=r.body?.string().orEmpty()
        val j=runCatching{JSONObject(str)}.getOrNull()?:fail("飞书接口 HTTP ${r.code}")
        if(!r.isSuccessful&&!j.has("error")&&!j.has("code"))fail("飞书接口 HTTP ${r.code}")
        return j
    }
}
fun Context.fs()=getSharedPreferences("feishu",0)
fun SharedPreferences.s(k:String)=getString(k,"").orEmpty()
fun SharedPreferences.secret(k:String)=s(k).let{if(it.isBlank())"" else Vault.read(it)}
val authLock=Any()
class Feishu(ctx:Context){
    val p=ctx.fs()
    val app get()=p.s("app")
    val secret get()=p.secret("sec")
    fun setApp(id:String,key:String){
        if(!id.startsWith("cli_")||!id.validId()||key.isBlank())fail("请检查 App ID 和 App Secret")
        val sealed=Vault.seal(key)
        synchronized(authLock){p.edit().clear().putString("app",id).putString("sec",sealed).commit()}
    }
    fun begin(register:Boolean):String{
        val j=if(register)request("$accounts/oauth/v1/app/registration",form("action" to "begin","archetype" to "PersonalAgent","auth_method" to "client_secret","request_user_info" to "open_id tenant_brand"))
        else request("$accounts/oauth/v1/device_authorization",form("client_id" to app,"scope" to if(p.getBoolean("requestRecording",false))"$scopes vc:recording:read" else scopes),Credentials.basic(app,secret))
        val code=j.str("device_code")
        if(code.isBlank())fail("飞书未接受申请，请检查应用、权限和设备授权能力")
        val link=if(register)"$open/page/cli?user_code="+java.net.URLEncoder.encode(j.getString("user_code"),"UTF-8")
            else j.str("verification_uri_complete").ifBlank{j.getString("verification_uri")}
        val u=URI(link)
        if(u.scheme!="https"||u.userInfo!=null||u.host?.endsWith(".feishu.cn")!=true)fail("授权地址异常")
        p.edit().putString("flow",Vault.seal(code)).putBoolean("reg",register)
            .putLong("until",System.currentTimeMillis()+1000L*j.optInt("expires_in",j.optInt("expire_in",600)))
            .putString("hint",j.str("user_code")).commit()
        return link
    }
    // One exchange when the user returns from Feishu. No repeating authorization timer.
    fun finish():Boolean{
        val code=p.secret("flow")
        val register=p.getBoolean("reg",false)
        if(code.isEmpty()||System.currentTimeMillis()>=p.getLong("until",0)){
            p.edit().remove("flow").apply();fail("授权链接已过期，请重新开始")
        }
        val j=if(register)request("$accounts/oauth/v1/app/registration",form("action" to "poll","device_code" to code))
            else request("$accounts/oauth/v3/token",form("client_id" to app,"client_secret" to secret,"device_code" to code,"grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
        when(j.str("error")){
            "authorization_pending","slow_down"->fail("尚未确认，请在飞书完成授权后再点完成")
            ""->Unit
            else->{p.edit().remove("flow").apply();fail("授权被拒绝或失效，请重新申请")}
        }
        if(register){
            if(j.str("client_secret").isEmpty())fail("请先在飞书完成创建")
            setApp(j.getString("client_id"),j.getString("client_secret"))
        }else{
            saveToken(j)
            p.edit().putBoolean("recordAllowed",p.getBoolean("requestRecording",false)&&(j.str("scope").isBlank()||j.str("scope").contains("vc:recording:read"))).apply()
            p.edit().remove("flow").remove("hint").commit()
        }
        return register
    }
    private fun saveToken(j:JSONObject){
        if(j.str("access_token").isEmpty()||j.str("token_type").equals("DPoP",true))fail("飞书授权不可用，请重新登录或更换自建应用")
        val e=p.edit().putString("access",Vault.seal(j.getString("access_token")))
            .putLong("expires",System.currentTimeMillis()+j.optLong("expires_in",3600)*1000L)
        if(j.str("refresh_token").isNotEmpty())e.putString("refresh",Vault.seal(j.getString("refresh_token")))
        if(!e.commit())fail("凭证保存失败")
    }
    private fun token():String=synchronized(authLock){
        if(p.getLong("expires",0)<System.currentTimeMillis()+90000){
            val refresh=p.secret("refresh")
            if(refresh.isEmpty())fail("请重新授权飞书")
            saveToken(request("$accounts/oauth/v3/token",obj("client_id" to app,"client_secret" to secret,"grant_type" to "refresh_token","refresh_token" to refresh).body()))
        }
        p.secret("access")
    }
    fun api(path:String,body:JSONObject?=null):JSONObject{
        val j=request("$open/open-apis/$path",body?.body(),"Bearer "+token())
        if(j.optInt("code",-1)!=0)fail("飞书错误 ${j.optInt("code")}，请检查文档访问权和应用授权")
        return j.optJSONObject("data")?:JSONObject()
    }
    fun subscribe(on:Boolean){
        val action=if(on)"subscription" else "unsubscription"
        api("vc/v1/notes/$action",obj("event_type" to generated))
    }
    fun recording(on:Boolean,event:String){
        val action=if(on)"subscription" else "unsubscription"
        api("vc/v1/recordings/$action",obj("event_type" to event))
    }
    fun endpointInfo():JSONObject{
        val j=request("$open/callback/ws/endpoint",obj("AppID" to app,"AppSecret" to secret).body())
        if(j.optInt("code",-1)!=0)fail("飞书长连接错误 ${j.optInt("code")}，请检查应用设置")
        return j.getJSONObject("data")
    }
    fun document(id:String):String{
        require(id.validId())
        val note=api("vc/v1/notes/$id").getJSONObject("note")
        val artifacts=note.optJSONArray("artifacts")?:fail("纪要尚未就绪")
        for(i in 0 until artifacts.length()){
            val a=artifacts.getJSONObject(i)
            if(a.optInt("artifact_type")==1 && a.str("doc_token").validId())return a.getString("doc_token")
        }
        fail("纪要尚未就绪")
    }
    fun content(id:String):String{
        require(id.validId())
        return api("docx/v1/documents/$id/raw_content").getString("content").trim().ifBlank{fail("纪要正文为空")}
    }
    fun recent():List<Pair<String,String>>{
        val hits=api("search/v2/doc_wiki/search",obj("query" to "智能纪要","page_size" to 20,"doc_filter" to JSONObject(),"wiki_filter" to JSONObject())).getJSONArray("res_units")
        return (0 until hits.length()).mapNotNull{
            val h=hits.getJSONObject(it)
            val title=h.str("title_highlighted").replace(Regex("<[^>]*>"),"")
            val id=Regex("/docx/([A-Za-z0-9]+)").find(h.getJSONObject("result_meta").str("url"))?.groupValues?.get(1)
            if(id!=null&&title.contains("智能纪要"))title to id else null
        }.distinctBy{it.second}
    }
}
