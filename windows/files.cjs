'use strict';

const fs = require('node:fs');
const fsp = fs.promises;
const path = require('node:path');
const { randomBytes } = require('node:crypto');
const { execFile } = require('node:child_process');
const { pipeline } = require('node:stream/promises');
const { promisify } = require('node:util');
const exec = promisify(execFile);
const nativeReal = promisify(fs.realpath.native);
const lstat = file => fsp.lstat(file,{bigint:true});

const MAX_BYTES = 512 * 1024 * 1024;
const MAX_LIST = 500;
const MAX_OFFSET = 99000;
const TEMP_PREFIX = '.jarvis-upload-';
const jsonHeaders = {
  'Content-Type': 'application/json; charset=utf-8',
  'Cache-Control': 'no-store',
  'X-Content-Type-Options': 'nosniff',
  Connection: 'close',
};

class FileError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

function send(res, code, body) {
  const data = Buffer.from(JSON.stringify(body), 'utf8');
  res.writeHead(code, { ...jsonHeaders, 'Content-Length': data.length });
  res.end(data);
}

// Root IDs are sourced from Windows itself. This avoids opening or enumerating mapped network drives.
async function getLocalDrives() {
  if (process.platform !== 'win32') return [];
  const ps = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'WindowsPowerShell', 'v1.0', 'powershell.exe');
  const script = [
    "$ErrorActionPreference='Stop';",
    '[IO.DriveInfo]::GetDrives() | Where-Object {',
    "$_.DriveType -in 'Fixed','Removable' -and $_.IsReady",
    '} | ForEach-Object {',
    "$_.Name.Substring(0,1) + '|' + $_.TotalSize + '|' + $_.AvailableFreeSpace",
    '}',
  ].join(' ');
  const { stdout } = await exec(ps, ['-NoProfile', '-NonInteractive', '-Command', script], {
    windowsHide:true, timeout:8000, maxBuffer:16384
  });
  return stdout.trim().split(/\r?\n/).flatMap(line => {
    const match = /^([A-Z])\|(\d+)\|(\d+)$/.exec(line.trim());
    return match ? [{id:match[1], root:match[1]+':\\', name:match[1]+':', total:Number(match[2]), free:Number(match[3])}] : [];
  });
}

