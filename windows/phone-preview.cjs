'use strict';
const {randomBytes,timingSafeEqual}=require('node:crypto');
const MAX_FRAME=96*1024;
const MIN_INTERVAL=500;

// Reject non-JPEG payloads and dimensions that could exhaust the local image decoder.
function validFrame(bytes){
  if(bytes.length<16||bytes[0]!==0xff||bytes[1]!==0xd8||bytes[bytes.length-2]!==0xff||bytes[bytes.length-1]!==0xd9)return false;
  let i=2, seenFrame=false;
  while(i+4<bytes.length){
    if(bytes[i++]!==0xff)return false;
    while(bytes[i]===0xff)i++;
    const mark=bytes[i++];
    if(i+2>bytes.length||mark===0xd8||mark===0xd9||mark===0x00)return false;
    const size=bytes.readUInt16BE(i);
    if(size<2||i+size>=bytes.length-2)return false;
    if(mark>=0xc0&&mark<=0xcf&&![0xc4,0xc8,0xcc].includes(mark)){
      if(seenFrame||mark!==0xc0||size<11||bytes[i+2]!==8)return false;
      const h=bytes.readUInt16BE(i+3),w=bytes.readUInt16BE(i+5),components=bytes[i+7];
      if(!w||!h||w>640||h>640||(components!==1&&components!==3)||size!==8+3*components)return false;
      seenFrame=true;
    }
    i+=size;
    if(mark===0xda){
      if(!seenFrame)return false;
      // Android's JPEG encoder emits one baseline scan. Reject later image headers,
      // extra scans or trailing data before handing bytes to the Windows decoder.
      for(;i<bytes.length-1;i++){
        if(bytes[i]!==0xff)continue;
        while(bytes[i+1]===0xff)i++;
        const next=bytes[++i];
        if(next===0xd9)return i===bytes.length-1;
        if(next!==0x00&&(next<0xd0||next>0xd7))return false;
      }
      return false;
    }
  }
  return false;
}

function createPhonePreview(writeLine, canWrite=()=>true){
  let nonce=null, last=0, busy=false, stopped=true;
  const base='/v1/phone-preview/';
  function send(res,status,body=''){
    if(res.destroyed||res.headersSent)return;
    res.writeHead(status,{'Cache-Control':'no-store','Connection':'close','Content-Type':'text/plain; charset=us-ascii','Content-Length':Buffer.byteLength(body)});
    res.end(body);
  }
  function clear(){
    if(!stopped&&canWrite())writeLine('PHONEPREVIEW STOPPED');
    stopped=true;
  }
  function setEnabled(value){
    if(!value){nonce=null;clear();return;}
    if(nonce)return;
    nonce=randomBytes(16).toString('hex');
    last=0;
  }
  async function handle(req,res){
    const path=req.url;
    if(!path.startsWith(base))return false;
    const activeNonce=nonce;
    if(!activeNonce){send(res,409);return true;}
    if(path===base+'ready'&&req.method==='GET'){
      send(res,200,activeNonce);return true;
    }
    if(path!==base+'frame'&&path!==base+'stop'||req.method!=='POST'){
      send(res,404);return true;
    }
    const supplied=req.headers['x-friday-preview'];
    if(typeof supplied!=='string'||!(/^[0-9a-f]{32}$/).test(supplied)||
        !timingSafeEqual(Buffer.from(supplied),Buffer.from(activeNonce))){
      send(res,409);return true;
    }
    if(path===base+'stop'){
      // Keep the explicit viewer open, but require a fresh phone consent token.
      nonce=randomBytes(16).toString('hex');last=0;clear();send(res,204);return true;
    }
    const raw=req.headers['content-length'];
    if(typeof raw!=='string'||!(/^[0-9]{1,5}$/).test(raw)||Number(raw)<16||Number(raw)>MAX_FRAME){
      send(res,413);return true;
    }
    if(req.headers['content-type']!=='image/jpeg'){send(res,415);return true;}
    if(busy||Date.now()-last<MIN_INTERVAL||!canWrite()){send(res,429);return true;}
    busy=true;last=Date.now();
    try{
      const data=Buffer.allocUnsafe(Number(raw));let offset=0;
      req.setTimeout(4000,()=>req.destroy());
      for await(const block of req){
        if(offset+block.length>data.length){send(res,413);return true;}
        block.copy(data,offset);offset+=block.length;
      }
      if(nonce!==activeNonce){send(res,409);return true;}
      if(offset!==data.length||!validFrame(data)){send(res,400);return true;}
      if(!canWrite()){send(res,429);return true;}
      writeLine('PHONEFRAME '+data.toString('base64'));stopped=false;send(res,204);return true;
    }catch(_e){send(res,400);return true;}
    finally{busy=false;}
  }
  return {handle,setEnabled,close:()=>setEnabled(false)};
}

module.exports={createPhonePreview};
