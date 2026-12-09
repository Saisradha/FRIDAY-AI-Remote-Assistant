'use strict';
const assert=require('node:assert/strict');
const {test}=require('node:test');
const http=require('node:http');
const {createPhonePreview}=require('./phone-preview.cjs');

// An 8x8 solid cyan test frame, not a screenshot or user file.
const cyan=Buffer.from('/9j/4AAQSkZJRgABAQEAeAB4AAD/2wBDAAMCAgMCAgMDAwMEAwMEBQgFBQQEBQoHBwYIDAoMDAsKCwsNDhIQDQ4RDgsLEBYQERMUFRUVDA8XGBYUGBIUFRT/2wBDAQMEBAUEBQkFBQkUDQsNFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBT/wAARCAAIAAgDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwD6Iooor9zP8qj/2Q==','base64');
test('opt-in phone preview accepts a small JPEG and expires consent when the viewer closes',async t=>{
  const lines=[];
  const receiver=createPhonePreview(line=>lines.push(line));
  const server=http.createServer(async(req,res)=>{
    if(!await receiver.handle(req,res))res.writeHead(404).end();
  });
  await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve));
  t.after(()=>new Promise(resolve=>server.close(resolve)));
  async function get(action,body,nonce,mime='image/jpeg'){
    const asPost=body!==undefined;
    const headers=asPost?{'Content-Type':mime,'Content-Length':body.length,'X-Friday-Preview':nonce}:{};
    return new Promise((resolve,reject)=>{
      const req=http.request({host:'127.0.0.1',port:server.address().port,path:'/v1/phone-preview/'+action,
        method:asPost?'POST':'GET',headers},res=>{
        const chunks=[];
        res.on('data',b=>chunks.push(b));
        res.on('end',()=>resolve({status:res.statusCode,text:Buffer.concat(chunks).toString('ascii')}));
      });
      req.on('error',reject);req.end(body);
    });
  }
  assert.equal((await get('ready')).status,409);
  receiver.setEnabled(true);
  const first=await get('ready');
  assert.equal(first.status,200);
  assert.match(first.text,/^[0-9a-f]{32}$/);
  assert.equal((await get('frame',cyan,'0'.repeat(32))).status,409);
  assert.equal((await get('frame',Buffer.alloc(96*1024+1),first.text)).status,413);
  assert.equal((await get('frame',cyan,first.text,'application/octet-stream')).status,415);
  assert.equal((await get('frame',cyan,first.text)).status,204);
  assert.deepEqual(lines,['PHONEFRAME '+cyan.toString('base64')]);
  assert.equal((await get('frame',cyan,first.text)).status,429);
  receiver.setEnabled(false);receiver.setEnabled(true);
  const second=await get('ready');
  assert.notEqual(first.text,second.text);
  assert.equal((await get('frame',cyan,first.text)).status,409);
  assert.equal((await get('frame',Buffer.alloc(24),second.text)).status,400);
  assert.equal((await get('stop',Buffer.alloc(0),second.text)).status,204);
  const third=await get('ready');
  assert.equal(third.status,200);
  assert.notEqual(third.text,second.text);
  assert.equal((await get('frame',cyan,second.text)).status,409);
  receiver.setEnabled(false);
  assert.equal((await get('ready')).status,409);
  assert.deepEqual(lines,['PHONEFRAME '+cyan.toString('base64'),'PHONEPREVIEW STOPPED']);
});

test('HTTPS phone preview requires an authorized session and matching local network',async t=>{
  const https=require('node:https');
  const {randomBytes}=require('node:crypto');
  const {localCertificate,serverFor}=require('./server.cjs');
  const token=randomBytes(32);
  const tls=await localCertificate('127.0.0.1');
  const receiver=createPhonePreview(()=>{});
  receiver.setEnabled(true);
  let onLocalNetwork=false;
  const server=serverFor(tls,token,()=>{},true,null,null,null,null,()=>onLocalNetwork,{preview:receiver});
  await new Promise((resolve,reject)=>server.once('error',reject).listen(0,'127.0.0.1',resolve));
  t.after(()=>new Promise(resolve=>server.close(resolve)));
  async function ready(bearer){
    return new Promise((resolve,reject)=>{
      const req=https.get({host:'127.0.0.1',port:server.address().port,path:'/v1/phone-preview/ready',
        ca:tls.cert,headers:bearer?{Authorization:'Bearer '+bearer}:{}},res=>{
        res.resume();res.on('end',()=>resolve(res.statusCode));
      });
      req.on('error',reject);
    });
  }
  assert.equal(await ready(null),401);
  assert.equal(await ready(token.toString('hex')),403);
  onLocalNetwork=true;
  assert.equal(await ready(token.toString('hex')),200);
  receiver.setEnabled(false);
  assert.equal(await ready(token.toString('hex')),409);
});
