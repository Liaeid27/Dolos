"use strict";
// Both menu activities retain their own live WebView. Never navigate back to
// Home just to wake up, and never replace the user's Store/Settings history.
(() => {
 const byId = id => document.getElementById(id);
 const studio = !!byId("saver");
 const seal = byId("dolosSaver");
 const changes = new Map();
 let previous;
 if (seal) {
  seal.onclick = () => native("saver");
  seal.onfocus = () => { const hint = byId("hint"); if (hint) hint.textContent = "A / OK Bildschirmschoner" };
 }
 const idle = window.dolosIdle = {
  sleeping: false,
  available(on) {
   if (!seal) return;
   seal.hidden = !on;
   byId("restingSeal").hidden = !!on;
  },
  area() {
   if (document.hidden) return "";
   if (studio) return "settings";
   if (!window.dolosCatalogReady) return "";
   // Explicit film playback isn't inactivity. Screenshots, ambient clips,
   // focus sheets and submenus are part of the current menu.
   if (!byId("cinema").hidden && !byId("featureTrailer").hidden) return "";
   if (page === "home") return "home";
   if (page === "manage" && managePage === "Einstellungen") return "settings";
   return "store";
  },
  sleep() {
   if (idle.sleeping) return;
   idle.sleeping = true;
   const focused = document.activeElement;
   const scroll = [...document.querySelectorAll("main,#rail,.grid,.productInfo,#manager,#shots,.sidebar,.tray,.gameSheet")];
   previous = {focused, x:window.scrollX, y:window.scrollY, scroll:scroll.map(n => [n,n.scrollLeft,n.scrollTop])};
   document.body.classList.add("saverAsleep");
   if (!studio) {
    stopMedia();
    if (context?.state === "running") context.suspend().catch(() => {});
   }
  },
  wake(resume) {
   if (!idle.sleeping) return;
   const saved = previous;
   previous = null;
   // Apply only the latest data from an already-in-flight refresh. No queued
   // remote actions, synthetic clicks or deferred launches.
   document.body.classList.remove("saverAsleep");
   idle.sleeping = false;
   for (const apply of changes.values()) { try { apply() } catch (_) {} }
   changes.clear();
   const focused = saved.focused;
   if (focused && focused.isConnected && focused !== document.activeElement && focused.offsetWidth)
    focused.focus({preventScroll:true});
   for (const [node,x,y] of saved.scroll) {
    if (node.isConnected) { node.scrollLeft=x; node.scrollTop=y }
   }
   if (window.scrollX !== saved.x || window.scrollY !== saved.y) window.scrollTo(saved.x,saved.y);
   if (!studio && resume) {
    schedulePosters();
    if (byId("cinema").hidden && byId("center").hidden && byId("gameOptions").hidden &&
        (page !== "home" || document.activeElement.closest("#rail,#hub"))) resumeAmbient();
   }
  }
 };
 if (!studio) {
  for (const name of ["controlState","receiveMedia","trophyResult"]) {
   const update = window[name];
   if (typeof update !== "function") continue;
   window[name] = (...args) => {
    if (idle.sleeping) changes.set(name, () => update(...args));
    else return update(...args);
   };
  }
 }
})();
