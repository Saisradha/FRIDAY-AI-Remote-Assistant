'use strict';

const https = require('node:https');
const { execFile, spawn } = require('node:child_process');
const { randomBytes, timingSafeEqual, X509Certificate } = require('node:crypto');
const fs = require('node:fs');
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');
const readline = require('node:readline/promises');

const {encode,makeDesktop}=require('./desktop.cjs');
const {consoleQR,matrix}=require('./pair-qr.cjs');
const {credentials}=require('./pairing.cjs');
const {createShort}=require('./pair-six.cjs');
const {createPhonePreview}=require('./phone-preview.cjs');
const {makePhoneFolder}=require('./phone-folder.cjs');
const {createFiles}=require('./files.cjs');
const {openMesh}=require('./private-mesh.cjs');
const {openVault}=require('./trusted-vault.cjs');
const PORT = 8765;
const APP = 'Jarvis Link';
const MAX_BODY = 1024;
const site = (url) => ({ kind: 'site', value: url });
const app = (name) => ({ kind: 'app', value: name });
const media = (key) => ({ kind: 'media', value: key });
const ACTIONS = new Map([
  ['open notepad', app('notepad.exe')],
  ['open calculator', app('calc.exe')],
  ['open file explorer', app('explorer.exe')],
  ['open task manager', app('Taskmgr.exe')],
  ['open chrome', { kind: 'chrome' }],
  ['open youtube', site('https://www.youtube.com/')],
  ['open github', site('https://github.com/')],
  ['open linkedin', site('https://www.linkedin.com/')],
  ['volume up', media(0xAF)],
  ['volume down', media(0xAE)],
  ['mute', media(0xAD)],
  ['play pause', media(0xB3)],
  ['next track', media(0xB0)],
  ['previous track', media(0xB1)],
  ['show desktop', { kind: 'desktop' }]
]);

function normalize(text) {
  return text.trim().toLowerCase().replace(/[.!?]+$/, '').trim().replace(/[\s-]+/g, ' ');
}

function allowedAddress(ip, loopback = false) {
  if (!net.isIPv4(ip)) return false;
  const [a, b] = ip.split('.').map(Number);
  return (loopback && ip === '127.0.0.1') || a === 10 ||
    (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168);
}

function interfaces() {
  return Object.entries(os.networkInterfaces()).flatMap(([name, entries]) =>
    (entries || []).filter((entry) => !entry.internal && entry.family === 'IPv4' &&
      allowedAddress(entry.address)).map((entry) => ({ name, address: entry.address })));
}

function exec(file, args, timeout = 12000) {
  return new Promise((resolve, reject) => execFile(file, args,
    { windowsHide: true, timeout, maxBuffer: 65536 }, (error, stdout) => {
      if (error) reject(error);
      else resolve(stdout);
    }));
}

function gitOpenSslPath() {
  if (process.platform !== 'win32') return 'openssl';
  const roots = [process.env.ProgramFiles, process.env['ProgramFiles(x86)'],
    process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'Programs')];
  return roots.filter(Boolean).map((root) => path.join(root, 'Git', 'usr', 'bin', 'openssl.exe'))
    .find((filename) => fs.existsSync(filename)) ||
    (() => { throw new Error('Git for Windows (with bundled OpenSSL) is required.'); })();
}

