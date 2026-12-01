/** Bounded CAF display-state protocol. No media URL, token, license or video pixels. */
const MAX_BYTES=128000, CHUNK=16000, MAX_ROWS=24;
const integer=(v,min=0,max=Number.MAX_SAFE_INTEGER)=>Number.isSafeInteger(v)&&v>=min&&v<=max;
const finite=(v,min=-1e7,max=1e7)=>Number.isFinite(v)&&v>=min&&v<=max;
const str=(v,max=80)=>typeof v==='string'&&v.length<=max;
const optional=(v,fn)=>v===null||v===undefined||fn(v);
const arr=(v,max)=>Array.isArray(v)&&v.length<=max;
const exact=(v,n)=>Array.isArray(v)&&v.length===n;
const driver=v=>typeof v==='string'&&/^[0-9]{1,3}$/.test(v);
const need=(ok)=>{if(!ok)throw Error('Invalid timing display packet');};
const panel=p=>p===null||exact(p,4)&&finite(p[0],-100000,100000)&&finite(p[1],-100000,100000)&&finite(p[2],1,100000)&&finite(p[3],1,100000);
const sector=s=>s===null||exact(s,4)&&str(s[0],32)&&integer(s[1],0,15)&&arr(s[2],64)&&s[2].every(v=>integer(v,0,4096))&&str(s[3],32);
const safeText=v=>v===null||str(v);
const base64=s=>{
  need(typeof s==='string'&&s.length%4===0&&/^[A-Za-z0-9+/]*={0,2}$/.test(s));
  return Uint8Array.from(atob(s),c=>c.charCodeAt(0));
};
export class TimingChunks {
  clear(){this.pending=null;}
  accept(packet,now){
    if(packet?.kind!=='chunk'){
      need(new TextEncoder().encode(JSON.stringify(packet)).length<=30000);
      return packet;
    }
    need(str(packet.id,64)&&integer(packet.index,0,7)&&integer(packet.count,1,8)&&
         packet.index<packet.count&&str(packet.data,21336));
    if(packet.index===0)this.pending={id:packet.id,count:packet.count,next:0,started:now,parts:[],bytes:0};
    const p=this.pending;
    need(p&&p.id===packet.id&&p.count===packet.count&&p.next===packet.index&&finite(now-p.started,0,5000));
    const bytes=base64(packet.data);
    need(bytes.length>0&&bytes.length<=CHUNK&&p.bytes+bytes.length<=MAX_BYTES);
    p.parts.push(bytes);p.bytes+=bytes.length;p.next++;
    if(p.next!==p.count)return null;
    const result=new Uint8Array(p.bytes);let offset=0;
    for(const part of p.parts){result.set(part,offset);offset+=part.length;}
    this.clear();
    return JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(result));
  }
}
function geometry(p){
  need(str(p.id,64)&&str(p.type)&&str(p.name)&&str(p.outline,16388)&&arr(p.drivers,MAX_ROWS)&&
       arr(p.corners,64)&&arr(p.sectors,64)&&typeof p.finish==='boolean'&&optional(p.startLine,v=>finite(v,0,1)));
  const bytes=base64(p.outline);
  need(bytes.length<=3072*4&&bytes.length%8===0);
  const view=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength),outline=[];
  for(let i=0;i<bytes.length;i+=8){
    const x=view.getFloat32(i,true),y=view.getFloat32(i+4,true);need(finite(x)&&finite(y));outline.push([x,y]);
  }
  const drivers=new Map();
  for(const d of p.drivers){
    need(exact(d,6)&&driver(d[0])&&!drivers.has(d[0])&&str(d[1],8)&&integer(d[2],-2147483648,2147483647)&&d.slice(3).every(v=>str(v,32)));
    drivers.set(d[0],d);
  }
  for(const corner of [...p.corners,...p.sectors])need(exact(corner,3)&&integer(corner[0],0,1000)&&finite(corner[1])&&finite(corner[2]));
  return {...p,outline,drivers};
}
function table(p){
  need(integer(p.id)&&integer(p.clockEpoch)&&arr(p.rows,MAX_ROWS)&&arr(p.stoppedDrivers??[],MAX_ROWS));
  const numbers=new Set();
  for(const r of p.rows){
    need(exact(r,15)&&driver(r[0])&&!numbers.has(r[0])&&optional(r[1],v=>integer(v,1,99))&&
      typeof r[2]==='boolean'&&typeof r[3]==='boolean'&&optional(r[4],v=>integer(v,-99,99))&&
      sector(r[5])&&sector(r[6])&&exact(r[7],3)&&r[7].every(sector)&&r.slice(8,12).every(safeText)&&
      integer(r[12],0,1000)&&optional(r[13],v=>integer(v,0,500))&&optional(r[14],v=>integer(v,0,8)));
    numbers.add(r[0]);
  }
  need((p.stoppedDrivers??[]).every(n=>driver(n)&&numbers.has(n)));
  return p;
}
function frame(p){
  need(integer(p.sequence,1)&&integer(p.clockEpoch)&&integer(p.tableId)&&str(p.geometry,64)&&
    integer(p.position,0,604800000)&&integer(p.utc,0,4102444800000)&&
    ['TRACK','OFF'].includes(p.mapMode)&&panel(p.map)&&panel(p.tower)&&
    finite(p.density,.25,10)&&finite(p.fontScale,.25,10)&&finite(p.rotation,-10000,10000)&&
    finite(p.mapOpacity,0,1)&&finite(p.towerOpacity,0,1)&&finite(p.dot,1,40)&&finite(p.label,1,80)&&
    finite(p.towerFont,.25,5)&&finite(p.towerHeader,0,10000)&&str(p.speedUnit,16)&&
    typeof p.tv==='boolean'&&optional(p.onTop,driver)&&optional(p.leader,driver)&&
    integer(p.condition,0,15)&&arr(p.yellow,64)&&p.yellow.every(y=>exact(y,2)&&integer(y[0],0,1000)&&integer(y[1],1,2))&&
    exact(p.header,5)&&str(p.header[0])&&str(p.header[1])&&integer(p.header[2],-2147483648,2147483647)&&str(p.header[3])&&
    arr(p.header[4],6)&&p.header[4].every(w=>str(w,32))&&optional(p.message,v=>str(v,220))&&arr(p.cars,MAX_ROWS));
  const seen=new Set();
  for(const c of p.cars){
    need(Array.isArray(c)&&c.length>=6&&c.length<=16&&c.length%2===0&&driver(c[0])&&!seen.has(c[0])&&
      integer(c[5],0,5)&&c.slice(1,5).every(v=>finite(v))&&c.slice(6).every(v=>finite(v)));
    seen.add(c[0]);
  }
  return p;
}
export class ReceiverTimingState {
  constructor(){this.chunks=new TimingChunks();this.reset();}
  reset(){this.id='';this.sender='';this.geometry=null;this.table=null;this.frame=null;this.epoch=-1;this.sequence=0;this.minimumEpoch=0;this.received=-1;this.tableReceived=-1;this.chunks.clear();this.revision=(this.revision??0)+1;}
  begin(id,sender){this.reset();need(str(id,80)&&id.length>0&&str(sender,200));this.id=id;this.sender=sender;}
  seek(){this.minimumEpoch=Math.max(this.minimumEpoch,this.epoch+1);this.frame=null;this.table=null;this.received=-1;this.tableReceived=-1;this.chunks.clear();this.revision++;}
  accept(envelope,sender,now){
    if(!this.id||sender!==this.sender||envelope?.playbackId!==this.id||!integer(envelope.epoch)||envelope.epoch<this.minimumEpoch||envelope.epoch<this.epoch)return false;
    try{
      const p=this.chunks.accept(envelope.packet,now);
      if(!p)return false;
      need(p.version===1&&p.playbackId===this.id);
      if(p.kind!=='geometry')need(p.clockEpoch===envelope.epoch);
      if(p.kind==='geometry'){
        const g=geometry(p);
        if(this.geometry?.id!==g.id){this.geometry=g;this.frame=null;this.revision++;}
      }else if(p.kind==='table'){
        const t=table(p);
        if(t.clockEpoch<this.minimumEpoch||t.clockEpoch<this.epoch||
          this.table&&t.clockEpoch===this.table.clockEpoch&&t.id<this.table.id)return false;
        this.table=t;this.tableReceived=now;this.revision++;
      }else if(p.kind==='frame'){
        const f=frame(p);
        if(f.sequence<=this.sequence||f.clockEpoch<this.minimumEpoch||f.clockEpoch<this.epoch||
          f.geometry&&f.geometry!==this.geometry?.id||
          this.table?.clockEpoch!==f.clockEpoch||this.table?.id!==f.tableId)return false;
        this.epoch=f.clockEpoch;this.sequence=f.sequence;this.frame=f;this.received=now;this.revision++;
      }else return false;
      return true;
    }catch{this.chunks.clear();return false;}
  }
  snapshot(now,position,advancing){
    const f=this.frame;
    if(!f||!finite(position,0,604800000)||!finite(now-this.received,0,advancing?1500:10000))return null;
    const table=this.table?.clockEpoch===f.clockEpoch&&this.table?.id===f.tableId&&
      finite(now-this.tableReceived,0,10000)?this.table:null;
    // Never extrapolate beyond the last transmitted measured sample.
    const steps=Math.max(0,(position-f.position)/200);
    const cars=f.cars.map(c=>{
      const points=[[c[1],c[2]],[c[3],c[4]]];
      for(let i=6;i<c.length;i+=2)points.push([c[i],c[i+1]]);
      const t=Math.min(steps,points.length-1),i=Math.min(Math.floor(t),points.length-2),q=t-i;
      const interpolate=(axis)=>{
        const a=points[i][axis],b=points[i+1][axis],p=points[Math.max(0,i-1)][axis],z=points[Math.min(points.length-1,i+2)][axis],s=b-a;
        const tangent=(x,y)=>x*y<=0?0:2*x*y/(x+y);
        const m0=i===0?s:tangent(a-p,s),m1=i+1===points.length-1?s:tangent(s,z-b);
        const q2=q*q,q3=q2*q;
        return Math.max(Math.min(a,b),Math.min(Math.max(a,b),(2*q3-3*q2+1)*a+(q3-2*q2+q)*m0+(-2*q3+3*q2)*b+(q3-q2)*m1));
      };
      return {number:c[0],x:interpolate(0),y:interpolate(1),state:c[5]};
    });
    const saturated=f.mapMode!=='OFF'&&cars.length>0&&f.cars.some(c=>steps>(c.length-4)/2);
    return {frame:f,geometry:this.geometry,table,cars,revision:this.revision,saturated};
  }
}
const argb=v=>'#'+(v>>>0).toString(16).padStart(8,'0').slice(2);
const pace=['#999','#ffd747','#5cdd79','#c38bff'];
function drawText(ctx,text,x,y,max){ctx.fillText(String(text??''),x,y,max);}
function track(ctx,s){
  const f=s.frame,g=s.geometry,p=f.map;
  if(f.mapMode!=='TRACK'||!p||!g||g.outline.length<4)return 0;
  const [x,y,w,h]=p;ctx.save();ctx.beginPath();ctx.rect(x,y,w,h);ctx.clip();ctx.globalAlpha=f.mapOpacity;
  const rad=f.rotation*Math.PI/180,cos=Math.cos(rad),sin=Math.sin(rad);
  const rotate=(a,b)=>[a*cos-b*sin,-(a*sin+b*cos)];
  const points=g.outline.map(q=>rotate(q[0],q[1]));
  let minX=Infinity,minY=Infinity,maxX=-Infinity,maxY=-Infinity;
  for(const [a,b] of points){minX=Math.min(minX,a);maxX=Math.max(maxX,a);minY=Math.min(minY,b);maxY=Math.max(maxY,b);}
  const margin=Math.min(Math.min(w,h)/4,Math.max(12,f.label*f.density*f.fontScale*2));
  const scale=Math.min((w-2*margin)/Math.max(1,maxX-minX),(h-2*margin)/Math.max(1,maxY-minY));
  const project=(a,b)=>{const [u,v]=rotate(a,b);return [x+w/2+(u-(minX+maxX)/2)*scale,y+h/2+(v-(minY+maxY)/2)*scale];};
  ctx.beginPath();g.outline.forEach((q,i)=>{const [u,v]=project(q[0],q[1]);if(i)ctx.lineTo(u,v);else ctx.moveTo(u,v);});
  if(g.finish)ctx.closePath();ctx.strokeStyle=f.condition===0?'#ddd':'#ffd747';ctx.lineWidth=Math.max(1,2*f.density);ctx.stroke();
  const dot=Math.max(1,f.dot*f.density/2),font=Math.max(7,f.label*f.density*f.fontScale);
  ctx.font='600 '+font+'px system-ui';ctx.textBaseline='middle';
  for(const car of s.cars){
    const [u,v]=project(car.x,car.y),d=g.drivers.get(car.number);
    ctx.fillStyle=d?argb(d[2]):'#fff';ctx.beginPath();ctx.arc(u,v,dot,0,Math.PI*2);ctx.fill();
    // Choose an exterior diagonal relative to circuit centre. Exact native
    // callout/flag/Edge/Pit parity remains a separate promotion gate.
    const sign=u<x+w/2?-1:1,vertical=v<y+h/2?-1:1,dx=sign*(dot+font*.55),dy=vertical*(dot+font*.55);
    ctx.strokeStyle=ctx.fillStyle;ctx.lineWidth=1;ctx.beginPath();ctx.moveTo(u,v);ctx.lineTo(u+dx,v+dy);ctx.stroke();
    ctx.fillStyle='#fff';ctx.textAlign=sign<0?'right':'left';drawText(ctx,d?.[1]??car.number,u+dx,v+dy,font*3);
  }
  if(s.cars.length===0&&f.message){ctx.fillStyle='#fff';ctx.textAlign='center';drawText(ctx,f.message,x+w/2,y+h-8,w-12);}
  ctx.restore();return s.cars.length;
}
function tower(ctx,s){
  const f=s.frame,p=f.tower;
  if(!p)return 0;
  const [x,y,w,h]=p;ctx.save();ctx.beginPath();ctx.rect(x,y,w,h);ctx.clip();ctx.globalAlpha=f.towerOpacity;
  ctx.fillStyle='#15151d';ctx.fillRect(x,y,w,h);
  const fs=Math.max(7,11*f.density*f.fontScale*f.towerFont),headerH=Math.min(h,fs*2.4);
  ctx.font='600 '+fs+'px system-ui';ctx.textBaseline='middle';ctx.textAlign='left';ctx.fillStyle='#fff';
  drawText(ctx,f.header[0]+' '+f.header[1]+' '+f.header[3],x+4,y+headerH*.3,w-8);
  drawText(ctx,f.header[4].join('  '),x+4,y+headerH*.75,w-8);
  const rows=s.table?.rows??[],rowH=Math.max(fs*2.4,(h-headerH)/Math.max(1,rows.length));
  let painted=0;
  for(const r of rows){
    const top=y+headerH+painted*rowH;if(top>=y+h)break;
    const d=s.geometry?.drivers.get(r[0]),label=d?.[1]??r[0],stopped=s.table.stoppedDrivers?.includes(r[0]);
    ctx.fillStyle=r[0]===f.onTop?'#45454f':painted%2?'#24242d':'#1b1b24';ctx.fillRect(x,top,w,rowH);
    ctx.fillStyle=d?argb(d[2]):'#ddd';ctx.fillRect(x,top,Math.max(2,fs*.18),rowH);
    ctx.fillStyle='#fff';
    drawText(ctx,(r[1]??'–')+' '+label+' '+(r[4]??''),x+5,top+fs*.65,w*.31);
    drawText(ctx,r[3]?'OUT':stopped?'STOP':r[2]?'PIT':r[9]??r[8]??'',x+w*.34,top+fs*.65,w*.28);
    drawText(ctx,(r[11]??'')+' '+(r[12]??'')+' '+(r[13]??'')+'/'+(r[14]??''),x+w*.63,top+fs*.65,w*.35);
    drawText(ctx,(r[5]?.[0]??'')+' '+(r[6]?.[0]??'')+' '+(r[10]??''),x+5,top+fs*1.55,w*.46);
    for(let j=0;j<3;j++){
      const cell=r[7][j];if(!cell)continue;
      const left=x+w*(.48+j*.17),width=w*.16;
      ctx.fillStyle=pace[cell[1]]??'#ccc';drawText(ctx,cell[0],left,top+fs*1.55,width);
      const n=cell[2].length;
      if(n)for(let k=0;k<n;k++){ctx.fillStyle=pace[cell[2][k]&3]??'#888';ctx.fillRect(left+k*width/n,top+rowH-3,Math.max(1,width/n-1),2);}
    }
    painted++;
  }
  if(!painted){ctx.fillStyle='#fff';drawText(ctx,f.message??'Waiting for timing rows…',x+5,y+headerH+fs,w-10);}
  ctx.restore();return painted;
}
export function paintTiming(ctx,snapshot,scene,width,height){
  ctx.setTransform(1,0,0,1,0,0);ctx.clearRect(0,0,width,height);
  if(!snapshot)return null;
  const f=snapshot.frame;
  if(f.tower&&!snapshot.table)return null;
  if(f.mapMode==='TRACK'&&(!f.map||!snapshot.geometry||snapshot.geometry.outline.length<4))return null;
  ctx.setTransform(width/scene.width,0,0,height/scene.height,0,0);
  const rows=tower(ctx,snapshot),cars=track(ctx,snapshot);
  return {version:1,epoch:snapshot.frame.clockEpoch,sequence:snapshot.frame.sequence,rows,cars};
}
