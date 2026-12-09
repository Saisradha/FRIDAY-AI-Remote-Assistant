'use strict';
const {spawn}=require('node:child_process');
const {randomBytes,X509Certificate,createPrivateKey}=require('node:crypto');
const fs=require('node:fs/promises');
const path=require('node:path');
const MAX=65536;

function vaultLocation(){
 const local=process.env.LOCALAPPDATA;
 if(!local||!path.isAbsolute(local))throw new Error('Windows local app data could not be verified.');
 return path.join(local,'FRIDAY','remembered-device.dpapi');
}

function dpapi(input,decrypt=false){
 if(process.platform!=='win32')return Promise.reject(new Error('Windows DPAPI is required.'));
 if(!Buffer.isBuffer(input)||!input.length||input.length>MAX)return Promise.reject(new Error('Invalid vault data.'));
 const ps=path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
 const script="$ErrorActionPreference='Stop';Add-Type -AssemblyName System.Security;"+
   '$inputBytes=[Convert]::FromBase64String([Console]::In.ReadToEnd());'+
   "$purpose=[Text.Encoding]::UTF8.GetBytes('FRIDAY trusted mesh vault v1');"+
   '$outputBytes=[System.Security.Cryptography.ProtectedData]::'+(decrypt?'Unprotect':'Protect')+
   '($inputBytes,$purpose,[System.Security.Cryptography.DataProtectionScope]::CurrentUser);'+
   '[Console]::Out.Write([Convert]::ToBase64String($outputBytes));';
 return new Promise((resolve,reject)=>{
   const child=spawn(ps,['-NoProfile','-NonInteractive','-EncodedCommand',Buffer.from(script,'utf16le').toString('base64')],
     {windowsHide:true,shell:false,stdio:['pipe','pipe','ignore']});
   let output='';
   const timeout=setTimeout(()=>child.kill(),8000);
   child.stdout.setEncoding('ascii');
   child.stdout.on('data',chunk=>{output+=chunk;if(output.length>MAX*2)child.kill();});
   child.once('error',()=>{clearTimeout(timeout);reject(new Error('Windows DPAPI could not be started.'));});
   child.stdin.on('error',()=>{});
   child.once('close',code=>{
     clearTimeout(timeout);
     const bytes=Buffer.from(output.trim(),'base64');
     if(code!==0||!bytes.length||bytes.length>MAX||bytes.toString('base64')!==output.trim())
       return reject(new Error('Windows DPAPI could not process the vault.'));
     resolve(bytes);
   });
   child.stdin.end(input.toString('base64'));
 });
}

function bindingKey(binding){return ['host','peer','hostId','peerId','owner'].map(key=>binding?.[key]);}

function inspect(data,binding){
 if(data?.version!==1||JSON.stringify(bindingKey(data.binding))!==JSON.stringify(bindingKey(binding)))
   throw new Error('The remembered FRIDAY device does not match this laptop and phone. Forget it first to pair again.');
 if(!/^[0-9a-f]{64}$/.test(data.token||'')||typeof data.cert!=='string'||
    typeof data.key!=='string'||data.cert.length>8192||data.key.length>8192)
   throw new Error('The remembered FRIDAY credentials are invalid. Forget the device and pair again.');
 try{
   const cert=new X509Certificate(data.cert);
   if(cert.checkIP(binding.host)!==binding.host||!cert.checkPrivateKey(createPrivateKey(data.key))||
      Date.parse(cert.validFrom)>Date.now()||Date.parse(cert.validTo)<Date.now())throw new Error();
   return {tls:{cert:Buffer.from(data.cert),key:Buffer.from(data.key),
     fingerprint:cert.fingerprint256.replaceAll(':','').toLowerCase()},token:Buffer.from(data.token,'hex')};
 }catch{throw new Error('The remembered FRIDAY certificate is no longer valid. Forget the device and pair again.');}
}

function openVault(file=vaultLocation(),protect=dpapi){
 const dir=path.dirname(file);
 async function ensureDir(create=false){
   if(create)await fs.mkdir(dir,{recursive:true});
   try{const m=await fs.lstat(dir);if(m.isSymbolicLink()||!m.isDirectory())throw new Error('FRIDAY vault folder is not a regular directory.');return true;}
   catch(err){if(err.code==='ENOENT')return false;throw err;}
 }
 async function metadata(removing=false){
   if(!await ensureDir())return null;
   try{
     const m=await fs.lstat(file);
     if(m.isSymbolicLink()||!m.isFile()||(!removing&&m.size>MAX))throw new Error('The FRIDAY vault is invalid.');
     return m;
   }catch(err){if(err.code==='ENOENT')return null;throw err;}
 }
 return {
   async read(binding){
     if(!await metadata())return null;
     let data,plain;
     try{plain=await protect(await fs.readFile(file),true);data=JSON.parse(plain.toString('utf8'));}
     catch{throw new Error('The remembered FRIDAY vault could not be opened. Forget the device and pair again.');}
     finally{if(plain)plain.fill(0);}
     return inspect(data,binding);
   },
   async write(binding,tls,token){
     const data={version:1,binding,cert:tls.cert.toString('utf8'),key:tls.key.toString('utf8'),token:token.toString('hex')};
     const plain=Buffer.from(JSON.stringify(data));
     let encrypted;
     try{encrypted=await protect(plain);}finally{plain.fill(0);token.fill(0);}
     await ensureDir(true);
     const temp=path.join(dir,'.friday-vault-'+randomBytes(16).toString('hex')+'.tmp');
     let handle;
     try{
       handle=await fs.open(temp,'wx',0o600);
       await handle.writeFile(encrypted);await handle.sync();await handle.close();handle=null;
       await fs.link(temp,file); // Publish atomically without overwriting another device binding.
     }finally{if(handle)await handle.close().catch(()=>{});await fs.unlink(temp).catch(()=>{});}
   },
   async forget(){
     if(!await metadata(true))return false;
     try{await fs.unlink(file);return true;}catch(err){if(err.code==='ENOENT')return false;throw err;}
   },
 };
}
module.exports={dpapi,openVault};
