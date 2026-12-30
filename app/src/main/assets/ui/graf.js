// The glucose graph and the finger on it.
const col=v=>v<N.lo?'var(--bad)':v>N.hi?'var(--warn)':'var(--blue)',fram=(n,bars)=>!bars&&n===37&&N.pred.length&&!gml()?10:0;
/** What the graph covers with [n] points: the points ahead, and the highest and the lowest value. */
const omfang=(n,bars)=>{const F=fram(n,bars),alle=[...N.pts.slice(0,n).filter(v=>v!=null),...(F?N.pred.slice(0,F):[])];return{n,F,hi:Math.max(12,...alle)+.8,lo:Math.min(2.2,...alle)}};
function plot(el,H,n,sel,bars,o0=omfang(n,bars)){n=o0.n;el.vist=o0;const W=el.clientWidth;if(!W)return{x:()=>0,w:0};const R0=34,B=24,BH=bars?46:0,Ø=el.dataset.rom?34:0,T=H-B-BH-Ø,w=W-R0-6,{F,hi,lo}=o0,x=i=>w*(1-(i+F)/(n-1+F))+(bars?2:6),p=N.pts.slice(0,Math.ceil(n)),y=v=>Ø+T*(1-(v-lo)/(hi-lo)),G=Ø+T;let o=`<rect x="${bars?-4:-20}" y="${y(N.hi)}" width="${bars?w+10:w+26}" height="${y(N.lo)-y(N.hi)}" rx="10" fill="var(--band)"/><text x="${w+13}" y="${y(N.hi)+4}">${ant(N.hi)}</text><text x="${w+13}" y="${y(N.lo)+4}">${ant(N.lo)}</text>`;
const ev=n>150?4:n>80?2:1;for(let i=0;i<n;i++){const d=new Date(T0()-i*M5);if(d.getMinutes()<5&&d.getHours()%ev===0&&x(i)>14&&x(i)<x(0)-30)o+=`<text x="${x(i)}" y="${H-3}" text-anchor="middle">${hm(+d).slice(0,2)}</text>`}
if(F){o+=`<path d="M${x(0)} 0V${H-B}" stroke="var(--line)"/>`;N.pred.slice(0,F).forEach((v,k)=>o+=`<circle cx="${x(-k-1)}" cy="${y(v)}" r="2" fill="none" stroke="${col(v)}" stroke-width="1.2"/>`)}o+=`<text x="${F?x(0):w+4}" y="${H-3}" text-anchor="${F?'middle':'end'}" style="fill:var(--ink);font-weight:600">Nå</text>`;
if(bars){const m=Math.max(.45,...N.ins.slice(0,Math.ceil(n)).map(v=>v||0));for(let i=0;i<n;i++)if(N.ins[i]){const h=N.ins[i]/m*40;o+=`<rect x="${x(i)-w/n*.35}" y="${G+BH-4-h}" width="${w/n*.7}" height="${h}" rx="1.5" fill="var(--blue)" opacity="${sel==null||sel===i?1:.4}"/>`}}
{const D=N.ev.filter(dosE).map(e=>({i:Math.max(0,(T0()-e.t)/M5),a:e.a})).filter(e=>e.i<n).sort((a,b)=>b.i-a.i);for(const e of D)o+=`<path d="M${x(e.i)-5} ${G-11}h10l-5 8z" fill="var(--ink)"/>`;
// Doses that are close share one label with their sum, so two labels never lie on each other
if(!bars&&n<80){const g=[];for(const e of D){const X=cl(x(e.i),26,w-20),s=g.at(-1);s&&X-s.fra<56?(s.a+=e.a,s.til=X):g.push({fra:X,til:X,a:e.a})}for(const s of g)o+=`<text class="dl" x="${(s.fra+s.til)/2}" y="${G-18}" text-anchor="middle">${f(s.a,2).replace(/0$/,'')} E</text>`}}
const r=n<=80?2.8:Math.max(1.6,2.8-1.2*Math.log(n/80)/Math.log(3.6));for(let i=0;i<n;i++)if(p[i]!=null)o+=`<circle cx="${x(i)}" cy="${y(p[i])}" r="${r}" fill="${col(p[i])}"/>`;
const s=sel??p.findIndex(v=>v!=null);if(sel<0&&N.pred[-sel-1]!=null)o+=`<circle cx="${x(sel)}" cy="${y(N.pred[-sel-1])}" r="6" fill="var(--bg)" stroke="${N.pred[-sel-1]<N.lo||N.pred[-sel-1]>N.hi?col(N.pred[-sel-1]):'var(--blue)'}" stroke-width="3"/>`;if(sel!=null)o+=`<path d="M${x(s)} ${Ø}V${H-B}" stroke="var(--ink)" stroke-dasharray="3 4"/>`;if(s>=0&&p[s]!=null)o+=`<circle class="${sel==null&&!gml()&&!sein()?'siste':''}" cx="${x(s)}" cy="${y(p[s])}" r="6" fill="var(--card)" stroke="${col(p[s])}" stroke-width="3"/>`;el.innerHTML=o;return{x,w}}
/** From the time that is shown to a new one: the points glide to their new places. */
function glid(el,H,n,bars){
  const fra=el.vist,til=omfang(n,bars),nr=el.glid=(el.glid||0)+1;el.mot=n;
  if(!fra||fra.n===n||matchMedia('(prefers-reduced-motion:reduce)').matches){el.mot=null;return plot(el,H,n,null,bars,til)}
  let t0;const steg=t=>{if(el.glid!==nr||finger||!el.isConnected)return el.mot=null;t0??=t;const k=Math.min(1,(t-t0)/420),e=1-(1-k)**3,m=(a,b)=>a+(b-a)*e;
    plot(el,H,n,null,bars,k===1?til:{n:fra.n*(til.n/fra.n)**e,F:m(fra.F,til.F),hi:m(fra.hi,til.hi),lo:m(fra.lo,til.lo)});
    if(k<1)requestAnimationFrame(steg);else el.mot=null};
  requestAnimationFrame(steg)}
