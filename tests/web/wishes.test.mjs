import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const read=file=>readFileSync(file,'utf8');
class Node {
 constructor(tag){this.tag=tag;this.children=[];this.dataset={};this.style={setProperty(){}}}
 append(...items){this.children.push(...items)}
 replaceChildren(...items){this.children=items}
 setAttribute(k,v){this[k]=v}
 querySelectorAll(tag){return this.children.flatMap(c=>c instanceof Node?[...(c.tag===tag?[c]:[]),...c.querySelectorAll(tag)]:[])}
 text(){return [this.textContent,...this.children.map(c=>c instanceof Node?c.text():c)].join(' ')}
}
const copy=JSON.parse(read('app/src/main/assets/wish-text.json'));
function mount(){
 const nodes={wishPage:new Node(),wishBar:new Node(),wishBody:new Node(),wishStatus:new Node()};
 nodes.wishPage.append(nodes.wishBar,nodes.wishBody);
 const document={getElementById:id=>nodes[id],createElement:t=>new Node(t),documentElement:{dataset:{wishCopy:JSON.stringify(copy)}}};
 const window={scrollTo(){},addEventListener(){}};
 const context=vm.createContext({document,window});
 for(const f of ['tools/ui-preview/wishes.js','web/wishes.js'])vm.runInContext(read(f),context);
 window.WishUI.navigate('wishes','resources');
 const click=label=>{
  const btn=nodes.wishPage.querySelectorAll('button').find(b=>b.textContent===label);
  assert.ok(btn,label);btn.onclick();
 };
 return {window,click,text:()=>nodes.wishPage.text(),nodes};
}
test('Three games share the production renderer, history and rank filters',()=>{
 const {click,text}=mount();
 for(const [game,item] of [['genshin','芙宁娜'],['starrail','愿虹光永驻天空'],['zenless','挽昼']]){
  click(copy[game]);assert.ok(text().includes(item));assert.ok(text().includes(copy.supplement));
  assert.ok(!text().includes('{级}'));
  click(copy.expand);assert.ok(text().includes(copy.loss));
  click(copy.detail);assert.ok(!text().includes(copy.supplement));
  click(game==='zenless'?copy.aRank:copy.four);assert.ok(text().includes('暂无符合条件'));
  click(copy.history);
 }
 click('音擎频段');assert.ok(text().includes('蜃炎梦火'));
 click('邦布频段');assert.ok(text().includes('梦游布'));
});
test('UID switches and archive values use text nodes, never HTML',()=>{
 const {window,click,nodes}=mount(),requests=[];
 window.WishFixture.postMessage=s=>requests.push(JSON.parse(s));
 click(copy.sync);click(copy.more);
 assert.deepEqual(requests.map(x=>x.action),['sync','more']);
 assert.ok(requests[0].revision>0);
 window.WishUI.navigate('resources','wishes');
 assert.equal(nodes.wishPage.hidden,true);
 assert.equal(requests.at(-1).action,'leave');
 assert.doesNotMatch(read('web/wishes.js'),/innerHTML|eval\(/);
});

test('Second row has only update and more',()=>{
 const {nodes,click,window}=mount();
 const rows=nodes.wishBar.children;
 assert.equal(rows.length,2);
 assert.deepEqual(rows[1].querySelectorAll('button').map(b=>b.textContent),['更新抽卡记录','更多']);
 const actions=[];
 window.WishFixture.postMessage=s=>actions.push(JSON.parse(s).action);
 for(const label of [copy.sync,copy.more])click(label);
 assert.deepEqual(actions,['sync','more']);
});

test('Empty archive keeps one button for each action and no legacy imports',()=>{
 const {nodes,window}=mount();
 const send=window.WishFixture.onmessage;
 send({data:JSON.stringify({model:{uid:'',game:'genshin'},revision:9,copy,busy:false,status:''})});
 const labels=nodes.wishPage.querySelectorAll('button').map(b=>b.textContent);
 assert.deepEqual(labels,[copy.genshin,copy.starrail,copy.zenless,copy.sync,copy.more]);
});
test('All three removed thumbnails use name fallback and are absent from preview data',()=>{
 const {window,click}=mount(),models=[];
 const send=window.WishFixture.onmessage;
 window.WishFixture.onmessage=event=>{models.push(JSON.parse(event.data).model);send(event)};
 click(copy.zenless);click('音擎频段');click('邦布频段');
 assert.deepEqual(models.map(m=>m.history[0].name),['挽昼','蜃炎梦火','梦游布']);
 for(const m of models)assert.ok([...m.history,...m.details].every(row=>!row.icon));
});
