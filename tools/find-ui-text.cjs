// Offline text locator. Search only project UI sources, never user files or build output.
const fs=require('node:fs'),path=require('node:path');
const root=path.resolve(__dirname,'..');
const sources=[];
function scan(dir,accept){
 const entries=fs.readdirSync(path.join(root,dir),{withFileTypes:true});
 for(const entry of entries){
  const file=dir+'/'+entry.name;
  if(entry.isDirectory())scan(file,accept);
  else if(entry.isFile()&&accept.test(file))sources.push(file);
 }
}
scan('web',/\.(html|js|mjs|css)$/);
sources.unshift('app/src/main/assets/wish-text.json','app/src/main/AndroidManifest.xml');
scan('app/src/main/java',/\.(kt|java)$/);
scan('app/src/main/res',/\/values[^/]*\/.*\.xml$/);
function search(raw){
 const tokens=raw.trim().split(/\s+/).filter(Boolean).map(t=>t.toLowerCase());
 if(!tokens.length)return;
 let hits=0;
 for(const file of sources){
  const lines=fs.readFileSync(path.join(root,file),'utf8').split(/\r?\n/);
  for(const [index,line] of lines.entries()){
   const low=line.toLowerCase();
   if(!tokens.every(t=>low.includes(t)))continue;
   let start=0;
   while(start<low.length){
    const pos=low.indexOf(tokens[0],start);
    if(pos<0)break;
    const sample=line.slice(Math.max(pos-38,0),pos+tokens[0].length+48).trim();
    console.log(file+':'+(index+1)+':'+(pos+1)+'\n    '+sample);
    hits++;start=pos+tokens[0].length;
   }
  }
 }
 console.log(hits?'共找到 '+hits+' 处。VS Code 用 Ctrl+P 输入 文件名:行号:列号。':
   '没有命中。去掉 UID、数字、时间或标点，改搜连续的固定文字。星级标签可搜 {级} 或键名。');
}
const query=process.argv.slice(2).join(' ');
if(query)search(query);
else{
 const rl=require('node:readline').createInterface({input:process.stdin,output:process.stdout});
 rl.setPrompt('请输入界面文字或控件 ID，回车查找，空行退出 > ');
 rl.prompt();
 rl.on('line',line=>{if(!line.trim())return rl.close();search(line);rl.prompt()});
}
