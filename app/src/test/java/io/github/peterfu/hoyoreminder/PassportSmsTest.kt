package io.github.peterfu.hoyoreminder
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class PassportSmsTest{
 private fun webLogin(owner:String="222",mode:String="success"):WireResponse{
  val values=mutableMapOf("account_id_v2" to owner,"ltuid_v2" to owner,"account_mid_v2" to "fake-mid",
   "ltmid_v2" to "fake-mid","cookie_token_v2" to "fake-cookie","ltoken_v2" to "fake-ltoken")
  when(mode){
   "five_fields"->values.remove("ltuid_v2")
   "wrong_owner"->values["ltuid_v2"]="999"
   "wrong_mid"->values["ltmid_v2"]="other"
   "no_cookies"->values.clear()
   else->if(mode.startsWith("missing_"))values.remove(mode.removePrefix("missing_"))
  }
  val domain=if(mode=="domain")"invalid.example" else ".miyoushe.com"
  val fields=values.map{(k,v)->"$k=$v; Domain=$domain; Path=/; Secure; HttpOnly"+if(mode=="expired")"; Max-Age=0" else ""}.toMutableList()
  if(mode=="duplicate")fields.add("account_id_v2=999; Secure")
  fields.add("DEVICEFP=untrusted; Secure")
  val info=obj("aid" to if(mode=="wrong_body")"777" else owner,"mid" to "fake-mid")
  val body=obj("retcode" to if(mode=="reject")1002 else 0,"data" to if(mode=="five_fields")obj() else obj("user_info" to info))
  return WireResponse(body,mapOf("sEt-CoOkIe" to fields),if(mode=="http")503 else 200)
 }
 @Test fun fullFlowKeepsLeadingZeroOtpAndDirectlyCommitsWebCredentialsOnce(){
  val stages=mutableListOf<String>();var logins=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   stages.add(url.substringAfter(".com/").substringBefore("?"))
   assertTrue(url.startsWith("https://passport-api.miyoushe.com/account/"))
   assertEquals("POST",method);assertFalse(url.contains("?"));assertFalse(headers.containsKey("Cookie"))
   assertEquals("4",headers["x-rpc-client_type"]);assertEquals("v2.webLogin",headers["x-rpc-source"])
   assertEquals("bbs_cn",headers["x-rpc-game_biz"]);assertFalse(headers.containsKey("x-rpc-device_fp"))
   val ds=headers.getValue("DS").split(",")
   assertTrue(Regex("[a-zA-Z]{6}").matches(ds[1]))
   assertEquals(Protocol.md5("salt=LyD1rXqMv2GJhnwdvCBjFOKGiKuLY3aO&t="+ds[0]+"&r="+ds[1]),ds[2])
   if(url.contains("createLoginCaptcha")){
    assertEquals("POST",method);assertNotEquals("13800000000",body!!.getString("mobile"));assertEquals(128,java.util.Base64.getDecoder().decode(body.getString("mobile")).size)
    return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
   }
   assertEquals("https://passport-api.miyoushe.com/account/ma-cn-passport/web/loginByMobileCaptcha",url)
   logins++;assertEquals("001234",body!!.getString("captcha"));assertFalse(body.has("action_type"))
   return webLogin()
  }}
  val sms=PassportSms(ApiClient(wire));val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
  var commits=0
  val result=sms.login(obj("smsId" to id,"code" to "001234")){cookies,_,device,valid->assertTrue(device.isNotBlank());assertTrue(valid());assertEquals("222",ApiClient.verifiedCookies(cookies));assertFalse(cookies.has("stoken"));assertFalse(cookies.has("DEVICEFP"));commits++;obj("status" to "confirmed")}
  assertEquals("confirmed",result.getString("status"));assertEquals(1,commits);assertEquals(1,logins);assertEquals(2,stages.size);assertTrue(sms.status().getBoolean("completed"));sms.acknowledge(id);assertTrue(sms.status().getBoolean("expired"))
 }
 @Test fun officialChallengeMustBeAnsweredBySameSessionAndCannotFakeSmsSent(){
  var sends=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   sends++;if(sends==1)return WireResponse(obj("retcode" to -3101),mapOf("x-rpc-aigis" to listOf(obj("session_id" to "fixture-session","data" to obj("gt" to "fixture-captcha","risk_type" to "slide")).toString())))
   assertTrue(headers["x-rpc-aigis"]!!.startsWith("fixture-session;"));return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
  }}
  val sms=PassportSms(ApiClient(wire));val state=sms.send(obj("phone" to "13800000000"));val id=state.getString("smsId");assertFalse(state.getBoolean("sent"));assertTrue(state.getBoolean("challenge"))
  val proof=obj("captcha_id" to "fixture-captcha","lot_number" to "fixture","pass_token" to "fixture","gen_time" to "fixture","captcha_output" to "fixture")
  assertTrue(sms.send(obj("smsId" to id),proof).getBoolean("sent"));assertEquals(2,sends)
  sms.cancel();try{sms.login(obj("smsId" to id,"code" to "001234")){_,_,_,_->fail();JSONObject()};fail()}catch(e:PublicError){assertEquals("CANCELLED",e.code)}
 }
 @Test fun cancellationRejectsLateSendAndExpiryDoesNotReuseOldPhone(){
  val entered=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   entered.countDown();release.await(2,java.util.concurrent.TimeUnit.SECONDS);return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
  }}
  val sms=PassportSms(ApiClient(wire));var rejected=false
  val thread=Thread{try{sms.send(obj("phone" to "13800000000"))}catch(e:PublicError){rejected=e.code=="CANCELLED"}}
  thread.start();assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));sms.cancel();release.countDown();thread.join(2500);assertTrue(rejected);assertTrue(sms.status().getBoolean("expired"))
 }

 @Test fun staleCancelCannotAbortReplacementAndCompletedResultSurvivesUntilUiAck(){
  var clock=100000L;var posts=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(url.contains("createLoginCaptcha"))return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
   assertTrue(url.endsWith("/web/loginByMobileCaptcha"));posts++;return webLogin("232")
  }}
  val diagnostics=Diagnostics(true);val sms=PassportSms(ApiClient(wire,diagnostics)){clock}
  val old=sms.send(obj("phone" to "13800000000")).getString("smsId");clock+=61000
  val current=sms.send(obj("phone" to "13800000001")).getString("smsId");sms.cancel(old,"navigation")
  var commits=0;val input=obj("smsId" to current,"code" to "001234")
  val result=sms.login(input){_,_,_,valid->assertTrue(valid());commits++;obj("status" to "confirmed")}
  sms.cancel(current,"user");assertTrue(sms.status().getBoolean("completed"));assertEquals(result.toString(),sms.login(input){_,_,_,_->fail();JSONObject()}.toString())
  assertEquals(1,posts);assertEquals(1,commits);sms.acknowledge(current);assertTrue(sms.status().getBoolean("expired"))
  val lines=diagnostics.jsonLines();assertTrue(lines.contains("login_ui_ack"));assertFalse(lines.contains("13800000001"));assertFalse(lines.contains(current))
 }
 @Test fun statusRemainsReadableWhileCredentialExchangeIsBlocked(){
  val entered=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(url.contains("createLoginCaptcha"))return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
   entered.countDown();release.await(2,java.util.concurrent.TimeUnit.SECONDS);return WireResponse(obj("retcode" to -100))
  }}
  val sms=PassportSms(ApiClient(wire));val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
  val t=Thread{runCatching{sms.login(obj("smsId" to id,"code" to "001234")){_,_,_,_->JSONObject()}}};t.start();assertTrue(entered.await(1,java.util.concurrent.TimeUnit.SECONDS))
  val start=System.nanoTime();assertEquals("login_confirm",sms.status().getString("phase"));assertTrue(System.nanoTime()-start<100000000);release.countDown();t.join(2500)
 }

 @Test fun acquiredCredentialsCanResumeLocalSaveWithoutAnotherOtpOrOfficialLogin(){
  var confirmations=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   assertEquals("Spindrift",headers["x-rpc-device_name"])
   assertFalse(headers.containsKey("x-rpc-device_model"))
   assertEquals("4",headers["x-rpc-client_type"]);assertEquals("HoYoReminder-Windows/0.2",headers["User-Agent"])
   if(url.contains("createLoginCaptcha"))return WireResponse(obj("retcode" to 0,"data" to obj("action_type" to "fixture")))
   assertTrue(url.endsWith("/web/loginByMobileCaptcha"));confirmations++;return webLogin("234")
  }}
  val sms=PassportSms(ApiClient(wire));val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
  try{sms.login(obj("smsId" to id,"code" to "001234")){_,_,_,_->throw PublicError("SAVE_FAILED")};fail()}catch(e:PublicError){assertEquals("SAVE_FAILED",e.code)}
  assertTrue(sms.status().getBoolean("authenticated"));assertEquals("role_discovery",sms.status().getString("phase"))
  assertEquals("confirmed",sms.login(obj("smsId" to id,"code" to "")){_,_,_,valid->assertTrue(valid());obj("status" to "confirmed")}.getString("status"));assertEquals(1,confirmations)
 }

 @Test fun failedInitialSendReleasesUnknownSessionWithoutRetrying(){
  var sent=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{sent++;throw PublicError("NETWORK_ERROR")}}
  val sms=PassportSms(ApiClient(wire))
  try{sms.send(obj("phone" to "13800000000"));fail()}catch(e:PublicError){assertEquals("NETWORK_ERROR",e.code)}
  assertTrue(sms.status().getBoolean("expired"));assertEquals(1,sent)
 }

 @Test fun legacyStokenOnlyResponseCannotTriggerExchangeOrOtpReplay(){
  var calls=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   calls++
   if(calls==1)return WireResponse(obj("retcode" to 0,"data" to obj()))
   if(calls==2)return WireResponse(obj("retcode" to 0,"data" to obj("token" to obj("token" to "v2_fixture"),"user_info" to obj("aid" to "222","mid" to "fixture-mid"))))
   error("Unexpected exchange or replay")
  }}
  val api=ApiClient(wire);val sms=PassportSms(api)
  val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
  repeat(2){try{sms.login(obj("smsId" to id,"code" to "001234")){_,_,_,_->error("unexpected commit")};fail()}catch(e:PublicError){assertEquals("SMS_COOKIES_INCOMPLETE",e.code)}}
  sms.cancel(id)
  val events=api.diagnostics.snapshot().getJSONArray("events").objects()
  val aborted=events.single{it.optString("event")=="login_aborted"}
  assertEquals("web_credentials",aborted.getString("authentication_phase"));assertFalse(aborted.getBoolean("store_committed"))
  assertEquals(2,calls);assertFalse(events.toString().contains("v2_fixture"))
  assertEquals(2,events.filter{it.optString("event")=="sms_request_result"&&it.optString("operation_id")==aborted.getString("operation_id")}.map{it.getString("request_id")}.distinct().size)
 }
 @Test fun syntheticRepositoryLoginAndRejectionMatrix(){
  for(mode in listOf("missing_account_id_v2","missing_account_mid_v2","missing_ltmid_v2","missing_cookie_token_v2","missing_ltoken_v2",
   "wrong_owner","wrong_mid","wrong_body","duplicate","domain","expired","reject","http","invalid","timeout","no_cookies","five_fields","success")){
   val fixture=FixtureTransport();val store=MemoryStore()
   store.save(fpAccount("222",false,"abcdef1234567"))
   val before=store.accounts["222"]!!.secret.toString()
   val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
    assertFalse(url.contains("SToken"))
    if(url.contains("createLoginCaptcha"))return WireResponse(obj("retcode" to 0,"data" to obj()))
    if(url.endsWith("/web/loginByMobileCaptcha")){
     if(mode=="invalid")parseEnvelope("not json","application/json")
     if(mode=="timeout")throw java.net.SocketTimeoutException()
     return webLogin(mode=mode)
    }
    return fixture.execute(method,url,headers,body,scope)
   }}
   val api=ApiClient(wire);val repo=Repository(store,api,{"fixture"})
   try{
    fun post(path:String,b:JSONObject)=repo.dispatch("/api/auth/sms/"+path,"POST",b)
    val id=post("send",obj("phone" to "13800000000")).getString("smsId")
    val result=runCatching{post("login",obj("smsId" to id,"code" to "001234"))}
    if(mode=="success"||mode=="five_fields"){
     assertEquals("confirmed",result.getOrThrow().getString("status"))
     assertEquals("fake-ltoken",store.load().single().secret!!.getJSONObject("cookies").getString("ltoken_v2"))
     post("ack",obj("smsId" to id))
     assertTrue(api.diagnostics.jsonLines().contains("repository_published"))
    }else{assertTrue(mode,result.isFailure)
     if(mode=="reject")assertEquals(1002,(result.exceptionOrNull() as PublicError).retcode)
     assertEquals(before,store.accounts["222"]!!.secret.toString())}
    val lines=api.diagnostics.jsonLines()
    for(secret in listOf("13800000000","v2_fixture","fake-ltoken","fake-cookie","fake-mid","abcdef1234567","device-222",id))assertFalse(lines.contains(secret))
   }finally{repo.close()}
  }
 }

 @Test fun webOtpThroughHttpTransportNeverSendsATokenQueryOrReusesSendCookies(){
  val requests=mutableListOf<java.net.HttpURLConnection>()
  val payloads=mutableListOf<java.io.ByteArrayOutputStream>()
  val transport=HttpTransport{uri->
   assertEquals("passport-api.miyoushe.com",uri.host)
   assertNull(uri.rawQuery)
   val sending=requests.isEmpty()
   val reply=if(sending)webLogin("999") else webLogin("222")
   val bytes=java.io.ByteArrayOutputStream()
   payloads.add(bytes)
   object:java.net.HttpURLConnection(uri.toURL()){
    override fun disconnect(){}
    override fun connect(){}
    override fun usingProxy()=false
    override fun getOutputStream()=bytes
    override fun getResponseCode()=200
    override fun getHeaderFields()=reply.headers
    override fun getContentType()="application/json"
    override fun getInputStream()=reply.json.toString().byteInputStream()
   }.also{requests.add(it)}
  }
  val api=ApiClient(transport);val sms=PassportSms(api)
  val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
  sms.login(obj("smsId" to id,"code" to "001234")){cookies,_,_,valid->
   assertTrue(valid());assertEquals("222",ApiClient.verifiedCookies(cookies));obj("status" to "confirmed")
  }
  assertEquals(listOf("/account/ma-cn-verifier/verifier/createLoginCaptcha","/account/ma-cn-passport/web/loginByMobileCaptcha"),requests.map{it.url.path})
  assertEquals(1,requests.map{it.getRequestProperty("x-rpc-device_id")}.distinct().size)
  for(r in requests){
   assertEquals("POST",r.requestMethod);assertFalse(r.instanceFollowRedirects);assertNull(r.getRequestProperty("Cookie"))
   assertEquals("4",r.getRequestProperty("x-rpc-client_type"))
  }
  assertFalse(JSONObject(payloads.first().toString()).has("captcha"))
  assertEquals("001234",JSONObject(payloads.last().toString()).getString("captcha"))
  val events=api.diagnostics.snapshot().getJSONArray("events").objects()
  val confirm=events.single{it.optString("event")=="sms_request_result"&&it.optString("endpoint_kind")=="passport_web_login_confirm"}
  assertTrue(confirm.getJSONObject("response_presence").getBoolean("session_token"))
  assertFalse(events.toString().contains("fake-cookie"))
 }

 @Test fun expiredOrCancelledWebConfirmationCannotCommit(){
  for(expire in listOf(false,true)){
   var time=100000L;lateinit var sms:PassportSms
   val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
    if(url.contains("createLoginCaptcha"))return WireResponse(obj("retcode" to 0,"data" to obj()))
    if(expire)time+=300001 else sms.cancel(scope)
    return webLogin()
   }}
   sms=PassportSms(ApiClient(wire)){time}
   val id=sms.send(obj("phone" to "13800000000")).getString("smsId")
   try{sms.login(obj("smsId" to id,"code" to "001234")){_,_,_,_->error("late commit")};fail()}
   catch(e:PublicError){assertEquals(if(expire)"SMS_SESSION_EXPIRED" else "CANCELLED",e.code)}
  }
 }

 @Test fun implicitCookieJarCannotMixAnotherAccountIntoSms(){
  val previous=java.net.CookieHandler.getDefault()
  try{
   java.net.CookieHandler.setDefault(java.net.CookieManager())
   val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
    error("implicit cookie jar must be rejected before the first send")
   }}
   val sms=PassportSms(ApiClient(wire))
   try{sms.send(obj("phone" to "13800000000"));fail()}catch(e:PublicError){assertEquals("RESPONSE_INVALID",e.code)}
  }finally{java.net.CookieHandler.setDefault(previous)}
 }
}
