"use strict";
// Some TV WebViews understand ES2020 but predate Element.replaceChildren.
if(!Element.prototype.replaceChildren)Element.prototype.replaceChildren=function(...nodes){
 this.textContent="";this.append(...nodes)
};
const $=s=>document.querySelector(s);
const icons={play:'<path d="M6 3l14 9-14 9z"/>',download:'<path d="M12 2v13m-6-6 6 6 6-6M3 16v5h18v-5"/>',search:'<circle cx="10" cy="10" r="6.5"/><path d="m15 15 6 6"/>',settings:'<path d="m9 3 1-2h4l1 2 3 2 2 .2 2 3.5-1.2 1.8v3l1.2 1.8-2 3.5-2 .2-3 2-1 2h-4l-1-2-3-2-2-.2-2-3.5 1.2-1.8v-3L2 8.7l2-3.5 2-.2Z"/><circle cx="12" cy="12" r="3.5"/>',bag:'<path d="M5 8.5h14l1.2 13H3.8z"/><path d="M8.5 10V6.1a3.5 3.5 0 0 1 7 0V10"/><path d="m10 16 2-3 2 3z"/>',home:'<path d="m2 11 10-8 10 8M5 10v11h5v-7h4v7h5V10"/>',user:'<circle cx="12" cy="8" r="4"/><path d="M4 22a8 8 0 0 1 16 0"/>',power:'<path d="M12 2v10M7 5a9 9 0 1 0 10 0"/>',quit:'<rect x="4" y="4" width="16" height="16" rx="3"/>'};
function svg(id){return '<svg aria-hidden="true" viewBox="0 0 24 24">'+icons[id]+'</svg>'}
document.querySelectorAll("[data-icon]").forEach(b=>b.innerHTML=svg(b.dataset.icon));
let familyLink=null,items=[],page="home",selection="",product=null,filter=0,username="",sound=true,initialized=false;
let wallIndex=0,wallToken=0,lastWall=null,context=null,lastTone=0,returnFocus=null;
const filters=["Alle Spiele","Installiert","Zum Download","Eigene Spiele","Hinzugefügt"];
let shelfScope="",rememberedTile=null,renderingShelf=false;
function shelfIdentity(g){return g.steamId?"steam."+g.steamId:String(g.id)}
const storeTile={id:"",name:"Dolos Store"};
function native(name,id){location.href="aster://"+name+"/"+(id||0)}
function tone(ok=false){
 if(window.dolosIdle?.sleeping||window.dolosIdle?.restoring||!sound||!navigator.userActivation?.hasBeenActive)return;
 try{const now=performance.now();if(now-lastTone<65)return;lastTone=now;
 context=context||new AudioContext();if(context.state==="suspended")context.resume();
 const t=context.currentTime,o=context.createOscillator(),g=context.createGain();o.type="sine";o.frequency.setValueAtTime(ok?587:783,t);o.frequency.exponentialRampToValueAtTime(ok?880:622,t+.095);g.gain.setValueAtTime(.0001,t);g.gain.exponentialRampToValueAtTime(.037,t+.009);g.gain.exponentialRampToValueAtTime(.0001,t+.16);o.connect(g);g.connect(context.destination);o.start();o.stop(t+.18)}catch(e){}
}
function systemBar(label,bars,pad){
 const wifi=$("#wifiStatus"),bt=$("#btStatus");wifi.title=label;wifi.setAttribute("aria-label",label+" · Netzwerkeinstellungen");
 wifi.querySelectorAll("path,circle").forEach((path,i)=>path.style.opacity=bars<0?.45:bars>=4-i?1:.23);
 bt.title=pad?"Bluetooth · Controller erkannt":"Bluetooth-Geräte";bt.setAttribute("aria-label",bt.title);bt.style.opacity=pad?"1":".66";
 if(label==="LAN"){wifi.dataset.lan="1";wifi.style.opacity="1"}else delete wifi.dataset.lan;
}
function refreshClock(){const date=new Date();$("time").textContent=date.toLocaleTimeString("de-DE",{hour:"2-digit",minute:"2-digit"})}
refreshClock();setInterval(refreshClock,15000);
let sortFrame=0;
function classifyCover(g,im){
 if(im)im.classList.toggle("wideCover",im.naturalWidth>=im.naturalHeight);
 if(!window.remoteArt && g.hasCover!=null && !g.id.startsWith("s"))return;
 let real=!!im;
 if(im){try{
  const c=document.createElement("canvas");c.width=8;c.height=8;const ctx=c.getContext("2d");ctx.drawImage(im,0,0,8,8);
  const px=ctx.getImageData(0,0,8,8).data;
  const a=0,b=28,dark=252;
  real=!(px[a+2]>px[a] && px[b+2]>px[b] && px[dark]<26 && px[dark+1]<34 && px[dark+2]<58 &&
    px[a+1]>=38&&px[a+1]<=51&&px[dark+2]>px[dark+1]&&Math.abs(px[dark+1]-px[dark])<13);
 }catch(e){}}
 if(real===coverFlags.get(g.id))return;coverFlags.set(g.id,real);
 if(page==="store"&&missingLast&&!sortFrame)sortFrame=requestAnimationFrame(()=>{sortFrame=0;sortStoreCards()})
}
function sortStoreCards(){
 if(page!=="store")return;
 const grid=$(".grid"),active=document.activeElement,top=grid.scrollTop;
 const cards=[...grid.children],map=new Map(items.map(i=>[i.id,i]));
 const sorted=cards.sort((a,b)=>rankGames(map.get(a.dataset.id),map.get(b.dataset.id)));
 for(let i=0;i<sorted.length;i++)if(grid.children[i]!==sorted[i])grid.insertBefore(sorted[i],grid.children[i]);
 if(active!==document.activeElement&&grid.contains(active))active.focus({preventScroll:true});
 if(grid.scrollTop!==top)grid.scrollTop=top;
 if(grid.contains(active))focusStoreButton(active);
}
function pcArt(g,kind){
 const rev=typeof controlData!=="undefined"&&controlData.pcArtwork?.[g?.steamId]?.[kind];
 return rev?"/artwork/"+g.steamId+"/"+kind+"/"+rev:"";
}
let atlasHost="",atlasRev="",atlasCells=new Map(),atlasPages=new Map();
function restoreArtwork(host){
 if(atlasHost!==host){atlasRev="";atlasCells.clear();atlasPages.clear();controlData.pcArtwork={}}
 atlasHost=host;
 try{pcMedia=JSON.parse(localStorage.getItem("dolos.media."+host))||{}}catch(e){}
 try{const saved=JSON.parse(localStorage.getItem("dolos.artwork."+host));if(saved){controlData.pcArtwork=saved.art;applyAtlas(saved.atlas)}}catch(e){}
}
function applyAtlas(def){
 if(!atlasHost||!def?.rev||atlasRev===def.rev||!Array.isArray(def.ids))return;
 atlasRev=def.rev;atlasCells=new Map(def.ids.map((id,i)=>[id,i]));atlasPages.clear();
}
function atlasPage(page,url){
 let cached=atlasPages.get(page);
 if(cached&&(!cached.retryAt||Date.now()<cached.retryAt))return cached.result;
 cached={retryAt:0,settled:false};
 cached.result=new Promise(resolve=>{
   const image=new Image();
   image.onload=()=>{cached.settled=true;resolve(true);schedulePosters()};
   image.onerror=()=>{cached.settled=true;cached.retryAt=Date.now()+4000;resolve(false);schedulePosters()};
   image.src=url;
 });
 atlasPages.set(page,cached);return cached.result;
}
const visiblePosters=new Set(),finePosters=new Set();
let posterObserver=null,posterTimer=0,posterLoads=0;
function resetPosterObserver(){
 posterObserver?.disconnect();posterObserver=null;visiblePosters.clear();
 for(const cell of finePosters)if(!cell.isConnected)finePosters.delete(cell);
}
function schedulePosters(delay=240){
 clearTimeout(posterTimer);posterTimer=setTimeout(refinePosters,delay);
}
function watchPoster(cell){
 if(!cell.dataset.original)return;
 if(cell.parentElement.classList.contains("art")&&window.IntersectionObserver){
   if(!posterObserver)posterObserver=new IntersectionObserver((entries,observer)=>{
     if(observer!==posterObserver)return;
     for(const item of entries){
       if(item.isIntersecting&&item.intersectionRatio>=.12)visiblePosters.add(item.target);else visiblePosters.delete(item.target);
     }
     schedulePosters();
   },{root:$(".grid"),threshold:.12});
   posterObserver.observe(cell);
 }
 schedulePosters();
}
function refinePosters(){
 posterTimer=0;
 if(window.dolosIdle?.sleeping||document.hidden||!["home","store"].includes(page)||navigator.connection?.saveData)return;
 for(const sheet of atlasPages.values())if(!sheet.settled)return;
 const focus=page==="home"?$("#rail .current .atlasCover"):$(".card:focus .atlasCover");
 const candidates=new Set([focus]);
 if(page==="store"&&!window.remoteArt)for(const cell of visiblePosters)candidates.add(cell);
 for(const cell of candidates){
   if(posterLoads>=2)break;
   if(!cell?.isConnected||!cell.dataset.original||cell.dataset.refinement||Number(cell.dataset.retryAt||0)>Date.now()||cell.clientWidth*(window.devicePixelRatio||1)<170)continue;
   const image=new Image();image.alt="";image.decoding="async";image.fetchPriority="low";
   cell.dataset.refinement="loading";posterLoads++;
   image.onload=()=>{
     posterLoads--;
     if(cell.isConnected){
       // Keep the natural proportions and the same framing as the preview sheet.
       image.classList.toggle("wideCover",image.naturalWidth>=image.naturalHeight);
       cell.append(image);cell.dataset.refinement="ready";finePosters.add(cell);
       requestAnimationFrame(()=>image.classList.add("ready"));
       for(const old of finePosters){
         if(finePosters.size<=24)break;
         if(old===focus||visiblePosters.has(old))continue;
         old.replaceChildren();delete old.dataset.refinement;finePosters.delete(old);
       }
     }
     if(!posterTimer)schedulePosters(80);
   };
   image.onerror=()=>{posterLoads--;delete cell.dataset.refinement;cell.dataset.retryAt=String(Date.now()+15000);if(!posterTimer)schedulePosters(80)};
   image.src=cell.dataset.original;
 }
}
document.addEventListener("focusin",()=>schedulePosters());
$(".grid").addEventListener("scroll",()=>schedulePosters(),{passive:true});
window.addEventListener("resize",()=>schedulePosters(),{passive:true});
function paintAtlas(box,g){
 const n=atlasCells.get(g.steamId);if(n==null)return false;
 const rev=atlasRev,page=Math.floor(n/64),url="/artwork/"+page+"/atlas/"+rev;
 box.replaceChildren();const cell=document.createElement("span");cell.textContent=g.name;cell.className="placeholder";box.append(cell);
 atlasPage(page,url).then(ok=>{
    if(!box.isConnected||cell.parentNode!==box||rev!==atlasRev)return;
    if(!ok){art(box,g,true);return}
    cell.className="atlasCover";cell.textContent="";cell.style.backgroundImage="url("+url+")";
    cell.style.backgroundPosition=(n%8*100/7)+"% "+(Math.floor(n/8)%8*100/7)+"%";
    cell.dataset.original=pcArt(g,"cover");watchPoster(cell);
 });return true;
}
function art(box,g,skipAtlas=false){
 const old=box.querySelector(".atlasCover");
 if(old){posterObserver?.unobserve(old);visiblePosters.delete(old);finePosters.delete(old)}
 if(!skipAtlas&&paintAtlas(box,g))return;if(window.remoteArt){remoteArt(box,g);return;}box.replaceChildren();const label=document.createElement("span");label.className="placeholder";label.textContent=g.name;box.append(label);
 const urls=[...new Set([pcArt(g,"cover"),g.art,/^\d{1,10}$/.test(g.steamId||"")&&"https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/"+g.steamId+"/library_600x900.jpg"].filter(Boolean))];
 if(!urls.length)return;
 const im=new Image();im.alt="";im.loading=box.className==="art"?"lazy":"eager";im.decoding="async";
 im.onload=()=>{label.remove();classifyCover(g,im)};
 im.onerror=()=>{if(urls.length){im.src=urls.shift();return}im.remove();classifyCover(g,null)};
 im.src=urls.shift();box.prepend(im);
}
let wallTimer;
function background(g){
 document.body.classList.toggle("gta-preview",g?.name==="Grand Theft Auto VI");
 if(window.remoteWall){remoteWall(g);return}
 const key=g?.id||"";
 if(key===lastWall)return;
 lastWall=key;
 clearTimeout(wallTimer);
 const token=++wallToken,walls=document.querySelectorAll(".wall");
 function clear(){walls.forEach(w=>w.classList.remove("lit"));document.body.classList.remove("art")}
 if(!key){clear();return}
 const steamHero=/^\d{1,10}$/.test(g.steamId||"")?"https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/"+g.steamId+"/library_hero.jpg":"";
 const urls=[...new Set([pcArt(g,"hero"),g.hero,steamHero,pcArt(g,"cover"),g.art].filter(Boolean))];
 function next(){
   if(token!==wallToken)return;
   if(!urls.length){clear();return}
   const im=new Image();
   im.onerror=next;
   im.onload=()=>{
     if(token!==wallToken)return;
     const n=1-wallIndex;
     walls[n].style.backgroundImage="url("+JSON.stringify(im.src)+")";
     walls[n].classList.add("lit");walls[wallIndex].classList.remove("lit");
     wallIndex=n;document.body.classList.add("art")
   };
   im.src=urls.shift()
 }
 // Held D-pad presses should not load every intervening hero image.
 wallTimer=setTimeout(next,page==="home"?125:0)
}
function screen(next){stopMedia();if(next!=="store")toggleOrder(false,false);page=next;document.body.dataset.page=page;for(const s of ["home","store","product","manage"])$("#"+s).hidden=s!==page;
 $("#games").classList.toggle("active",page==="home");$("#shop").classList.toggle("active",page!=="home");$("#center").hidden=true}