async function localCertificate(host,{durable=false}={}) {
  if(!net.isIPv4(host))throw new Error('A valid IPv4 host is required.');
  // Both outputs go to a private pipe. No plaintext PEM files are created.
  const pem=await exec(gitOpenSslPath(),[
    'req','-x509','-newkey','rsa:2048','-nodes','-sha256',
    '-days',durable?'365':'1','-subj','/CN=Jarvis Link',
    '-addext','subjectAltName=IP:'+host,
    '-addext','basicConstraints=critical,CA:FALSE',
    '-addext','extendedKeyUsage=serverAuth','-keyout','-','-out','-']);
  const key=pem.match(/-----BEGIN (?:RSA )?PRIVATE KEY-----[\s\S]+?-----END (?:RSA )?PRIVATE KEY-----/)?.[0];
  const cert=pem.match(/-----BEGIN CERTIFICATE-----[\s\S]+?-----END CERTIFICATE-----/)?.[0];
  if(!key||!cert)throw new Error('OpenSSL could not generate a FRIDAY certificate.');
  const fingerprint=new X509Certificate(cert).fingerprint256.replaceAll(':','').toLowerCase();
  return {key:Buffer.from(key),cert:Buffer.from(cert),fingerprint};
}

function launch(file, args) {
  return new Promise((resolve, reject) => {
    const child = spawn(file, args, { detached: true, stdio: 'ignore', shell: false });
    child.once('error', reject);
    child.once('spawn', () => { child.unref(); resolve(); });
  });
}

function fixedPowerShell(script) {
  const sys32 = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32');
  return exec(path.join(sys32, 'WindowsPowerShell', 'v1.0', 'powershell.exe'), [
    '-NoLogo', '-NoProfile', '-NonInteractive', '-EncodedCommand',
    Buffer.from("$ErrorActionPreference='Stop';" + script, 'utf16le').toString('base64')
  ]);
}

async function runAction(action) {
  if (process.platform !== 'win32') throw new Error('Desktop commands require Windows.');
  const windows = process.env.SystemRoot || 'C:\\Windows';
  const sys32 = path.join(windows, 'System32');
  if (action.kind === 'app') return launch(path.join(
    action.value === 'explorer.exe' ? windows : sys32, action.value), []);
  if (action.kind === 'site') return launch(path.join(windows, 'explorer.exe'), [action.value]);
  if (action.kind === 'chrome') {
    const chrome = [process.env.ProgramFiles, process.env['ProgramFiles(x86)'], process.env.LOCALAPPDATA]
      .filter(Boolean).map((root) => path.join(root, 'Google', 'Chrome', 'Application', 'chrome.exe'))
      .find((filename) => fs.existsSync(filename));
    if (!chrome) throw new Error('Chrome was not found.');
    return launch(chrome, []);
  }
  if (action.kind === 'desktop') {
    return fixedPowerShell('(New-Object -ComObject Shell.Application).ToggleDesktop()');
  }
  if (action.kind === 'media') {
    // Only literal keys from ACTIONS reach this script.
    return fixedPowerShell("Add-Type 'using System; using System.Runtime.InteropServices; public static class JarvisLinkKey { [DllImport(\"user32.dll\")] public static extern void keybd_event(byte key, byte scan, uint flags, UIntPtr extra); }';[JarvisLinkKey]::keybd_event(" + action.value + ',0,0,[UIntPtr]::Zero);' +
      '[JarvisLinkKey]::keybd_event(' + action.value + ',0,2,[UIntPtr]::Zero)');
  }
  throw new Error('Action not available.');
}

function authorize(supplied, expected) {
  if (typeof supplied !== 'string' || !/^Bearer [a-f0-9]{64}$/.test(supplied)) return false;
  return timingSafeEqual(Buffer.from(supplied.slice(7), 'hex'), expected);
}

function reply(res, status, ok, message) {
  const payload = JSON.stringify({ ok, message });
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(payload),
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    Connection: 'close'
  });
  res.end(payload);
}

