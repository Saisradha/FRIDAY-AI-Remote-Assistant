'use strict';
const assert = require('node:assert/strict');
const test = require('node:test');
const http = require('node:http');
const os = require('node:os');
const path = require('node:path');
const fsp = require('node:fs/promises');
const { createFiles } = require('./files.cjs');
const local = body => JSON.parse(body.toString('utf8'));

async function fixture(t) {
  const root = await fsp.mkdtemp(path.join(os.tmpdir(),'jarvis-files-fixture-'));
  t.after(async()=>{ await fsp.rm(root,{recursive:true,force:true}); });
  const share=path.join(root,'share'), outside=path.join(root,'outside');
  await fsp.mkdir(share); await fsp.mkdir(outside);
  const route=createFiles({listDrives:()=>[{id:'J',root:share,name:'J:',total:999,free:880}]});
  const s=http.createServer(async (req,res)=>{
    if(!await route(req,res))res.writeHead(404).end();
  });
  await new Promise((resolve,reject)=>s.once('error',reject).listen(0,'127.0.0.1',resolve));
  t.after(async()=>await new Promise(resolve=>s.close(resolve)));
  function request(endpoint, params={}, body, headers={}) {
    const query=new URLSearchParams(params);
    return new Promise((resolve,reject)=>{
      const req=http.request({host:'127.0.0.1',port:s.address().port,
        path:'/v1/files/'+endpoint+(query.size?'?'+query:''), method:body===undefined?'GET':'POST',
        headers:body===undefined?headers:{'Content-Type':'application/octet-stream','Content-Length':body.length,...headers}},res=>{
          const bufs=[]; res.on('error',reject);
          res.on('data',b=>bufs.push(b));
          res.on('end',()=>resolve({status:res.statusCode,headers:res.headers,body:Buffer.concat(bufs)}));
      });
      req.on('error',reject); req.end(body);
    });
  }
  return {request,share,outside,offer:route.offerFile};
}
test('lists a fixture drive and folder, downloads exact bytes, and uploads without overwrite',async t=>{
  const {request,share}=await fixture(t);
  await fsp.mkdir(path.join(share,'Example Folder'));
  const file=Buffer.from('fixture\0content\n');
  await fsp.writeFile(path.join(share,'Example Folder','source + 名.txt'),file);
  const roots=await request('roots');
  assert.equal(roots.status,200);
  assert.deepEqual(local(roots.body).drives,[{id:'J',name:'J:',total:999,free:880}]);
  assert.deepEqual(local((await request('list',{drive:'J',path:''})).body).entries.map(x=>[x.name,x.type]),[['Example Folder','directory']]);
  const listing=local((await request('list',{drive:'J',path:'Example Folder'})).body);
  assert.equal(listing.entries[0].size,file.length);
  assert.equal(typeof listing.entries[0].modified,'number');
  const downloaded=await request('download',{drive:'J',path:'Example Folder/source + 名.txt'});
  assert.equal(downloaded.status,200);
  assert.equal(downloaded.headers['content-length'],String(file.length));
  assert.deepEqual(downloaded.body,file);
  const data=Buffer.from([1,4,9,16]);
  const args={drive:'J',path:'Example Folder/target.bin'};
  assert.equal((await request('upload',args,data)).status,201);
  assert.equal((await request('upload',args,Buffer.from('must not overwrite'))).status,409);
  assert.deepEqual(await fsp.readFile(path.join(share,'Example Folder','target.bin')),data);
  assert.deepEqual((await fsp.readdir(path.join(share,'Example Folder'))).sort(),['source + 名.txt','target.bin'].sort());
});
test('rejects traversal, device streams, junctions and oversize claims',async t=>{
  const {request,share,outside}=await fixture(t);
  await fsp.writeFile(path.join(outside,'private.txt'),'fixture only');
  await fsp.symlink(outside,path.join(share,'junction'),process.platform==='win32'?'junction':'dir');
  for(const bad of ['../private.txt','C:/Windows','//server/share','\\server\\file','ordinary:stream','CON.txt','COM¹.txt','a/../private.txt','a.','a//b']){
    assert.equal((await request('download',{drive:'J',path:bad})).status,400,bad);
  }
  assert.equal((await request('download',{drive:'J',path:'junction/private.txt'})).status,403);
  assert.equal((await request('upload',{drive:'J',path:'junction/no.txt'},Buffer.from('no'))).status,403);
  assert.deepEqual(local((await request('list',{drive:'J',path:''})).body).entries,[]);
  assert.equal((await request('upload',{drive:'J',path:'oversize.bin'},Buffer.alloc(0),{'Content-Length':536870913})).status,413);
  assert.equal((await request('list',{drive:'K',path:''})).status,404);
  assert.equal((await request('list',{drive:'J',path:'',offset:-1})).status,400);
});
test('two concurrent uploads to the same name give exactly one atomic success',async t=>{
  const {request,share}=await fixture(t);
  const args={drive:'J',path:'same.txt'};
  const [first,second]=await Promise.all([request('upload',args,Buffer.from('one')),request('upload',args,Buffer.from('two'))]);
  assert.deepEqual([first.status,second.status].sort(),[201,409]);
  assert.equal(await fsp.readFile(path.join(share,'same.txt'),'utf8'),first.status===201?'one':'two');
  assert.deepEqual(await fsp.readdir(share),['same.txt']);
});

