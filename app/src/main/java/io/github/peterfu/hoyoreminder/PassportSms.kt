package io.github.peterfu.hoyoreminder
import org.json.JSONObject
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher

/** CN Web Passport SMS login. The session is never shared with QR, WebView or saved accounts. */
class PassportSms(private val api:ApiClient,private val now:()->Long={System.currentTimeMillis()}){
 data class Challenge(val session:String,val config:JSONObject,val version:Int){
  fun proof(answer:JSONObject):String {
   val keys=if(version==3)listOf("geetest_challenge","geetest_validate","geetest_seccode") else listOf("captcha_id","lot_number","pass_token","gen_time","captcha_output")
   if(keys.any{answer.opt(it) !is String||answer.getString(it).length !in 1..8192||answer.getString(it).any{c->c in "\r\n"}})throw PublicError("RESPONSE_INVALID")
   if(version==4&&answer.getString("captcha_id")!=config.getString("gt"))throw PublicError("RESPONSE_INVALID")
   val checked=JSONObject();keys.forEach{checked.put(it,answer.getString(it))}
   return session+";"+Base64.getEncoder().encodeToString(checked.toString().toByteArray(Charsets.UTF_8))
  }
 }
 private data class Session(val id:String,val phone:String,val device:String,val expires:Long,val epochs:Map<String,Long> = AccountEpoch.snapshot(),@Volatile var terminal:Boolean=false,@Volatile var sent:Boolean=false,@Volatile var challenge:Challenge?=null,@Volatile var cookies:JSONObject?=null,@Volatile var error:String?=null,@Volatile var code:Int?=null,@Volatile var phase:String="send",@Volatile var result:JSONObject?=null,@Volatile var cancelReason:String="none")
 @Volatile private var session:Session?=null
 private var cooldown=0L
 private val lock=Any()
 private val identityLock=Any()
 private fun event(name:String,s:Session,trigger:String="none",committed:Boolean=s.result!=null,match:Boolean=session===s)=api.diagnostics.login(name,s.id,s.phase,trigger,committed,match,s.code,s.terminal,if(name=="login_aborted")category(s.error,s.code) else null)
 private fun category(error:String?,code:Int?)=when{
  code!=null->"business"
  error=="CANCELLED"->"cancelled"
  error=="SMS_SESSION_EXPIRED"->"expired"
  error=="SAVE_FAILED"->"storage"
  error=="RESPONSE_INVALID"||error=="SMS_COOKIES_INCOMPLETE"->"invalid_response"
  else->"transport"
 }
 private fun valid(s:Session):Boolean=session===s&&now()<=s.expires
 private fun check(s:Session){if(!valid(s)){throw PublicError(if(now()>s.expires)"SMS_SESSION_EXPIRED" else "CANCELLED")}}
 private fun encrypt(text:String):String{
  val key=KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode("MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDDvekdPMHN3AYhm/vktJT+YJr7cI5DcsNKqdsx5DZX0gDuWFuIjzdwButrIYPNmRJ1G8ybDIF7oDW2eEpm5sMbL9zs9ExXCdvqrn51qELbqj0XxtMTIpaCHFSI50PfPpTFV9Xt/hmyVwokoOXFlAEgCn+QCgGs52bFoYMtyi+xEQIDAQAB")))
  val cipher=Cipher.getInstance("RSA/ECB/PKCS1Padding");cipher.init(Cipher.ENCRYPT_MODE,key)
  return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
 }
 // CN Web Passport issues the account cookies on the OTP response itself.
 // Keep both POSTs in one session. Never submit an OTP to a second login endpoint.
 private fun request(s:Session,code:String?=null,proof:String?=null):WireResponse {
  val sending=code==null
  s.phase=if(sending)"send" else "login_confirm"
  val path=if(sending)"ma-cn-verifier/verifier/createLoginCaptcha" else "ma-cn-passport/web/loginByMobileCaptcha"
  val body=obj("area_code" to encrypt("+86"),"mobile" to encrypt(s.phone))
  if(code!=null)body.put("captcha",code)

  // CN web login DS, independent of the record and daily note profiles.
  val seconds=now()/1000
  val letters="abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
  val nonce=(1..6).map{letters[Protocol.random.nextInt(letters.length)]}.joinToString("")
  val signature=Protocol.md5("salt=LyD1rXqMv2GJhnwdvCBjFOKGiKuLY3aO&t=$seconds&r=$nonce")
  val h=mutableMapOf("User-Agent" to "HoYoReminder-Windows/0.2","Accept" to "application/json",
   "x-rpc-app_id" to "bll8iq97cem8","x-rpc-device_id" to s.device,"x-rpc-device_name" to "Spindrift",
   "x-rpc-client_type" to "4","x-rpc-source" to "v2.webLogin","x-rpc-game_biz" to "bbs_cn",
   "x-rpc-sdk_version" to "2.31.0","DS" to "$seconds,$nonce,$signature")
  if(proof!=null)h["x-rpc-aigis"]=proof
  val contract=h["x-rpc-device_id"]==s.device&&h["x-rpc-client_type"]=="4"&&h["x-rpc-source"]=="v2.webLogin"&&
   "Cookie" !in h&&java.net.CookieHandler.getDefault()==null&&(proof==null||sending&&s.challenge!=null)
  if(!contract)throw PublicError("RESPONSE_INVALID")
  check(s)
  api.diagnostics.passportDisplay(s.phase,false)
  val rid=UUID.randomUUID().toString().replace("-","")
  val start=now()
  api.diagnostics.smsRequest(s.id,rid,s.phase,true,contract)
  val response=try{
   api.transport.execute("POST","https://passport-api.miyoushe.com/account/"+path,h,body,s.id)
  }catch(e:Exception){
   val error=e as? PublicError
   api.diagnostics.smsRequest(s.id,rid,s.phase,false,contract,error?.httpStatus,error?.retcode,
    if(error?.code=="RESPONSE_INVALID")false else null,category(error?.code,error?.retcode),now()-start)
   throw e
  }
  val rc=DeviceFingerprint.int(response.json.opt("retcode"))
  val schema=rc!=null&&(rc!=0||response.json.optJSONObject("data")!=null||!sending&&response.json.isNull("data"))
  val failure=when{response.httpStatus !in 200..299->"transport";!schema->"invalid_response";rc!=0->"business";else->null}
  val issued=if(sending)null else response.headers.filterKeys{it.equals("Set-Cookie",true)}.values.flatten()
   .map{it.substringBefore('=').trim()}.toSet().intersect(ApiClient.AUTH_NAMES)
  api.diagnostics.smsRequest(s.id,rid,s.phase,false,contract,response.httpStatus,rc,schema,failure,now()-start,issued)
  check(s)
  if(response.httpStatus !in 200..299)throw PublicError("NETWORK_ERROR",httpStatus=response.httpStatus)
  if(!schema)throw PublicError("RESPONSE_INVALID")
  if(rc!=0&&!(sending&&rc==-3101))throw PublicError("SMS_OFFICIAL_REJECTED",rc)
  if(rc==0)event(if(sending)"sms_send_accepted" else "sms_confirm_accepted",s)
  return response
 }

 private fun webCookies(response:WireResponse):JSONObject {
  // Only the current HTTPS response may supply credentials. Ignore other cookies,
  // including FP, and reject conflicting duplicates instead of using the last one.
  val cookies=JSONObject()
  val fields=response.headers.filterKeys{it.equals("Set-Cookie",true)}.values.flatten()
  for(raw in fields){
   val key=raw.substringBefore('=').trim()
   if(key !in ApiClient.AUTH_NAMES)continue
   val cookie=runCatching{java.net.HttpCookie.parse(raw).single()}.getOrNull()?:throw PublicError("RESPONSE_INVALID")
   val domain=cookie.domain?.removePrefix(".")?.lowercase()
   val value=cookie.value
   if(cookie.name!=key||domain!=null&&domain !in setOf("miyoushe.com","passport-api.miyoushe.com")||
    cookie.hasExpired()||value.isNullOrBlank()||value.length>8192||value.any{it<=' '||it in ";,"}||
    cookies.has(key)&&cookies.optString(key)!=value)throw PublicError("RESPONSE_INVALID")
   cookies.put(key,value)
  }
  val owner=cookies.optString("account_id_v2")
  val mid=cookies.optString("account_mid_v2")
  if(owner.isBlank()||mid.isBlank()||cookies.optString("ltmid_v2")!=mid||
   !cookies.has("ltoken_v2")||!cookies.has("cookie_token_v2"))throw PublicError("SMS_COOKIES_INCOMPLETE")
  val data=response.json.optJSONObject("data")
  fun verifyIdentity(user:JSONObject){
   if(listOf("aid","uid","account_id").any{user.has(it)&&user.optString(it)!=owner}||
    user.has("mid")&&user.optString("mid")!=mid)throw PublicError("RESPONSE_INVALID")
  }
  if(data!=null){
   if(!data.isNull("user_info")&&data.optJSONObject("user_info")==null)throw PublicError("RESPONSE_INVALID")
   verifyIdentity(data)
   data.optJSONObject("user_info")?.let(::verifyIdentity)
  }
  // MobileLoginResult can omit the redundant ID alias. Never fill either token.
  if(!cookies.has("ltuid_v2"))cookies.put("ltuid_v2",owner)
  ApiClient.verifiedCookies(cookies)
  return cookies
 }
 fun status():JSONObject {
  val s=session?.takeIf{it.expires>=now()}?:return obj("expired" to true)
  return obj("smsId" to s.id,"terminal" to s.terminal,"sent" to s.sent,"challenge" to (s.challenge!=null),"error" to s.error,"retcode" to s.code,"authenticated" to (s.cookies!=null),"phase" to s.phase,"completed" to (s.result!=null),"result" to s.result?.copyJson())
 }
 fun cancel(id:String?=null,trigger:String="user"){
  synchronized(identityLock){val s=session?:return;event("login_cancel_requested",s,trigger,match=id==null||id==s.id)
   if(id!=null&&id!=s.id)return
   if(s.result!=null)return // UI closure cannot undo a committed account; retain its ACK.
   s.cancelReason=trigger;event("login_cancel_applied",s,trigger);session=null;api.transport.cancel(s.id)
  }
 }
 fun acknowledge(id:String):JSONObject=synchronized(identityLock){
  val s=session?.takeIf{it.id==id&&it.result!=null}?:throw PublicError("RESPONSE_INVALID")
  event("login_ui_ack",s,committed=true);session=null;obj("ok" to true)
 }
 fun challenge(id:String):Challenge=synchronized(lock){val s=session?.takeIf{it.id==id&&it.expires>=now()}?:throw PublicError("CANCELLED");s.challenge?:throw PublicError("RESPONSE_INVALID")}
 fun send(body:JSONObject,answer:JSONObject?=null):JSONObject=synchronized(lock){
  val id=body.optString("smsId")
  val s=if(id.isBlank()){
   val phone=body.optString("phone");if(!Regex("1[0-9]{10}").matches(phone)||body.optString("areaCode","+86")!="+86")throw PublicError("SMS_INVALID_PHONE")
   if(now()<cooldown)throw PublicError("REFRESH_COOLDOWN")
   cooldown=now()+60000
   synchronized(identityLock){session?.let{old->old.cancelReason="replaced_session";event("login_cancel_applied",old,"replaced_session");api.transport.cancel(old.id)}
    Session(UUID.randomUUID().toString(),phone,UUID.randomUUID().toString(),now()+300000).also{session=it;event("login_sms_started",it)}
   }
  }else session?.takeIf{it.id==id&&it.expires>=now()}?:throw PublicError("CANCELLED")
  try{
   if(s.sent)return status()
   val proof=if(answer==null)null else (s.challenge?:throw PublicError("CANCELLED")).proof(answer)
   val response=request(s,proof=proof)
   if(response.json.getInt("retcode")==-3101){
    val raw=response.headers.filterKeys{it.equals("x-rpc-aigis",true)}.values.flatten().singleOrNull()?.takeIf{it.length<=16384}?:throw PublicError("RESPONSE_INVALID")
    val envelope=JSONObject(raw);val sid=envelope.getString("session_id")
    if(sid.length !in 1..1024||sid.any{it in "\r\n;"})throw PublicError("RESPONSE_INVALID")
    val cfg=when(val c=envelope.get("data")){is String->JSONObject(c);is JSONObject->c;else->throw PublicError("RESPONSE_INVALID")}
    if(!Regex("[A-Za-z0-9_-]{1,128}").matches(cfg.optString("gt")))throw PublicError("RESPONSE_INVALID")
    val version=if(cfg.optString("challenge").isNotBlank())3 else 4
    if(version==3&&!Regex("[A-Za-z0-9_-]{1,256}").matches(cfg.optString("challenge")))throw PublicError("RESPONSE_INVALID")
    s.challenge=Challenge(sid,cfg,version)
   }else{
    s.sent=true;s.challenge=null
   };s.error=null;s.code=null;status()
  }catch(e:Exception){s.error=(e as? PublicError)?.code?:"NETWORK_ERROR";s.code=(e as? PublicError)?.retcode;if(id.isBlank())synchronized(identityLock){if(session===s)session=null};event("login_aborted",s,if(e is PublicError&&e.code=="CANCELLED")s.cancelReason else "callback_error");throw e}
 }
 fun login(body:JSONObject,commit:(JSONObject,String,String,()->Boolean)->JSONObject):JSONObject=synchronized(lock){
  val s=session?.takeIf{it.id==body.optString("smsId")&&it.expires>=now()&&it.sent}?:throw PublicError("CANCELLED")
  s.result?.let{return it.copyJson()}
  if(s.terminal)throw PublicError(s.error?:"SMS_LOGIN_FAILED",s.code)
  s.error=null;s.code=null
  val code=body.opt("code");if(s.cookies==null&&(code !is String||!Regex("[0-9]{4,8}").matches(code)))throw PublicError("SMS_INVALID_CODE")
  try{
   if(s.cookies==null){
    val response=request(s,code=code as String)
    s.phase="web_credentials"
    val cookies=webCookies(response).also{attachWishGrant(it,response.headers)}
    check(s)
    s.cookies=cookies
    s.phase="credentials_validated"
    event("credentials_validated",s)
   }
   val owner=ApiClient.verifiedCookies(s.cookies!!)
   if(!AccountEpoch.unchanged(owner,s.epochs)){s.cancelReason="logout";throw PublicError("CANCELLED")}
   check(s)
   s.phase="role_discovery";event("account_registration_started",s)
   val result=commit(s.cookies!!.copyJson(),s.id,s.device){session===s&&now()<=s.expires&&AccountEpoch.unchanged(owner,s.epochs)}
   s.result=result.copyJson();s.phase="committed";s.error=null;event("repository_published",s,committed=true);result
  }catch(e:Exception){s.error=(e as? PublicError)?.code?:"SMS_LOGIN_FAILED";s.terminal=s.phase=="web_credentials"||s.phase=="login_confirm"&&s.error!="SMS_OFFICIAL_REJECTED";s.code=(e as? PublicError)?.retcode;event("login_aborted",s,if(e is PublicError&&e.code=="CANCELLED")s.cancelReason else "callback_error");throw e}
 }
}
