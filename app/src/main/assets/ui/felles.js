// Shared by all screens: small helpers, the link to the app, and what the pod and the sensor say.
// The screens of the approved sketch, fed by the app. Nothing here calculates a dose: every number for a dose comes from
// the app (`kall`), and every dose is prepared, limited and given there.

const $=i=>document.getElementById(i),f=(x,d=1)=>Number(x).toFixed(d).replace('.',',').replace('-','−'),e2=x=>f(x,2).replace(/0$/,''),p2=x=>{const v=parseFloat(String(x).replace(',','.').replace('−','-'));return isFinite(v)?v:0},cl=(v,a,b)=>Math.min(b,Math.max(a,v)),esc=s=>String(s??'').replace(/[&<>"']/g,c=>'&#'+c.charCodeAt()+';'),ant=c=>String(c).replace('.',',');
const P={car:'M4 16.500v-4l2-5.500A2 2 0 0 1 7.900 5.700h8.200A2 2 0 0 1 18 7l2 5.500v4zM4.500 12h15M5.500 16.500v2M18.500 16.500v2M7.500 14.300h1M15.500 14.300h1',x:'M6 6l12 12M18 6L6 18',home:'M4 11l8-7 8 7v9h-5v-6H9v6H4z',log:'M5 6h14M5 12h14M5 18h9',food:'M7 3v7a2.5 2.5 0 0 0 5 0V3M9.500 3v18M17 21V3c-2.500 1.500-3 5-3 9h3',more:'M4 7h9M17 7h3M4 17h3M11 17h9M15 4.500v5M9 14.500v5',sound:'M4 10v4h4l5 4V6L8 10zM16.500 9a4.500 4.500 0 0 1 0 6M19 6.500a8 8 0 0 1 0 11',vib:'M9 4h6a1.500 1.500 0 0 1 1.500 1.500v13A1.500 1.500 0 0 1 15 20H9a1.500 1.500 0 0 1-1.500-1.500v-13A1.500 1.500 0 0 1 9 4zM4 8v8M20 8v8',play:'M8 5l11 7-11 7z',mute:'M4 10v4h4l5 4V6L8 10zM17 10l4 4M21 10l-4 4',drop:'M12 3s6 6.500 6 11a6 6 0 0 1-12 0c0-4.500 6-11 6-11z',pod:'M8.700 3h6.600c2.900 0 4.700 1.800 4.700 4.700v6.100c0 4.300-3.300 7.200-8 7.200s-8-2.900-8-7.200V7.700C4 4.800 5.800 3 8.700 3zM4.200 11.800c5 1.200 10.600 1.200 15.600 0M10.300 15.800h3.400',pen:'M20.700 6.300l-3-3M19.200 4.800l-2.700 2.700M13.700 4.700l5.600 5.600M15 6l3 3-8.300 8.300a1.700 1.700 0 0 1-2.400 0l-.6-.6a1.700 1.700 0 0 1 0-2.400zM6.900 17.100L3 21M12.600 8.400l1.500 1.500M10.300 10.700l1.500 1.500',cgm:'M12 3c4.400 0 7.600 3.700 7.600 8.700S16.400 21 12 21s-7.600-4.300-7.600-9.300S7.600 3 12 3zM12 6.300c2.700 0 4.500 2.200 4.500 5.300s-1.800 6-4.500 6-4.500-2.900-4.500-6 1.800-5.300 4.500-5.300zM12 14.200v.1',right:'M9 5l7 7-7 7',back:'M15 5l-7 7 7 7',arrow:'M4 12h16M14 6l6 6-6 6',auto:'M19.500 9A8 8 0 0 0 5 8M4.500 15A8 8 0 0 0 19 16M5 4v4h4M19 20v-4h-4',hand:'M12 4v8M12 12l4 3M12 20a8 8 0 1 0 0-16 8 8 0 0 0 0 16z',plus:'M12 5v14M5 12h14',target:'M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z',sun:'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 3v1.500M12 19.500V21M3 12h1.500M19.500 12H21M5.600 5.600l1.100 1.100M17.300 17.300l1.100 1.100M5.600 18.400l1.100-1.100M17.300 6.700l1.100-1.100',finger:'M7 19c1-2 1.300-4 1.300-7a3.700 3.700 0 0 1 7.400 0c0 3-.3 5-1 8M12 12c0 4-.5 6-1.500 8.500M4.500 15c.5-1 .7-2 .7-3a6.800 6.800 0 0 1 13.600 0c0 2-.1 3.500-.5 5',lock:'M6.500 11h11v9h-11zM9 11V8a3 3 0 0 1 6 0v3',copy:'M12 4v11M8 11l4 4 4-4M5 19h14',check:'M5 12.500l4.500 4.500L19 7.500',cap:'M3 9l9-4 9 4-9 4zM7 11v5c2.500 2 7.500 2 10 0v-5',vial:'M9 3h6M10 3v4l-2 3v10h8V10l-2-3V3M8 14h8',pause:'M9 6v12M15 6v12',note:'M6 4h12v16H6zM9 9h6M9 13h6',run:'M13 5.500a1 1 0 1 0 2 0 1 1 0 0 0-2 0M8 10l4-2 3 3 3 1M12 8l-1 6 3 2 1 5M11 14l-2 3-4 1',warn:'M12 4l9 16H3zM12 10v4M12 17v.1',bt:'M7 7.500l10 9-5 4.500V3l5 4.500-10 9M4 4l16 16',slider:'M5 7h7M16 7h3M5 12h2M11 12h8M5 17h9M18 17h1M14 5v4M9 10v4M16 15v4',shield:'M12 3l7.500 2.800v5.400c0 4.700-3 8.100-7.500 9.800-4.500-1.700-7.500-5.100-7.500-9.800V5.800zM9 12l2.200 2.200L15.300 10',split:'M4 8h3.500v8H4zM10.250 8h3.500v8h-3.500zM16.500 8H20v8h-3.500z',clock:'M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 8v4.200l2.700 1.600',trash:'M5 7h14M10 7V4.500h4V7M7 7l.8 12.500h8.400L17 7M10.500 11v5M13.500 11v5',bell:'M6 16v-5a6 6 0 0 1 12 0v5l1.500 2h-15zM10 21h4'};
const ic=(k,s)=>`<svg class="i" viewBox="0 0 24 24" aria-hidden="true"${s?` style="${s}"`:''}><path d="${P[k]}"/></svg>`;
const seg=(name,opts,val,c='')=>`<div class="seg ${c}">${opts.map(([k,t])=>`<button data-act="${name}" data-v="${k}" aria-pressed="${k==val}">${t}</button>`).join('')}</div>`;
const sw=(a,v,on)=>`<button class="sw" role="switch" aria-checked="${!!on}" data-act="${a}" data-v="${v}" aria-label="Av eller på"></button>`;
const go=(o,t,v='',i='')=>`<button data-open="${o}">${i?`<span class="tint">${ic(i)}</span>`:''}<span class="g">${t}</span><span class="dim r v">${v}</span>${ic('right','width:18px;height:18px;color:var(--dim)')}</button>`;
// The end of a silence that the user ends by hand
const evig=t=>t-Date.now()>3e11,tilT=t=>evig(t)?'til du slår dem på':'til '+hm(t),stille=()=>N.altstille||N.al.some(a=>a.id==='bg.urgent_low'&&!/RING|VIBRATE/.test(a.c));
const M5=3e5,hm=t=>new Date(t).toTimeString().slice(0,5),mk=m=>String(Math.floor(m/60)).padStart(2,'0')+':'+String(m%60).padStart(2,'0');
const dag=t=>{const d=new Date(t),n=new Date();return d.toDateString()===n.toDateString()?'kl. '+hm(t):d.toLocaleDateString('nb-NO',{day:'numeric',month:'short'})+' kl. '+hm(t)};
const varer=h=>h<0?'0 min':h>=24?`${Math.floor(h/24)} d ${Math.floor(h%24)} t`:h>=1?`${Math.floor(h)} t ${Math.floor(h%1*60)} min`:`${Math.round(h*60)} min`,naar=t=>new Date(t).toLocaleString('nb-NO',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'}).replace(/\.?,/,'. kl.');

let N=null,tab='hjem',cur=null,hrs=3,filt='Alt',lv='logg',open5=0,cat='',q='',meal=[],D=null,wz=null,ed=null,al=null,va=null,po=0,ct=1,MK=null,egen=[7,60],behov=100,behovT=2,dra=false,finger=false,nr=0,klar={},FOOD=[],foodInfo={},busy=false,STAT=null,prep=null,skjul='',altT=4,kalv='',AKT=null,MB={r:0,t:60};
const bro=window.AAPS||window.PROVE,kall=(m,a={})=>new Promise(r=>{const i=++nr;klar[i]=r;bro.call(i,m,JSON.stringify(a))});
window.onSvar=(i,s)=>{const r=klar[i];delete klar[i];r?.(typeof s==='string'?JSON.parse(s):s)};
const gjor=async(m,a,ok)=>{const s=await kall(m,a);if(s.ok){if(ok)toast(ok)}else toast(s.msg||'Det gikk ikke. Prøv igjen.');return s.ok};
const naa=()=>Date.now(),T0=()=>N.t0,bg=()=>N.bg,gml=()=>!bg()||naa()-bg().t>=N.gammel,sein=()=>!gml()&&naa()-bg().t>=N.sein,P0=()=>N.pod,nopod=()=>!P0().on,tapt=()=>P0().on&&naa()-P0().last>45*6e4,podh=()=>P0().start?(naa()-P0().start)/36e5:0,iob=()=>N.iobB+N.iobBasal,auto=()=>N.mode==='CLOSED_LOOP'||N.mode==='CLOSED_LOOP_LGS',pause=()=>['DISCONNECTED_PUMP','SUSPENDED_BY_USER','SUPER_BOLUS'].includes(N.mode);
const MODUS={DISABLED_LOOP:'Manuell',OPEN_LOOP:'Forslag',CLOSED_LOOP:'Automatisk',CLOSED_LOOP_LGS:'Kun stans'},mnavn=()=>nopod()?'Uten pumpe':pause()?'Pause'+(N.modeUntil?', '+Math.max(1,Math.ceil((N.modeUntil-naa())/6e4))+' min':''):MODUS[N.mode]||(N.mode==='SUSPENDED_BY_PUMP'?'Podden er stoppet':'Venter');
const at=k=>{if(!N.R)return 0;const m=new Date().getHours()*60+new Date().getMinutes();return [...N.R[k].s].filter(s=>s[0]<=m).pop()[1]},gr=k=>N.L[k].v;
const RN={karbo:['Karbohydratfaktor','g per E',.5,1],korr:['Korreksjonsfaktor','mmol/L per E',.1,1],mal:['Målblodsukker','mmol/L',.1,1],basal:['Basal','E/t',.05,2],lavest:['Laveste blodsukker for beregning','mmol/L',.1,1],maxbolus:['Maksimal bolus','E',.5,1],maxiob:['Maksimalt aktivt insulin','E',.5,1],maxbasal:['Maksimal basaldose','E/t',.1,1],maxkarbo:['Maksimalt per måltid','g',5,0],stopp:['Stans insulin under','mmol/L',.1,1],penn:['Dosetrinn for sprøyte og penn','E',.5,1]};

// ---------- pod ----------
const igjenE=()=>nopod()?'':P0().res==null?'50+ E':(P0().res<10?f(P0().res):Math.floor(P0().res))+' E',basalt=()=>Math.floor(P0().res/Math.max(.05,at('basal'))),res=()=>P0().res??999,slutt=()=>P0().start+80*36e5,bytte=()=>P0().start+72*36e5;
const niva=()=>P0().alarm||P0().on&&(res()<=5||podh()>=79)?'bad':P0().on&&(res()<=20||podh()>=72)?'warn':'ok';
const alarm=a=>/EMPTY/.test(a)?'Podden er tom og har stoppet':/PUMP_EXPIRED|POD_EXPIRED/.test(a)?'Podden er utløpt og har stoppet':/OCCL/.test(a)?'Podden er tilstoppet og har stanset':/ACTIVATION/.test(a)?'Podden ble ikke satt i tide':'Podden har en feil og har stoppet';
const podv=()=>{const p=P0();return p.alarm?['',alarm(p.alarm)]:!p.on?null:p.susp?['','Podden gir ikke insulin']:podh()>=79?['',`Podden stopper om ${varer(80-podh())}`]:res()<=5?['',`${igjenE()} igjen, nok til ca. ${basalt()} t basal`]:podh()>=72?['w',`Bytt pod. Stopper om ${varer(80-podh())}`]:res()<=10?['w',`${igjenE()} igjen, nok til ca. ${basalt()} t basal`]:null};

// When the insulin stopped, or 0 when that is not known
const utenFra=()=>nopod()&&N.tb?.f&&N.basalNaa<.005?N.tb.f:0,utenT=()=>utenFra()?`Ingen basal siden ${dag(utenFra())}`:'Du får ingen basal';

// ---------- high for a long time ----------
// 13.9 is where the guides for a pump say: look for the reason, and measure ketones. A leak or a bent cannula gives no alarm on the pod
const HOYT=13.9,hoytTid=()=>{const b=bg();if(!b||gml()||b.v<HOYT||b.d<=-.3)return 0;let s=0;for(let k=0,h=0;k<N.pts.length&&h<4;k++)if(N.pts[k]==null)h++;else if(N.pts[k]<HOYT)break;else{h=0;s=k}return s/12};

// ---------- can the alarms be heard ----------
const RINGT={NOTIFICATIONS:['Varslene er slått av i telefonen','varsler'],DO_NOT_DISTURB:['Ikke forstyrr stopper alarmene','ikkeforstyrr'],VOLUME:['Alarmvolumet er null','volum']};
const tlfknapp=([t,v],w)=>`<button class="note ${w||''}" data-act="apne" data-v="${v}">${ic('mute')}<span class="g">${t}</span>${ic('right')}</button>`;
const ringlinje=()=>{const r=RINGT[N.ring];return !r||N.altstille||N.ring!=='NOTIFICATIONS'&&/Vibrer|Stille/.test(N.snd)?'':tlfknapp(r)};

// ---------- sensor ----------
const Sh=()=>N.sen.start?(naa()-N.sen.start)/36e5:null,varm=()=>N.sen.start&&naa()-N.sen.start<30*6e4;
const KILDE={konto:['Dexcom-konto','Henter tallet over nett'],direkte:['Direkte fra sensoren','Bluetooth, uten Dexcom-appen'],varsel:['Dexcom-appen','Leser tallet fra varselet']};

// ---------- logg ----------
const dosE=e=>e.k==='bolus'||e.k==='sprøyte',enhet=e=>e.k==='mat'?e.a+' g':e.k==='måling'?f(e.a):dosE(e)?(e.bedt?e2(e.a)+' av '+e2(e.bedt)+' E':e2(e.a)+' E'):e.k==='trening'?e.a+' min':'',ENAVN={mat:'Mat',sprøyte:'Sprøyte',notat:'Notat',trening:'Trening',måling:'Fingerstikk',pod:'Ny pod',sensor:'Ny sensor',bolus:'Bolus fra pod'},EIKON={mat:'food',sprøyte:'pen',notat:'note',trening:'run',pod:'pod',sensor:'cgm'},slot=t=>Math.round((T0()-t)/M5);

// ---------- tegne ----------
// Two parts are the same place on the screen. A button for something else is not: a tap that began on one must not land on the other
const lik=(a,b)=>a.nodeName===b.nodeName&&(a.id||'')===(b.id||'')&&(a.nodeName!=='BUTTON'||['act','v','open','tab'].every(k=>a.dataset[k]===b.dataset[k]));
/** Changes [a] into [b] and keeps every part that is the same, so a press goes on, and colours and bars glide. */
function flett(a,b){
  if(a.nodeType!==1){if(a.data!==b.data)a.data=b.data;return}
  for(const {name} of [...a.attributes])if(!b.hasAttribute(name))a.removeAttribute(name);
  for(const {name,value} of b.attributes)if(a.getAttribute(name)!==value)a.setAttribute(name,value);
  if(a.nodeName==='INPUT'&&a!==document.activeElement&&a.value!==(b.getAttribute('value')??''))a.value=b.getAttribute('value')??'';
  // What is inside is drawn by other code
  if(a.dataset.eget===undefined)flettInn(a,b)
}
function flettInn(a,b){
  let x=a.firstChild;
  for(const y of [...b.childNodes]){
    let z=x;for(let i=0;z&&i<4&&!lik(z,y);i++)z=z.nextSibling;
    if(z&&lik(z,y)){while(x!==z){const n=x.nextSibling;x.remove();x=n}x=z.nextSibling;flett(z,y)}else a.insertBefore(y,x)
  }
  while(x){const n=x.nextSibling;x.remove();x=n}
}
const tegn=(el,html)=>{const m=document.createElement('template');m.innerHTML=html;flettInn(el,m.content)};

/** The four tabs and the sheets. Each file adds its own. */
const T={},V={};
