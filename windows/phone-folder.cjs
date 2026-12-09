'use strict';

const {randomBytes} = require('node:crypto');
const {TextDecoder} = require('node:util');
const ROUTE='/v1/phone-folder';
const MAX_BYTES=36*1024, MAX_ENTRIES=150, EXPIRES_MS=120_000;
const utf8=new TextDecoder('utf-8',{fatal:true});

function reply(res,status,payload){
  const body=payload===undefined?null:Buffer.from(JSON.stringify(payload),'utf8');
  res.writeHead(status, {
    'Cache-Control':'no-store',
    'X-Content-Type-Options':'nosniff',
    'Connection':'close',
    ...(body&&{'Content-Type':'application/json','Content-Length':body.length}),
  });
  res.end(body);
}

function validName(value){
  return typeof value==='string'&&value.length>0&&value.length<=200&&value!=='.'&&value!=='..'&&
    !/[/\\\x00-\x1f\x7f-\x9f\u061c\u200e\u200f\u2028-\u202e\u2066-\u2069]/u.test(value)&&
    !/[\ud800-\udfff]/u.test(value);
}

function sanitized(data){
  if(!data||!Array.isArray(data.entries)||data.entries.length>MAX_ENTRIES||typeof data.truncated!=='boolean')return null;
  const entries=[];
  for(const entry of data.entries){
    if(!entry||!validName(entry.name)||!['folder','file'].includes(entry.kind))return null;
    if(entry.size!==null&&(entry.kind==='folder'||!Number.isSafeInteger(entry.size)||entry.size<0))return null;
    entries.push({name:entry.name,kind:entry.kind,size:entry.size});
  }
  return {entries,truncated:data.truncated};
}

/** Outer caller owns authentication, same-LAN file opt-in and tray-only checks. */
function makePhoneFolder(emitLine){
  let viewer=null, busy=false;
  function setOpen(enabled){
    viewer=enabled?{nonce:randomBytes(16).toString('hex'),until:Date.now()+EXPIRES_MS}:null;
  }
  async function handle(req,res){
    if(req.url!==ROUTE)return false;
    const ticket=viewer;
    if(!ticket||Date.now()>ticket.until){reply(res,409,{ok:false});return true;}
    if(req.method==='GET'){reply(res,200,{nonce:ticket.nonce});return true;}
    if(req.method!=='POST'){reply(res,405,{ok:false});return true;}
    if(req.headers['content-type']!=='application/json'){reply(res,415,{ok:false});return true;}
    const raw=req.headers['content-length'];
    if(typeof raw!=='string'||!/^[1-9][0-9]{0,4}$/.test(raw)||Number(raw)>MAX_BYTES||req.headers['transfer-encoding']){
      reply(res,413,{ok:false});return true;
    }
    if(busy){reply(res,429,{ok:false});return true;}
    let timer;
    busy=true;
    try{
      timer=setTimeout(()=>req.destroy(),6000);
      timer.unref();
      const chunks=[];let seen=0;
      for await(const chunk of req){
        seen+=chunk.length;
        if(seen>Number(raw)){req.destroy();return true;}
        chunks.push(chunk);
      }
      if(seen!==Number(raw)){reply(res,400,{ok:false});return true;}
      let data;
      try{data=JSON.parse(utf8.decode(Buffer.concat(chunks,seen)));}catch{reply(res,400,{ok:false});return true;}
      if(!data||viewer!==ticket||Date.now()>ticket.until||data.nonce!==ticket.nonce){reply(res,409,{ok:false});return true;}
      const value=sanitized(data);
      if(!value){reply(res,400,{ok:false});return true;}
      const encoded=Buffer.from(JSON.stringify(value),'utf8').toString('base64');
      if(encoded.length>48*1024){reply(res,413,{ok:false});return true;}
      viewer=null; // Acknowledged listing cannot be repeated or refreshed silently.
      emitLine('PHONEFOLDER '+encoded);
      reply(res,204);
    }catch{
      if(!res.headersSent&&!res.destroyed)reply(res,400,{ok:false});
    }finally{clearTimeout(timer);busy=false;}
    return true;
  }
  return {setOpen, handle};
}
module.exports={makePhoneFolder};
