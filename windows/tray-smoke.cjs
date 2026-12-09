'use strict';
const {spawn}=require('node:child_process'),assert=require('node:assert/strict'),net=require('node:net'),os=require('node:os'),path=require('node:path'),readline=require('node:readline');
const {allowedAddress}=require('./server.cjs');
const rows=Object.entries(os.networkInterfaces()).flatMap(([name,list])=>list.filter(x=>x.family==='IPv4'&&!x.internal&&allowedAddress(x.address)).map(x=>({name,ip:x.address})));
const owner=rows.find(a=>/wi.fi|wireless|wlan/i.test(a.name))||rows[0];
(async()=>{
 if(!owner){console.log('Tray session integration skipped: no LAN IPv4.');return;}
 const free=await new Promise(resolve=>{const s=net.createServer();s.once('error',()=>resolve(false));s.listen(8765,owner.ip,()=>s.close(()=>resolve(true)));});
 if(!free){console.log('Tray session integration skipped: port in use; existing session untouched.');return;}
 const proc=spawn(process.execPath,[path.join(__dirname,'server.cjs'),'--host',owner.ip],{windowsHide:true,env:{...process.env,JARVIS_TRAY:'1'},stdio:['pipe','pipe','pipe']});
 const stop=setTimeout(()=>proc.kill(),6500);
 let code=false,qr=false;
 readline.createInterface({input:proc.stdout}).on('line',line=>{
  if(/^SHORT [A-Z0-9]{6}$/.test(line))code=true;
  if(/^QR [01/]+$/.test(line))qr=true;
  if(code&&qr&&!proc.stdin.destroyed&&!proc.stdin.writableEnded) proc.stdin.end('stop\n');
 });
 const status=await new Promise(resolve=>proc.once('exit',resolve)); clearTimeout(stop);
 assert.equal(status,0);assert.equal(code&&qr,true);
 console.log('Tray protocol provided QR and compact code, then stopped cleanly.');
})().catch(err=>{console.error(err.message);process.exitCode=1;});
