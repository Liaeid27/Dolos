// Run with Node + Playwright. No live host, external media, installation or account.
// Optional argument: directory containing the APK's extracted assets/catalog.
const { chromium }=require("playwright");
const fs=require("node:fs"),path=require("node:path"),assert=require("node:assert/strict");
const app=path.resolve(__dirname,"../app/src"),pack=process.argv[2];
const configs=pack?[["pack",1280,720],["pack",393,852]]:[
 ["nonRoot",1280,720],["nonRoot",960,540],["remote",393,852],["nonRoot",1920,1080]
];
async function navigation(browser,flavor,width,height) {
 const c=await browser.newContext({viewport:{width,height},serviceWorkers:"block"}),p=await c.newPage();
 const errors=[];p.on("pageerror",e=>errors.push(String(e)));
 try{
  await c.route("**/*",route=>{
   const u=new URL(route.request().url()),basename=path.basename(u.pathname);
   if(u.hostname==="aster.invalid"){
     const assets=pack?[path.resolve(pack)]:[flavor,"main"].map(k=>path.resolve(app,k,"assets/catalog"));
     for(const base of assets){
       const file=path.join(base,basename);
       if(basename&&fs.existsSync(file)&&fs.statSync(file).isFile())return route.fulfill({path:file})
     }
   }
   if(u.hostname==="image.invalid"||u.hostname.endsWith(".steamstatic.com")){
     return route.fulfill({contentType:"image/svg+xml",body:'<svg xmlns="http://www.w3.org/2000/svg" width="100" height="150"><rect width="100" height="150" fill="gold"/></svg>'});
   }
   return route.abort()
  });
  await p.goto("https://aster.invalid/index.html");
  await p.evaluate(()=>{
   window.calls=[];window.native=(...args)=>calls.push(args);
   window.tvInput=true;
   window.fixture=Array.from({length:38},(_,i)=>({id:String(i+1),steamId:String(i+501),name:"Game "+String(i+1).padStart(2,"0"),state:i%2?"owned":"installed",pinned:i<3,
     removable:i%2===0,hasCover:true,art:"https://image.invalid/cover.jpg"}));
   for(const g of fixture)pcMedia[g.steamId]={shots:[1,2,3].map(i=>({thumb:"https://image.invalid/thumb"+i,full:"https://image.invalid/full"+i}))};
   window.sync=()=>loadCatalog(fixture,"Alex",false,"guest","alex",false);
   controlData={paired:true};sync();
  });
  const js=f=>p.evaluate(f);
  const press=async(...keys)=>{for(const key of keys)await p.keyboard.press(key)};
  const focus=()=>js(()=>{const a=document.activeElement;return a.dataset.id||a.id||a.textContent.slice(0,40)});
  const eq=async v=>assert.equal(await focus(),v,flavor+" "+width);
  const mode=async s=>assert.equal(await js(()=>document.body.dataset.page),s);
  await press("ArrowUp");await eq("games");
  if(await js(()=>!!document.querySelector("#dolosSaver")?.offsetWidth)){
    await press("ArrowLeft");await eq("dolosSaver");await press("ArrowRight");await eq("games")
  }
  await js(()=>shoulder("store"));await eq("1");
  await press("ArrowLeft");await eq("1");
  await press("ArrowUp");await eq("Alle Spiele");await press("ArrowUp");await eq("order");
  await press("ArrowRight");await eq("search");await press("ArrowLeft","Enter","ArrowRight");await eq("Name Z–A");
  await press("Escape");await eq("order");
  await press("ArrowDown","ArrowRight","Enter");await eq("1");
  await press("ArrowRight");await eq("3");
  await js(()=>shoulder("next"));await eq("2");
  await js(()=>shoulder("next"));await eq("Eigene Spiele");
  await js(()=>shoulder("previous"));await eq("2");
  await js(()=>shoulder("previous"));await eq("3");
  await js(()=>shoulder("previous"));await eq("1");
  const cols=width>=height?6:3;
  for(let i=1;i<cols;i++)await press("ArrowRight");
  await press("ArrowRight");await eq(String(cols));
  for(let i=0;i<Math.floor(37/cols);i++)await press("ArrowDown");
  await eq("38");
  assert(await js(()=>{const b=document.activeElement.getBoundingClientRect(),r=$(".grid").getBoundingClientRect();return b.bottom<=r.bottom+1&&b.top>=r.top-1}));
  await press("ArrowDown");await eq("actionsKey");
  await press("ArrowRight","Enter","Escape","ArrowUp");await eq("38");
  await js(()=>{gameOptionsForFocus();sync()});assert(await js(()=>!!document.activeElement.closest(".gameSheet")));
  await press("Escape");await eq("38");
  await press("Enter");await eq("launch");await mode("product");
  await js(()=>shoulder("next"));assert.equal(await js(()=>product.id),"1");
  await press("ArrowRight","Enter");await eq("pin");
  assert(await js(()=>calls.some(c=>c[0]==="unpin"&&c[1]==="1")));
  await press("ArrowRight");await eq("trophies");
  await press("Enter");await mode("manage");
  await js(()=>trophyResult(product.steamId,{rows:[{name:"Bronze",done:true},{name:"Gold",done:false}]}));
  await press("Escape");await mode("product");await eq("trophies");
  await js(()=>$("#launch").focus());await press("ArrowDown");
  if(await js(()=>!!document.activeElement.closest(".actions")))await press("ArrowDown");
  assert(await js(()=>!!document.activeElement.closest("#shots")));
  await press("Enter","ArrowRight");
  assert(await js(()=>!$("#cinema").hidden&&$("#largeShot").src.endsWith("full2")));
  await press("Escape");assert(await js(()=>document.activeElement===$("#shots").children[1]));
  await press("Escape");await eq("1");await mode("store");
  await js(()=>storeSearch());assert(await js(()=>!!$(".dolosKeys[open]")));
  await press("Enter","Escape");await eq("search");
  assert.equal(await js(()=>$("#search").value),"q");await press("Escape");await mode("store");await eq("1");
  await js(()=>storeSearch());await press("ArrowUp","ArrowRight","Enter");
  await js(()=>$(".dolosKeys button:last-child").click());await eq("2");
  await press("Escape");await mode("store");await eq("2");
  await press("Escape");await mode("home");
  assert(await js(()=>!calls.some(c=>["play","remove","install","quit"].includes(c[0]))));
  assert.deepEqual(errors,[]);
  console.log("OK",flavor,width,height)
 }finally{await c.close()}
}
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||undefined,headless:true,args:["--disable-background-networking","--disable-sync","--disable-extensions","--no-first-run"]});
 try{for(const cfg of configs)await navigation(browser,...cfg)}finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