function animate(el){el.classList.remove("enter");void el.offsetWidth;el.classList.add("enter")}
function current(){return items.find(g=>g.id===selection && (g.pinned||g.running))||storeTile}
let homeDetails={};
function setHomeDetails(settings){homeDetails=settings;refreshHomeDetails()}
function refreshHomeDetails(){
 const g=current(),fields=[];
 if(g.id&&homeDetails.status)fields.push(g.transfer?"Download":g.running?"Sitzung läuft":download(g)?"Zum Download":g.state==="installed"?"Installiert":"Eigenes Spiel");
 if(g.id&&homeDetails.recent&&g.lastPlayed)fields.push("Zuletzt gespielt "+new Date(g.lastPlayed).toLocaleDateString("de-DE"));
 $("#hub p").textContent=fields.join("  ·  ");$("#hub p").hidden=!fields.length;
 if(typeof renderSaveInfo==="function")renderSaveInfo();
}
function selectGame(g,button){
 const changed=selection!==g.id;
 if(changed)tone();selection=g.id;
 if(!renderingShelf&&shelfScope){rememberedTile=null;try{localStorage.setItem("dolos.shelf."+shelfScope,shelfIdentity(g))}catch(e){}}

 if(changed||!button?.classList.contains("current"))scheduleTrailer(g);
 const old=$("#rail .current");if(old!==button){old?.classList.remove("current");button?.classList.add("current")}
 background(g.id?g:null);$("#gameLogo").hidden=true;$("#hub .brand").hidden=true;
 $("#hub h1").textContent=g.name;$("#hub h1").hidden=false;
 refreshHomeDetails();
}
function revealTile(tile){
 const rail=tile.parentElement,vertical=document.body.classList.contains("enhanced")&&innerWidth>=innerHeight;
 const bb=tile.getBoundingClientRect(),r=rail.getBoundingClientRect();
 const inset=vertical?Math.max(8,innerHeight*.019):innerWidth*.055;
 // A held D-pad must not stack smooth scroll animations or clip the highlight.
 const start=(vertical?bb.top-r.top:bb.left-r.left)-inset;
 const end=(vertical?bb.bottom-r.bottom:bb.right-r.right)+inset;
 const delta=start<0?start:end>0?end:0;
 if(Math.abs(delta)>1){if(vertical)rail.scrollTop+=delta;else rail.scrollLeft+=delta}
}
function showHome(){
 renderingShelf=true;screen("home");const rail=$("#rail");rail.replaceChildren();let focus;
 for(const g of [storeTile,...items.filter(x=>x.pinned||x.running)]){
   const b=document.createElement("button");b.className="tile";b.setAttribute("aria-label",g.name);
   if(g.id)art(b,g);else{b.classList.add("bag");b.innerHTML=svg("bag")}
   b.dataset.id=g.id;b.oncontextmenu=e=>{e.preventDefault();if(g.id)openGameOptions(items.find(i=>i.id===g.id)||g)};b.onfocus=()=>selectGame(g,b);b.onclick=()=>{selectGame(g,b);playCurrent()};rail.append(b);if(String(g.id)===String(selection))focus=b
 }
 focus=focus||rail.firstChild;focus.focus({preventScroll:true});if(focus!==rail.firstChild)revealTile(focus);else{rail.scrollLeft=0;rail.scrollTop=0;}if(!focus.classList.contains("current"))selectGame(current(),focus);renderingShelf=false
}
function download(g){return ["cached","owned","family"].includes(g.state)}
function transferLabel(g){const x=g.transfer;if(!x)return "";return x.total?Math.min(99,Math.floor(100*x.done/x.total))+" %":"Wartet"}
function refreshStoreCards(){
 const grid=$(".grid");if(!grid)return;
 const byId=new Map(items.map(g=>[g.id,g]));
 for(const card of grid.children){const g=byId.get(card.dataset.id);if(!g)continue;
   card.hidden=filter===1&&g.state!=="installed"||filter===2&&!download(g);
   const label=card.querySelector("strong");if(label){const text=g.name+(g.transfer?" · "+transferLabel(g):"");if(text!==label.textContent)label.textContent=text}
 }
}
function gameAction(g){
 return g.transfer?"Downloads":download(g)?"Installieren":g.running?"Fortsetzen":"Spielen"
}
function playGame(g){
 if(g.transfer){manage("Downloads");return}
 if(download(g)){selectInstallDrive(g)}else native("play",g.id)
}
function selectInstallDrive(g){
 stopMedia();optionFocus=document.activeElement;
 const box=$(".gameSheet");box.replaceChildren();const h=document.createElement("h2");h.textContent="Installationsort";h.dataset.gameId=g.id;box.append(h);
 const disks=(controlData.disks||[]).filter(d=>d.drive);
 const required=(controlData.catalog||[]).find(row=>row.id===g.steamId)?.required||0;
 for(const disk of disks){const full=required>disk.free;const b=button(box,disk.drive+"　"+bytes(disk.free)+" frei"+(full?" · Zu wenig Speicher":""),()=>{closeOptions();manage("Downloads");native("install",g.id+"?drive="+encodeURIComponent(disk.drive))});b.disabled=full}
 if(required){const p=document.createElement("p");p.textContent="Benötigt mindestens "+bytes(required);box.append(p)}
 if(!disks.length){const note=document.createElement("p");note.textContent="Dolos-PC aktualisieren und die PC-Verbindung prüfen.";box.append(note);button(box,"Verbindung prüfen",()=>{closeOptions();manage("Verbindung")})}
 button(box,"Abbrechen",closeOptions);$("#gameOptions").hidden=false;box.querySelector("button:not(:disabled)").focus()
}
function playCurrent(){const g=current();if(g.id)playGame(g);else showStore()}
const orderNames=["Name A–Z","Name Z–A","Installierte zuerst","Hinzugefügte zuerst","Zuletzt gespielt"];
let order=0,missingLast=true;
try{order=Number(localStorage.getItem("dolos.order"))||0;missingLast=localStorage.getItem("dolos.missingLast")!=="false"}catch(e){}
const coverFlags=new Map(),byName=new Intl.Collator("de",{numeric:true,sensitivity:"base"});
function rankGames(a,b){
 if(missingLast){const covers=Number(hasCover(b))-Number(hasCover(a));if(covers)return covers}
 if(order===4 && (a.lastPlayed||0)!==(b.lastPlayed||0))return (b.lastPlayed||0)-(a.lastPlayed||0);
 if(order===2 && (a.state==="installed")!==(b.state==="installed"))return a.state==="installed"?-1:1;
 if(order===3 && !!a.pinned!==!!b.pinned)return a.pinned?-1:1;
 return (order===1?-1:1)*byName.compare(a.name,b.name)||a.id.localeCompare(b.id)
}
function hasCover(g){if(window.remoteArt&&coverFlags.has(g.id))return coverFlags.get(g.id);return g.id.startsWith("s")?(coverFlags.get(g.id)??g.hasCover??false):(g.hasCover??coverFlags.get(g.id)??false)}
function toggleOrder(open,focus=true){
 const panel=$("#orderPanel");panel.hidden=!open;$("#order").setAttribute("aria-expanded",String(open));
 if(!open){if(focus)$("#order").focus();return}
 panel.replaceChildren();
 function persist(){try{localStorage.setItem("dolos.order",String(order));localStorage.setItem("dolos.missingLast",String(missingLast))}catch(e){}toggleOrder(false);showStore(false)}
 orderNames.forEach((n,i)=>{const b=button(panel,n,()=>{order=i;persist()});b.setAttribute("aria-pressed",String(i===order))});
 const b=button(panel,missingLast?"Ohne Cover: am Ende":"Ohne Cover: einsortiert",()=>{missingLast=!missingLast;persist()});b.setAttribute("aria-pressed",String(missingLast));panel.children[order]?.focus()
}
$("#order").onclick=()=>toggleOrder($("#orderPanel").hidden);
// Route the Store by its visible rows rather than scoring every poster in the library.
// Keep the selected game separate from its column: the last row can be incomplete.
function focusStoreButton(button){
 if(!button||button.disabled||!button.offsetWidth)return;
 button.focus({preventScroll:true});
 if(button.classList.contains("card")){
   const grid=button.parentElement,r=grid.getBoundingClientRect(),b=button.getBoundingClientRect();
   const edge=parseFloat(getComputedStyle(grid).paddingTop)||0;
   const delta=b.top<r.top+edge?b.top-r.top-edge:b.bottom>r.bottom-edge?b.bottom-r.bottom+edge:0;
   if(Math.abs(delta)>0.5)grid.scrollTop+=delta;
 }else button.scrollIntoView({block:"nearest",inline:"nearest"})
}
function focusStoreResults(){
 const cards=$(".grid").children,id=storeFocus.get(filter);
 focusStoreButton(Array.prototype.find.call(cards,b=>b.dataset.id===id&&!b.hidden)||$(".grid .card:not([hidden])")||$("#filters .active"))
}
function storeSearch(){
 if(!$("#cinema").hidden||!$("#center").hidden||!$("#gameOptions").hidden||$(".dolosKeys[open]"))return;
 if(page!=="store"){gameOptionsForFocus();return}
 if(!$("#orderPanel").hidden)toggleOrder(false,false);
 const field=$("#search");field.focus();window.openTvKeyboard?.(field)
}
function storeResults(){
 const q=$("#search").value.trim().toLocaleLowerCase();
 return items.filter(g=>g.name.toLocaleLowerCase().includes(q)&&[true,g.state==="installed",download(g),["host","shortcut"].includes(g.state),g.pinned][filter]).sort(rankGames)
}
function visibleButtons(selector){return [...document.querySelectorAll(selector)].filter(b=>b.offsetWidth&&!b.disabled)}
function moveAcross(buttons,active,step){
 const index=buttons.indexOf(active);
 if(index>=0)focusStoreButton(buttons[index+step])
}
function nextVisualRow(buttons,active,y){
 const dy=active.offsetTop,dx=active.offsetLeft+active.offsetWidth/2;
 const next=buttons.filter(b=>y*(b.offsetTop-dy)>2);
 next.sort((a,b)=>Math.abs(a.offsetTop-dy)-Math.abs(b.offsetTop-dy)||Math.abs(a.offsetLeft+a.offsetWidth/2-dx)-Math.abs(b.offsetLeft+b.offsetWidth/2-dx));
 return next[0]
}
function storeDirection(active,[x,y]){
 if(!$("#cinema").hidden){
   if(x&&!$("#largeShot").hidden){
     const shots=visibleButtons("#shots button"),i=shots.indexOf(cinemaOrigin);
     if(i>=0&&shots.length>1)shots[(i+x+shots.length)%shots.length].click()
   }
   return !$("#largeShot").hidden
 }
 if(page!=="store"&&page!=="product")return false;
 if(!$("#orderPanel").hidden){
   const sort=visibleButtons("#orderPanel button");
   if(x)moveAcross(sort,active,x);
   else{
     const next=nextVisualRow(sort,active,y);
     if(next)focusStoreButton(next);
     else if(y<0)toggleOrder(false);
     else{toggleOrder(false,false);focusStoreButton($("#filters .active"))}
   }
   return true
 }
 if(active.closest("header")){
   if(x)moveAcross(visibleButtons("header button"),active,x);
   else if(y>0)focusStoreButton(page==="product"?$("#launch"):active.closest(".tools")?$("#search"):$("#order"));
   return true
 }
 if(page==="product"){
   if(active.closest(".actions,#shots")){
     const actions=visibleButtons(".actions button"),shots=visibleButtons("#shots button");
     const row=active.closest("#shots")?shots:actions;
     if(x)moveAcross(row,active,x);
     else{
       // Narrow layouts may split the action strip over two lines.
       const next=nextVisualRow(row,active,y);
       if(next)focusStoreButton(next);
       else if(y<0)focusStoreButton(row===shots?$("#launch"):$("#shop"));
       else focusStoreButton((row===actions&&shots[0])||actionKey||quickKey)
     }
     return true
   }
   return false
 }
 if(active===document.body){focusStoreResults();return true}
 if(active.closest(".storeHead")){
   if(x){
     if(active===$("#search")&&!active.readOnly)return false;
     focusStoreButton(x<0?$("#order"):$("#search"))
   }else if(y<0)focusStoreButton(active===$("#search")?$("#searchBtn"):$("#shop"));
   else if(active===$("#search")&&active.value&&$(".grid .card"))focusStoreResults();
   else focusStoreButton($("#filters .active"));
   return true
 }
 if(active.closest("#filters")){
   if(x)moveAcross(visibleButtons("#filters button"),active,x);
   else if(y<0)focusStoreButton($("#order"));
   else if($(".grid .card"))focusStoreResults();
   else focusStoreButton($("#search"));
   return true
 }
 if(!active.classList.contains("card"))return false;
 const grid=active.parentElement,columns=Math.max(1,getComputedStyle(grid).gridTemplateColumns.trim().split(/\s+/).length);
 const cards=grid.children,i=Array.prototype.indexOf.call(cards,active),start=i-i%columns;
 if(x){
   if(i+x>=start&&i+x<start+columns)focusStoreButton(cards[i+x])
 }else if(y<0)focusStoreButton(cards[i-columns]||$("#filters .active"));
 else if(start+columns<cards.length)focusStoreButton(cards[Math.min(i+columns,cards.length-1)]);
 else focusStoreButton(actionKey?.offsetWidth?actionKey:quickKey);
 return true
}
function shoulder(key){
 if(window.closeTvKeyboard?.())return;
 if(!$("#cinema").hidden||!$("#gameOptions").hidden||!$("#center").hidden){back();return}
 if(!$("#orderPanel").hidden){toggleOrder(false);return}
 if(key==="home"){showHome();return}if(key==="store"){showStore();return}
 if(page==="product"&&detailOrigin==="store"){
   const list=storeResults(),i=list.findIndex(g=>g.id===product?.id);
   if(i>=0&&list.length>1){
     const g=list[(i+(key==="next"?1:-1)+list.length)%list.length];
     storeFocus.set(filter,g.id);detail(g)
   }else if(i<0)showStore();
   return
 }
 if(page==="store"){filter=(filter+(key==="next"?1:-1)+filters.length)%filters.length;showStore()}else if(key==="next")showStore();else showHome();
}
const storeFocus=new Map();
function showStore(focusId){
 if(focusId===undefined)focusId=storeFocus.get(filter);
 if(page!=="store")native("status");
 screen("store");background(null);const list=storeResults();
 document.querySelectorAll("#filters button").forEach((b,i)=>{
   b.classList.toggle("active",i===filter);b.setAttribute("aria-pressed",String(i===filter))
 });
 const grid=$(".grid");grid.replaceChildren();resetPosterObserver();$("#empty").hidden=!!list.length;
 for(const g of list){const b=document.createElement("button");b.className="card";b.onfocus=()=>storeFocus.set(filter,g.id);b.dataset.id=g.id;b.oncontextmenu=e=>{e.preventDefault();openGameOptions(g)};const cover=document.createElement("span");cover.className="art";art(cover,g);
 const name=document.createElement("strong");name.textContent=g.name+(g.transfer?" · "+transferLabel(g):"");b.append(cover,name);b.onclick=()=>detail(g);grid.append(b)}
 
 if(focusId!==false){
   const button=[...grid.children].find(b=>b.dataset.id===focusId)||grid.firstChild||$("#filters .active");
   focusStoreButton(button)
 }
}
function detail(g){if(page!=="product")detailOrigin=page;product=g;screen("product");background(g);scheduleTrailer(g,"product");loadProduct(g);renderSaveInfo();
 refreshProduct(g);$("#launch").focus();animate($(".productInfo"))
}
function refreshProduct(g){
 $(".productInfo h1").textContent=g.name;
 $(".productInfo p").textContent=g.transfer?"Download · "+transferLabel(g):({installed:"Auf dem PC installiert",cached:"Verfügbarkeit beim Installieren prüfen",owned:"In deiner Bibliothek",family:"Familienbibliothek",shortcut:"Eigenes Spiel",host:"Eigenes Spiel"})[g.state]||"";
 $("#trophies").hidden=!/^\d{1,10}$/.test(g.steamId||"");$("#pin").textContent=g.pinned?"Aus Spielen entfernen":"Zu Spielen hinzufügen";$("#launch").textContent=gameAction(g);
 const remove=$("#remove"),wasFocused=document.activeElement===remove;
 remove.hidden=!g.removable;
 if(wasFocused&&remove.hidden)$("#launch").focus()
}
let hasStream=false,dirtyShelf=false,detailOrigin="store",actionOrigin=null,storeReturn=null;
function restoreSelection(previous){
 if(dirtyShelf){
   dirtyShelf=false;
   if(page==="home")showHome();
   if(page==="store")showStore(previous?.dataset.id);
   if(page==="product"&&!items.some(g=>g.id===product?.id)){
     if(detailOrigin==="home")showHome();else showStore();
   }
 }
 if(previous?.isConnected&&previous.offsetWidth)previous.focus();
 else if(page==="manage")$("#manager button:not(:disabled)")?.focus();
 else if(page==="product"&&!document.activeElement?.offsetWidth)$("#launch").focus();
 resumeAmbient()
}
function closeCenter(){
 $("#center").hidden=true;
 restoreSelection(returnFocus)
}
function updateDock(){
 const live=items.find(g=>g.running&&!download(g)&&!g.transfer);
 $("#switcher").textContent=[username,live?.name].filter(Boolean).join(" · ");
 const rows=$("#dock").children;
 const active=document.activeElement,wasInside=$("#dock").contains(active);
 for(const b of rows){
   switch(b.dataset.action){
     case "play": b.hidden=!live; break;
     case "home": b.hidden=page==="home";break;
     case "bag": b.hidden=page==="store";break;
     case "quit": b.hidden=!live&&!hasStream;break;
   }
 }
 if(!wasInside||active.hidden)$("#dock button:not([hidden])")?.focus()
}
function controls(){
 if(window.closeTvKeyboard?.()||!$("#cinema").hidden)return;
 if(!$("#gameOptions").hidden){closeOptions();return}
 if(!$("#center").hidden){closeCenter();return}
 if(!$("#orderPanel").hidden)toggleOrder(false);
 stopMedia();returnFocus=document.activeElement;
 $("#center").hidden=false;updateDock()
}
function back(){
 if(window.closeTvKeyboard?.())return;
 if(!$("#cinema").hidden){closeCinema();return}
 if(!$("#gameOptions").hidden){closeOptions();return}
 if(!$("#orderPanel").hidden){toggleOrder(false);return}
 if(!$("#center").hidden){closeCenter();return}
 if(document.activeElement.closest("footer")&&actionOrigin?.isConnected){actionOrigin.focus();return}
 if(page==="manage"&&storeReturn){
   const saved=storeReturn;storeReturn=null;
   const g=items.find(g=>g.id===saved.game);
   if(saved.page==="product"&&g){
     detail(g);detailOrigin=saved.from;
     const target=saved.button&&document.getElementById(saved.button);
     if(target?.closest(".actions")&&target.offsetWidth&&!target.disabled&&target.id!=="remove")target.focus()
   }else if(saved.from==="home")showHome();
   else showStore(saved.game);
   return
 }
 if(page==="store"&&$("#search").value){
   $("#search").value="";showStore();return
 }
 if(page==="product"&&detailOrigin!=="home")showStore(product.id);
 else if(page!=="home")showHome();
 else controls()
}
function button(parent,name,callback,icon){const b=document.createElement("button");if(icon)b.innerHTML=svg(icon);b.append(document.createTextNode(name));b.onclick=callback;parent.append(b);return b}
filters.forEach((f,i)=>button($("#filters"),f,()=>{filter=i;showStore()}));
for(const [label,icon,run] of [
 ["Weiterspielen","play",()=>{const live=items.find(g=>g.running&&!download(g)&&!g.transfer);if(live)playGame(live)}],
 ["Spiele","home",showHome],["Store","bag",()=>showStore()],
 ["Downloads","download",()=>manage("Downloads")],["Profil","user",()=>native("profile")],
 ["Einstellungen","settings",()=>native("studio","appearance")],
 ["Sitzung beenden","quit",()=>native("quit")],["Energie","power",()=>native("power")]
]){
 const b=button($("#dock"),label,()=>{closeCenter();run()},icon);
 b.dataset.action=icon;
}
$("#games").onclick=showHome;$("#shop").onclick=()=>showStore();
$("#searchBtn").onclick=()=>{showStore(false);$("#search").focus()};$("#search").oninput=()=>{showStore(false);$(".grid").scrollTop=0};
$("#settings").onclick=()=>native("studio","appearance");$("#profile").onclick=()=>native("profile");
$("#trophies").onclick=()=>{trophyData=null;manage("Trophäen");native("trophies",product.id)};
$("#launch").onclick=()=>playGame(product);$("#remove").onclick=()=>{const g=product;manage("Downloads");native("remove",g.id)};
$("#pin").onclick=()=>{product.pinned=!product.pinned;if(product.pinned)selection=product.id;native(product.pinned?"pin":"unpin",product.id);refreshProduct(product);$("#pin").focus()};
window.loadCatalog=(rows,profile,enableSound,scope="",slotKey=profile,stream=false)=>{
 hasStream=stream;
 saveScope=scope;
 const changed=slotKey!==shelfScope;
 if(changed){
  storeReturn=null;storeFocus.clear();shelfScope=slotKey;selection="";rememberedTile=null;
  $("#gameOptions").hidden=true;$("#cinema").hidden=true;dirtyShelf=false;
  try{rememberedTile=localStorage.getItem("dolos.shelf."+slotKey)}catch(e){}
 }
 username=profile;sound=enableSound;$("#profile b").textContent=(profile||"D").slice(0,1).toUpperCase();$("#profile").setAttribute("aria-label","Profil: "+profile);
 familyLink=rows.find(g=>g.name==="Steam Big Picture"&&g.state==="host");

 for(const g of rows){const cover=typeof controlData!=="undefined"?controlData.covers?.[g.steamId||g.name]:undefined;if(typeof cover==="boolean")g.hasCover=cover}
 const priorGame=items.find(x=>x.id===selection);
 const sheetId=!$("#gameOptions").hidden&&$(".gameSheet h2")?.dataset.gameId;
 const sheetGame=sheetId&&items.find(x=>x.id===sheetId);
 items=rows.filter(g=>!(g.state==="host"&&["Steam Big Picture","Desktop","Virtual Display"].includes(g.name)));
 if(!changed&&priorGame?.steamId&&!items.some(x=>x.id===selection&&(x.pinned||x.running)))selection=items.find(x=>(x.pinned||x.running)&&x.steamId===priorGame.steamId)?.id||"";
 if(rememberedTile){const saved=items.find(x=>x.pinned&&shelfIdentity(x)===rememberedTile);if(saved){selection=saved.id;rememberedTile=null}}
 if(!initialized||changed||(!selection&&$("#rail").children.length<=1)){
   selection=items.find(g=>g.running&&!download(g)&&!g.transfer)?.id||selection||
     (rememberedTile===null?items.find(g=>g.pinned)?.id:"")||"";
   if(selection)rememberedTile=null
 }
 const freshSheet=sheetId&&items.find(x=>x.id===sheetId);
 const sameActions=sheetGame&&freshSheet&&gameAction(sheetGame)===gameAction(freshSheet)
   &&!!sheetGame.removable===!!freshSheet.removable&&!!sheetGame.pinned===!!freshSheet.pinned;
 // Keep pending metadata, fullscreen media and button callbacks attached to
 // the same game object when a background catalog update replaces its row.
 if(!changed&&(page==="product"||sheetGame)){
   const active=page==="product"?product:sheetGame;
   const index=items.findIndex(row=>row.id===active?.id);
   if(index>=0){
     const latest=items[index];
     if(latest!==active){
       for(const key of Object.keys(active))if(!(key in latest))delete active[key];
       items[index]=Object.assign(active,latest)
     }
     if(page==="product")refreshProduct(active)
   }
 }
 if(!changed&&!$("#center").hidden){dirtyShelf=true;updateDock();return}
 if(!changed&&!$("#gameOptions").hidden){
   if(!sheetId||sameActions){dirtyShelf=true;return}
   // Do not dispatch a stale action after a download, removal or unpin.
   $("#gameOptions").hidden=true;dirtyShelf=false;
   if(optionFocus?.isConnected&&optionFocus.offsetWidth)optionFocus.focus();
   else if(page==="product")$("#launch").focus()
 }
 const shelf=[storeTile,...items.filter(g=>g.pinned||g.running)];
 const tiles=[...$("#rail").children];
 if(initialized&&!changed&&page==="home"&&shelf.length===tiles.length&&shelf.every((g,i)=>g.id===tiles[i].dataset.id&&g.name===tiles[i].getAttribute("aria-label"))){
    refreshHomeDetails();updateHints();return;
 }
 if(!initialized||changed||page==="home"){
   const headerButton=initialized&&!changed&&document.activeElement.closest("header button");
   initialized=true;showHome();
   if(headerButton&&headerButton.offsetWidth)headerButton.focus({preventScroll:true})
 }
 else if(page==="store")showStore(document.activeElement.closest(".card")?.dataset.id||(document.activeElement.closest("header,#store,footer")?false:undefined));
 else if(page==="product"){
   if(items.some(g=>g.id===product?.id))renderSaveInfo();
   else{
     $("#cinema").hidden=true;
     if(detailOrigin==="home")showHome();else showStore()
   }
 }
};
// Secondary footer controls must never block library or profile initialization.
// A cached document from before this footer existed is still navigable.
const actionKey=$("#actionsKey"),quickKey=$("#quick");
if(quickKey)quickKey.onclick=controls;
if(actionKey)actionKey.onclick=()=>{
 if(actionOrigin?.isConnected){actionOrigin.focus();gameOptionsForFocus()}
};
function updateHints(){
 const el=document.activeElement;
 if(!el||el.closest("#center,#gameOptions,.dolosKeys,#cinema"))return;
 const game=items.find(g=>g.id===el.dataset.id);
 if(!el.closest("footer")){
   actionOrigin=game||page==="product"?el:null;
   if(actionKey)actionKey.hidden=!actionOrigin||!$("#center").hidden||!$("#gameOptions").hidden
 }
 const label=page==="home"&&game?gameAction(game):"Auswählen";
 const hint=$("#hint");if(!hint)return;
 hint.textContent="A / OK "+(page==="store"&&game?"Spielseite":label);
 if(page==="store"||page==="product"&&detailOrigin==="store"){
   const shortcuts=document.createElement("span");shortcuts.className="storeShortcuts";
   shortcuts.textContent=page==="store"?"Y  Suchen     LT / RT  Filter":"LT / RT  Spiel wechseln";
   hint.append(shortcuts)
 }
}
document.addEventListener("focusin",updateHints);
document.addEventListener("click",()=>tone(true));document.addEventListener("focusin",()=>tone());
document.addEventListener("keydown",e=>{
 if(e.key==="Backspace"&&e.target===$("#search"))return;
 if(["Escape","BrowserBack","Backspace"].includes(e.key)){e.preventDefault();back();return}
 if(e.key==="ContextMenu"){e.preventDefault();gameOptionsForFocus();return}
 const dir={ArrowRight:[1,0],ArrowLeft:[-1,0],ArrowDown:[0,1],ArrowUp:[0,-1]}[e.key];if(!dir||e.target===$("#search")&&dir[0]&&!e.target.readOnly)return;
 const active=document.activeElement;
 if(!$("#center").hidden||!$("#gameOptions").hidden){
   e.preventDefault();
   const list=[...document.querySelectorAll(!$("#center").hidden?"#dock button":".gameSheet button")].filter(b=>b.offsetWidth&&!b.disabled);
   list[list.indexOf(active)+dir[1]]?.focus();return
 }
 if(storeDirection(active,dir)){e.preventDefault();return}
 if(active.closest("footer")){
   e.preventDefault();
   if(dir[1]<0){
     const fallback=page==="store"?$(".grid button")||$("#search"):page==="product"?$("#launch"):page==="manage"?$("#manager button"):$("#rail .current");
     (actionOrigin?.isConnected&&actionOrigin.offsetWidth?actionOrigin:fallback||$("#games")).focus()
   }
   else if(dir[0]>0)quickKey?.focus();
   else if(dir[0]<0&&actionKey&&!actionKey.hidden)actionKey.focus();
   return
 }
 if(page==="home"&&$("#center").hidden&&$("#gameOptions").hidden){
  const buttons=[...document.querySelectorAll("header button")].filter(b=>b.offsetWidth);
  const idx=buttons.indexOf(active);
  if(idx>=0){
   e.preventDefault();
   if(dir[0]) buttons[Math.max(0,Math.min(buttons.length-1,idx+dir[0]))].focus({preventScroll:true});
   else if(dir[1]>0) ($("#rail .current")||$("#rail button"))?.focus({preventScroll:true});
   return;
  }
  if(active.parentElement===$("#rail")&&dir[1]<0&&(!document.body.classList.contains("enhanced")||!active.previousElementSibling||innerWidth<innerHeight)){
   e.preventDefault();$("#games").focus({preventScroll:true});return;
  }
 }
 if(page==="manage"&&managePage==="Downloads"&&$("#gameOptions").hidden&&$("#center").hidden&&dir[1]){
  const row=active.closest("#manager section");
  if(row){let target=dir[1]>0?row.nextElementSibling:row.previousElementSibling;
   while(target){const b=target.matches("button")?target:target.querySelector("button");if(b){e.preventDefault();b.focus({preventScroll:true});b.scrollIntoView({block:"nearest"});return}target=dir[1]>0?target.nextElementSibling:target.previousElementSibling}
  }
 }
 if(page==="home"&&active.parentElement===$("#rail")&&$("#gameOptions").hidden&&$("#center").hidden){
    const vertical=document.body.classList.contains("enhanced")&&innerWidth>=innerHeight;
    const step=vertical?dir[1]:dir[0];
    if(step){
       e.preventDefault();
       const next=step>0?active.nextElementSibling:active.previousElementSibling;
       if(next){next.focus({preventScroll:true});revealTile(next)}
       return
    }
    if(innerWidth>=innerHeight&&(vertical?dir[0]>0:dir[1]>0)){
       const target=actionKey?.offsetWidth?actionKey:quickKey;
       if(target?.offsetWidth){e.preventDefault();target.focus();return}
    }
 }
 const box=active.getBoundingClientRect();let best,score=Infinity;
 const scope=!$("#cinema").hidden?$("#cinema"):!$("#gameOptions").hidden?$("#gameOptions"):!$("#orderPanel").hidden?$("#orderPanel"):$("#center").hidden?document:$("#center");
 scope.querySelectorAll("button,input,[tabindex]").forEach(b=>{if(b===active||!b.offsetWidth)return;const r=b.getBoundingClientRect(),dx=r.x+r.width/2-box.x-box.width/2,dy=r.y+r.height/2-box.y-box.height/2;
 const along=dx*dir[0]+dy*dir[1],cross=Math.abs(dx*dir[1]-dy*dir[0]);if(along<=2||cross>along*2.4)return;const cost=along+cross*5;if(cost<score){best=b;score=cost}});
 if(best){e.preventDefault();best.focus()}
});
showHome();
window.dolosCatalogReady=true;