function serverFor(tls, token, execute = runAction, loopback = false, desktop = null, pairing = null, pairSix = null, files = null, filePeer = () => true, phoneTools = {}, sessionPeer = null, onAuthenticatedStatus = null) {
  let busy = false;
  const server = https.createServer({
    key: tls.key, cert: tls.cert, minVersion: 'TLSv1.2',
    maxHeaderSize: 8192, headersTimeout: 8000, requestTimeout: files ? 600000 : 8000,
    handshakeTimeout: 8000, keepAliveTimeout: 1000
  }, async (req, res) => {
    const peer=req.socket.remoteAddress;
    if (!(sessionPeer?sessionPeer(peer):allowedAddress(peer,loopback)))
      return reply(res,403,false,sessionPeer?'This private mesh session is restricted to the selected phone.':'Local network only.');
    if(req.method==='GET'&&pairSix&&req.url.startsWith('/v1/pair6/')){
      const response=pairSix.handle(req.url,req.socket.remoteAddress);
      if(response)return reply(res,...response);
    }
    const proof = req.method==='GET' && pairing && req.url.match(/^\/v1\/pair\/([a-f0-9]{64})$/);
    if (proof) return reply(res,200,true,pairing.prove(proof[1]));
    if (!authorize(req.headers.authorization, token)) return reply(res, 401, false, 'Invalid or expired pairing code.');
    if (req.url.startsWith('/v1/phone-preview/')) {
      if (!phoneTools.preview) return reply(res,404,false,'Phone preview is unavailable.');
      if (!filePeer(req.socket.remoteAddress)) return reply(res,403,false,'Phone preview requires the same private network.');
      if(await phoneTools.preview.handle(req,res))return;
      return reply(res,404,false,'Phone preview action not available.');
    }
    if (req.url === '/v1/phone-folder') {
      if (!phoneTools.folder || !files || !filePeer(req.socket.remoteAddress))
        return reply(res,403,false,'Phone folder sharing requires file access and the same private network.');
      if(await phoneTools.folder.handle(req,res))return;
      return reply(res,404,false,'Phone folder action not available.');
    }
    if (req.url.startsWith('/v1/files/')) {
      if (!files) return reply(res,403,false,'On Windows, enable File access before starting a new connection.');
      if (!filePeer(req.socket.remoteAddress)) return reply(res,403,false,'File access requires the same private network.');
      req.socket.setTimeout(25000);
      if (process.env.JARVIS_TRAY==='1' && /^\/v1\/files\/(?:(download|upload)\?|outbox\/[a-f0-9]{32}$)/.test(req.url)) {
        res.once('finish',()=>{
          if(res.statusCode>=200&&res.statusCode<300) {
            const upload=req.method==='POST';
            const bytes=Number(upload?req.headers['content-length']:res.getHeader('content-length'));
            if(Number.isSafeInteger(bytes)&&bytes>=0)console.log('TRANSFER '+(upload?'upload ':'download ')+bytes);
          }
        });
      }
      try {
        if(await files(req,res))return;
        if(!res.headersSent)return reply(res,404,false,'Unknown file action.');
      } catch {
        if(!res.headersSent&&!res.destroyed)return reply(res,500,false,'File operation failed.');
        res.destroy();
      }
      return;
    }
    if (req.method === 'GET' && req.url === '/v1/status') {
      if(onAuthenticatedStatus){
        try{await onAuthenticatedStatus();}
        catch{return reply(res,503,false,'Could not save trusted pairing on Windows. Check storage and try again.');}
      }
      if (process.env.JARVIS_TRAY==='1') console.log('PAIRED');
      return reply(res,200,true,'Laptop connected.');
    }
        if (req.method === 'GET' && req.url === '/v1/screen') {
      if (!desktop) return reply(res, 403, false, 'Start the Windows app in desktop mode to share the screen.');
      try {
        const value = await desktop.run('view');
        if (!value.startsWith('JPEG ') || value.length > 1500000)
          return reply(res, 409, false, 'Screen not available. Unlock Windows locally.');
        const jpeg=Buffer.from(value.slice(5),'base64');
        res.writeHead(200, {'Content-Type':'image/jpeg','Content-Length':jpeg.length,'Cache-Control':'no-store','X-Content-Type-Options':'nosniff',Connection:'close'});
        return res.end(jpeg);
      } catch { return reply(res,503,false,'Screen busy or unavailable.'); }
    }
    const isInput=req.method==='POST' && req.url==='/v1/input';
    if (isInput && !desktop) return reply(res,403,false,'Desktop control is off.');
    if (!isInput && (req.method !== 'POST' || req.url !== '/v1/command')) return reply(res,404,false,'Endpoint not available.');
    if (!/^application\/json(?:\s*;.*)?$/i.test(req.headers['content-type'] || '')) {
      return reply(res, 415, false, 'JSON required.');
    }
    const rawLength = req.headers['content-length'];
    if (!/^\d+$/.test(rawLength || '')) return reply(res, 411, false, 'Content length required.');
    if (+rawLength > MAX_BODY) return reply(res, 413, false, 'Command is too long.');
    const requestDeadline=setTimeout(()=>req.destroy(),8000);
    try {
      let total = 0;
      const chunks = [];
      for await (const chunk of req) {
        total += chunk.length;
        if (total > MAX_BODY) return reply(res, 413, false, 'Command is too long.');
        chunks.push(chunk);
      }
      let body;
      try { body = JSON.parse(Buffer.concat(chunks).toString('utf8')); }
      catch { return reply(res, 400, false, 'Invalid command format.'); }
      if(isInput) {
        const line=encode(body);
        if(!line) return reply(res,400,false,'Unsupported desktop input.');
        try {
          const value=await desktop.run(line);
          return value==='OK' ? reply(res,200,true,'Input sent.') :
            reply(res,409,false,'Input refused. Check that Windows is unlocked and the app is not elevated.');
        } catch { return reply(res,503,false,'Input not confirmed. Check Windows before retrying.'); }
      }
      if (!body || Object.keys(body).length !== 1 || typeof body.command !== 'string' || body.command.length > 120) {
        return reply(res, 400, false, 'Invalid command format.');
      }
      const command = normalize(body.command);
      const action = ACTIONS.get(command);
      if (!action) return reply(res, 422, false, 'Unsupported command. Pick a command from the examples.');
      if (busy) return reply(res, 429, false, 'Laptop is busy. Try again in a moment.');
      busy = true;
      try {
        await execute(action);
        return reply(res, 200, true, 'Sent to Windows: ' + command + '.');
      } catch {
        return reply(res, 500, false, 'Windows could not start that action.');
      } finally { busy = false; }
    } catch { if (!res.headersSent && !res.destroyed) reply(res, 400, false, 'Invalid request.'); } finally { clearTimeout(requestDeadline); }
  });
  server.maxConnections = 12;
  // Use a short inactivity timeout even when a client trickles an incomplete request.
  server.setTimeout(10000, (socket) => socket.destroy());
  server.on('checkContinue', (_req, res) => reply(res, 417, false, 'Use a normal request.'));
  return server;
}

