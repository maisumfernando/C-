(()=>{
const $=(q,e=document)=>e.querySelector(q),$$=(q,e=document)=>[...e.querySelectorAll(q)],raiz=document.documentElement,calmo=matchMedia('(prefers-reduced-motion:reduce)').matches;
const guarda={get:k=>{try{return localStorage.getItem(k)}catch(e){return null}},set:(k,v)=>{try{localStorage.setItem(k,v)}catch(e){}}};
const rgb=h=>[1,3,5].map(i=>parseInt(h.slice(i,i+2),16)/255);

/* Temas: as mesmas quinze paletas do teclado e do FG Launcher */
let tema=TEMAS.find(t=>t.id===guarda.get('tema'))||TEMAS[0],claro=guarda.get('claro')==='1',alvo=[],cor=null;
const cores=()=>claro?tema.claro:tema.escuro,caixa=$('#paletas');
TEMAS.forEach(t=>{const b=document.createElement('button');b.setAttribute('role','option');b.textContent=t.nome;b.style.cssText=`--b:${t.escuro.base};--s:${t.escuro.swirl};--c:${t.escuro.accent};--t:${t.escuro.text}`;b.onclick=()=>{tema=t;pinta()};b.dataset.t=t.id;caixa.append(b)});
function pinta(){const c=cores();for(const k in c)raiz.style.setProperty('--'+k,c[k]);raiz.classList.toggle('claro',claro);$$('button',caixa).forEach(b=>b.setAttribute('aria-selected',b.dataset.t===tema.id));$('#tema-nota').textContent=`${tema.nome}: ${tema.nota.toLowerCase()}.`;$('#modo').textContent=claro?'Ver no modo escuro':'Ver no modo claro';$('meta[name=theme-color]').content=c.base;guarda.set('tema',tema.id);guarda.set('claro',claro?'1':'0');alvo=[c.deep,c.base,c.swirl,c.accent].map(rgb)}
$('#modo').onclick=()=>{claro=!claro;pinta()};pinta();

/* O teclado da demonstração */
const campo=$('#campo'),conversa=$('#conversa'),teclado=$('#teclado');let texto='',maius=true,vez=0,sessao=null;
const icone={shift:'<path d="M12 4 4 12h4v7h8v-7h4z"/>',apaga:'<path d="M8 5h12v14H8l-6-7zM11 9l5 6M16 9l-5 6"/>',vai:'<path d="M4 4l17 8-17 8 3-8z" fill="currentColor"/>',mic:'<rect x="9" y="3" width="6" height="11" rx="3" fill="currentColor"/><path d="M5.500 11.500a6.500 6.500 0 0 0 13 0M12 18v3"/>'};
const svg=n=>`<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">${icone[n]}</svg>`;
teclado.innerHTML=`<div class="barra"><div class="meio" id="meio"></div><button class="ditar" id="ditar">${svg('mic')}Ditar</button></div>`+['qwertyuiop','asdfghjklç','^zxcvbnm<'].map(l=>'<div class="fileira">'+[...l].map(c=>c==='^'?`<button class="f" data-k="shift" aria-label="Maiúsculas">${svg('shift')}</button>`:c==='<'?`<button class="f" data-k="apaga" aria-label="Apagar">${svg('apaga')}</button>`:`<button data-k="${c}">${c}</button>`).join('')+'</div>').join('')+`<div class="fileira"><button data-k=",">,</button><button data-k="?">?</button><button class="esp" data-k=" ">português</button><button data-k=".">.</button><button class="f vai" data-k="vai" aria-label="Enviar">${svg('vai')}</button></div>`;
const certo={nao:'não',voce:'você',tambem:'também',ate:'até',amanha:'amanhã',ja:'já',so:'só',entao:'então',sao:'são',alguem:'alguém',portugues:'português',facil:'fácil',obrigado:'obrigado',oi:'oi',ola:'olá',esta:'esta',eh:'é',pra:'para',vc:'você',tb:'também',pq:'porque',hj:'hoje',reuniao:'reunião',agencia:'agência',camera:'câmera',video:'vídeo',musica:'música',familia:'família',horario:'horário',proximo:'próximo'};
const lista='obrigado obrigada amanhã hoje depois agora também porque quando texto teclado celular trabalho reunião mensagem resposta pessoa cidade semana manhã tarde noite Fernando Palmas português rápido melhor'.split(' ');
const palavra=()=>texto.match(/[\p{L}]+$/u)?.[0]||'';
function barra(){const p=palavra(),b=p.toLowerCase(),m=$('#meio');m.replaceChildren();if(!p)return;const c=certo[b]&&certo[b]!==b?certo[b]:null,o=lista.filter(w=>w.toLowerCase().startsWith(b)&&w.toLowerCase()!==b).slice(0,2),caixaAlta=w=>p[0]!==b[0]?w[0].toUpperCase()+w.slice(1):w;
 [[p,'crua'],c&&[caixaAlta(c),'certa'],...o.map(w=>[caixaAlta(w),''])].filter(Boolean).slice(0,3).forEach(([w,k])=>{const e=document.createElement('button');e.className=k;e.textContent=w;e.onclick=()=>{texto=texto.slice(0,-p.length)+w+' ';mostra()};m.append(e)})}
function mostra(){campo.textContent=texto;campo.scrollTop=1e5;maius=!texto||/[.!?]\s$/.test(texto)||texto.endsWith('\n');pintaTeclas();barra()}
const pintaTeclas=()=>$$('.fileira button',teclado).forEach(b=>{if(b.dataset.k.length===1&&/[a-zç]/.test(b.dataset.k))b.textContent=maius?b.dataset.k.toUpperCase():b.dataset.k});
function corrige(){const p=palavra(),c=certo[p.toLowerCase()];if(c&&c!==p.toLowerCase())texto=texto.slice(0,-p.length)+(p[0]!==p[0].toLowerCase()?c[0].toUpperCase()+c.slice(1):c)}
function bolha(t,eu){const s=document.createElement('span');if(eu)s.className='eu';s.textContent=t;conversa.append(s);while(conversa.children.length>3)conversa.firstChild.remove()}
function aperta(k){if(sessao)return;if(k==='shift'){maius=!maius;return pintaTeclas()}if(k==='apaga')texto=[...texto].slice(0,-1).join('');else if(k==='vai'){corrige();if(texto.trim())bolha(texto.trim(),true);texto=''}else if(k===' '||'.,?'.includes(k)){corrige();texto+=k}else texto+=maius?k.toUpperCase():k;mostra()}
teclado.addEventListener('pointerdown',e=>{const b=e.target.closest('.fileira button');if(!b)return;e.preventDefault();b.classList.add('baixa');aperta(b.dataset.k)});
addEventListener('pointerup',()=>$$('.baixa',teclado).forEach(b=>b.classList.remove('baixa')));addEventListener('pointercancel',()=>$$('.baixa',teclado).forEach(b=>b.classList.remove('baixa')));
teclado.addEventListener('keydown',e=>{if((e.key==='Enter'||e.key===' ')&&e.target.dataset.k){e.preventDefault();aperta(e.target.dataset.k)}});

/* O ditado encenado: primeiro como foi falado, depois como fica */
const falas=[
 ['Você consegue passar aqui hoje?','ô mãe eu tô saindo daqui agora viu passo aí umas seis e meia pra te pegar aí a gente vai junto','Mãe, estou saindo daqui agora. Passo aí umas 6h30 para te pegar, e vamos juntos.'],
 ['Ficou pronto o orçamento?','então o valor total ficou em mil duzentos e cinquenta reais não desculpa mil trezentos e cinquenta reais em três vezes sem juros tá','O valor total ficou em R$ 1.350,00, em três vezes sem juros.'],
 ['E a reunião de amanhã?','pessoal só pra avisar que a reunião de amanhã vai ser às três não pera às quatro da tarde e quem não puder ir me avisa até hoje à noite','A reunião de amanhã será às 16h. Quem não puder ir, me avise até hoje à noite.']];
const espera=ms=>new Promise(r=>setTimeout(r,calmo?Math.min(ms,30):ms));
function proxima(){conversa.replaceChildren();bolha(falas[vez%falas.length][0]);texto='';mostra()}
async function dita(){if(sessao)return;const s=sessao={ate:false,fim:false},[,cru,limpo]=falas[vez%falas.length],p=document.createElement('div');p.className='ouve';p.innerHTML='<p></p><div><button class="x" aria-label="Cancelar">✕</button><canvas></canvas><button class="ok">Concluir</button></div>';teclado.append(p);
 const t=$('p',p),barraAntes=$('.barra .meio',teclado);$('#ditar').hidden=true;barraAntes.innerHTML='<span class="estado">Ouvindo<small>0:00</small></span>';const est=barraAntes.firstChild,ini=performance.now();$('.x',p).onclick=()=>{s.fim=true};$('.ok',p).onclick=()=>{s.ate=true};
 onda($('canvas',p),s);const w=cru.split(' ');let n=0;
 while(n<w.length&&!s.ate&&!s.fim){await espera(105+Math.random()*120);n++;const f=Math.max(0,n-4);t.replaceChildren(w.slice(0,f).join(' ')+(f?' ':''),Object.assign(document.createElement('i'),{textContent:w.slice(f,n).join(' ')}));t.scrollTop=1e5;$('small',est).textContent='0:'+String((performance.now()-ini)/1000|0).padStart(2,'0')}
 if(!s.fim){await espera(450);s.calma=true;est.textContent='Revisando';$('.ok',p).style.visibility='hidden';const l=limpo.split(' ');for(let i=1;i<=l.length&&!s.fim;i++){await espera(46);const resto=w.slice(Math.round(i*w.length/l.length));t.replaceChildren(l.slice(0,i).join(' ')+' ',Object.assign(document.createElement('i'),{textContent:resto.join(' ')}));t.scrollTop=0}
  await espera(260);if(!s.fim){texto=(texto&&!/\s$/.test(texto)?texto+' ':texto)+limpo;vez++}}
 s.fim=true;p.remove();$('#ditar').hidden=false;sessao=null;mostra()}
$('#ditar').onclick=()=>{if(/[.!?]$/.test(texto)&&!sessao)proxima();dita()};
function onda(c,s){const g=c.getContext('2d'),h=[];let f=.2;(function q(ts){if(s.fim||!c.isConnected)return;const W=c.width=c.clientWidth*2,H=c.height=c.clientHeight*2,k=cores();f+=((s.calma?.25:.25+.75*Math.abs(Math.sin(ts/170)*Math.sin(ts/610)))-f)*.16;h.push(f);if(h.length>60)h.shift();g.lineCap=g.lineJoin='round';
 [[k.swirl,.9,3],[k.accent,.45,4],[k.accent,1,6]].forEach(([co,al,la],i)=>{g.beginPath();for(let j=0;j<=60;j++){const x=j/60,v=h[Math.max(0,h.length-61+j)]||.12;const y=H/2+Math.sin(x*(9+i*3)+ts/(s.calma?230:400)*(i===1?-1:1)+i*1.7)*v*Math.sin(Math.PI*x)*H*.42;j?g.lineTo(3+x*(W-6),y):g.moveTo(3,y)}g.strokeStyle=co;g.globalAlpha=al;g.lineWidth=la;g.stroke()});requestAnimationFrame(q)})(performance.now())}
proxima();
/* Mostra o ditado sozinho na primeira vez que a pessoa vê o celular */
if(!calmo)new IntersectionObserver((e,o)=>{if(e[0].isIntersecting){o.disconnect();setTimeout(()=>{if(!texto&&!sessao)dita()},1400)}},{threshold:.7}).observe($('.celular'));

addEventListener('scroll',()=>$('header').classList.toggle('rolou',scrollY>8),{passive:true});

$('#copiar').onclick=async e=>{const b=e.currentTarget;try{await navigator.clipboard.writeText('fjgs@outlook.com');b.textContent='Chave copiada'}catch(x){getSelection().selectAllChildren($('#chave'));b.textContent='Chave selecionada'}setTimeout(()=>b.textContent='Copiar a chave',2600)};

/* Crema: o mesmo fundo do FG Launcher, em WebGL e a um terço da resolução */
const FS=`precision highp float;uniform vec2 s;uniform float t;uniform vec3 d,b,w,a;float h(vec2 p){p=fract(p*vec2(123.34,345.45));p+=dot(p,p+34.345);return fract(p.x*p.y);}float n(vec2 p){vec2 i=floor(p),f=fract(p),u=f*f*(3.-2.*f);return mix(mix(h(i),h(i+vec2(1,0)),u.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),u.x),u.y);}float m(vec2 p){float v=0.,k=.5;for(int i=0;i<3;i++){v+=k*n(p);p=p*2.03+vec2(17.1,9.2);k*=.5;}return v;}void main(){vec2 p=vec2(gl_FragCoord.x,s.y-gl_FragCoord.y),u=(p-.5*s)/min(s.y,s.x*.7);float q=t*.045;vec2 c=u-vec2(.42,-.12);float r=length(c),g=2.6*exp(-r*1.7)+q*1.6;vec2 o=vec2(c.x*cos(g)-c.y*sin(g),c.x*sin(g)+c.y*cos(g)),e=vec2(m(o*1.9+q),m(o*1.9+vec2(5.2,1.3)-q));float v=m(o*1.6+e*2.1);vec3 k=mix(d,b,smoothstep(.18,.5,v));k=mix(k,w,smoothstep(.42,.72,v)*.8);float z=pow(max(0.,1.-abs(v-.58)*11.),2.2);k=mix(k,a,z*(.12+.3*exp(-r*1.9)));k=mix(k,b,.35);k=mix(k,d,smoothstep(.55,1.35,length(u*vec2(.8,1.1)))*.4);gl_FragColor=vec4(k,1);}`;
const c=$('#crema'),g=c.getContext('webgl',{antialias:false,depth:false,powerPreference:'low-power'});if(!g)return;
const sh=(ty,src)=>{const x=g.createShader(ty);g.shaderSource(x,src);g.compileShader(x);return x},pr=g.createProgram();g.attachShader(pr,sh(g.VERTEX_SHADER,'attribute vec2 p;void main(){gl_Position=vec4(p,0,1);}'));g.attachShader(pr,sh(g.FRAGMENT_SHADER,FS));g.linkProgram(pr);if(!g.getProgramParameter(pr,g.LINK_STATUS))return;g.useProgram(pr);
g.bindBuffer(g.ARRAY_BUFFER,g.createBuffer());g.bufferData(g.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),g.STATIC_DRAW);const l=g.getAttribLocation(pr,'p');g.enableVertexAttribArray(l);g.vertexAttribPointer(l,2,g.FLOAT,false,0,0);
const U=x=>g.getUniformLocation(pr,x);let visto=true,quadro=0;new IntersectionObserver(e=>visto=e[0].isIntersecting).observe(c);cor=alvo.map(x=>[...x]);
const desenha=t=>{const W=Math.max(2,c.clientWidth/3|0),H=Math.max(2,c.clientHeight/3|0);if(c.width!==W||c.height!==H){c.width=W;c.height=H;g.viewport(0,0,W,H)}g.uniform2f(U('s'),W,H);g.uniform1f(U('t'),t);['d','b','w','a'].forEach((k,i)=>g.uniform3fv(U(k),cor[i]));g.drawArrays(g.TRIANGLES,0,3)};
if(calmo){const um=()=>{cor=alvo.map(x=>[...x]);desenha(40)};um();caixa.addEventListener('click',um);$('#modo').addEventListener('click',um)}
else(function vive(t){if(visto&&t-quadro>32){quadro=t;cor.forEach((k,i)=>k.forEach((_,j)=>k[j]+=(alvo[i][j]-k[j])*.09));desenha(40+t/1e3)}requestAnimationFrame(vive)})(0);
})();
