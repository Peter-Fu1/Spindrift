/* Single production renderer for Android and the localhost fixture adapter. */
(()=>{
 'use strict';
 const $=id=>document.getElementById(id);
 const root=$('wishPage'),bar=$('wishBar'),status=$('wishStatus'),body=$('wishBody');
 const bridge=window.SpindriftWishes || window.WishFixture;
 let revision=0, m, t, busy=false, previous='resources', detail=false, expanded=false, shown=40;
 const send=(action,value='')=>bridge?.postMessage(JSON.stringify({action,value,revision}));
 function el(tag,cls='',value){
  const e=document.createElement(tag);
  if(cls)e.className=cls;
  if(value!=null)e.textContent=String(value);
  return e;
 }
 const div=(cls,value)=>el('div',cls,value);
 const note=v=>div('w-muted',v);
 function button(label,fn,selected,cls){
  const b=el('button',cls,label);b.type='button';
  if(selected!==undefined)b.setAttribute('aria-pressed',String(selected));
  b.onclick=()=>{if(!busy)fn()};return b;
 }
 function grid(cols,...items){
  const line=div('w-grid');line.style.setProperty('--cols',cols);line.append(...items);return line;
 }
 const tone=v=>v==='UP'?' w-up':v==='歪'?' w-off':'';
 function metrics(...pairs){
  return grid(pairs.length,...pairs.map(([label,n])=>{
   const c=div('w-cell');c.append(el('b','w-value'+tone(label),n??'—'),label);return c;
  }));
 }
 function art(v){
  const a=div('w-art',(v.name||v.item||'？').slice(0,1));a.dataset.tier=v.tier||'5';
  if(v.icon&&/^[a-z0-9_-]+\.(png|webp)$/i.test(v.icon)){
   const img=el('img');img.alt='';
   img.onload=()=>a.replaceChildren(img);
   img.src=(window.SpindriftWishes?'../icons/':'../app/src/main/assets/icons/')+v.icon;
  }
  return a;
 }
 function badge(line,v){
  if(!v.mark)return;
  const cls='w-badge'+tone(v.mark);
  line.append(v.hit?button(v.mark,()=>send('hit',v.hit),undefined,cls):el('span',cls,v.mark));
 }
 function historyRow(v){
  const row=div('w-row w-panel w-item'),info=div('w-grow'),line=div('w-row');
  if(!v.current)row.append(art(v));
  line.append(div('w-grow',v.name||v.item));
  if(m.limited&&!v.current)badge(line,v);
  const n=v.gap??v.visible;
  line.append(el('b','w-count',(v.gap==null?'≥':'')+n+' 抽'));
  const track=div('w-track'),fill=div();
  fill.style.width=Math.min(100,100*n/m.cap)+'%';
  fill.style.background=v.current?'var(--brand)':v.gap==null?'#8996ad':n<=45?'#39be9c':n<=70?'#d9ab51':'#e16a78';
  track.append(fill);info.append(line,track);
  if(!v.current)info.append(note(v.gap==null?t.unknown:v.date||t.supplement));
  else if(!m.history.length)info.append(note('仅可见范围'));
  row.append(info);return row;
 }
 function stats(high,mid){
  const fmt=k=>t[k].replace('{级}',high);
  const box=div('w-panel');
  box.append(metrics([fmt('pity'),m.pity],[fmt('mean'),m.mean],[fmt('ratio'),m.ratio]));
  if(m.limited){
   box.append(metrics(['UP',m.up],['歪',m.off],[fmt('upRate'),m.upRate]));
   if(m.unknown)box.append(note(m.unknown+' 次'+high+'待核，未计入 UP 占比'));
  }
  if(expanded){
   box.append(el('hr','divider'),metrics([(m.extra?'已知':'')+mid,m.four],[t.short,m.short],[t.long,m.long]));
   if(m.limited){
    box.append(metrics([t.upGap,m.upGap],[t.streak,m.streak],[t.wins,m.wins]),
     metrics([t.loss,m.up+m.off?m.loss+' 次':'—'],['小保底估算',m.openWins+' / '+m.openCount]));
    if(m.game==='genshin')box.append(note('四星 UP '+m.fourUp+' / '+(m.fourUp+m.fourOff)));
    box.append(note('小保底仅统计上次出金为UP角色、且在记录无缺失的情况下的样本'),
      note(m.pool==='302'?'武器池只能标定常驻武器为歪（无法获取当期定轨选择）':m.pool==='301'?'角色活动 I、II 合并统计，暂不支持自动统计捕获明光':'优先采用导入或手动判定，其余按已知物品推定'));
   }
   box.append(note('准确记录 '+m.real+' 条 · 补录 '+m.extra+' 条 · 已知间隔 '+m.gaps+' 个'));
  }
  box.append(button(expanded?t.collapse:t.expand,()=>{expanded=!expanded;paint()},expanded,'w-full'));
  return box;
 }
 function paint(){
  bar.replaceChildren(grid(3,...['genshin','starrail','zenless'].map(g=>button(t[g],()=>send('game',g),m.game===g))),
   grid(2,...['sync','more'].map(k=>button(t[k],()=>send(k)))));
  body.replaceChildren();
  if(!m.uid){
   body.append(div('w-title','导入你的第一份抽卡记录'),note('点击「更新抽卡记录」，使用游戏历史链接或导入 UIGF、SRGF、历史出金合并 JSON 和本机备份。游戏和 UID 分开保存。'));return;
  }
  const z=m.game==='zenless',high=z?t.sRank:t.five,mid=z?t.aRank:t.four;
  const card=div('w-panel');
  const header=div('w-row');
  header.append(button('UID '+m.uid+' ▾',()=>send('uid'),undefined,'w-grow'));
  card.append(header,note(t.dates+'  '+m.from+' 至 '+m.to),
   metrics([m.estimated?t.estimated:t.total,m.total],[high,m.high],[(m.estimated?'已知':'')+mid,m.mid],[t.pending,m.pending]));
  if(m.estimated)card.append(note(t.note));
  body.append(card,grid(3,...m.pools.map(p=>button(p.name,()=>send('pool',p.key),p.key===m.pool))),
    div('w-title',m.pools.find(p=>p.key===m.pool).name+' · '+m.count+' 抽 / '+m.history.length+' 次'+high));
  if(m.conflict)body.append(div('w-off','逐抽与补录边界不符，暂停计入冲突部分。'));
  const actions=[];
  if(!m.conflict)actions.push(button(t.append,()=>send('append')));
  if(m.saved)actions.push(button(t.manage,()=>send('manage')));
  if(actions.length)body.append(grid(actions.length,...actions));
  body.append(m.real||m.history.length?stats(high,mid):note('该池暂无记录'));
  body.append(grid(2,...[false,true].map(d=>button(d?t.detail:t.history,()=>{detail=d;paint()},d===detail))));
  if(detail){
   const tier=k=>({'5':high,'4':mid,'3':z?'B级':'三星'})[k]||t.pending;
   body.append(grid(4,...['','5','4','3'].map(k=>button(k?tier(k):t.all,()=>send('rank',k),k===m.rank))));
   for(const v of m.details){
    const row=div('w-row w-panel w-item'),info=div('w-grow',v.name||v.item);
    info.append(note(tier(v.tier)+(v.pending?' · '+t.pending:'')+' · '+v.time));
    row.append(art(v),info);badge(row,v);row.append(note(v.pool));body.append(row);
   }
   if(!m.size)body.append(note('暂无符合条件的记录'));
   else{
    const page=m.start/40;
    body.append(grid(3,m.start?button(t.prev,()=>send('page',String(page-1))):'',
     note((m.start+1)+'–'+(m.start+m.details.length)+' / '+m.size),
     m.start+40<m.size?button(t.next,()=>send('page',String(page+1))):''));
   }
  }else{
   if(m.pity)body.append(historyRow({current:true,gap:m.pity,name:t.current}));
   for(const e of m.history.slice(0,shown))body.append(historyRow(e));
   if(m.history.length>shown)body.append(button('更多'+high,()=>{shown+=40;paint()},undefined,'w-full'));
   if(m.history.some(e=>e.hit))body.append(note('点按判定标签查看当期名单。'));
  }
 }
 function receive({data}){
  const msg=JSON.parse(data);
  if(msg.open){document.querySelector('[data-page="wishes"]').click();return}
  if(root.hidden)return;
  busy=msg.busy;status.textContent=msg.status;
  if(msg.model){
   const next=msg.model;
   if(m?.game!==next.game||m?.uid!==next.uid){detail=expanded=false;window.scrollTo(0,0)}
   if(m?.pool!==next.pool||m?.uid!==next.uid)shown=40;
   const paging=m&&m.start!==next.start;
   m=next;t=msg.copy;revision=msg.revision;paint();
   if(paging&&detail)body.querySelector('.w-item')?.scrollIntoView({block:'center'});
  }
  root.querySelectorAll('button').forEach(b=>b.disabled=busy);
 }
 window.WishUI={
  navigate(next,old){
   root.hidden=next!=='wishes';
   if(root.hidden){send('leave');return}
   if(old!=='wishes')previous=old;
   window.scrollTo(0,0);
   if(!bridge){status.textContent='请使用 Spindrift 或本地预览工具打开';return}
   send('open');
  },
  back(){
   if(root.hidden)return false;
   document.querySelector('[data-page="'+previous+'"]').click();return true;
  }
 };
 if(bridge){bridge.onmessage=receive;window.addEventListener('load',()=>send('ready'))}
})();
