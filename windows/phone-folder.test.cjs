'use strict';
const assert=require('node:assert/strict');
const test=require('node:test');
const {Readable}=require('node:stream');
const {makePhoneFolder}=require('./phone-folder.cjs');

async function call(folder,method,data,headers,url='/v1/phone-folder'){
  const body=data===undefined?null:Buffer.isBuffer(data)?data:Buffer.from(typeof data==='string'?data:JSON.stringify(data),'utf8');
  const req=Readable.from(body?[body]:[]);
  Object.assign(req,{method,url,headers:{
    ...(body&&{'content-type':'application/json','content-length':String(body.length)}),
    ...headers,
  }});
  const seen={};
  const res={writeHead(status,meta){seen.status=status;seen.meta=meta;this.headersSent=true;},
    end(payload){seen.data=payload?JSON.parse(payload.toString('utf8')):null;}};
  seen.handled=await folder.handle(req,res);
  return seen;
}
const item={name:'synthetic 🎵.txt',kind:'file',size:52};
const payload=(nonce,entries=[item])=>({nonce,entries,truncated:false});

test('only publishes explicitly window-enabled, current, one-shot phone folder summaries',async()=>{
  const lines=[],folder=makePhoneFolder(line=>lines.push(line));
  assert.equal((await call(folder,'GET')).status,409);
  assert.equal((await call(folder,'GET',undefined,{},'/other')).handled,false);
  folder.setOpen(true);
  const first=(await call(folder,'GET')).data.nonce;
  folder.setOpen(false);
  assert.equal((await call(folder,'POST',payload(first))).status,409);
  folder.setOpen(true);
  const current=(await call(folder,'GET')).data.nonce;
  assert.notEqual(first,current);
  assert.equal((await call(folder,'POST',payload(first))).status,409);
  const actual=await call(folder,'POST',{
    ...payload(current,[{...item,extra:'not transmitted'},{name:'A folder',kind:'folder',size:null}]),
    privatePath:'not transmitted',
  });
  assert.equal(actual.status,204);
  assert.equal(lines.length,1);
  assert.match(lines[0],/^PHONEFOLDER /);
  assert.deepEqual(JSON.parse(Buffer.from(lines[0].split(' ')[1],'base64')),{
    entries:[item,{name:'A folder',kind:'folder',size:null}],truncated:false,
  });
  assert.equal((await call(folder,'POST',payload(current))).status,409);
  assert.equal((await call(folder,'GET')).status,409);
  assert.equal(lines.length,1);
});

test('rejects unsupported shapes, malformed UTF-8 metadata and oversized listings',async()=>{
  const lines=[],folder=makePhoneFolder(line=>lines.push(line));
  folder.setOpen(true);
  const current=(await call(folder,'GET')).data.nonce;
  const badEntries=[
    {...item,name:'../secret'}, {...item,name:'bad\nentry'}, {...item,name:'fake\u202e.txt'},
    {...item,name:'\ud800'}, {...item,kind:'shortcut'}, {...item,kind:'folder'},
    {...item,size:-1}, {...item,size:1e30}, {...item,name:'x'.repeat(201)},
  ];
  for(const bad of badEntries)assert.equal((await call(folder,'POST',payload(current,[bad]))).status,400);
  assert.equal((await call(folder,'POST','not json')).status,400);
  assert.equal((await call(folder,'POST',Buffer.from([0x22,0xc0,0xaf,0x22]))).status,400);
  assert.equal((await call(folder,'POST',payload(current,Array(151).fill(item)))).status,400);
  assert.equal((await call(folder,'POST',payload(current),{'content-length':'36865'})).status,413);
  assert.equal((await call(folder,'POST',payload(current),{'transfer-encoding':'chunked'})).status,413);
  assert.equal((await call(folder,'POST',payload(current),{'content-type':'application/octet-stream'})).status,415);
  assert.equal(lines.length,0);
  assert.equal((await call(folder,'POST',payload(current))).status,204);
});
