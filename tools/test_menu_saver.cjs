"use strict";
// Offline TV menu tests. Supply a path to signed APK's extracted assets/catalog or use local source.
const {chromium}=require("playwright"),fs=require("node:fs"),path=require("node:path"),assert=require("node:assert/strict");
const dir=path.resolve(process.argv[2]||"app/src/main/assets/catalog");
const failures=[];
async function run(browser,studio) {
 const p=await browser.newPage({viewport:{width:1280,height:720},reducedMotion:"reduce",serviceWorkers:"block"});
 p.on("pageerror",err=>failures.push(err.message));
 await p.route("**/*",route=>{
  const u=new URL(route.request().url()),f=path.resolve(dir,path.basename(u.pathname));
  if(["aster.invalid","studio.invalid"].includes(u.hostname)&&f.startsWith(dir+path.sep)&&fs.existsSync(f)&&fs.statSync(f).isFile())return route.fulfill({path:f});
  return route.abort();
 });
 await p.goto(studio?"https://studio.invalid/studio.html":"https://aster.invalid/index.html");
 const results=await p.evaluate(async studio=>{
  const records=[],pause=()=>new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(r)));
  const el=s=>document.querySelector(s),id=s=>document.getElementById(s);
  function snapshot(){
   const a=document.activeElement;
   const state={area:dolosIdle.area(),page,focus:a.id||a.dataset.id||a.dataset.key||a.dataset.option||a.dataset.sub||a.textContent.slice(0,25),
    scroll:[window.scrollY,el("main:not([hidden])")?.scrollTop||0,el(".grid")?.scrollTop||0,el("#rail")?.scrollLeft||0],keyboard:!!el("dialog[open]")};
   if(!studio)Object.assign(state,{selection,product:product?.id,modal:["center","cinema","gameOptions","orderPanel"].filter(k=>!id(k).hidden)});
   return state;
  }
  async function check(name,area,refresh=()=>{}){
   // Let CSS scroll settle as it would have after five idle minutes.
   await new Promise(r=>setTimeout(r,300));await pause();const before=snapshot();
   dolosIdle.sleep();refresh();await pause();const asleep=snapshot();
   dolosIdle.wake(true);await pause();const after=snapshot();
   const ok=before.area===area&&[asleep,after].every(s=>JSON.stringify(s)===JSON.stringify(before))&&!dolosIdle.sleeping;
   records.push(ok?name:{name,before,asleep,after});
  }
  window.tvInput=true;
  if(!studio){
   const actions=[];
   native=(key,arg)=>actions.push(key);
   dolosIdle.available(true);
   const rows=Array.from({length:85},(_,i)=>({id:"s"+(i+1),name:"Game "+(i+1),steamId:String(i+123000),pinned:i<30,art:"",hero:"",state:"installed",running:false,removable:true,hasCover:true}));
   let v=0;
   const update=()=>loadCatalog([...rows,{id:"s99",name:"Add "+(++v),pinned:false,state:"owned",steamId:"123099",art:"",hero:""}],"Standard",true,"fixture","slot0",false);
   update();id("dolosSaver").focus();id("dolosSaver").click();
   if(!actions.includes("saver"))records.push({name:"manual route"});
   await check("seal","home");
   el("#rail [data-id='s17']").focus();
   await check("shelf refresh","home",update);
   showStore("s52");
   await check("store refresh","store",update);
   el(".grid").scrollTop-=70;
   await check("partial scroll refresh","store",update);
   openGameOptions(items[4]);
   await check("submenu","store",update);
   closeOptions();toggleOrder(true);
   await check("sort panel","store",update);
   toggleOrder(false);id("search").focus();openTvKeyboard(id("search"));
   await check("TV keyboard","store",update);
   closeTvKeyboard();detail(items[3]);id("pin").focus();
   await check("gamepage","store",()=>{update();controlState({paired:true});receiveMedia({});});
   id("cinema").hidden=false;id("featureTrailer").hidden=false;
   if(dolosIdle.area()!=="")records.push({name:"trailer interrupted"});
   id("featureTrailer").hidden=true;id("leaveCinema").focus();
   await check("screenshot","store",update);
   id("cinema").hidden=true;manage("Downloads");
   await check("downloads","store",()=>controlState({paired:true}));
   controls();await check("controls","store");
   if(actions.some(a=>["play","quit","install","remove","power"].includes(a)))records.push({name:"unexpected command",actions});
  }else{
   const data={section:"appearance",theme:"normal",on:"dolos",off:"dolos",files:[],tvEdition:true,build:354,saverAvailable:true,saverMusic:true,saverHome:true,saverStore:true,saverSettings:true,saverDelay:5};
   studioState(data);el("[data-sub=saver]").click();id("saverDelay").focus();
   await check("studio idle setup","settings",()=>studioState({...data,saverDelay:10}));
   if(el("#saverDelay small").textContent!=="Nach 10 Min.")records.push({name:"delay"});
   goBack();
   if(document.activeElement.dataset.sub!=="saver")records.push({name:"back"});
   el("[data-sub=library]").click();el("#list button").focus();
   await check("saved media refresh","settings",()=>studioState(data));
   el("#list button").click();
   await check("saved media detail refresh","settings",()=>studioState(data));
   goBack();id("source").click();await check("source selection","settings");
   goBack();openPage("video");
   streamOptions({video:[{type:"list",key:"test",label:"Video",value:"1",enabled:true,choices:[{id:"1",title:"A"},{id:"2",title:"B"}]}]});
   el("[data-option]").click();el("#optionEdit button:nth-of-type(2)").focus();
   await check("editing setting","settings",()=>studioState(data));
  }
  return records;
 },studio);
 console.log(JSON.stringify(results));
 failures.push(...results.filter(x=>typeof x!=="string"));
 await p.close();
}
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.BROWSER_EXE||"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",headless:true,args:["--disable-background-networking","--disable-sync","--disable-extensions","--no-first-run"]});
 try{await run(browser,false);await run(browser,true)}finally{await browser.close()}
 if(failures.length)console.log(failures.map(x=>x.name||x));
 assert.equal(failures.length,0);
})().catch(e=>{console.error(e);process.exitCode=1});
