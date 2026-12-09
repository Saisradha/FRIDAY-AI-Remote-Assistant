'use strict';
const {createHash,randomBytes,randomInt}=require('node:crypto');
const alphabet='0123456789ABCDEFGHJKMNPQRSTVWXYZ';
const hash=s=>createHash('sha256').update(s,'ascii').digest('hex');
function word(n) { let s=''; for(let i=0;i<6;i++){s=alphabet[n%32]+s; n=Math.floor(n/32);} return s; }
function addressCode(ip,salt=randomInt(32)) {
  const [a,b,c,d]=ip.split('.').map(Number);
  const n=a===10?b*65536+c*256+d:a===172?16777216+(b-16)*65536+c*256+d:17825792+c*256+d;
  return word(n*32+salt);
}
function createShort(ip,fp,token,notify=()=>{},now=Date.now) {
  const code=addressCode(ip);let pair=null;let cooldown=0;
  function expire() { if(pair&&now()>=pair.until)clear(); }
  function clear() { if(pair)notify('CLEAR '+pair.id);pair=null; }
  function okay(v){return [200,true,v];}
  function no(status,msg){return [status,false,msg];}
  function handle(url,owner) {
    expire();
    if(url==='/v1/pair6/hello')return okay('Pairing available');
    let m=/^\/v1\/pair6\/start\/([0-9A-Z]{6})\/([a-f0-9]{64})$/.exec(url);
    if(m){
      if(m[1]!==code)return no(404,'Use the current code.');
      if(pair||now()<cooldown)return no(409,'A pairing request is already pending. Try again shortly.');
      const id=randomBytes(16).toString('hex'), nonce=randomBytes(32).toString('hex');
      cooldown=now()+2000;pair={id,nonce,commit:m[2],owner,until:now()+60000,phase:'commit'};
      return okay(id+':'+nonce);
    }
    m=/^\/v1\/pair6\/(reveal|wait)\/([a-f0-9]{32})\/([a-f0-9]{64})$/.exec(url);
    if(!m)return null;
    if(!pair||m[2]!==pair.id||owner!==pair.owner||hash('JL commit v1:'+fp+':'+m[3])!==pair.commit)
      return no(409,'Request expired, denied, or did not match.');
    if(m[1]==='reveal'){
      if(pair.phase!=='commit')return no(409,'Already revealed.');
      const check=word(parseInt(hash('JL verify v1:'+fp+':'+pair.id+':'+m[3]+':'+pair.nonce).slice(0,8),16)>>>2);
      pair.phase='pending';notify('VERIFY '+pair.id+' '+check);
      return okay('pending');
    }
    if(pair.phase==='approved'){
      const auth=token.toString('hex');clear();
      return okay(auth);
    }
    if(pair.phase==='pending')return okay('pending');
    return no(409,'Waiting for verification.');
  }
  function decide(action,id){
    expire();
    if(!pair||pair.id!==id||pair.phase!=='pending')return false;
    if(action==='approve'){pair.phase='approved';pair.until=now()+20000;notify('CLEAR '+id);return true;}
    if(action==='deny'){clear();return true;}
    return false;
  }
  return {code,handle,decide,expire,clear};
}
module.exports={createShort,addressCode};
