package io.github.peterfu.hoyoreminder
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import org.json.JSONArray
class CheckInTest{
 private val now=java.time.Instant.parse("2026-10-24T03:00:00Z").toEpochMilli()
 private class Store:AccountPersistence{
  val a=mutableListOf(fpAccount("111",true,"abcdef1234567"),fpAccount("222",false,"bcdef12345678"),fpAccount("333",true,"cdef123456789"));var book=JSONObject()
  override fun load()=a.toList()
  override fun selected()="333"
  override fun save(account:Account,select:Boolean){a.removeAll{it.id==account.id};a.add(account)}
  override fun select(id:String?){}
  override fun remove(id:String,selected:String?){a.removeAll{it.id==id}}
  override fun installationId()="fixture"
  override fun loadCheckin()=book.copyJson()
  override fun saveCheckin(value:JSONObject){book=value.copyJson()}
 }
 private fun role(a:Account)=Role.fromSaved(a.metadata.getJSONArray("roles").getJSONObject(0))
 private fun request(s:Store,owner:String,op:String="sign")=obj("roleKeys" to JSONArray(listOf(UiPreferences.key(owner,role(s.a.first{it.id==owner})))),"operation" to op)
 @Test fun nativeConfigUsesOwnedCanonicalContextAndNoNoteDs(){
  for(game in Game.entries){
   val a=fpAccount("111",true,"abcdef1234567");val role=Role.fromSaved(a.metadata.getJSONArray("roles").objects().first{it.getString("game")==game.id})
   val t=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
    assertEquals("POST",method);assertEquals(CheckInProtocol.config(game).base+"sign",url);assertEquals(role.server,body!!.getString("region"));assertEquals(role.uid,body.getString("uid"))
    assertEquals(Protocol.USER_AGENT,headers["User-Agent"]);assertFalse(headers.containsKey("DS"));assertEquals("abcdef1234567",headers["x-rpc-device_fp"]);assertTrue(headers["Cookie"]!!.contains("account_id_v2=111"))
    return WireResponse(obj("retcode" to 0,"data" to JSONObject()))
   }}
   SignInClient(ApiClient(t)).call(a,role,"sign","fixture")
  }
 }
 @Test fun accountBOnlyHasGenshinAndAlreadySignedNeverPosts(){
  val s=Store();val calls=mutableListOf<String>()
  val t=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   calls.add(method);assertTrue(headers["Cookie"]!!.contains("account_id_v2=222"))
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to true,"total_sign_day" to 5)))
  }}
  val service=CheckInService(s,ApiClient(t),{now});assertEquals(0,service.view().getJSONObject("roles").length())
  val v=service.run(request(s,"222"));assertEquals(listOf("GET","GET"),calls);assertEquals(1,v.getJSONObject("roles").objectsCount())
 }
 private fun JSONObject.objectsCount()=keys().asSequence().count()
 @Test fun postSuccessRequiresFreshInfoAndDoesNotTouchNotes(){
  val s=Store();val before=s.a.map{it.metadata.toString()};var signed=false;var posts=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(method=="POST"){posts++;signed=true;return WireResponse(obj("retcode" to 0,"data" to JSONObject()))}
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to signed,"total_sign_day" to if(signed)6 else 5)))
  }}
  val service=CheckInService(s,ApiClient(wire),{now});val v=service.run(request(s,"222"));assertEquals("signed",v.getJSONObject("roles").getJSONObject(CheckInProtocol.key("222",role(s.a[1]))).getString("state"))
  service.run(request(s,"222"));assertEquals(1,posts);assertEquals(before,s.a.map{it.metadata.toString()})
 }
 @Test fun retcodeZeroRiskAndPositive5003NeverCountAsSigned(){
  assertEquals("already_signed",CheckInProtocol.classify(-5003));assertEquals("blocked",CheckInProtocol.classify(5003))
  for(risk in listOf(obj("success" to 1),obj("risk_code" to 9),obj("is_risk" to true),obj("gt" to "fixture"),obj("challenge" to "fixture"))){
   assertTrue(CheckInProtocol.risk(risk));val s=Store()
   val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String)=WireResponse(obj("retcode" to 0,"data" to if(method=="POST")risk else obj("today" to "2026-10-24","is_sign" to false,"total_sign_day" to 5)))}
   val v=CheckInService(s,ApiClient(wire),{now}).run(request(s,"222"))
   assertEquals("blocked",v.getJSONObject("roles").getJSONObject(CheckInProtocol.key("222",role(s.a[1]))).getString("state"))
  }
 }
 @Test fun uncertainPostIsPersistedAndNextActionQueriesWithoutReposting(){
  val s=Store();var posts=0;var gets=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(method=="POST"){posts++;throw PublicError("NETWORK_ERROR")};gets++;return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to false,"total_sign_day" to 5)))
  }}
  val api=ApiClient(wire);CheckInService(s,api,{now}).run(request(s,"222"));CheckInService(s,api,{now}).run(request(s,"222"));assertEquals(1,posts);assertEquals(3,gets)
 }
 @Test fun switchesAreRoleScopedPersistedAndBackgroundNeverRunsDisabledTargets(){
  val s=Store();val calls=mutableListOf<String>()
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   calls.add(headers["Cookie"]!!);return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to true,"total_sign_day" to 5)))
  }}
  CheckInService(s,ApiClient(wire),{now}).run(obj(),true);assertTrue(calls.isEmpty())
  val b=request(s,"222").put("enabled",true);CheckInService(s,ApiClient(wire),{now}).configure(b)
  CheckInService(s,ApiClient(wire),{now+500000}).run(obj(),true);assertEquals(1,calls.size);assertTrue(calls[0].contains("account_id_v2=222"))
 }
 @Test fun dayAndRewardDoNotInferClaimsOrTrustOldServerDay(){
  assertEquals("2026-10-25",CheckInProtocol.day(java.time.Instant.parse("2026-10-24T16:00:00Z").toEpochMilli()))
  val r=role(fpAccount("222"));assertEquals("unknown",CheckInProtocol.info(obj("today" to "2026-10-23","is_sign" to true,"total_sign_day" to 5),r,now).getString("state"))
  val home=CheckInProtocol.home(obj("month" to 2,"awards" to JSONArray(listOf(obj("name" to "fixture","cnt" to 1)))),"2028-02-01");assertEquals(29,home.getInt("days"));assertFalse(home.toString().contains("claimed"));assertTrue(CheckInProtocol.home(obj("month" to 2,"awards" to JSONArray(listOf(obj("cnt" to 1.5)))),"2028-02-01").getJSONArray("awards").getJSONObject(0).isNull("count"))
 }
 @Test fun negativeAlreadySignedIsVerifiedByInfoAndNeverReplayed(){
  val s=Store();var signed=false;var posts=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(method=="POST"){posts++;signed=true;return WireResponse(obj("retcode" to -5003,"data" to JSONObject()))}
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to signed,"total_sign_day" to 1)))
  }}
  val service=CheckInService(s,ApiClient(wire),{now});val v=service.run(request(s,"222"));service.run(request(s,"222"));assertEquals(1,posts)
  assertEquals("already_signed",v.getJSONObject("roles").getJSONObject(CheckInProtocol.key("222",role(s.a[1]))).getString("state"))
 }
 @Test fun manualAndBackgroundShareGateButLocalReadDoesNotWaitBehindNetwork(){
  val s=Store();val entered=java.util.concurrent.CountDownLatch(1);val release=java.util.concurrent.CountDownLatch(1)
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   entered.countDown();release.await(2,java.util.concurrent.TimeUnit.SECONDS);return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to true,"total_sign_day" to 1)))
  }}
  val api=ApiClient(wire);val worker=Thread{CheckInService(s,api,{now}).run(request(s,"222"))};worker.start()
  assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS))
  val began=System.nanoTime();CheckInService(s,api,{now}).view();assertTrue((System.nanoTime()-began)/1000000<500)
  val queued=Thread{CheckInService(s,api,{now}).run(obj(),true)};queued.start();Thread.sleep(50);assertTrue(queued.isAlive)
  release.countDown();worker.join(2500);queued.join(2500);assertFalse(worker.isAlive);assertFalse(queued.isAlive)
 }
 @Test fun nonexistentBGameAndDuplicateTargetsNeverReachTransport(){
  val s=Store();var calls=0;val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{calls++;throw AssertionError()}}
  val service=CheckInService(s,ApiClient(wire),{now})
  for(keys in listOf(listOf("222|starrail:100000001:prod_gf_cn"),listOf("222|genshin:100000001:cn_gf01","222|genshin:100000001:cn_gf01"))){
   try{service.run(obj("roleKeys" to JSONArray(keys),"operation" to "sign"));fail()}catch(e:PublicError){assertEquals("RESPONSE_INVALID",e.code)}
  };assertEquals(0,calls)
 }


 @Test fun inheritedPendingNeverRenewsOnManualReadback(){
  val s=Store();val k=CheckInProtocol.key("222",role(s.a[1]))
  val row=obj("postPending" to true,"postedDay" to "2026-12-08","state" to "unconfirmed")
  val old=1796728374470L
  CheckInRetry.apply(row,"pending",old-900000,"resource_manual_refresh","sign").first.put("failures",3)
  s.book=obj("roles" to obj(k to row))
  var reads=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   assertEquals("GET",method);reads++
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-12-08","is_sign" to false,"total_sign_day" to 4)))
  }}
  for(time in listOf(1796732694598L-900000,1796732694598L-886000)){
   CheckInService(s,ApiClient(wire),{time}).run(request(s,"222"))
   val saved=s.book.getJSONObject("roles").getJSONObject(k)
   assertTrue(saved.getBoolean("postPending"));assertEquals(old,saved.getJSONObject("retry").getLong("until"))
   assertEquals(3,saved.getJSONObject("retry").getInt("failures"))
  }
  assertEquals(2,reads)
 }

 @Test fun fourAccountsEightRolesSevenSignedThenSingleRailQueryAndDoubleManual(){
  val s=Store();s.a.add(fpAccount("444",false,"defabcdef1234"))
  val keys=s.a.flatMap{a->a.metadata.getJSONArray("roles").objects().map{UiPreferences.key(a.id,Role.fromSaved(it))}}
  val target=keys.single{it.startsWith("111|starrail:")}
  var posts=0;var reads=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(method=="POST"){assertTrue(scope.contains(target));posts++;return WireResponse(obj("retcode" to 0,"data" to obj()))}
   if(url.contains("/info?"))reads++
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-12-08","is_sign" to (!scope.contains(target)||posts>0),"total_sign_day" to 5)))
  }}
  val api=ApiClient(wire);val svc=CheckInService(s,api,{1796731794598L})
  fun batch(keys:List<String>,action:String){
   svc.startBatch(obj("operation" to action,"roleKeys" to JSONArray(keys)))
   repeat(400){
    val job=svc.batchView().getJSONObject("job")
    if(job.optString("status")=="completed")return
    Thread.sleep(5)
   };fail("batch timeout")
  }
  try{
   svc.configure(obj("roleKeys" to JSONArray(keys),"enabled" to true))
   batch(keys,"info");assertEquals(8,reads);assertEquals(0,posts)
   val rows=svc.view().getJSONObject("roles")
   assertEquals(7,rows.keys().asSequence().count{rows.getJSONObject(it).optString("state")=="already_signed"})
   assertEquals("not_signed",rows.getJSONObject(target+"|CN").getString("state"))
   batch(listOf(target),"info");assertEquals(9,reads);assertEquals(0,posts)
   repeat(2){batch(listOf(target),"sign")}
   assertEquals(1,posts);assertEquals(12,reads)
   val events=api.diagnostics.snapshot().getJSONArray("events").objects()
   val ends=events.filter{it.optString("event")=="checkin_operation_completed"}
   assertEquals(listOf(1,0),ends.map{it.getInt("sign_sends")})
   assertEquals(listOf(1,0),ends.map{it.getInt("verify_sends")})
   assertEquals(listOf(1,0),ends.map{it.getInt("signed_count")})
   assertEquals(1,events.count{it.optString("event")=="checkin_post_requested"})
  }finally{svc.closeBatch()}
 }
 @Test fun failureBeforeSendCreatesNoIntentAndAllowsOneLaterPost(){
  val s=Store();var failBefore=true;var posts=0
  val wire=object:Transport{
   override fun executeCheckin(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String,beforeSend:()->Unit):WireResponse{
    if(method=="POST"&&failBefore)throw java.io.IOException()
    beforeSend();return execute(method,url,headers,body,scope)
   }
   override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
    if(method=="POST")posts++
    return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to (posts>0),"total_sign_day" to 5)))
   }
  }
  var time=now
  val svc=CheckInService(s,ApiClient(wire),{time})
  val k=CheckInProtocol.key("222",role(s.a[1]))
  val row=svc.run(request(s,"222")).getJSONObject("roles").getJSONObject(k)
  assertFalse(row.has("postedDay"));assertFalse(row.optBoolean("postPending"));assertEquals(0,posts)
  time+=301000;failBefore=false
  assertEquals("signed",svc.run(request(s,"222")).getJSONObject("roles").getJSONObject(k).getString("state"))
  assertEquals(1,posts)
 }
 @Test fun loginOnlyClearsMatchingAuth(){
  val s=Store();val rows=obj()
  for(a in s.a)for(r in a.metadata.getJSONArray("roles").objects().map{Role.fromSaved(it)}){
   val row=obj("postPending" to true,"postedDay" to "2026-10-24")
   CheckInRetry.apply(row,when(r.game){Game.GENSHIN->"auth";Game.STARRAIL->"risk";else->"server_throttle"},now,"manual","sign")
   rows.put(CheckInProtocol.key(a.id,r),row)
  }
  s.book=obj("roles" to rows)
  val svc=CheckInService(s,ApiClient(FixtureTransport()),{now})
  svc.persistLogin(s.a.first(),obj(),{true})
  for(k in rows.keys()){
   val saved=s.book.getJSONObject("roles").getJSONObject(k)
   assertTrue(saved.getBoolean("postPending"))
   if(k.startsWith("111|genshin:"))assertFalse(saved.has("retry"))else assertEquals(rows.getJSONObject(k).toString(),saved.toString())
  }
 }

 @Test fun threeExpiredAndFiveVerified(){
  val s=Store();s.a.add(fpAccount("444",false,"defabcdef1234"))
  val keys=s.a.flatMap{a->a.metadata.getJSONArray("roles").objects().map{UiPreferences.key(a.id,Role.fromSaved(it))}}
  val posts=mutableSetOf<String>();var reads=0
  val wire=object:Transport{override fun execute(method:String,url:String,headers:Map<String,String>,body:JSONObject?,scope:String):WireResponse{
   if(method=="POST"){assertFalse(scope.contains("111|"));assertTrue(posts.add(scope))}
   if(url.contains("/info?"))reads++
   if(scope.contains("111|"))return WireResponse(obj("retcode" to -100))
   return WireResponse(obj("retcode" to 0,"data" to obj("today" to "2026-10-24","is_sign" to (scope in posts),"total_sign_day" to 5)))
  }}
  val svc=CheckInService(s,ApiClient(wire),{now})
  val rows=svc.run(obj("operation" to "sign","roleKeys" to JSONArray(keys))).getJSONObject("roles")
  assertEquals(13,reads);assertEquals(5,posts.size)
  for(k in rows.keys())assertEquals(if(k.startsWith("111|"))"login_expired" else "signed",rows.getJSONObject(k).getString("state"))
 }
 @Test fun resignReasonsAreExplicitAndClosed(){
  val q=obj("resign_cnt_daily" to 0,"resign_cnt_monthly" to 0,"sign_cnt_missed" to 2,"signed" to true)
  val info=obj("today" to "2026-12-08","isSign" to true,"total" to 5)
  fun reason(input:JSONObject)=ResignRules.parse(input,info,"2026-12-08").getString("reason")
  assertEquals("no_missed_days",reason(q.copyJson().put("sign_cnt_missed",0)))
  assertEquals("sign_today_first",reason(q.copyJson().put("signed",false)))
  assertEquals("missing_required_evidence",reason(q.copyJson().put("resign_cnt_daily",true)))
  assertEquals("missing_required_evidence",reason(q.copyJson().apply{remove("resign_cnt_monthly")}))
  assertEquals("known_standard_no_dynamic_price",reason(q))
 }
}
