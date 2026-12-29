// Fixtures only. This file is not packaged. All UI is rendered by web/wishes.js.
(()=>{
 const data=document.documentElement.dataset;
 if(!data.wishCopy||window.HoYoNative||window.SpindriftWishes)return;
 const copy=JSON.parse(data.wishCopy);
 const gamePools={
  genshin:{301:'角色活动',302:'武器活动',200:'常驻',500:'集录',100:'新手'},
  starrail:{11:'角色活动',12:'光锥活动',21:'角色联动',22:'光锥联动',1:'群星跃迁',2:'始发跃迁'},
  zenless:{2:'独家频段',3:'音擎频段',5:'邦布频段',1:'常驻频段',102:'独家重映',103:'音擎回响'}
 };
 const order={genshin:[301,302,200,500,100],starrail:[11,12,21,22,1,2],zenless:[2,3,5,1,102,103]};
 const art={genshin:['芙宁娜','10000089'],starrail:['愿虹光永驻天空','hsr23042'],zenless:['挽昼']};
 let game='genshin',pool='301',rank='',revision=0;
 // Preserve the selected game and pool through preview hot reloads.
 const host=window.parent;
 if(host){
  const params=new URL(host.location.href).searchParams;
  if(Object.hasOwn(order,params.get('game')))game=params.get('game');
  pool=String(order[game].find(k=>String(k)===params.get('pool'))??order[game][0]);
 }
 const emit=value=>window.WishFixture.onmessage({data:JSON.stringify(value)});
 window.WishFixture={postMessage(raw){
  const {action,value}=JSON.parse(raw);
  if(action==='ready'){if(data.wishPreview)emit({open:true});return}

  if(action==='game'){game=value;pool=String(order[game][0]);rank=''}
  if(action==='pool')pool=value;
  if(action==='rank')rank=value;
  if(host){
   const url=new URL(host.location.href);
   if(action==='leave')url.searchParams.delete('page');
   else url.searchParams.set('page','wishes');
   url.searchParams.set('game',game);url.searchParams.set('pool',pool);
   host.history.replaceState(null,'',url);
  }
  if(action==='leave')return;
  const [name,file]=game==='zenless'&&pool==='3'?['蜃炎梦火']:
   game==='zenless'&&pool==='5'?['梦游布']:art[game];
  const limited=order[game].indexOf(Number(pool))<2;
  const history=[27,65,77].map((gap,i)=>({name,icon:file?file+'.webp':null,date:i===2?null:'2026-12-28',gap,mark:i===1?'歪':'UP'}));
  const details=history.slice(0,2).map(v=>({...v,tier:'5',time:'2026-12-28 10:00:00',pool})).filter(v=>!rank||v.tier===rank);
  const model={game,pool,rank,uid:'100000001',pools:order[game].map(k=>({key:String(k),name:gamePools[game][k]})),
   estimated:true,from:'2026-11-28',to:'2026-12-28',total:189,high:3,mid:12,pending:0,saved:true,
   count:189,real:112,extra:1,cap:90,pity:20,mean:'56.3',ratio:'1.6%',up:2,off:1,upRate:'66.7%',
   four:12,short:27,long:77,gaps:3,upGap:'142',streak:1,wins:'0%',loss:1,openWins:0,openCount:1,
   fourUp:8,fourOff:4,details,start:0,size:details.length,history,limited};
  emit({model,revision:++revision,copy,busy:false,status:['open','game','pool','rank'].includes(action)?
   '预览示例 · 数据与物品仅供排版':'该操作需要在 Android 中使用'});
 }};
})();
