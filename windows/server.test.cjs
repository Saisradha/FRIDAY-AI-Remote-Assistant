'use strict';
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const https = require('node:https');
const { once } = require('node:events');
const { test } = require('node:test');
const { allowedAddress, localCertificate, normalize, serverFor } = require('./server.cjs');

test('lan address policy and command normalization', () => {
  for (const ip of ['10.1.9.12', '192.168.1.7', '172.16.0.2', '172.31.0.2']) assert.ok(allowedAddress(ip));
  for (const ip of ['8.8.8.8', '127.0.0.1', '0.0.0.0', '172.15.0.2', '172.32.0.2', '::1', '10.invalid', '192.168', '0x0a.0.0.1']) assert.ok(!allowedAddress(ip));
  assert.equal(normalize(' Play-Pause!  '), 'play pause');
});

test('TLS fingerprint, authorization, accepted and rejected commands', async (t) => {
  const tls = await localCertificate('127.0.0.1');
  const token = crypto.randomBytes(32);
  const calls = [];
  const server = serverFor(tls, token, async (action) => calls.push(action), true);
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => { server.close(); server.closeAllConnections(); });
  const request = (url, { key = token.toString('hex'), body, wrongPin = false } = {}) => new Promise((resolve, reject) => {
    const headers = {};
    if (key) headers.Authorization = 'Bearer ' + key;
    if (body !== undefined) {
      headers['Content-Type'] = 'application/json; charset=utf-8';
      headers['Content-Length'] = Buffer.byteLength(body);
    }
    const req = https.request({ host: '127.0.0.1', port: server.address().port, path: url,
      method: body === undefined ? 'GET' : 'POST', ca: tls.cert, headers,
      checkServerIdentity(_host, presented) {
        const pin = presented.fingerprint256.replaceAll(':', '').toLowerCase();
        if (pin !== tls.fingerprint || wrongPin) return new Error('Unexpected fingerprint');
      }
    }, (res) => {
      let result = '';
      res.setEncoding('utf8');
      res.on('data', (chunk) => result += chunk);
      res.on('end', () => resolve({ code: res.statusCode, json: JSON.parse(result) }));
    });
    req.on('error', reject);
    req.end(body);
  });
  await assert.rejects(request('/v1/status', { wrongPin: true }), /Unexpected fingerprint/);
  assert.equal((await request('/v1/status', { key: null })).code, 401);
  assert.equal((await request('/v1/status', { key: 'a'.repeat(64) })).code, 401);
  assert.deepEqual(await request('/v1/status'), { code: 200, json: { ok: true, message: 'Laptop connected.' } });
  assert.equal((await request('/v1/command', { key: null, body: '{"command":"open calculator"}' })).code, 401);
  assert.equal((await request('/v1/command', { body: '{"command":"open calculator; whoami"}' })).code, 422);
  assert.equal((await request('/v1/command', { body: '{"command":"open calculator","other":1}' })).code, 400);
  assert.equal((await request('/v1/command', { body: '{broken' })).code, 400);
  assert.equal((await request('/v1/command', { body: JSON.stringify({command: 'x'.repeat(1200)}) })).code, 413);
  assert.deepEqual(calls, []);
  assert.equal((await request('/v1/command', { body: '{"command":"Open Calculator."}' })).code, 200);
  assert.equal((await request('/v1/command', { body: '{"command":"volume up"}' })).code, 200);
  assert.deepEqual(calls, [{ kind: 'app', value: 'calc.exe' }, { kind: 'media', value: 175 }]);
});
