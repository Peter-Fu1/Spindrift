// Run from the repository root or an extracted UI kit. Only static UI files are served.
const fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const root=path.resolve(__dirname,'../..'),port=Number(process.env.SPINDRIFT_PREVIEW_PORT||5527);
const types={'.js':'text/javascript','.css':'text/css','.html':'text/html','.mjs':'text/javascript','.json':'application/json','.webp':'image/webp','.png':'image/png'};
const files=new Map(),watch=[];
for(const dir of ['web','web/shared','tools/ui-preview','app/src/main/assets','app/src/main/assets/icons']){
 const folder=path.join(root,dir);
 for(const e of fs.readdirSync(folder,{withFileTypes:true})){
  if(!e.isFile()||!types[path.extname(e.name)]||dir==='app/src/main/assets'&&e.name!=='wish-text.json')continue;
  const full=path.join(folder,e.name);
  files.set('/'+dir+'/'+e.name,full);
  if(!dir.endsWith('/icons'))watch.push(full);
 }
}
const base='http://127.0.0.1:'+port;
const server=http.createServer((req,res)=>{
 res.setHeader('Cache-Control','no-store');
 const deny=()=>res.writeHead(404).end();
 if(req.method!=='GET'||req.headers.host!=='127.0.0.1:'+port||req.headers.origin&&req.headers.origin!==base)return deny();
 const name=req.url.split('?')[0];
 if(name==='/')return res.writeHead(302,{Location:'/tools/ui-preview/index.html?preview=1'}).end();
 if(name==='/revision')return res.end(watch.map(f=>fs.statSync(f,{throwIfNoEntry:false})?.mtimeMs||0).join(','));
 const file=files.get(name);if(!file)return deny();
 fs.readFile(file,(err,data)=>{
  if(err)return deny();
  res.setHeader('Content-Type',types[path.extname(file)]);
  if(name==='/tools/ui-preview/index.html'||name==='/tools/ui-preview/wishes.html')
   data=data.toString().replace('</body>','<script src="watch.js"></script></body>');
  res.end(data);
 });
});
server.on('error',e=>{console.error(e.message);process.exitCode=1});
server.listen(port,'127.0.0.1',()=>{
 console.log(base+'/tools/ui-preview/index.html?preview=1   Ctrl+C to stop');
 if(process.argv.includes('--open')&&process.platform==='win32')
  require('node:child_process').spawn('rundll32.exe',['url.dll,FileProtocolHandler',base+'/'],{windowsHide:true});
});
