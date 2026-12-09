'use strict';
const assert=require('node:assert/strict'), test=require('node:test'), https=require('node:https');
const {randomBytes}=require('node:crypto');
const {localCertificate,serverFor}=require('./server.cjs');
test('FRIDAY exposes files only after pairing, per-session opt-in and matching network',async()=>{
 const tls=await localCertificate('127.0.0.1'),token=randomBytes(32);
 let calls=0;
 async function checks(fileAllowed,networkAllowed,want) {
  const handler=async(_q,r)=>{calls++;r.writeHead(200);r.end('fixture');return true;};
  const server=serverFor(tls,token,async()=>{},true,null,null,null,fileAllowed?handler:null,()=>networkAllowed);
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const get=(pass)=>new Promise((resolve,reject)=>{
   const headers=pass?{Authorization:'Bearer '+token.toString('hex')}:{};
   const request=https.get({hostname:'127.0.0.1',port:server.address().port,path:'/v1/files/roots',ca:tls.cert,headers},r=>{r.resume();r.on('end',()=>resolve(r.statusCode));});
   request.on('error',reject);
  });
  try{assert.equal(await get(false),401);assert.equal(await get(true),want);}
  finally{await new Promise(resolve=>server.close(resolve));}
 }
 await checks(false,true,403);await checks(true,false,403);await checks(true,true,200);assert.equal(calls,1);
});
