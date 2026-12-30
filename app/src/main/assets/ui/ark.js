// Opens, closes and draws the sheets, and the "hold" button.
let from,lT,rolig=0;
// While something moves, nothing else is drawn: the newest state waits until it stands still
const travel=ms=>rolig=performance.now()+ms;let vakt=false,ign=false;const S=$('sheet'),lock=o=>{for(const m of document.querySelectorAll('.tab,nav'))m.inert=o};
const paint=ny=>{const [k,...a]=cur.split(':'),html=V[k](a.join(':'));ny?S.innerHTML=html:tegn(S,html);if(k==='dose')upd();if(k==='panel'&&$('pg'))plot($('pg'),130,36);const b=$('hold');if(b)hold(b)},anim=c=>{S.classList.remove('skift','bak');void S.offsetWidth;S.classList.add('skift');if(c)S.classList.add('bak')};
const open=(k,bak)=>{if(!N)return;if(!cur)from=document.activeElement;const inne=!!cur,f0=cur;if(k!==cur&&!/^(verdi|grense)/.test(k))ed=null;if(!(/^(varsel|gruppe|tone):/.test(k)&&(f0===k||/^tone:/.test(k)||/^tone:/.test(f0||''))))al=null;if(f0==='gi'&&k!=='gi'&&prep?.id){kall('discard',{id:prep.id});prep=null}cur=k;if(k==='iob')hentAkt();if(k==='beregning')kall('beregning');if(k==='rapport'&&!RP?.jobb)rapportNaa({do:'status'});if(k==='midl')MB={r:0,t:60};if(/^ny(:|$)/.test(k))nyMat(k.slice(3));if(k==='behov')behov=N.pct;paint(1);S.scrollTop=0;if(inne&&f0!==k)anim(bak);else S.classList.remove('skift','bak');S.classList.add('on');$('shade').classList.add('on');travel(360);clearTimeout(lT);lT=setTimeout(()=>{if(cur){lock(true);if(!S.contains(document.activeElement))S.focus({preventScroll:true})}},340);if(k==='dose')regn();synk()};
const redo=u=>{if(!cur)return;const y=S.scrollTop;S.classList.remove('skift','bak');paint();S.scrollTop=y},close=()=>{if(!cur)return;if(prep?.id){kall('discard',{id:prep.id})}prep=null;cur=null;ed=null;al=null;document.activeElement?.blur();S.classList.remove('on');$('shade').classList.remove('on');clearTimeout(lT);travel(320);lT=setTimeout(()=>{if(!cur){lock(false);from?.isConnected&&from.focus({preventScroll:true})}},300);draw();synk()};
let tid;const toast=t=>{$('toast').textContent=t;$('toast').classList.add('on');clearTimeout(tid);tid=setTimeout(()=>$('toast').classList.remove('on'),Math.max(2600,t.length*55))};
let holder=false;function hold(b){let t;const go=()=>{if(b.classList.contains('go')||b.disabled)return;holder=true;b.classList.add('go');t=setTimeout(()=>{holder=false;b.disabled=true;bro.tikk?.();done()},1300)},no=()=>{holder=false;clearTimeout(t);b.classList.remove('go')};b.onpointerdown=go;b.onpointerup=b.onpointerleave=b.onpointercancel=no;b.onkeydown=e=>{if(e.key===' '||e.key==='Enter'){e.preventDefault();go()}};b.onkeyup=b.onblur=no;b.oncontextmenu=e=>e.preventDefault()}
async function done(){const [k,...r]=cur.split(':'),a=r.join(':');
if(k==='nattstille'){N.al.find(x=>x.id===a).nt='SILENT';await kall('nattvalg',{id:a,c:'SILENT'});open('natt',1);return}
if(k==='kalibrer'){const v=p2($('kv').value);kalv=$('kv').value;if(await gjor('kalibrer',{a:v},'Verdien sendes til sensoren')){kalv='';open('sensor',1)}else redo();return}
if(k==='byttsensor'){if(await gjor('byttsensor',{},''))close();else redo();return}
if(k==='nestedel'){if(await gjor('fortsett',{},'Neste del er på vei'))close();else redo();return}
if(k==='vei')return jobb(steg().job0);
if(k==='post'){if(await gjor('del',{i:a},'Slettet'))close();else redo();return}
if(k==='behov'){if(await gjor('behov',{p:behov,t:behov===100?0:behovT*60},'Insulinbehovet er '+behov+' %'))close();else redo();return}
if(k==='altstille'){if(await gjor('altstille',{t:altT,d:a},LYDER[a]+' av '+(altT<0?'til du slår dem på':'i '+altT+' t')))close();else redo();return}
if(k==='midl'){if(await gjor('basal',{r:MB.r,t:MB.t},MB.r?`Basalen er ${f(MB.r,2)} E/t`:'Basalen er stanset'))close();else redo();return}
if(k==='podfor'){if(await gjor('podvakt',{k:'for',v:true},'Podden stoppes før alarmen'))open('podalarm',1);else redo();return}
if(k==='varsel')return X.lagrevarsel();
if(k==='gruppe')return X.lagregruppe();
if(k==='nullvarsel'){if(await gjor('nullvarsel',{},'Varslene er tilbakestilt'))open('lyd',1);else redo();return}
if(k==='test'){if(await gjor('slettdata',{},'Testdataene er slettet'))close();else redo();return}
if(k==='forslag'){if(await gjor('godta',{},'Forslaget er sendt til podden'))close();else redo();return}
if(k==='insulin'){if(await gjor('insulin',{n:N.insn.list[ed.i].n},'Insulinet er byttet'))close();else redo();return}
if(k==='verdi'){const n=RN[a][0];if(await gjor('profil',{k:a,s:ed.s},n+' er lagret'))close();else redo();return}
if(k==='grense'){const n=RN[a][0];if(await gjor('grense',{k:a,v:ed.s[0][1]},n+' er lagret'))close();else redo();return}
if(k==='gi'&&prep?.ok){const p=prep,spr=D.way!=='pod';const s=await kall('commit',{id:p.id,e:p.e});if(!s.ok){if(s.gone){prep=null;toast(s.msg);open('dose',1)}else{toast(s.msg);if(s.retry)redo();else{prep={ok:false,msg:s.msg};redo()}}return}prep=null;meal=[];D=null;if(p.d?.length)N.plan??={d:p.d,a:p.e,i:0,g:0,s:'GIVING',n:0,w:'',m:N.del.m};else if(p.e&&!spr)N.bolus??={a:p.e,g:0,stop:false};close();show('hjem');if(!p.e||spr)toast(!p.e?'Karbohydratene er loggført':spr?`${e2(p.e)} E med sprøyte er loggført`:'')}}
const vis=()=>{const Q=N.plan,B=N.bolus,b=$('gib'),paa=!!(B||Q);b.hidden=!paa||tab==='hjem';if(!paa)return;if(!b.firstChild)b.innerHTML=GIR;
const g0=B&&!B.ferdig?B.g:0,tot=Q?Q.a:B.a,gitt=Q?Math.min(tot,Q.g+(Q.s==='GIVING'?g0:0)):B.g,igjen=B?(B.a-B.g)*40:0,min=s=>s<60?'Under 1 min igjen':`Ca. ${Math.ceil(s/60)} min igjen`;let t,u,st=!!B?.stop,gi=!!B&&!B.ferdig;
if(Q){const rest=(tot-gitt)*40+(Q.d.length-1-Q.i)*Q.m*60;t=Q.s==='HELD'?'Delt dose venter på deg':Q.s==='WAITING'?`Neste del kl. ${hm(Q.n)}`:st?'Stopper dosen':`Del ${Q.i+1} av ${Q.d.length}`;u=Q.s==='HELD'?esc(Q.w):`${f(gitt,2)} av ${f(tot,2)} E gitt. ${min(rest)}`}
else{t=B.ferdig?st?'Dosen er stoppet':`${e2(B.a)} E er gitt`:st?'Stopper dosen':B.g>0?`Gir ${f(B.g,2)} av ${f(B.a,2)} E`:`Kobler til for ${e2(B.a)} E`;u=B.ferdig?st?'Se loggen for det podden ga':'':st?'Venter på svar fra podden':B.g<=0?'':igjen<=0?'Bekrefter med podden':min(igjen)}
for(const g of document.querySelectorAll('.gir')){const q=c=>g.querySelector(c);if(!q('.gt'))continue;q('.gt').textContent=t;q('.gu').textContent=u;q('.gd').innerHTML=Q?delbar(Q.d,Q.i,Q.s==='GIVING'?g0:0):'';q('.bar').hidden=!!Q;q('.gb').style.width=cl(B?.a?B.g/B.a*100:0,0,100)+'%';q('.gs').hidden=!Q&&!!B?.ferdig;q('.gs').disabled=st&&!Q||st&&gi;q('.gn').hidden=Q?.s!=='HELD'}};
const put=(id,v)=>{if(id==='dg'){D.g=cl(Math.round(v),0,400);D.man=null}else if(id==='db'){D.bg=cl(v,1,33);D.src='egen';D.man=null}else if(id==='ds')D.man=cl(Math.round(v*20)/20,0,40);else if(id==='grense')al.v=Math.max(0,Math.round(v*10)/10);else if(id==='ant')ct=cl(v,0,2000);else if(id==='mb')MB.r=cl(Math.round(v*20)/20,0,gr('maxbasal'));else if(id==='em')egen[0]=cl(v,4,12);else if(id==='et')egen[1]=cl(Math.round(v),5,600);else if(id[0]==='v'&&ed){const k=ed.k==='omr'?[{a:3.9,b:6},{a:7,b:15}][id[1]]:ed.k[0]==='L'?N.L[ed.k.slice(1)]:N.R[ed.k];ed.s[+id.slice(1)][1]=cl(Math.round(v*100)/100,k.a,k.b)}};
