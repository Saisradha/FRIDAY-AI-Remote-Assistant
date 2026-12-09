'use strict';
const test=require('node:test'), assert=require('node:assert/strict'), https=require('node:https');
const {createHmac}=require('node:crypto');
const {credentials}=require('./pairing.cjs');
const {localCertificate,serverFor}=require('./server.cjs');
test('32-symbol code yields the IP and a 128-bit secret; fresh proof is tied to nonce and TLS identity',async()=>{
 const host='192.168.1.10', key=Buffer.from('00112233445566778899aabbccddeeff','hex'), nonce='f0'.repeat(32);
 const tls=await localCertificate('127.0.0.1'), p=credentials(host,tls.fingerprint,Buffer.from(key));
 const abc='0123456789ABCDEFGHJKMNPQRSTVWXYZ';
 assert.match(p.code,/^(?:[0-9A-Z]{4}-){7}[0-9A-Z]{4}$/);
 const bits=[...p.code.replaceAll('-','')].map(c=>abc.indexOf(c).toString(2).padStart(5,'0')).join('');
 const decoded=Buffer.from(bits.match(/.{8}/g).map(b=>parseInt(b,2)));
 assert.equal([...decoded.subarray(0,4)].join('.'),host);
 assert.equal(decoded.subarray(4).toString('hex'),key.toString('hex'));
 const mac=(msg)=>createHmac('sha256',key).update(msg,'ascii').digest('hex');
 assert.equal(p.token.toString('hex'),mac('JarvisLink token v1'));
 const s=serverFor(tls,p.token,()=>{},true,null,p);
 await new Promise(resolve=>s.listen(0,'127.0.0.1',resolve));
 const read=(path,token)=>new Promise((resolve,reject)=>{
  const headers=token?{Authorization:'Bearer '+token}:{};
  https.get({host:'127.0.0.1',port:s.address().port,ca:tls.cert,path,headers},r=>{
   let data='';r.on('data',c=>data+=c);r.on('end',()=>resolve([r.statusCode,JSON.parse(data)]));
  }).on('error',reject);
 });
 try {
  const proof=(await read('/v1/pair/'+nonce))[1].message;
  assert.equal(proof,tls.fingerprint+':'+mac('JarvisLink proof v1:'+host+':'+tls.fingerprint+':'+nonce));
  assert.notEqual((await read('/v1/pair/'+'f1'.repeat(32)))[1].message,proof);
  assert.equal((await read('/v1/pair/'+nonce+'z'))[0],401);
  assert.equal((await read('/v1/status'))[0],401);
  assert.equal((await read('/v1/status',proof.split(':')[1]))[0],401);
  assert.equal((await read('/v1/status',mac('JarvisLink token v1')))[0],200);
 }finally{await new Promise(resolve=>s.close(resolve));p.dispose();}
 assert.equal(p.token.toString('hex'),'0'.repeat(64));
});
