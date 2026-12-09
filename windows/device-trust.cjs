'use strict';
const {createHash, createPublicKey, randomBytes, verify: verifySignature} = require('node:crypto');

const DOMAIN = 'FRIDAY remote signaling proof';
const VERSION = 1;
const SCOPE = 'signal:connect';
const ENROLLMENT_MS = 120_000;
const CHALLENGE_MS = 30_000;
const MAX_TRUSTED = 16;
const MAX_ENROLLMENTS = 8;
const MAX_CHALLENGES = 32;
const ID = /^[a-f0-9]{64}$/;
const NONCE = /^[a-f0-9]{64}$/;

function publicIdentity(der) {
  if (!Buffer.isBuffer(der) || der.length !== 44) throw new TypeError('Expected canonical Ed25519 SPKI DER.');
  const copy = Buffer.from(der);
  const key = createPublicKey({key:copy, format:'der', type:'spki'});
  if (key.asymmetricKeyType !== 'ed25519' || !key.export({format:'der', type:'spki'}).equals(copy))
    throw new TypeError('Expected canonical Ed25519 SPKI DER.');
  return {key, id:createHash('sha256').update(copy).digest('hex')};
}

// Array ordering and UTF-8 encoding are part of the protocol. Do not sign transport JSON.
function proofBytes(c) {
  if (!c || c.version !== VERSION || c.scope !== SCOPE ||
      typeof c.deviceId !== 'string' || !ID.test(c.deviceId) ||
      typeof c.audience !== 'string' || !ID.test(c.audience) ||
      typeof c.nonce !== 'string' || !NONCE.test(c.nonce) ||
      !Number.isSafeInteger(c.expiresAt) || c.expiresAt < 0)
    throw new TypeError('Invalid proof challenge.');
  return Buffer.from(JSON.stringify([DOMAIN, VERSION, c.scope, c.deviceId, c.audience, c.nonce, c.expiresAt]), 'utf8');
}

function createDeviceTrust({audience, now=Date.now}={}) {
  if (typeof audience !== 'string' || !ID.test(audience) || typeof now !== 'function')
    throw new TypeError('Expected a controller identity fingerprint.');
  const approved = new Map();
  const enrollments = new Map();
  const challenges = new Map();
  function prune(t) {
    for (const [id,p] of enrollments) if (p.expiresAt <= t) enrollments.delete(id);
    for (const [id,p] of challenges) if (p.expiresAt <= t) challenges.delete(id);
  }
  function requestEnrollment(der) {
    const t = now();
    prune(t);
    const peer = publicIdentity(der);
    if (peer.id === audience || approved.has(peer.id)) return null;
    // No replacement of a pending request, even if the same key asks again.
    if (enrollments.size >= MAX_ENROLLMENTS || [...enrollments.values()].some(p=>p.id===peer.id)) return null;
    const requestId=randomBytes(32).toString('hex');
    const expiresAt=t+ENROLLMENT_MS;
    enrollments.set(requestId,{...peer,expiresAt});
    return Object.freeze({requestId,deviceId:peer.id,expiresAt});
  }
  function approveEnrollment(requestId) {
    const t=now();
    prune(t);
    const peer=enrollments.get(requestId);
    if (!peer || approved.size>=MAX_TRUSTED) return false;
    enrollments.delete(requestId);
    approved.set(peer.id, peer.key);
    return true;
  }
  function denyEnrollment(requestId) {
    return enrollments.delete(requestId);
  }
  function revoke(deviceId) {
    for (const [nonce,c] of challenges) if(c.deviceId===deviceId)challenges.delete(nonce);
    for (const [id,p] of enrollments) if(p.id===deviceId)enrollments.delete(id);
    return approved.delete(deviceId);
  }
  function issue(deviceId, scope=SCOPE) {
    const t=now();
    prune(t);
    if (scope!==SCOPE || !approved.has(deviceId) || challenges.size>=MAX_CHALLENGES ||
        [...challenges.values()].some(c=>c.deviceId===deviceId)) return null;
    const nonce=randomBytes(32).toString('hex');
    const c=Object.freeze({version:VERSION,scope,deviceId,audience,nonce,expiresAt:t+CHALLENGE_MS});
    challenges.set(nonce,c);
    return c;
  }
  function verify(nonce, signature) {
    const t=now();
    prune(t);
    const c=challenges.get(nonce);
    if(!c)return false;
    challenges.delete(nonce); // One use, even on invalid proof.
    const key=approved.get(c.deviceId);
    if(!key || !Buffer.isBuffer(signature) || signature.length!==64)return false;
    return verifySignature(null,proofBytes(c),key,signature);
  }
  // Keep owner methods private to a local, trusted UI. Do not expose them on signaling routes.
  return Object.freeze({
    owner:Object.freeze({approveEnrollment,denyEnrollment,revoke}),
    peer:Object.freeze({requestEnrollment,issue,verify})
  });
}

module.exports={createDeviceTrust,proofBytes};