test('discovers actual local drives through Windows PowerShell', {skip:process.platform!=='win32'}, async()=>{
  const response={status:0,body:null,writeHead(status){this.status=status;},end(body){this.body=body;}};
  const handle=createFiles();
  assert.equal(await handle({method:'GET',url:'/v1/files/roots'},response),true);
  assert.equal(response.status,200);
  const {drives}=local(response.body);
  assert.ok(drives.length>0,'Windows should expose at least its local system drive');
  assert.ok(drives.every(d=>/^[A-Z]$/.test(d.id)),'only local drive IDs are returned');
});

test('opens the actual Windows system drive without failing on locked entries', {skip:process.platform!=='win32'}, async()=>{
  const drive=(process.env.SystemDrive||'C:').charAt(0).toUpperCase();
  const response={status:0,body:null,writeHead(status){this.status=status;},end(body){this.body=body;}};
  const handle=createFiles();
  const url='/v1/files/list?drive='+encodeURIComponent(drive)+'&path=';
  assert.equal(await handle({method:'GET',url},response),true);
  assert.equal(response.status,200);
  assert.ok(Array.isArray(local(response.body).entries));
});

test('paired file outbox lists and downloads just the locally selected file',async t=>{
  const {request,offer,share,outside}=await fixture(t);
  const offered=path.join(share,'from Windows.bin');
  const notOffered=path.join(share,'ordinary.txt');
  const disallowed=path.join(outside,'outside.txt');
  const payload=Buffer.from([0,13,255,2]);
  await fsp.writeFile(offered,payload);
  await fsp.writeFile(notOffered,'not shared via outbox');
  await fsp.writeFile(disallowed,'outside allowed drive');
  assert.deepEqual(local((await request('outbox')).body),{offers:[]});
  await assert.rejects(offer(disallowed));
  await assert.rejects(offer(share));
  await offer(offered);
  const result=await request('outbox');
  assert.equal(result.status,200);
  const {offers}=local(result.body);
  assert.equal(offers.length,1);
  assert.match(offers[0].id,/^[a-f0-9]{32}$/);
  assert.deepEqual(offers[0],{id:offers[0].id,name:'from Windows.bin',size:4});
  assert.equal((await request('outbox/'+offers[0].id,{path:notOffered})).status,400);
  const downloaded=await request('outbox/'+offers[0].id);
  assert.equal(downloaded.status,200);
  assert.deepEqual(downloaded.body,payload);
  await fsp.writeFile(offered,'modified after offer');
  assert.equal((await request('outbox/'+offers[0].id)).status,410);
});
