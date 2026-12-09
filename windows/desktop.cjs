'use strict';
const {spawn}=require('node:child_process');
const path=require('node:path');
const readline=require('node:readline');
const coord=(v)=>Number.isInteger(v)&&v>=0&&v<=10000;
function encode(b) {
  if(!b || typeof b!=='object' || Array.isArray(b)) return null;
  const n=Object.keys(b).length;
  if(['tap','right','double','scroll'].includes(b.kind)&&coord(b.x)&&coord(b.y)) {
    if(b.kind==='scroll' && n===4 && [1,-1].includes(b.direction)) return ['scroll',b.x,b.y,b.direction].join(' ');
    if(b.kind!=='scroll' && n===3) return [b.kind,b.x,b.y,0].join(' ');
  }
  if(n===5&&b.kind==='drag'&&coord(b.x)&&coord(b.y)&&coord(b.toX)&&coord(b.toY)&&
       (b.x!==b.toX||b.y!==b.toY)) return ['drag',b.x,b.y,b.toX,b.toY].join(' ');
  if(n===2&&b.kind==='key'&&['enter','escape','tab','backspace','left','up','right','down','home','end',
      'pageup','pagedown','selectall','copy','paste','find','address','back','forward','parent','switch','explorer'].includes(b.key)) return 'key '+b.key;
  if(n===2&&b.kind==='text'&&typeof b.text==='string'&&b.text.length>=1&&b.text.length<=120&&!/[\x00-\x1f\x7f-\x9f]/.test(b.text)) return 'text '+Buffer.from(b.text).toString('base64');
  return null;
}
function makeDesktop(){
  let child=null, pending=null, stopped=false;
  const terminate=()=>{
    const proc=child; child=null;
    if(!proc)return;
    // EOF lets a bounded drag finish its finally mouse-up before the helper exits.
    try { proc.stdin.end(); } catch {}
    const fallback=setTimeout(()=>{ if(proc.exitCode===null&&proc.signalCode===null)proc.kill(); },750);
    fallback.unref();
    proc.once('exit',()=>clearTimeout(fallback));
  };
  function settle(error,value){
    if(!pending)return;
    const p=pending; pending=null;clearTimeout(p.timer);
    if(error)p.reject(error);else p.resolve(value);
  }
  function run(line){
    if(stopped||pending)return Promise.reject(new Error('Desktop helper unavailable or busy.'));
    if(!child){
      const proc=spawn(path.join(__dirname,'DesktopHelper.exe'),[],{windowsHide:true,stdio:['pipe','pipe','ignore']});
      child=proc;
      const fail=()=>{if(child===proc){child=null;settle(new Error('Desktop helper stopped.'));}};
      proc.once('error',fail);proc.once('exit',fail);proc.stdin.on('error',fail);
      readline.createInterface({input:proc.stdout}).on('line',(value)=>{if(child===proc)settle(null,value);});
    }
    return new Promise((resolve,reject)=>{
      pending={resolve,reject,timer:setTimeout(()=>{terminate();settle(new Error('Desktop helper timed out.'));},3000)};
      child.stdin.write(line+'\n');
    });
  }
  return {run, stop(){stopped=true;terminate();settle(new Error('Session stopped.'));}};
}
module.exports={encode,makeDesktop};
