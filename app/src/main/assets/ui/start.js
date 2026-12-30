// Draws the tabs, pull to refresh, and each new state from the app.
const nav=()=>{sett($('nav'),[['hjem','Hjem','home'],['logg','Logg','log'],0,['mat','Mat','food'],['mer','Mer','more']].map(a=>a?`<button data-tab="${a[0]}" ${a[0]===tab?'aria-current="page"':''}>${ic(a[2])}${a[1]}</button>`:`<button class="dose" data-open="dose" aria-label="Måltidsdose">${ic('drop')}Dose</button>`).join(''));typeof himmel==='function'&&himmel()};
const draw=()=>{if(!N||finger||dra)return;const om=rolig-performance.now();if(om>0){clearTimeout(draw.t);draw.t=setTimeout(draw,om+10);return}T[tab]();nav();vis()};
const FANER=['hjem','logg','mat','mer'],hent=t=>{if(t==='mat'&&!FOOD.length)mat();if(t==='logg'&&lv==='stat')hentStat()},MS=280;
// The other tabs are made ready while nothing happens, so a change of tab only has to move them
const klargjor=()=>{clearTimeout(klargjor.t);klargjor.t=setTimeout(()=>{const g=FANER.filter(t=>t!==tab);const en=()=>{const t=g.pop();if(!t||!N||finger||dra||cur||document.hidden||performance.now()<rolig)return;T[t]();setTimeout(en,60)};en()},500)};
const flate=(el,x,ms)=>{el.style.transition=ms?`transform ${ms}ms var(--myk)`:'none';el.style.transform=x?`translate3d(${x}px,0,0)`:''};
/** Moves from the tab that is shown to [t]. [fra] is where a finger has already moved it to. */
function show(t,fra=0,ms=MS){if(!N)return;const gml=tab,a=$(gml),b=$(t);if(t===gml&&!fra){b.classList.add('on');minne[t]=null;T[t]();nav();vis();hent(t);klargjor();return}
  const W=$('app').clientWidth,d=FANER.indexOf(t)>FANER.indexOf(gml)?1:-1;for(const m of FANER.map($))if(m!==a&&m!==b){m.classList.remove('on');flate(m,0)}
  tab=t;T[t]();nav();vis();hent(t);
  if(matchMedia('(prefers-reduced-motion:reduce)').matches){a.classList.remove('on');b.classList.add('on');flate(a,0);flate(b,0);return}
  flate(a,fra);flate(b,d*W+fra);b.classList.add('on');travel(ms+60);requestAnimationFrame(()=>requestAnimationFrame(()=>{flate(a,-d*W,ms);flate(b,0,ms)}));
  clearTimeout(show.t);show.t=setTimeout(()=>{for(const m of FANER.map($)){flate(m,0);m.classList.toggle('on',m.id===tab)}klargjor()},ms+70)}
{let g=null;const A=$('app');
A.addEventListener('touchstart',e=>{const r=A.getBoundingClientRect(),t=e.touches[0],x=t.clientX-r.left;g=!N||cur||e.touches.length>1||x<26||r.width-x<26||performance.now()<rolig||e.target.closest('.plot,.chips,.steg,input,nav,.hold,#gib,#sheet,#shade')?null:{x:t.clientX,y:t.clientY,d:0,v:0,sist:t.clientX,t:e.timeStamp,W:r.width,on:false}},{passive:true});
A.addEventListener('touchmove',e=>{if(!g)return;const t=e.touches[0],dx=t.clientX-g.x,dy=Math.abs(t.clientY-g.y);
  if(!g.on){if(dy>10&&dy>Math.abs(dx)||dra){g=null;return}if(Math.abs(dx)<12||Math.abs(dx)<dy*1.4)return;g.on=dra=true;g.x=t.clientX}
  if(e.cancelable)e.preventDefault();const dt=Math.max(1,e.timeStamp-g.t);g.v=.7*(t.clientX-g.sist)/dt+.3*g.v;g.sist=t.clientX;g.t=e.timeStamp;
  let d=t.clientX-g.x;const i=FANER.indexOf(tab),til=FANER[i+(d<0?1:-1)];if(!til)d*=.22;
  if(til!==g.til){if(g.til){$(g.til).classList.remove('on');flate($(g.til),0)}g.til=til;if(til){T[til]();$(til).classList.add('on')}}
  g.d=d;flate($(tab),d);if(til)flate($(til),d+(d<0?g.W:-g.W))},{passive:false});
const slipp=ok=>{if(!g)return;const {on,d,v,til,W}=g;g=null;if(!on)return;dra=false;
  if(ok&&til&&(Math.abs(d)>W*.32&&v*d>=0||Math.abs(v)>.35&&v*d>0))return show(til,d,cl(Math.round((W-Math.abs(d))/Math.max(1.3,Math.abs(v))),150,MS));
  const a=$(tab),b=til&&$(til);travel(260);flate(a,0,200);a.style.transform='translate3d(0,0,0)';if(b)flate(b,d<0?W:-W,200);setTimeout(()=>{for(const m of FANER.map($)){flate(m,0);m.classList.toggle('on',m.id===tab)}},230)};
A.addEventListener('touchend',()=>slipp(true));A.addEventListener('touchcancel',()=>slipp(false))}
const mat=async()=>{const s=await kall('foods',{q,cat});if(s.q!==undefined&&s.q!==q)return;FOOD=s.list||[];foodInfo=s;if(tab==='mat')T.mat();if(s.loading)setTimeout(mat,1500)},hentStat=async()=>{const s=await kall('stats',{d:sd});if(s.d!==sd)return;STAT=s;if(tab==='logg')T.logg()};
const dr=$('drag'),flytt=(y,r,o)=>{dr.style.transform=`translate(-50%,${y}px) rotate(${r}deg)`;dr.style.opacity=o};
async function refresh(){if(busy)return;busy=true;dr.classList.add('slipp','gar');flytt(10,0,1);const s=await Promise.race([kall('oppdater'),new Promise(r=>setTimeout(r,3e4,{msg:'Podden har ikke svart ennå'}))]);busy=false;dr.classList.remove('gar','klar');flytt(-50,0,0);toast(s.msg)}
{let g=null;const h=$('hjem');h.addEventListener('touchstart',e=>{g=e.touches.length>1||h.scrollTop>0||busy?null:{x:e.touches[0].clientX,y:e.touches[0].clientY,on:false,d:0}},{passive:true});h.addEventListener('touchmove',e=>{if(!g)return;const dy=e.touches[0].clientY-g.y,dx=Math.abs(e.touches[0].clientX-g.x);if(!g.on){if($('gbox').classList.contains('scrub')||dx>10&&dx>dy||dy<-6||h.scrollTop>0){g=null;return}if(dy>2&&e.cancelable)e.preventDefault();if(dy<10)return;g.on=dra=true;dr.classList.remove('slipp')}if(e.cancelable)e.preventDefault();g.d=Math.max(0,dy-14);flytt(96*(1-Math.exp(-g.d/130))-50,g.d*1.6,Math.min(1,g.d/60));dr.classList.toggle('klar',g.d>70)},{passive:false});const end=()=>{dra=false;if(!g)return;const k=g.on&&g.d>70;g=null;dr.classList.add('slipp');k?refresh():flytt(-50,0,0)};h.addEventListener('touchend',end);h.addEventListener('touchcancel',end)}
// The sheet follows the finger down, also from the middle of a long sheet when it has reached its top. The page behind gets lighter
{let g=null;const sk=$('shade'),fri=()=>{S.style.transform=S.style.transition=sk.style.opacity=sk.style.transition=''};
S.addEventListener('touchstart',e=>{g=e.touches.length>1||e.target.closest('input,.chips,.hold')?null:{y:e.touches[0].clientY,d:0,v:0,sist:e.touches[0].clientY,t:e.timeStamp,nede:S.scrollTop<=0}},{passive:true});
S.addEventListener('touchmove',e=>{if(!g)return;const y=e.touches[0].clientY,dt=Math.max(1,e.timeStamp-g.t);g.v=.7*(y-g.sist)/dt+.3*g.v;g.sist=y;g.t=e.timeStamp;
  if(!g.nede){if(S.scrollTop>0||g.v<=0)return;g.nede=true;g.y=y}
  g.d=y-g.y;if(g.d<=0||S.scrollTop>0){fri();g.nede=false;return}
  S.style.transition=sk.style.transition='none';S.style.transform=`translateY(${g.d}px)`;sk.style.opacity=Math.max(0,1-g.d/S.offsetHeight);if(e.cancelable)e.preventDefault()},{passive:false});
const slipp=k=>{if(!g)return;const {d,v}=g;g=null;if(d<=0)return;const ut=k&&(d>Math.min(160,S.offsetHeight*.35)&&v>-.1||d>24&&v>.45);fri();if(ut){const ms=cl(Math.round((S.offsetHeight-d)/Math.max(v,1.4)),140,320);S.style.transitionDuration=ms+'ms';close();setTimeout(()=>S.style.transitionDuration='',ms+30)}};
S.addEventListener('touchend',()=>slipp(true));S.addEventListener('touchcancel',()=>slipp(false))}
let mork=matchMedia('(prefers-color-scheme:dark)').matches;const tema=()=>{document.documentElement.dataset.mode=N?.tema&&N.tema!=='system'?N.tema:mork?'dark':'light'};window.onMork=m=>{mork=m;tema()};const LEVENDE=/^(modus|pod|kilde|konto|panel|laas|sjekk|mal10|sloyfe|beregning|natt|filer|iob|basal|usikker|meldinger|utseende|bil|forslag|lyd|altstille:\w+|midl|podalarm|nestedel|podlyd|tone|dosering|gruppe:\w+|varsler|sensor|byttsensor|bt|podvarsel)$/;
let venter=null;window.onTilstand=s=>{const om=rolig-performance.now();if(N&&om>0){if(venter===null)setTimeout(()=>{const v=venter;venter=null;onTilstand(v)},om+10);venter=s;return}const n=typeof s==='string'?JSON.parse(s):s,forst=!N,kf=N?.obj.filter(o=>o.d).length;const regm=N?.sen.reg;N=n;if(!N.sen.reg&&regm)N.sen.reg=regm;tema();alder();if(forst){show('hjem');synk();tegnet();return}jobbSvar();if(kf<N.obj.filter(o=>o.d).length)toast('Krav '+N.obj.filter(o=>o.d).length+' er fullført');draw();if(cur==='bt'&&N.bt)return close();if(!cur||holder)return;const skriver=S.contains(document.activeElement)&&document.activeElement.matches('input');if(cur==='vei'&&N.job)redo();else if(LEVENDE.test(cur)&&!skriver)redo();else if(cur==='dose'&&D&&D.src==='sensor'&&!gml()&&bg().v!==D.bg){D.bg=bg().v;regn();upd(document.activeElement?.id)}};
// A reading grows too old without any news from the app, also while a dose is being made
const alder=()=>{if(cur==='dose'&&D?.src==='sensor'&&gml()){D.src='uten';D.man=null;redo();regn();toast('Sensorverdien er for gammel og er tatt ut av beregningen')}};
// Tells the app that something can be seen, with the height it has
let sagt=false;const tegnet=()=>{if(sagt||!N)return;sagt=innerHeight>=200;bro.tegnet?.(Math.round(innerHeight))};addEventListener('resize',tegnet);
setInterval(()=>{if(N&&!document.hidden){draw();alder()}},15e3);let rw='';new ResizeObserver(()=>{const k=innerWidth+'x'+(document.activeElement?.matches('input')?0:innerHeight);if(N&&k!==rw){rw=k;T[tab]()}}).observe(document.body);
// The status bar and the gesture bar of the phone, in pixels
window.onKant=(t,b)=>{const r=document.documentElement.style;r.setProperty('--topp',t+'px');r.setProperty('--bunn',b+'px');requestAnimationFrame(()=>N&&T[tab]())};
window.prov={open:k=>open(k),show:t=>show(t),N:()=>N};bro.klar?.();
