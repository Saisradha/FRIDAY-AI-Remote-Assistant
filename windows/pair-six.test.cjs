'use strict';
const assert=require('node:assert/strict'),test=require('node:test'),{createHash}=require('node:crypto');
const {addressCode,createShort}=require('./pair-six.cjs');
const fp='ab'.repeat(32), phone='20'.repeat(32), diff='21'.repeat(32), token=Buffer.alloc(32,80);
const hash=s=>createHash('sha256').update(s,'ascii').digest('hex');
const chars='0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const codeToN=s=>[...s].reduce((n,c)=>n*32+chars.indexOf(c),0);
const laptop=(time,notices)=>createShort('192.168.1.55',fp,token,s=>notices.push(s),time);
const req=(s,route,ip='192.168.1.80')=>s.handle('/v1/pair6/'+route,ip);
test('six characters contain LAN locator; RFC1918 boundaries do not overlap',()=>{
 for(const ip of ['10.0.0.1','10.255.255.254','172.16.0.1','172.31.255.254','192.168.0.1','192.168.255.254']){
  const c=addressCode(ip,29);assert.equal(c.length,6);assert.equal(codeToN(c)&31,29);
 }
 assert.equal(codeToN(addressCode('10.255.255.255',31))+1,codeToN(addressCode('172.16.0.0',0)));
 assert.equal(codeToN(addressCode('172.31.255.255',31))+1,codeToN(addressCode('192.168.0.0',0)));
});
test('no credential without matching commitment, same peer and explicit Windows approval',()=>{
 let t=1000; const notices=[],s=laptop(()=>t,notices);
 const wrong=hash('JL commit v1:'+'aa'.repeat(32)+':'+phone);
 const [badId]=req(s,'start/'+s.code+'/'+wrong)[2].split(':');
 assert.equal(req(s,'reveal/'+badId+'/'+phone)[0],409);
 assert.equal(s.decide('approve',badId),false);
 t+=61000;s.expire();
 const good=hash('JL commit v1:'+fp+':'+phone);
 const [id,nonce]=req(s,'start/'+s.code+'/'+good)[2].split(':');
 assert.equal(req(s,'start/'+s.code+'/'+good)[0],409);
 assert.equal(req(s,'reveal/'+id+'/'+diff)[0],409);
 assert.equal(req(s,'reveal/'+id+'/'+phone,'192.168.1.81')[0],409);
 assert.equal(s.decide('approve',id),false);
 assert.equal(req(s,'reveal/'+id+'/'+phone)[2],'pending');
 const v=notices.find(x=>x.startsWith('VERIFY ')).split(' ')[2];
 assert.equal(codeToN(v),parseInt(hash('JL verify v1:'+fp+':'+id+':'+phone+':'+nonce).slice(0,8),16)>>>2);
 assert.equal(req(s,'wait/'+id+'/'+phone)[2],'pending');
 assert.equal(s.decide('approve',id),true);
 assert.equal(req(s,'wait/'+id+'/'+phone)[2],token.toString('hex'));
 assert.equal(req(s,'wait/'+id+'/'+phone)[0],409);
});
test('declined requests never release a token',()=>{
 const s=laptop(()=>100,[]), [id]=req(s,'start/'+s.code+'/'+hash('JL commit v1:'+fp+':'+phone))[2].split(':');
 req(s,'reveal/'+id+'/'+phone);assert.equal(s.decide('deny',id),true);
 assert.equal(req(s,'wait/'+id+'/'+phone)[0],409);
});
