'use strict';
const test=require('node:test');const assert=require('node:assert/strict');const https=require('node:https');const {randomBytes}=require('node:crypto');
const {encode}=require('./desktop.cjs');const {localCertificate,serverFor}=require('./server.cjs');
test('desktop input allows only defined gestures, safe keys and bounded literal text',()=>{
 assert.equal(encode({kind:'tap',x:0,y:10000}),'tap 0 10000 0');
 assert.equal(encode({kind:'scroll',x:5000,y:5000,direction:-1}),'scroll 5000 5000 -1');
 assert.equal(encode({kind:'text',text:'Hello!'}),'text SGVsbG8h');
 assert.equal(encode({kind:'drag',x:1,y:200,toX:400,toY:10000}),'drag 1 200 400 10000');
 assert.equal(encode({kind:'key',key:'address'}),'key address');
 assert.equal(encode({kind:'drag',x:1,y:2,toX:1,toY:2}),null);
 assert.equal(encode({kind:'drag',x:1,y:2,toX:10001,toY:3}),null);
 assert.equal(encode({kind:'drag',x:1,y:2,toX:8,toY:3,duration:100}),null);
 assert.equal(encode({kind:'key',key:'ctrl+alt+del'}),null);
 for(const b of [{kind:'shell'},{kind:'tap',x:-1,y:4},{kind:'tap',x:1,y:1,extra:1},{kind:'key',key:'win'},{kind:'text',text:'a\nb'},{kind:'text',text:'x'.repeat(121)}])assert.equal(encode(b),null);
});
test('desktop is off by default; TLS token gates screen and input',async()=>{
 const tls=await localCertificate('127.0.0.1');const token=randomBytes(32);const calls=[];
 const helper={run:async(line)=>{calls.push(line);return line==='view'?'JPEG /9j/2Q==':'OK';}};
 async function run(desktop){
  const s=serverFor(tls,token,()=>{},true,desktop);
  await new Promise(resolve=>s.listen(0,'127.0.0.1',resolve));
  async function req(url,body=null,auth=true){
   const headers={};if(auth)headers.Authorization='Bearer '+token.toString('hex');
   const payload=body&&JSON.stringify(body);
   if(payload){headers['Content-Type']='application/json';headers['Content-Length']=Buffer.byteLength(payload);}
   return new Promise((resolve,reject)=>{
    const r=https.request({hostname:'127.0.0.1',port:s.address().port,path:url,method:payload?'POST':'GET',ca:tls.cert,headers},resp=>{
     let data=[];resp.on('data',c=>data.push(c));resp.on('end',()=>resolve([resp.statusCode,Buffer.concat(data),resp.headers]));});
    r.on('error',reject);r.end(payload||undefined);
   });
  }
  try{
   assert.equal((await req('/v1/screen',null,false))[0],401);
   const frame=await req('/v1/screen');assert.equal(frame[0],desktop?200:403);
   if(desktop){assert.equal(frame[1].toString('hex'),'ffd8ffd9');assert.equal(frame[2]['cache-control'],'no-store');}
   assert.equal((await req('/v1/input',{kind:'tap',x:30,y:40},false))[0],401);
   assert.equal((await req('/v1/input',{kind:'tap',x:30,y:40}))[0],desktop?200:403);
   assert.equal((await req('/v1/input',{kind:'tap',x:-1,y:2}))[0],desktop?400:403);
   assert.equal((await req('/v1/input',{kind:'drag',x:20,y:30,toX:40,toY:50},false))[0],401);
   assert.equal((await req('/v1/input',{kind:'drag',x:20,y:30,toX:40,toY:50}))[0],desktop?200:403);
   assert.equal((await req('/v1/input',{kind:'key',key:'address'}))[0],desktop?200:403);
  }finally{await new Promise(resolve=>s.close(resolve));}
 }
 await run(null);await run(helper);assert.deepEqual(calls,['view','tap 30 40 0','drag 20 30 40 50','key address']);
});
