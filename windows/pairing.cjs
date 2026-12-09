'use strict';
const { createHmac, randomBytes }=require('node:crypto');
const abc='0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const hmac=(key,msg)=>createHmac('sha256',key).update(msg,'ascii').digest();
function shortCode(host,secret) {
  const bytes=Buffer.concat([Buffer.from(host.split('.').map(Number)),secret]);
  let bits=0,value=0,result='';
  for(const b of bytes){
    value=(value<<8)|b;bits+=8;
    while(bits>=5){bits-=5;result+=abc[(value>>>bits)&31];}
  }
  if(bits)throw new Error('Invalid pairing data.');
  return result.match(/.{4}/g).join('-');
}
function credentials(host,fingerprint,secret=randomBytes(16)) {
  const token=hmac(secret,'JarvisLink token v1');
  return {
    token, code:shortCode(host,secret),
    prove(nonce){return fingerprint+':'+hmac(secret,'JarvisLink proof v1:'+host+':'+fingerprint+':'+nonce).toString('hex');},
    dispose(){secret.fill(0);token.fill(0);}
  };
}
module.exports={credentials};