function validSegment(name) {
  if (!name || name.length > 255 || name === '.' || name === '..' ||
      /[<>:"\\|?*\x00-\x1f\x7f]/u.test(name) || /[ .]$/u.test(name) ||
      name.toLowerCase().startsWith(TEMP_PREFIX)) return false;
  // A device name remains reserved even with an extension or trailing spaces in the stem.
  const stem = name.split('.', 1)[0].replace(/ +$/u, '');
  return !/^(?:con|prn|aux|nul|conin\$|conout\$|com[0-9¹²³]|lpt[0-9¹²³])$/iu.test(stem);
}

function segments(value) {
  if (value === '') return [];
  if (typeof value !== 'string' || value.length > 2048) throw new FileError(400,'Invalid file path.');
  const parts = value.split('/');
  if (parts.length > 64 || !parts.every(validSegment)) throw new FileError(400,'Invalid file path.');
  return parts;
}

function samePath(a,b) {
  return process.platform === 'win32' ? a.toLowerCase() === b.toLowerCase() : a === b;
}

async function resolvePath(root, parts) {
  const rootMeta = await lstat(root);
  if (!rootMeta.isDirectory() || rootMeta.isSymbolicLink()) throw new FileError(403,'This drive is unavailable.');
  const base = await nativeReal(root);
  if (!samePath(path.resolve(root), path.resolve(base))) throw new FileError(403,'Redirected drives are not shared.');
  let result = base;
  let meta = rootMeta;
  for (const part of parts) {
    if (!meta.isDirectory()) throw new FileError(404,'Folder not found.');
    result = path.join(result,part);
    meta = await lstat(result);
    if (meta.isSymbolicLink() || (!meta.isDirectory() && !meta.isFile()) ||
        !samePath(result, await nativeReal(result))) throw new FileError(403,'Links and redirected files are not shared.');
  }
  return {value:result, meta};
}
function sameFile(a,b) {
  // libuv's Windows path lstat can omit the volume serial (dev 0), while fstat fills it in.
  // The native path check above stays on the already-approved drive in either case.
  return a.ino !== 0n && a.ino === b.ino &&
    (a.dev === b.dev || a.dev === 0n || b.dev === 0n) && a.birthtimeNs === b.birthtimeNs;
}

function routeOf(raw) {
  return String(raw || '').split('?')[0];
}

function parse(raw, list) {
  let url;
  try { url = new URL(raw, 'http://localhost'); }
  catch { throw new FileError(400,'Invalid request.'); }
  if ([...url.searchParams.keys()].some(k => k !== 'drive' && k !== 'path' && !(list && k === 'offset')) ||
      url.searchParams.getAll('drive').length !== 1 || url.searchParams.getAll('path').length !== 1)
    throw new FileError(400,'A drive and path are required.');
  const drive = url.searchParams.get('drive');
  if (!/^[A-Z]$/.test(drive)) throw new FileError(400,'Invalid drive.');
  const offsets=url.searchParams.getAll('offset');
  if (offsets.length>1 || (offsets.length && (!/^(?:0|[1-9]\d{0,4})$/.test(offsets[0]) || Number(offsets[0])>MAX_OFFSET)))
    throw new FileError(400,'Invalid folder page.');
  return {drive, parts:segments(url.searchParams.get('path')), offset:Number(offsets[0] || 0)};
}

async function listDirectory(file, drive, parts, offset) {
  if (!file.meta.isDirectory()) throw new FileError(404,'Folder not found.');
  const entries = [];
  let scanned = 0;
  let truncated = false;
  const dir = await fsp.opendir(file.value);
  for await (const entry of dir) {
    if (++scanned <= offset) continue;
    if (scanned > offset+MAX_LIST) { truncated = true; break; }
    if (!validSegment(entry.name) || entry.isSymbolicLink() || (!entry.isFile() && !entry.isDirectory())) continue;
    try {
      const p = path.join(file.value,entry.name);
      const meta = await lstat(p);
      if (meta.isSymbolicLink() || !samePath(p,await nativeReal(p)) ||
          (!meta.isFile() && !meta.isDirectory())) continue;
      entries.push({name:entry.name,type:meta.isDirectory()?'directory':'file',
        size:meta.isDirectory()?0:Number(meta.size),modified:Number(meta.mtimeMs)});
    } catch (err) {
      if (!['ENOENT','EPERM','EACCES','EBUSY','ENOTDIR','UNKNOWN','EINVAL'].includes(err.code)) throw err;
    }
  }
  entries.sort((a,b)=>(a.type==='directory'?0:1)-(b.type==='directory'?0:1) || a.name.localeCompare(b.name));
  const next=offset+MAX_LIST;
  return {entries, drive, path:parts.join('/'),...(truncated&&next<=MAX_OFFSET?{nextOffset:next}:{truncated})};
}

async function download(res, drive, parts, offered = null) {
  if (!parts.length) throw new FileError(400,'Choose a file to download.');
  const safe = await resolvePath(drive.root,parts);
  if (!safe.meta.isFile()) throw new FileError(400,'Choose a file to download.');
  if(offered && (!sameFile(safe.meta,offered)||safe.meta.size!==offered.size||safe.meta.mtimeNs!==offered.mtimeNs))
    throw new FileError(410,'The offered file changed. Offer it again from Windows.');
  if (safe.meta.size > MAX_BYTES) throw new FileError(413,'Files larger than 512 MiB cannot be transferred.');
  let fh = await fsp.open(safe.value,fs.constants.O_RDONLY | (fs.constants.O_NOFOLLOW || 0));
  try {
    const current = await fh.stat({bigint:true});
    const check = await resolvePath(drive.root,parts);
    if (!current.isFile() || !sameFile(current,safe.meta) || !sameFile(current,check.meta))
      throw new FileError(409,'The file changed while it was being opened. Try again.');
    if(offered && (current.size!==offered.size||current.mtimeNs!==offered.mtimeNs))
      throw new FileError(410,'The offered file changed. Offer it again from Windows.');
    const size = Number(current.size);
    if (!Number.isSafeInteger(size)||size>MAX_BYTES) throw new FileError(413,'Files larger than 512 MiB cannot be transferred.');
    res.writeHead(200,{
      ...jsonHeaders,'Content-Type':'application/octet-stream','Content-Length':size,
      'Content-Disposition':'attachment',
    });
    if (size === 0) res.end();
    else {
      const stream = fh.createReadStream({start:0,end:size-1,autoClose:true});
      fh = null;
      await pipeline(stream,res);
    }
  } finally { if (fh) await fh.close(); }
}

async function upload(req, drive, parts) {
  if (!parts.length) throw new FileError(400,'A destination filename is required.');
  const lengthHeader = req.headers['content-length'];
  if (typeof lengthHeader!=='string' || !/^(?:0|[1-9]\d{0,9})$/.test(lengthHeader))
    throw new FileError(411,'A valid file size is required.');
  const length = Number(lengthHeader);
  if (length > MAX_BYTES) throw new FileError(413,'Files larger than 512 MiB cannot be transferred.');
  if (req.headers['content-type']!=='application/octet-stream') throw new FileError(415,'Expected a binary file.');
  const folders = parts.slice(0,-1);
  const directory = await resolvePath(drive.root,folders);
  if (!directory.meta.isDirectory()) throw new FileError(404,'Destination folder not found.');
  const target = path.join(directory.value,parts.at(-1));
  try { await lstat(target); throw new FileError(409,'A file with that name already exists.'); }
  catch (err) { if (err.code!=='ENOENT') throw err; }
  const temp = path.join(directory.value,TEMP_PREFIX+randomBytes(16).toString('hex')+'.tmp');
  let fh, created=null, bytes=0;
  try {
    fh = await fsp.open(temp, 'wx', 0o600);
    created=await fh.stat({bigint:true});
    for await(const chunk of req) {
      bytes += chunk.length;
      if (bytes > length) throw new FileError(400,'The upload size did not match.');
      let done = 0;
      while (done < chunk.length) {
        const out = await fh.write(chunk,done,chunk.length-done);
        if (!out.bytesWritten) throw new FileError(500,'The laptop could not write this file.');
        done += out.bytesWritten;
      }
    }
    if (bytes!==length || !req.complete) throw new FileError(400,'The upload did not finish.');
    await fh.sync();
    const original = await fh.stat({bigint:true});
    await fh.close(); fh=null;
    const check = await resolvePath(drive.root,folders);
    const localTemp = await lstat(temp);
    if (!sameFile(check.meta,directory.meta) || localTemp.isSymbolicLink() || !sameFile(localTemp,original))
      throw new FileError(409,'The destination changed. Try again.');
    // Hard linking within one folder installs the completed file atomically and never overwrites.
    try { await fsp.link(temp,target); }
    catch (err) {
      if (['EXDEV','ENOTSUP','EOPNOTSUPP','ENOSYS','EINVAL','UNKNOWN'].includes(err.code))
        throw new FileError(422,'This drive cannot safely receive uploads. Use an NTFS drive.');
      throw err;
    }
  } finally {
    if (fh) await fh.close().catch(()=>{});
    if (created) {
      // Only clean our own freshly created temporary file within the original directory.
      try {
        const still = await resolvePath(drive.root,folders);
        const checkTemp=await lstat(temp);
        if (sameFile(still.meta,directory.meta)&&sameFile(checkTemp,created)&&!checkTemp.isSymbolicLink()) await fsp.unlink(temp);
      } catch {}
    }
  }
}

function errorResponse(err) {
  if (err instanceof FileError) return [err.status,err.message];
  if (['ENOENT','ENOTDIR'].includes(err.code)) return [404,'File or folder not found.'];
  if (['EACCES','EPERM','ELOOP'].includes(err.code)) return [403,'Windows did not allow access to that file or folder.'];
  if (err.code==='EBUSY') return [423,'Windows is using this file or folder. Close it on the laptop and try again.'];
  if (err.code==='EEXIST') return [409,'A file with that name already exists.'];
  if (err.code==='ENOSPC') return [507,'The laptop drive is full.'];
  return [500,'The laptop could not complete the file request.'];
}

function createFiles({ listDrives = getLocalDrives } = {}) {
  let cache=[], listed=0, discovery=null, transfers=0;
  const outbox=new Map();
  const expire=()=>{ for(const [id,item] of outbox)if(item.expires<=Date.now())outbox.delete(id); };
  // This is called by the local parent application, never a network route.
  async function offerFile(selected){
    if(typeof selected!=='string'||!path.isAbsolute(selected))throw new Error('Select a local file');
    const drive=(await devices()).find(d=>{
      const relative=path.relative(d.root,selected);
      return relative&&!path.isAbsolute(relative)&&relative!=='..'&&!relative.startsWith('..'+path.sep);
    });
    if(!drive)throw new Error('Select a file from a local drive');
    const parts=segments(path.relative(drive.root,selected).split(path.sep).join('/'));
    const safe=await resolvePath(drive.root,parts);
    if(!safe.meta.isFile()||safe.meta.size>MAX_BYTES)throw new Error('Select a file up to 512 MiB');
    expire();
    while(outbox.size>=8)outbox.delete(outbox.keys().next().value);
    outbox.set(randomBytes(16).toString('hex'),{drive,parts,name:parts[parts.length-1],meta:safe.meta,expires:Date.now()+900000});
  }
  async function devices() {
    if(Date.now()-listed>2000) {
      if(!discovery) discovery = Promise.resolve().then(listDrives).then(found=>{
        cache=found.filter(d=>/^[A-Z]$/.test(d.id) && path.isAbsolute(d.root));
        listed=Date.now();
      }).finally(()=>{ discovery=null; });
      await discovery;
    }
    return cache;
  }
  const handle=async (req,res) => {
    const route=routeOf(req.url);
    if(!route.startsWith('/v1/files/')) return false;
    try {
      const verb=req.method;
      if(verb==='GET' && route==='/v1/files/roots'){
        if(req.url!==route) throw new FileError(400,'Unexpected search parameters.');
        const drives=(await devices()).map(({id,name,total,free})=>({id,name,total,free}));
        send(res,200,{drives});return true;
      }
      if(verb==='GET'&&route==='/v1/files/outbox'&&req.url===route){
        expire();send(res,200,{offers:Array.from(outbox,([id,item])=>({id,name:item.name,size:Number(item.meta.size)}))});return true;
      }
      if(verb==='GET'&&route.startsWith('/v1/files/outbox/')){
        const id=route.slice('/v1/files/outbox/'.length);
        if(req.url!==route||!/^[a-f0-9]{32}$/.test(id))throw new FileError(400,'Invalid file offer.');
        expire();const offer=outbox.get(id);
        if(!offer)throw new FileError(404,'This file offer expired. Offer it again from Windows.');
        if(transfers>=2)throw new FileError(429,'Two transfers are already running. Try again shortly.');
        transfers++;
        try{await download(res,offer.drive,offer.parts,offer.meta);}
        finally{transfers--;}
        return true;
      }
      const list=verb==='GET' && route==='/v1/files/list';
      const get=verb==='GET' && route==='/v1/files/download';
      const put=verb==='POST' && route==='/v1/files/upload';
      if(!list&&!get&&!put) throw new FileError(404,'File action not available.');
      const parsed=parse(req.url,list);
      const drive=(await devices()).find(d=>d.id===parsed.drive);
      if(!drive) throw new FileError(404,'Local drive not available.');
      if(list){
        const file=await resolvePath(drive.root,parsed.parts);
        send(res,200,await listDirectory(file,drive.id,parsed.parts,parsed.offset));
      } else {
        if(transfers>=2) throw new FileError(429,'Two transfers are already running. Try again shortly.');
        transfers++;
        try {
          if(get) await download(res,drive,parsed.parts);
          else { await upload(req,drive,parsed.parts); send(res,201,{ok:true,message:'File saved on the laptop.'}); }
        } finally { transfers--; }
      }
    } catch(err) {
      if(res.headersSent) { if(!res.destroyed)res.destroy(); }
      else if(!res.destroyed) {
        const [status,message]=errorResponse(err);
        send(res,status,{ok:false,message});
      }
    }
    return true;
  };
  handle.offerFile=offerFile;
  return handle;
}
module.exports = { createFiles };
