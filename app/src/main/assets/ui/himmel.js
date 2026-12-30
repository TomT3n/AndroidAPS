// The sky behind the pages, and the pictures of the pod and the sensor.
const himmel=()=>{requestAnimationFrame(()=>linse());const A=$('app'),b=bg(),lav=b&&!gml()&&b.v<N.lo,hoy=b&&!gml()&&b.v>N.hi;A.dataset.bg=gml()?'uten':lav?'lav':hoy?'hoy':'ok';A.dataset.design=N.design;A.dataset.fane=tab==='hjem'?'hjem':'andre';
  // A little over the limit gives a little colour
  if(hoy)A.style.setProperty('--styrke',cl(.35+(b.v-N.hi)/6,.35,1).toFixed(2));
  const i=['hjem','logg','mat','mer'].indexOf(tab),n=$('nav').style;n.setProperty('--at',i);n.setProperty('--hopp',i>1?'84px':'0px')};
/** What the glucose is, in one word, with its colour. */
const ord=v=>v<3.1?['Svært lavt','bad']:v<N.lo?['Lavt','bad']:v>N.hi?['Høyt','warn']:['I målet',''];
// The app keeps the pictures, so they are still there on a new version
let BILDE={};const lagreBilde=()=>kall('bilder',{b:BILDE}),tegnHjem=()=>{if(!N)return;minne.hjem=null;if(tab==='hjem')T.hjem()};kall('bilder').then(s=>{BILDE=s.b||{};tegnHjem()});
const utB=(k,v)=>`<span class="ut">${v?`<img src="${v}" alt="">`:ic(k==='pod'?'pod':'cgm')}</span>`,utst=k=>utB(k,BILDE[k]);
let kbil=null;
Object.assign(V,{
utstyr:()=>head('Bilde av pod og G7','utseende')+[['pod','Pod'],['g7','Dexcom G7']].map(([k,n])=>`<section class="card"><div class="row" style="padding:16px 20px 12px">${utst(k)}<b class="g">${n}</b></div><div class="bilde">${[['','Standard'],...(BILDE[k+'E']?[[BILDE[k+'E'],'Ditt bilde']]:[])].map(([v,t],i)=>`<button data-act="utvalg" data-v="${k}:${i}" aria-pressed="${(BILDE[k]||'')===v}">${utB(k,v)}${t}</button>`).join('')}<button data-act="nyttbilde" data-v="${k}"><span class="ut">${ic('plus')}</span>${BILDE[k+'E']?'Bytt':'Velg bilde'}</button></div></section>`).join(''),
klipp:()=>head('Tilpass bildet','utstyr')+`<div class="klipp"><canvas id="kc" width="520" height="520" aria-label="Dra for å flytte, knip for å zoome"></canvas><canvas class="pv" width="114" height="114" aria-hidden="true"></canvas></div><input type="range" id="kz" min="0" max="100" step="any" aria-label="Zoom"><div class="to2"><button class="ghost" data-act="kfyll" data-v="0">Vis hele</button><button class="ghost" data-act="kfyll" data-v="1">Fyll</button></div><div class="bakg"><span class="g b">Bakgrunn</span>${['#ffffff','#e8ecf2','#1b2130'].map(c=>`<button data-act="kbg" data-v="${c}" style="background:${c}" aria-label="Farge ${c}" aria-pressed="${kbil?.bg===c}"></button>`).join('')}<input type="color" id="kfarge" value="${kbil?.bg||'#ffffff'}" aria-label="Egen farge"></div><button class="big" data-act="kbruk">Bruk</button>`
});
const kTegn=()=>{for(const c of document.querySelectorAll('.klipp canvas')){const n=c.width,x=c.getContext('2d');x.fillStyle=kbil.bg;x.fillRect(0,0,n,n);x.imageSmoothingQuality='high';x.drawImage(kbil.b,kbil.x*n,kbil.y*n,kbil.b.width*kbil.s*n,kbil.b.height*kbil.s*n)}const z=$('kz');if(z)z.value=Math.log(kbil.s/kbil.min)/Math.log(kbil.max/kbil.min)*100},
kZoom=(s,cx=.5,cy=.5)=>{s=cl(s,kbil.min,kbil.max);kbil.x=cx-(cx-kbil.x)*s/kbil.s;kbil.y=cy-(cy-kbil.y)*s/kbil.s;kbil.s=s;kTegn()},
kPass=fyll=>{const{width:w,height:h}=kbil.b,s=fyll?1/Math.min(w,h):.9/Math.max(w,h);kbil.min=.4/Math.max(w,h);kbil.max=6/Math.min(w,h);kbil.s=s;kbil.x=.5-w*s/2;kbil.y=.5-h*s/2;kTegn()};
Object.assign(X,{utvalg(v){const[k,i]=v.split(':');BILDE[k]=['',BILDE[k+'E']][+i];lagreBilde();redo();tegnHjem()},kfyll:v=>kPass(v==='1'),kbg(v){kbil.bg=v;for(const b of document.querySelectorAll('[data-act=kbg]'))b.setAttribute('aria-pressed',b.dataset.v===v);kTegn()},
kbruk(){const c=document.createElement('canvas');c.width=c.height=160;const x=c.getContext('2d');x.fillStyle=kbil.bg;x.fillRect(0,0,160,160);x.imageSmoothingQuality='high';x.drawImage(kbil.b,kbil.x*160,kbil.y*160,kbil.b.width*kbil.s*160,kbil.b.height*kbil.s*160);BILDE[kbil.k]=BILDE[kbil.k+'E']=c.toDataURL('image/webp',.9);lagreBilde();tegnHjem();open('utstyr',1)},
async nyttbilde(k){const s=await kall('bilde');if(s.v)klippBilde(k,s.v);else if(s.msg)toast(s.msg)}});
function klippBilde(k,F){const b=new Image();b.onload=()=>{const m=Math.min(1,900/Math.max(b.width,b.height)),c=document.createElement('canvas');c.width=Math.max(1,b.width*m);c.height=Math.max(1,b.height*m);c.getContext('2d').drawImage(b,0,0,c.width,c.height);kbil={k,b:c,bg:'#ffffff'};open('klipp');kPass(true);
  const cv=$('kc'),P=new Map();let g=null;const pos=e=>{const r=cv.getBoundingClientRect();return[(e.clientX-r.left)/r.width,(e.clientY-r.top)/r.height]},ny=()=>{const v=[...P.values()];g=v.length>1?{d:Math.hypot(v[0][0]-v[1][0],v[0][1]-v[1][1])||.01,s:kbil.s,m:[(v[0][0]+v[1][0])/2,(v[0][1]+v[1][1])/2]}:v.length?{m:v[0]}:null};
  cv.onpointerdown=e=>{try{cv.setPointerCapture(e.pointerId)}catch(x){}P.set(e.pointerId,pos(e));ny()};cv.onpointermove=e=>{if(!P.has(e.pointerId)||!g)return;P.set(e.pointerId,pos(e));const v=[...P.values()],m=v.length>1?[(v[0][0]+v[1][0])/2,(v[0][1]+v[1][1])/2]:v[0];kbil.x+=m[0]-g.m[0];kbil.y+=m[1]-g.m[1];g.m=m;v.length>1?kZoom(g.s*Math.hypot(v[0][0]-v[1][0],v[0][1]-v[1][1])/g.d,m[0],m[1]):kTegn()};cv.onpointerup=cv.onpointercancel=e=>{P.delete(e.pointerId);ny()}};
  b.onerror=()=>toast('Bildet kan ikke åpnes');b.src=F}