/** The words for a point ahead: about what, between what, and when. */
const frem=k=>`<b>ca. ${f(N.pred[k])}</b>${N.predL?.[k]==null?'':`<span>${f(N.predL[k])}–${f(N.predH[k])}</span>`}<span>kl. ${hm(T0()+(k+1)*M5)}</span>`;
const naermest=(i,n)=>{for(let d=0;d<n;d++){if(N.pts[i+d]!=null&&i+d<n)return i+d;if(i-d>=0&&N.pts[i-d]!=null)return i-d}return null};
function scrub(box,el,H0,nf,bars,tip){const H=H0||Math.max(150,el.clientHeight);let g=null,c0=null;const tipEl=box.querySelector('.tip');const set=c=>{const n=nf(),r=el.getBoundingClientRect(),w=r.width-40,F=fram(n,bars),j=cl(Math.round((1-(c-r.left-(bars?2:6))/w)*(n-1+F))-F,-F,n-1),i=j<0?j:naermest(j,n);if(i==null||i===c0)return;c0=i;const {x}=plot(el,H,n,i,bars);box.classList.add('scrub');tipEl.innerHTML=i<0?frem(-i-1):tip(i);tipEl.style.left=cl(x(i)-tipEl.offsetWidth/2,bars?0:12,r.width-tipEl.offsetWidth-(bars?0:12))+'px';bro.tikk?.()},end=()=>{g=null;finger=false;if(c0!=null){c0=null;box.classList.remove('scrub');plot(el,H,nf(),null,bars)}};
el.ontouchstart=e=>{finger=true;const t=e.touches[0];g={x:t.clientX,y:t.clientY,on:false,id:setTimeout(()=>{if(g){g.on=true;set(t.clientX)}},130)}};
if(!el.koblet){el.koblet=1;el.addEventListener('touchmove',e=>el.flytt?.(e),{passive:false})}el.flytt=e=>{if(!g)return;if(dra){clearTimeout(g.id);g=null;return}const t=e.touches[0],dx=Math.abs(t.clientX-g.x),dy=Math.abs(t.clientY-g.y);if(!g.on){if(dy>10&&dy>dx){clearTimeout(g.id);g=null;return}if(dx<5)return;clearTimeout(g.id);g.on=true}if(e.cancelable)e.preventDefault();set(t.clientX)};
el.ontouchend=el.ontouchcancel=()=>{if(g)clearTimeout(g.id);end()};el.onpointermove=e=>e.pointerType==='mouse'&&set(e.clientX);el.onpointerleave=e=>e.pointerType==='mouse'&&end();if(el.mot!==nf())glid(el,H,nf(),bars)}
