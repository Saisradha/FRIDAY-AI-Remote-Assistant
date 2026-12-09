'use strict';

const assert = require('node:assert/strict');
const test = require('node:test');
const { meshAddress, validateMesh, openMesh } = require('./private-mesh.cjs');
const HOST = '100.64.10.1', PHONE = '100.64.10.2', THIRD = '100.64.10.3';
function fixture() {
  return {
    state: { BackendState: 'Running', Self: { ID: 'windows', TailscaleIPs: [HOST], UserID: 42 },
      Peer: { phone: { ID: 'android', TailscaleIPs: [PHONE], UserID: 42, Online: true, Active: false, OS: 'android' },
        third: { ID: 'other', TailscaleIPs: [THIRD], UserID: 101, Online: true, OS: 'android' } } },
    adapters: { Tailscale: [{ internal: false, family: 'IPv4', address: HOST }] },
  };
}

test('only the defined IPv4 mesh range is accepted', () => {
  for (const ip of ['100.64.0.0', '100.127.255.255']) assert.equal(meshAddress(ip), true);
  for (const ip of ['100.63.255.255', '100.128.0.0', '192.168.1.2', '8.8.8.8', '::ffff:100.64.10.1', '100.064.10.1'])
    assert.equal(meshAddress(ip), false);
});

test('mesh startup requires the real local adapter and an exact same-owner online Android peer', () => {
  const { state, adapters } = fixture();
  assert.deepEqual(validateMesh(state, adapters, HOST, PHONE), { hostId: 'windows', peerId: 'android', owner: 42 });
  assert.throws(() => validateMesh(state, adapters, HOST, THIRD), /same Tailscale account/);
  assert.throws(() => validateMesh(state, { Ethernet: adapters.Tailscale }, HOST, PHONE), /assigned to this laptop/);
  assert.throws(() => validateMesh(state, adapters, HOST, HOST), /different valid/);
  state.Peer.phone.OS = 'windows';
  assert.throws(() => validateMesh(state, adapters, HOST, PHONE), /on Android/);
  state.Peer.phone.OS = 'android';
  state.Peer.phone.AltSharerUserID = 170;
  assert.throws(() => validateMesh(state, adapters, HOST, PHONE), /same Tailscale account/);
  delete state.Peer.phone.AltSharerUserID;
  state.Peer.phone.Online = false;
  assert.throws(() => validateMesh(state, adapters, HOST, PHONE), /online/);
});

test('mesh policy accepts only the exact opted-in phone, and revokes a changed identity', async () => {
  const { state, adapters } = fixture();
  const policy = await openMesh(HOST, PHONE, { status: async () => state, interfaces: () => adapters });
  assert.equal(policy.permits(PHONE), true);
  assert.equal(policy.permits(THIRD), false);
  assert.equal(policy.permits('127.0.0.1'), false);
  assert.equal(policy.permits('192.168.0.5'), false);
  assert.equal(await policy.refresh(), true);
  state.Peer.phone.Online = false;
  assert.equal(await policy.refresh(), true);
  state.Peer.phone.ID = 'replacement';
  assert.equal(await policy.refresh(), false);
  assert.equal(policy.permits(PHONE), false);
  state.Peer.phone.ID = 'android';
  assert.equal(await policy.refresh(), false);
});

test('private mesh HTTPS entry point obeys the caller peer gate before token and action checks', async t => {
  const https = require('node:https');
  const { randomBytes } = require('node:crypto');
  const { localCertificate, serverFor } = require('./server.cjs');
  const token = randomBytes(32);
  const cert = await localCertificate('127.0.0.1');
  let allowTestPeer = false;
  const server = serverFor(cert, token, () => {}, true, null, null, null, null, () => false, {},
    addr => addr === '127.0.0.1' && allowTestPeer);
  await new Promise((resolve, reject) => server.once('error', reject).listen(0, '127.0.0.1', resolve));
  t.after(() => new Promise(resolve => server.close(resolve)));
  const request = (route, authorized) => new Promise((resolve,reject) => {
    const req = https.get({ host: '127.0.0.1', port: server.address().port, path: route, ca: cert.cert,
      headers: authorized ? { Authorization: 'Bearer ' + token.toString('hex') } : {} }, res => {
      res.resume(); res.on('end', () => resolve(res.statusCode));
    });
    req.on('error', reject);
  });
  assert.equal(await request('/v1/status', true), 403);
  allowTestPeer = true;
  assert.equal(await request('/v1/status', false), 401);
  assert.equal(await request('/v1/status', true), 200);
  assert.equal(await request('/v1/files/roots', true), 403);
  assert.equal(await request('/v1/screen', true), 403);
  assert.equal(await request('/v1/pair6/query', true), 404);
  assert.equal(await request('/v1/pair/'+'a'.repeat(64), true), 404);
});

test('offline selected device can reopen only with the remembered-mode policy',async()=>{
  const {state,adapters}=fixture();
  state.Peer.phone.Online=false;
  const input={status:async()=>state,interfaces:()=>adapters};
  await assert.rejects(()=>openMesh(HOST,PHONE,input),/online/);
  const policy=await openMesh(HOST,PHONE,{...input,requireOnline:false});
  assert.equal(policy.initiallyOnline,false);
  assert.equal(policy.identity.peerId,'android');
  state.Peer.phone.Online=true;
  assert.equal(await policy.refresh(),true);
  assert.equal(policy.permits(PHONE),true);
});
