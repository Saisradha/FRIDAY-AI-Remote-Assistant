'use strict';
const assert=require('node:assert/strict');
const {generateKeyPairSync,sign}=require('node:crypto');
const {test}=require('node:test');
const {createDeviceTrust,proofBytes}=require('./device-trust.cjs');

function fixture(){
  let t=1_000;
  const a=generateKeyPairSync('ed25519'), b=generateKeyPairSync('ed25519');
  const audience='a'.repeat(64);
  const r=createDeviceTrust({audience,now:()=>t});
  const der=a.publicKey.export({format:'der',type:'spki'});
  const req=r.peer.requestEnrollment(der);
  return {a,b,r,req,der,audience,advance(ms){t+=ms}};
}
const sig=(key,c)=>sign(null,proofBytes(c),key);
test('approval is separate, mandatory, and bounded to one signaling scope',()=>{
  const {a,r,req,der}=fixture();
  assert.equal(r.peer.approveEnrollment,undefined);
  assert.equal(r.peer.issue(req.deviceId),null);
  assert.equal(r.peer.requestEnrollment(der),null);
  assert.equal(r.owner.approveEnrollment('not a request'),false);
  assert.equal(r.owner.approveEnrollment(req.requestId),true);
  assert.equal(r.owner.approveEnrollment(req.requestId),false);
  assert.equal(r.peer.issue(req.deviceId,'filesystem:read'),null);
  const c=r.peer.issue(req.deviceId);
  assert.equal(r.peer.issue(req.deviceId),null);
  const proof=sig(a.privateKey,c);
  assert.equal(r.peer.verify(c.nonce,proof),true);
  assert.equal(r.peer.verify(c.nonce,proof),false);
});
test('wrong key, audience substitution, and changed challenge expiry cannot verify',()=>{
  const {a,b,r,req}=fixture();
  r.owner.approveEnrollment(req.requestId);
  let c=r.peer.issue(req.deviceId);
  assert.equal(r.peer.verify(c.nonce,sig(b.privateKey,c)),false);
  assert.equal(r.peer.verify(c.nonce,sig(a.privateKey,c)),false);
  c=r.peer.issue(req.deviceId);
  assert.equal(r.peer.verify(c.nonce,sig(a.privateKey,{...c,audience:'b'.repeat(64)})),false);
  c=r.peer.issue(req.deviceId);
  assert.equal(r.peer.verify(c.nonce,sig(a.privateKey,{...c,expiresAt:c.expiresAt+1})),false);
});
test('deny, revoke, timeout and re-enrollment require local approval again',()=>{
  const {a,r,req,der,advance}=fixture();
  assert.equal(r.owner.denyEnrollment(req.requestId),true);
  let pending=r.peer.requestEnrollment(der);
  advance(120_000);
  assert.equal(r.owner.approveEnrollment(pending.requestId),false);
  pending=r.peer.requestEnrollment(der);
  assert.equal(r.owner.approveEnrollment(pending.requestId),true);
  let c=r.peer.issue(req.deviceId);
  advance(30_000);
  assert.equal(r.peer.verify(c.nonce,sig(a.privateKey,c)),false);
  c=r.peer.issue(req.deviceId);
  assert.equal(r.owner.revoke(req.deviceId),true);
  assert.equal(r.peer.verify(c.nonce,sig(a.privateKey,c)),false);
  pending=r.peer.requestEnrollment(der);
  assert.ok(pending);
  assert.equal(r.peer.issue(req.deviceId),null);
});
test('canonical Ed25519 public identities only, no private or alternate key types',()=>{
  const {a,r,der}=fixture();
  assert.throws(()=>r.peer.requestEnrollment(a.privateKey.export({format:'der',type:'pkcs8'})));
  const x=generateKeyPairSync('x25519').publicKey.export({format:'der',type:'spki'});
  assert.throws(()=>r.peer.requestEnrollment(x));
  assert.throws(()=>r.peer.requestEnrollment(Buffer.concat([der,Buffer.from([0])])));
});
