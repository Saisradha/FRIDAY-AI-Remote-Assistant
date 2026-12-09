'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs/promises'),path=require('node:path'),os=require('node:os');
const {randomBytes,createCipheriv,createDecipheriv}=require('node:crypto');
const {dpapi,openVault}=require('./trusted-vault.cjs'),{localCertificate,serverFor}=require('./server.cjs');
const binding={host:'100.64.10.1',peer:'100.64.10.2',hostId:'laptop',peerId:'phone',owner:42};

test('trusted mesh vault encryption fixture retains the binding, fingerprint and token across reopen',async t=>{
 const dir=await fs.mkdtemp(path.join(os.tmpdir(),'friday-trust-fixture-'));
 t.after(()=>fs.rm(dir,{recursive:true,force:true}));
 // Only the filesystem fixture substitutes encryption. Production uses per-user Windows DPAPI.
 const key=randomBytes(32);
 async function protect(bytes,decrypt=false){
   if(decrypt){
     const decipher=createDecipheriv('aes-256-gcm',key,bytes.subarray(0,12));
     decipher.setAuthTag(bytes.subarray(12,28));
     return Buffer.concat([decipher.update(bytes.subarray(28)),decipher.final()]);
   }
   const iv=randomBytes(12),cipher=createCipheriv('aes-256-gcm',key,iv);
   const ciphertext=Buffer.concat([cipher.update(bytes),cipher.final()]);
   return Buffer.concat([iv,cipher.getAuthTag(),ciphertext]);
 }
 const file=path.join(dir,'test.dpapi'),vault=openVault(file,protect),tls=await localCertificate(binding.host,{durable:true}),token=randomBytes(32);
 assert.equal(await vault.read(binding),null);
 await vault.write(binding,tls,Buffer.from(token));
 const encrypted=await fs.readFile(file);
 assert.equal(encrypted.includes(token.toString('hex')),false);
 assert.equal(encrypted.includes('BEGIN PRIVATE KEY'),false);
 const restarted=await openVault(file,protect).read({...binding});
 assert.deepEqual(restarted.token,token);
 assert.equal(restarted.tls.fingerprint,tls.fingerprint);
 await assert.rejects(()=>vault.read({...binding,peerId:'replacement'}),/does not match/);
 await assert.rejects(()=>vault.write(binding,tls,randomBytes(32)),{code:'EEXIST'});
 assert.equal(await vault.forget(),true);
 assert.equal(await vault.read(binding),null);
});

test('Windows CurrentUser DPAPI smoke (run in the regular signed-in Windows console)',{
 skip:process.platform!=='win32'||process.env.FRIDAY_TEST_DPAPI!=='1',
},async()=>{
 const sample=randomBytes(32),encrypted=await dpapi(sample);
 assert.notDeepEqual(encrypted,sample);
 assert.deepEqual(await dpapi(encrypted,true),sample);
});

test('only admitted authenticated status calls durable pair acknowledgement',async t=>{
 const https=require('node:https'),tls=await localCertificate('127.0.0.1'),token=randomBytes(32);
 let attempts=0,permit=false;
 const server=serverFor(tls,token,()=>{},true,null,null,null,null,()=>false,{},()=>permit,async()=>{if(++attempts===1)throw new Error('fixture');});
 await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve));
 t.after(()=>new Promise(resolve=>server.close(resolve)));
 function request(value){
   return new Promise((resolve,reject)=>{
     const req=https.get({host:'127.0.0.1',port:server.address().port,path:'/v1/status',ca:tls.cert,
       headers:value?{Authorization:'Bearer '+value.toString('hex')}:{}},res=>{res.resume();res.on('end',()=>resolve(res.statusCode));});
     req.on('error',reject);
   });
 }
 assert.equal(await request(token),403);permit=true;
 assert.equal(await request(null),401);assert.equal(attempts,0);
 assert.equal(await request(token),503);assert.equal(await request(token),200);assert.equal(attempts,2);
});