async function selectHost() {
  const entries = interfaces();
  if (entries.length === 0) throw new Error('No private IPv4 address. Join the same Wi-Fi as your phone first.');
  console.log('Choose the address of the Wi-Fi or Ethernet network shared with your phone:');
  entries.forEach(({ name, address }, index) => console.log((index + 1) + '. ' + name + ' (' + address + ')'));
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
  try {
    const option = (await rl.question('Network number [Enter cancels]: ')).trim();
    if (!/^[1-9]\d*$/.test(option) || !entries[Number(option) - 1]) throw new Error('No network selected.');
    return entries[Number(option) - 1].address;
  } finally { rl.close(); }
}

async function main() {
  if (process.platform !== 'win32') throw new Error('Start Jarvis Link on Windows.');
  const args=process.argv.slice(2);
  if(args.length===1&&args[0]==='--forget-remembered'){
    try{await openVault().forget();console.log('REMEMBERED FORGOTTEN');}
    catch{console.error('MESH ERROR Could not remove the remembered FRIDAY device.');process.exitCode=1;}
    return;
  }
  const flags=new Set();
  while(args[0]==='--desktop'||args[0]==='--files'){
    const f=args.shift();if(flags.has(f))throw new Error('Duplicate permission flag.');
    flags.add(f);
  }
  const share=flags.has('--desktop');
  const allowFiles=flags.has('--files');

  const tray=process.env.JARVIS_TRAY==='1';
  const remember=args[0]==='--remember';
  if(remember)args.shift();
  const meshRequested=args[0]==='--mesh-peer';
  if(remember&&!meshRequested)throw new Error('Remembered pairing requires FRIDAY Remote mode.');
  if (meshRequested ? (!tray || args.length!==4 || args[2]!=='--host') :
      (args.length && (args.length !== 2 || args[0] !== '--host'))) {
    throw new Error('Usage: node server.cjs [--desktop] [--files] [--host <local IP>]. Configure Remote mode from the Windows dashboard.');
  }
  const host=(meshRequested?args[3]:args[1]) || await selectHost();
  let mesh=null,vault=null,previous=null;
  if(meshRequested){
    try{
      mesh=await openMesh(host,args[1],{requireOnline:!remember});
      if(remember){
        vault=openVault();previous=await vault.read(mesh.identity);
        if(!previous&&!mesh.initiallyOnline)throw new Error('The phone must be online for the first remembered pairing.');
      }
    }catch(err){console.error('MESH ERROR '+err.message);process.exitCode=1;return;}
  }else if(!allowedAddress(host)||!interfaces().some(entry=>entry.address===host)){
    throw new Error('Select a currently assigned private IPv4 address.');
  }
  let tls;
  try{tls=previous?.tls||await localCertificate(host,{durable:remember});}
  catch(err){
    if(mesh){console.error('MESH ERROR Could not generate the secure FRIDAY connection.');process.exitCode=1;return;}
    throw err;
  }
  const pairing=mesh?null:credentials(host,tls.fingerprint);
  const token=mesh?(previous?.token||randomBytes(32)):pairing.token;
  let enrollPromise=null;
  const enroll=!vault||previous?null:()=>{
    if(!enrollPromise){
      enrollPromise=vault.write(mesh.identity,tls,Buffer.from(token))
        .then(()=>console.log('REMEMBERED PAIRED'))
        .catch(err=>{enrollPromise=null;throw err;});
    }
    return enrollPromise;
  };
  const desktop=share?makeDesktop():null;
  const pairSix=tray&&!mesh?createShort(host,tls.fingerprint,token,line=>console.log(line)):null;
  const tick=pairSix?setInterval(()=>pairSix.expire(),1000):null;
  if(tick)tick.unref();
  const selected=Object.values(os.networkInterfaces()).flat().find(e=>e&&e.address===host);
  const mask=selected?.netmask?.split('.').map(Number);
  const hostParts=host.split('.').map(Number);
  const peerInSubnet=addr=>Boolean(mask?.length===4&&allowedAddress(addr)&&addr.split('.').map(Number)
    .every((part,i)=>(part&mask[i])===(hostParts[i]&mask[i])));
  const files=allowFiles?createFiles():null;
  const emitPhoneData=line=>process.stdout.write(line+'\n');
  const preview=tray?createPhonePreview(emitPhoneData,()=>!process.stdout.writableNeedDrain):null;
  const folder=tray&&files?makePhoneFolder(emitPhoneData):null;
  const capabilityPeer=mesh?mesh.permits:peerInSubnet;
  const server=serverFor(tls,token,runAction,false,desktop,pairing,pairSix,files,capabilityPeer,{preview,folder},mesh?mesh.permits:null,enroll);
  if(share) console.log('DESKTOP SHARING ENABLED for this session. Only share the code with your own phone.');
  let stopped=false,meshRefresh=null;
  server.on('error', (e) => {
    console.error(e.code === 'EADDRINUSE' ? 'Port ' + PORT + ' is already in use.' :
      'Could not listen on the selected network address.');
    process.exitCode = 1;
    stop(1);
  });
  server.listen(PORT, host, () => {
    if(!previous){
      console.log('\n'+APP+' is ready. Enter the pairing code in your Android app.');
      console.log(remember?'Keep the pairing code private. Use it only to remember your own phone.':
        'Keep it private. It authorizes commands until this window is closed.\n');
    }
    const pairingCode=previous?null:(remember?'FRIDAY-TRUST1:':mesh?'FRIDAY-MESH1:':'JARVIS1:')+host+':'+PORT+':'+tls.fingerprint+':'+token.toString('hex');
    if (process.env.JARVIS_TRAY==='1') {
      if(mesh){
        meshRefresh=setInterval(async()=>{
          if(!await mesh.refresh()&&!stopped){
            console.error('MESH ERROR The selected phone or Tailscale interface changed. Start a new Remote session.');
            stop(1);
          }
        },10000);
        meshRefresh.unref();
        if(!previous)console.log('MESH CODE '+pairingCode);
      }else console.log('SHORT '+pairSix.code);
      if(!previous)console.log('QR '+matrix(pairingCode).map(row=>row.map(v=>v?'1':'0').join('')).join('/'));
      console.log('MODE '+(share?'Desktop sharing is on':'Voice commands only'));
      if(mesh)console.log(previous?'MESH READY REMEMBERED':'MESH READY');
      return;
    }
    if (process.stdout.isTTY) {
      console.log('On your phone, tap Scan pairing QR and point the camera here:');
      console.log(consoleQR(pairingCode));
    }
    console.log('Manual code: '+pairing.code);
    console.log('\nLeave this window open while using the app. Press Ctrl+C to disconnect immediately.');
  });
  const stop = (code=0) => {
    if(stopped)return; stopped=true;
    if(preview)preview.close();if(folder)folder.setOpen(false);
    if(desktop) desktop.stop(); if(tick)clearInterval(tick); if(pairSix)pairSix.clear(); if(pairing)pairing.dispose();
    if(meshRefresh)clearInterval(meshRefresh);
    if(mesh){mesh.close();token.fill(0);}
    server.close(() => process.exit(typeof code==='number'?code:0));
    server.closeAllConnections();
  };
  if (process.env.JARVIS_TRAY==='1') {
    const parent=readline.createInterface({input:process.stdin});
    parent.once('close',stop);
    parent.on('line',line=>{
      line=line.trim();
      if(line==='stop'){parent.close();return;}
      if(line==='phonepreview on'||line==='phonepreview off'){
        if(preview&&!stopped)preview.setEnabled(line.endsWith(' on'));
        return;
      }
      if(line==='phonefolder on'||line==='phonefolder off'){
        if(folder&&!stopped)folder.setOpen(line.endsWith(' on'));
        return;
      }
      const offer=/^offerfile ([A-Za-z0-9+/=]{4,8192})$/.exec(line);
      if(offer){
        if(!files||stopped){console.log('OUTBOX ERROR');return;}
        const encoded=Buffer.from(offer[1],'base64');
        if(encoded.toString('base64')!==offer[1]){console.log('OUTBOX ERROR');return;}
        files.offerFile(encoded.toString('utf8'))
          .then(()=>{if(!stopped)console.log('OUTBOX READY');},()=>{if(!stopped)console.log('OUTBOX ERROR');});
        return;
      }
      const m=/^(approve|deny) ([a-f0-9]{32})$/.exec(line);
      if(m&&pairSix)pairSix.decide(m[1],m[2]);
    });
    server.once('close',()=>parent.close());
  }
  process.once('SIGINT', stop);
  process.once('SIGTERM', stop);
}

module.exports = { ACTIONS, allowedAddress, localCertificate, normalize, serverFor };
if (require.main === module) main().catch((error) => { console.error(error.message); process.exitCode = 1; });