'use strict';
const qrcode=require('./vendor/package/dist/qrcode.js');
function matrix(code) {
  const qr=qrcode(0,'M'); qr.addData(code.toUpperCase(),'Alphanumeric'); qr.make();
  const n=qr.getModuleCount(), rows=[];
  for(let y=-4;y<n+4;y++){
    const row=[];
    for(let x=-4;x<n+4;x++)row.push(x>=0&&y>=0&&x<n&&y<n&&qr.isDark(y,x));
    rows.push(row);
  }
  if(rows.length%2)rows.push(Array(rows.length).fill(false));
  return rows;
}
function consoleQR(code){
  const rows=matrix(code);const reset='\x1b[0m';const top=['\x1b[97m','\x1b[30m'];const base=['\x1b[107m','\x1b[40m'];
  return rows.filter((_,y)=>y%2===0).map((row,i)=>{
    let prev=-1;
    return row.map((dark,x)=>{
      const a=Number(dark),b=Number(rows[2*i+1][x]);const s=a*2+b;
      const style=s===prev?'':top[a]+base[b];prev=s;return style+'▀';
    }).join('')+reset;
  }).join('\n');
}
module.exports={matrix,consoleQR};
