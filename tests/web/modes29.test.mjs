import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
import {execFileSync} from 'node:child_process';
const read=f=>readFileSync(f,'utf8');
const code=read('web/checkin-ui.js');
function harness(){
 const request=[],errors=[],blank={open:false,contains:()=>false,querySelectorAll:()=>[],querySelector:()=>null};
 const boxes={'#autoCheckinOptions':{...blank},'#checkinModeOptions':{...blank}};
 const a={id:'a',label:'account'};
 const rows=[0,1].map(i=>({a,key:'role'+i,r:{game:'g',nickname:'n',uid:String(i)}}));
 const c={names:{g:'game'},esc:String,revision:0,loaded:true,ledger:{roles:{role0:{enabled:true},role1:{enabled:false}}},
  rowFor:key=>c.ledger.roles[key],orderedAccounts:()=>[a],roleRows:()=>rows,paint:()=>{},
  toast:s=>errors.push(s),document:{querySelectorAll:()=>[]},$:id=>boxes[id]||blank,
  api:async (path,body)=>{request.push({path,body});if(c.fail)throw Error('failed');
   const roles=structuredClone(c.ledger.roles);
   for(const key of body.roleKeys)roles[key].enabled=body.enabled;
   return {roles}}};
 vm.runInNewContext(code.slice(code.indexOf(' let modeQueue='),code.indexOf(' function pageTitle()')),c);
 return {c,rows,request,errors,boxes};
}
test('Switch rows are identical in both mode panes and the manual target is independent',()=>{
 const {c,rows,boxes}=harness();
 c.renderAuto();
 const html=boxes['#autoCheckinOptions'].innerHTML;
 assert.equal(html,boxes['#checkinModeOptions'].innerHTML);
 assert.equal(html.match(/role="switch"/g).length,3);
 assert.match(html,/已开启自动签到 1 \/ 2/);
 assert.doesNotMatch(html,/data-checkin-target/);
 assert.match(c.roleModeRow(rows[1],true),/data-checkin-target="role1" checked/);
 assert.match(c.roleModeRow(rows[1],true),/手动/);
 const label={},all={parentElement:{querySelector:()=>label}};
 c.syncAllSwitch(all,1,2);assert.equal(label.textContent,'部分自动');assert.equal(all.checked,false);
 c.syncAllSwitch(all,2,2);assert.equal(label.textContent,'自动');assert.equal(all.checked,true);
 c.syncAllSwitch(all,0,2);assert.equal(label.textContent,'手动');
});
test('Mode saves only change preferences, ignore double activation and revert on failure',async()=>{
 const {c,request,errors,boxes}=harness();
 const pending=c.updateMode(['role1','role1'],true);
 assert.match(boxes['#checkinModeOptions'].innerHTML,/正在保存/);
 c.updateMode(['role0'],false);
 await pending;
 assert.equal(request.length,1);
 assert.deepEqual([...request[0].body.roleKeys],['role1']);
 assert.equal(request[0].path,'/api/checkin/preferences');
 assert.match(boxes['#checkinModeOptions'].innerHTML,/已开启自动签到 2 \/ 2/);
 c.fail=true;await c.updateMode(['role0','role1'],false);
 assert.equal(errors.length,1);
 assert.match(boxes['#checkinModeOptions'].innerHTML,/已开启自动签到 2 \/ 2/);
});
test('No gacha job enqueues or login/resume sync survive. Legacy jobs are retired.',()=>{
 const kt='app/src/main/java/io/github/peterfu/hoyoreminder/';
 const worker=read(kt+'WishSync.kt'),host=read(kt+'MainActivity.kt'),ctl=read(kt+'WishController.kt');
 assert.doesNotMatch(worker+host+ctl,/WishSync\.(trigger|configure)|enqueueUniquePeriodicWork|enqueueUniqueWork|"auto"->chooseRole/);
 assert.match(host,/WishSync\.retire\(applicationContext\)/);
 for(const name of ['PERIODIC','NOW'])assert.ok(worker.includes('cancelUniqueWork('+name+')'));
 assert.match(ctl,/"sync"->chooseRole\(\)/);
 assert.doesNotMatch(worker,/WishNetwork|\.fetch\(|\.byRole\(/);
});
test('Text finder locates the production JSON and Kotlin prompts',()=>{
 for(const [text,name] of [['链接导入','wish-text.json'],['选择本机档案','WishController.kt']]){
  const out=execFileSync(process.execPath,['tools/find-ui-text.cjs',text],{encoding:'utf8'});
  assert.ok(out.includes(name+':'),out);
 }
});

test('The filter dialog never writes visibility settings for sign-in switches',()=>{
 const app=read('web/app.js');
 const handler=app.slice(app.indexOf("$('#filterDialog').addEventListener('change'"),app.indexOf("for(const [id,kind]"));
 let listener;
 vm.runInNewContext(handler,{$:()=>({addEventListener:(_,fn)=>listener=fn})});
 listener({target:{closest:selector=>selector==='#autoCheckinOptions'}});
});
