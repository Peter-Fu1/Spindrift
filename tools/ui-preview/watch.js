(()=>{let old='';setInterval(async()=>{try{
 const r=await fetch('/revision',{cache:'no-store'});if(!r.ok)return;
 const v=await r.text();if(old&&v!==old)location.reload();old=v;
}catch{}},600)})();