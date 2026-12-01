import {quads,fitScene} from './receiver-model.mjs';
import {attachCastScene,ReceiverDrawGate} from './cast-scene-controller.mjs';
import {paintTiming} from './timing-receiver.mjs';
const video=document.querySelector('#video'),canvas=document.querySelector('#scene'),status=document.querySelector('#status');
const gl=canvas.getContext('webgl',{alpha:false,preserveDrawingBuffer:false});
const hud=document.querySelector('#timing');let hudContext=null;
hud.width=1;hud.height=1;hud.hidden=true;
let hudKey='',hudLastAt=-1;
function renderTiming(fit){
  const now=performance.now(),snapshot=channel?.timingSnapshot(now);
  if(!snapshot){
    if(!hud.hidden){hud.hidden=true;hud.width=1;hud.height=1;hudKey='';}
    return;
  }
  if(!hudContext)hudContext=hud.getContext('2d');
  if(!hudContext)return;
  hud.hidden=false;
  const scale=Math.min(1,1920/fit.width,1080/fit.height),w=Math.max(1,Math.round(fit.width*scale)),h=Math.max(1,Math.round(fit.height*scale));
  for(const k in fit){const value=fit[k]+'px';if(hud.style[k]!==value)hud.style[k]=value;}
  const key=snapshot?loadEpoch+':'+snapshot.revision+':'+Math.round(video.currentTime*1000)+':'+w+':'+h:'empty';
  if(key===hudKey||snapshot&&hudLastAt>=0&&now-hudLastAt<16)return;
  if(hud.width!==w||hud.height!==h){hud.width=w;hud.height=h;}
  const result=paintTiming(hudContext,snapshot,scene,w,h);
  hudKey=key;hudLastAt=now;
  if(result)channel?.timingDrawn(result);
}
let scene=null,geometry=[],reported=false,failed=false,channel=null,loadReady=false;
let loadEpoch=0, frameSerial=0, uploadedFrame=null, videoCallback=null;
let layoutRevision=0, uploadedLayout=-1;
const drawGate=new ReceiverDrawGate();
const hasVideoCallback=typeof video.requestVideoFrameCallback==='function';
function watchVideoFrame(epoch){
  if(!hasVideoCallback)return;
  videoCallback=video.requestVideoFrameCallback(()=>{
    if(epoch!==loadEpoch||failed)return;
    frameSerial++;watchVideoFrame(epoch);
  });
}
function resetFrameOwner(){
  loadEpoch++;frameSerial=0;uploadedFrame=null;loadReady=false;drawGate.invalidate();
  if(videoCallback!==null&&typeof video.cancelVideoFrameCallback==='function')
    video.cancelVideoFrameCallback(videoCallback);
  watchVideoFrame(loadEpoch);
}
video.addEventListener('loadeddata',()=>{loadReady=true;uploadedFrame=null;drawGate.invalidate();});
const message=text=>{status.textContent=text;status.hidden=!text;};
function shader(type,code){
  const s=gl.createShader(type);gl.shaderSource(s,code);gl.compileShader(s);
  if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw Error('Receiver shader compilation failed.');return s;
}
function initialize(){
  if(!gl)throw Error('The TV receiver does not support WebGL.');
  const precision=gl.getShaderPrecisionFormat(gl.FRAGMENT_SHADER,gl.HIGH_FLOAT)?.precision>0?'highp':'mediump';
  const p=gl.createProgram();
  gl.attachShader(p,shader(gl.VERTEX_SHADER,`attribute vec2 p;attribute vec2 uv;varying ${precision} vec2 t;void main(){gl_Position=vec4(p,0.,1.);t=uv;}`));
  gl.attachShader(p,shader(gl.FRAGMENT_SHADER,`precision ${precision} float;uniform sampler2D frame;varying ${precision} vec2 t;void main(){gl_FragColor=texture2D(frame,t);}`));
  gl.linkProgram(p);if(!gl.getProgramParameter(p,gl.LINK_STATUS))throw Error('Receiver shader linking failed.');
  gl.useProgram(p);gl.uniform1i(gl.getUniformLocation(p,'frame'),0);
  const texture=gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,texture);
  for(const param of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])gl.texParameteri(gl.TEXTURE_2D,param,gl.LINEAR);
  for(const param of [gl.TEXTURE_WRAP_S,gl.TEXTURE_WRAP_T])gl.texParameteri(gl.TEXTURE_2D,param,gl.CLAMP_TO_EDGE);
  gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL,true);
  const attrs=[gl.getAttribLocation(p,'p'),gl.getAttribLocation(p,'uv')],buffers=[gl.createBuffer(),gl.createBuffer()];
  attrs.forEach(a=>gl.enableVertexAttribArray(a));
  return {texture,attrs,buffers};
}
let resources;
try{resources=initialize();}catch(error){failed=true;message(error.message);}
function render(){
  if(!failed&&scene&&loadReady&&video.readyState>=2){
    try{
      // Logical phone coordinates stay unchanged; the TV's graphics plane sets raster size.
      const fit=fitScene(scene.width,scene.height,innerWidth,innerHeight);
      for(const k in fit){const value=fit[k]+'px';if(canvas.style[k]!==value)canvas.style[k]=value;}
      const w=Math.max(1,Math.round(fit.width)),h=Math.max(1,Math.round(fit.height));
      const frame=hasVideoCallback?frameSerial:
        (video.getVideoPlaybackQuality?.().totalVideoFrames??video.currentTime);
      if(drawGate.needsDraw(frame,layoutRevision,w,h)){
        if(canvas.width!==w||canvas.height!==h){canvas.width=w;canvas.height=h;}
        gl.viewport(0,0,w,h);gl.clearColor(0,0,0,1);gl.clear(gl.COLOR_BUFFER_BIT);
        gl.bindTexture(gl.TEXTURE_2D,resources.texture);
        // Upload at video cadence, not display cadence.
        if(uploadedFrame!==frame){
          gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,video);
          uploadedFrame=frame;
        }
        // Geometry changes only with a validated scene message. Pack into two
        // bounded buffers once rather than uploading each quad each RAF.
        if(uploadedLayout!==layoutRevision){
          const positions=new Float32Array(geometry.length*8),uv=new Float32Array(geometry.length*8);
          geometry.forEach((q,i)=>{positions.set(q.positions,i*8);uv.set(q.texture,i*8);});
          [positions,uv].forEach((values,i)=>{
            gl.bindBuffer(gl.ARRAY_BUFFER,resources.buffers[i]);
            gl.bufferData(gl.ARRAY_BUFFER,values,gl.STATIC_DRAW);
            gl.vertexAttribPointer(resources.attrs[i],2,gl.FLOAT,false,0,0);
          });
          uploadedLayout=layoutRevision;
        }
        for(let i=0;i<geometry.length;i++)gl.drawArrays(gl.TRIANGLE_STRIP,i*4,4);
        if(gl.getError()!==gl.NO_ERROR)throw Error('The TV could not render this HEVC video texture.');
        drawGate.presented(frame,layoutRevision,w,h);
      }
      // CAF may adopt the load after our first valid draw. Acknowledgement
      // polling must not depend on another picture being produced.
      if(!reported&&channel?.rendered(scene.sources)){reported=true;message('');}
      renderTiming(fit);
    }catch(error){failed=true;message(error.message);channel?.failed(error.message);}
  }
  // Reuse the existing animation loop, including while video is waiting.
  if(!failed)channel?.sampleStats(performance.now());
  requestAnimationFrame(render);
}
const context=cast.framework.CastReceiverContext.getInstance();
channel=attachCastScene(context,cast.framework,video,(next,newLoad)=>{
  if(newLoad){reported=false;resetFrameOwner();hudKey='';hudLastAt=-1;hudContext?.clearRect(0,0,hud.width,hud.height);}
  const nextGeometry=quads(next);
  if(newLoad||!scene||next.width!==scene.width||next.height!==scene.height||JSON.stringify(nextGeometry)!==JSON.stringify(geometry)){
    geometry=nextGeometry;layoutRevision++;
  }
  scene=next;
  if(!reported)message('Loading video with the phone layout…');
},message);
canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();failed=true;message('TV graphics context was lost. Reconnect Cast.');channel.failed('TV graphics context was lost.');});
render();
