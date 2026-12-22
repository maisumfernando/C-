/* Abre as páginas secundárias no tema escolhido na inicial. */
try{const t=TEMAS.find(x=>x.id===localStorage.getItem('tema'))||TEMAS[0],l=localStorage.getItem('claro')==='1',c=l?t.claro:t.escuro;for(const k in c)document.documentElement.style.setProperty('--'+k,c[k]);document.documentElement.classList.toggle('claro',l)}catch(e){}
addEventListener('scroll',()=>document.querySelector('header').classList.toggle('rolou',scrollY>8),{passive:true});