document.addEventListener('input',e=>{if(e.target.id==='kz')kZoom(kbil.min*(kbil.max/kbil.min)**(e.target.value/100));if(e.target.id==='kfarge'){kbil.bg=e.target.value;kTegn()}});

let linseM='';const linse=()=>{const e=document.querySelector('#hjem .hero');if(!e)return;const w=e.offsetWidth,h=e.offsetHeight,k=w+'x'+h;if(!w||k===linseM)return;linseM=k;
  const c=document.createElement('canvas');c.width=w;c.height=h;const x=c.getContext('2d'),I=x.createImageData(w,h),R=34,K=30;
  for(let j=0;j<h;j++)for(let i=0;i<w;i++){const a=i+.5-w/2,b=j+.5-h/2,qx=Math.abs(a)-w/2+R,qy=Math.abs(b)-h/2+R,ux=Math.max(qx,0),uy=Math.max(qy,0),l=Math.hypot(ux,uy),d=R-l-Math.min(Math.max(qx,qy),0);let nx=0,ny=0;if(l>0){nx=ux/l;ny=uy/l}else if(qx>qy)nx=1;else ny=1;
    const t=Math.max(0,1-d/K),m=t*t*Math.sign(1),o=(j*w+i)*4;I.data[o]=128+127*nx*Math.sign(a)*-m;I.data[o+1]=128+127*ny*Math.sign(b)*-m;I.data[o+2]=128;I.data[o+3]=255}
  x.putImageData(I,0,0);const f=$('linsekart');f.setAttribute('width',w);f.setAttribute('height',h);f.setAttribute('href',c.toDataURL())};

// Motion: a sheet that gets more or less in it grows or shrinks to its new height, and a new theme fades in.
const rolige=matchMedia('(prefers-reduced-motion:reduce)');
{let h=0,vindu=0,gar=null;new ResizeObserver(()=>{if(gar)return;const ny=S.offsetHeight,f0=h;h=ny;
  // Not while a finger holds something, and not when the keyboard made the room smaller
  if(!cur||!S.classList.contains('on')||S.style.transform||holder||$('hold')||/^(vei|gi|dose|byttsensor|nestedel)/.test(cur)||rolige.matches||innerHeight!==vindu||performance.now()<vent||Math.abs(ny-f0)<3){vindu=innerHeight;return}
  gar=S.animate([{height:f0+'px'},{height:ny+'px'}],{duration:260,easing:'cubic-bezier(.2,.8,.2,1)'});gar.onfinish=gar.oncancel=()=>{gar=null;h=S.offsetHeight}}).observe(S);
let vent=0;new MutationObserver(()=>{if(S.classList.contains('on')&&!S.dataset.oppe){S.dataset.oppe=1;vent=performance.now()+60}else if(!S.classList.contains('on'))delete S.dataset.oppe}).observe(S,{attributes:true,attributeFilter:['class']})}
{const f=X.tema;X.tema=v=>document.startViewTransition&&!rolige.matches?void document.startViewTransition(()=>f(v)):f(v)}
{const f=X.lv;X.lv=v=>{const L=$('logg');f(v);L.classList.remove('bytt');void L.offsetWidth;L.classList.add('bytt');setTimeout(()=>L.classList.remove('bytt'),340)}}
// Himmel and Fjell are the same page: the landscape fades in. The original one is another page, which the app loads
{const f=X.design,ny=()=>{himmel();redo()};X.design=async v=>{if(v===N.design)return;const samme=v!=='ORIGINAL';if(!samme)$('app').classList.add('ut');await f(v);if(!samme)setTimeout(()=>$('app').classList.remove('ut'),1500);else document.startViewTransition&&!rolige.matches?document.startViewTransition(ny):ny()}}
$('app').classList.add('forst');
