package com.limelight;

import android.widget.Toast;

import android.app.Dialog;
import android.net.Uri;
import android.view.KeyEvent;
import android.webkit.*;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Local storefront. Only IDs advertised by the paired host can be launched. */
final class Catalog {
    private static final Pattern TAG=Pattern.compile(" \\[AC:(\\d+):(installed|owned|cached|shortcut|family)\\]$");
    private static final String ORIGIN="https://aster.invalid/";
    static String title(String raw) { return TAG.matcher(raw).replaceFirst(""); }
    static String state(String raw) {
        Matcher match=TAG.matcher(raw);
        return match.find()?match.group(2):"host";
    }
    static String steamId(String raw) {
        Matcher match=TAG.matcher(raw);return match.find()?match.group(1):"";
    }
    static boolean remote(String raw) {
        return state(raw).equals("owned") || state(raw).equals("cached") || state(raw).equals("family");
    }
    final ConsoleHome home;
    final WebView web;
    boolean ready;
    // onPageFinished only means that the document loaded, not that its event
    // handlers were bound. A stale flavor-specific HTML page can break just JS.
    private int pageTicket;
    private boolean triedReload;
    private Dialog recovery;
    private static final String BOOT_CHECK =
            "window.dolosCatalogReady===true && typeof loadCatalog==='function'"+
            " && typeof controls==='function' && typeof controlState==='function'"+
            " && typeof gameOptionsForFocus==='function' && typeof restoreArtwork==='function'";
    String last="";
    int virtualAppId;
    int liveAppId;
    boolean liveRunning;
    private String managedId="";
    private int managedProfile=-1;
    private boolean managedResumable;

    boolean updateSession(JSONObject status){
        JSONObject active=status.optJSONObject("activeGame");
        String id=active==null?"":active.optString("id","");
        int profile=active==null?-1:active.optInt("profile",0);
        boolean canResume=directResume(status,profile,id);
        if(id.equals(managedId)&&profile==managedProfile&&canResume==managedResumable)return false;
        managedId=id;
        managedProfile=profile;
        managedResumable=canResume;
        return true;
    }

    // Legacy live tiles cannot reopen a running session through /select.
    static boolean directResume(JSONObject status,int profile,String id){
        if(!id.matches("[0-9]{1,10}") || !status.has("directProfiles"))return false;
        if(profile==0)return true;
        JSONArray available=status.optJSONArray("directProfiles");
        for(int i=0;available!=null && i<available.length();i++)
            if(id.equals(available.optString(i)))return true;
        return false;
    }

    JSONArray liveRows=new JSONArray();
    private volatile Map<String,AppView.AppObject> entries=Collections.emptyMap();
    private static final Pattern REMOVE_TAG=Pattern.compile("\\[AC-REMOVE:([0-9]+)\\]");
    void update(){
        if(!ready || (home.host instanceof AppView && ((AppView)home.host).saverActive()))return;
        Map<String,AppView.AppObject> nextEntries=new HashMap<>();
        Set<String> removers=new HashSet<>(),seen=new HashSet<>();
        boolean session=false;
        virtualAppId=0;liveAppId=0;liveRunning=false;
        JSONArray data=new JSONArray();
        String uuid=home.host.getIntent().getStringExtra(AppView.UUID_EXTRA);
        Set<String> hidden=home.hiddenTiles(),pinned=home.extraPins();
        for(int i=0;home.library!=null && i<home.library.getCount();i++){
            AppView.AppObject g=(AppView.AppObject)home.library.getItem(i);
            Matcher remove=REMOVE_TAG.matcher(g.toString());
            if(remove.matches())removers.add(remove.group(1));
        }
        for(int i=0;home.library!=null && i<home.library.getCount();i++){
            AppView.AppObject g=(AppView.AppObject)home.library.getItem(i);
            if(g.isRunning)session=true;
            if("Virtual Display".equalsIgnoreCase(g.toString()))virtualAppId=g.app.getAppId();
            if("[Dolos Live]".equals(g.toString())){liveAppId=g.app.getAppId();liveRunning=g.isRunning;continue;}
            if(!home.belongsToProfile(g)) continue;
            String sid=steamId(g.toString());
            seen.add(sid);
            String id=String.valueOf(g.app.getAppId());
            nextEntries.put(id,g);
            try {
                JSONObject row=new JSONObject();
                row.put("running",g.isRunning);row.put("steamId",sid);row.put("id",id);row.put("name",home.displayName(g));row.put("state",state(g.toString()));
                row.put("removable",removers.contains(sid));row.put("pinned",home.onShelf(g,hidden,pinned));row.put("art",ORIGIN+"art/"+id);
                data.put(row);
            } catch(JSONException e){throw new IllegalStateException(e);}
        }
        if(liveAppId!=0)for(int i=0;i<liveRows.length();i++)try{
            JSONObject r=liveRows.getJSONObject(i);String sid=r.getString("id"),state=r.getString("state");
            if(!sid.matches("[0-9]{1,10}")||!seen.add(sid)||!Arrays.asList("installed","cached","owned","family").contains(state))continue;
            String id="s"+sid,name=r.getString("name");
            AppView.AppObject g=new AppView.AppObject(new com.limelight.nvstream.http.NvApp(name+" [AC:"+sid+":"+state+"]",liveAppId,false));
            nextEntries.put(id,g);
            data.put(new JSONObject().put("id",id).put("name",name).put("steamId",sid).put("state",state)
                .put("art","https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/"+sid+"/library_600x900.jpg")
                .put("pinned",home.onShelf(g,hidden,pinned)).put("removable",state.equals("installed")));
        }catch(JSONException ignored){}
        entries=nextEntries;
        android.content.SharedPreferences history=home.host.getSharedPreferences("dolos-history."+uuid+"."+home.profile,0);
        for(int i=0;i<data.length();i++)try{
            JSONObject row=data.getJSONObject(i);String sid=row.optString("steamId");
            AppView.AppObject game=entries.get(row.getString("id"));
            if(managedResumable && virtualAppId!=0 && managedProfile==home.profile && managedId.equals(sid)
                    && "installed".equals(row.optString("state")))row.put("running",true);
            row.put("lastPlayed",history.getLong(sid.isEmpty()?game.toString():sid,0));
        }catch(JSONException ignored){}
        String args=data.toString()+","+JSONObject.quote(home.profileName(home.profile))+","+com.limelight.preferences.ProfileSettings.group(home.host,"console").getBoolean("sound",true)+","+JSONObject.quote(home.profile==0 && uuid!=null?uuid+".0":"")+","+JSONObject.quote((uuid==null?"":uuid)+"."+home.profile)+","+session;
        if(!last.equals(args)){last=args;web.evaluateJavascript("loadCatalog("+args+")",done->{
            if(!BuildConfig.REMOTE_BUILD&&home.library!=null&&home.host instanceof AppView){
                AppView activity=(AppView)home.host;
                if(android.os.Build.VERSION.SDK_INT>=23)web.postVisualStateCallback(0,new WebView.VisualStateCallback(){
                    public void onComplete(long requestId){activity.waitForLibraryArt();}
                });else web.postOnAnimation(activity::waitForLibraryArt);
            }
        });if(home.link.prefs().contains("token"))home.link.run("status","","");}
    }
    private String barState="";
    void updateBar(){
        if(!ready)return;
        int bars=-1;String label="Offline";
        try{
            android.net.ConnectivityManager cm=(android.net.ConnectivityManager)home.host.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo net=cm.getActiveNetworkInfo();
            if(net!=null&&net.isConnected()){
                label=net.getType()==android.net.ConnectivityManager.TYPE_ETHERNET?"LAN":"Netzwerk";
                if(net.getType()==android.net.ConnectivityManager.TYPE_WIFI){
                    android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)home.host.getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
                    int rssi=wifi.getConnectionInfo().getRssi();
                    if(rssi>-127)bars=android.net.wifi.WifiManager.calculateSignalLevel(rssi,5);
                    label=bars<0?"WLAN":"WLAN · "+bars+" von 4";
                }
            }
        }catch(RuntimeException ignored){label="Netzwerk";}
        boolean pad=ControllerPairing.connected()!=null;
        String script="systemBar("+JSONObject.quote(label)+","+bars+","+pad+")";
        if(!barState.equals(script)){barState=script;web.evaluateJavascript(script,null);}
    }
    void applyTheme(){
        if(!ready)return;
        web.evaluateJavascript("window.dolosIdle && window.dolosIdle.available("+
                (MenuSaver.resource(home.host) != 0)+")", null);
        boolean controller=ControllerPairing.connected()!=null;
        web.evaluateJavascript("window.tvInput="+ConsoleDock.isTV(home.host)+";if(window.tvInput)document.getElementById('pairPad').hidden="+(controller||!ConsoleHome.appearance(home.host).getBoolean("padPrompt",true)),null);
        android.content.SharedPreferences settings=ConsoleHome.appearance(home.host);
        boolean enhanced="enhanced".equals(settings.getString("theme","normal"));
        web.evaluateJavascript("document.body.classList.toggle('enhanced',"+enhanced+")",null);
        web.evaluateJavascript("window.tvTrailerAudio="+(!BuildConfig.REMOTE_BUILD&&settings.getBoolean("trailerAudio",true)),null);
        web.evaluateJavascript("setHomeDetails({time:"+settings.getBoolean("time",false)+",status:"+settings.getBoolean("status",false)+",recent:"+settings.getBoolean("recent",false)+"})",null);
    }
    static WebResourceResponse packagedCode(String mime,InputStream data){
        // Keep artwork caches and the player's local storage, not a previous
        // APK's code. The caller has already restricted the allowed asset names.
        return new WebResourceResponse(mime,"UTF-8",200,"OK",
                Collections.singletonMap("Cache-Control","no-store"),data);
    }

    private void verifyPage(){
        int ticket=++pageTicket;
        web.evaluateJavascript(BOOT_CHECK,result->{
            if(ticket!=pageTicket||home.host.isFinishing()||home.host.isDestroyed())return;
            ++pageTicket; // ignore duplicate/stale completions
            if(!"true".equals(result)){
                ready=false;
                if(!triedReload){
                    triedReload=true;
                    web.reload();
                }else if(recovery==null||!recovery.isShowing()){
                    // Never depend on the failed web page for these actions.
                    recovery=ConsoleDock.panel(home.host,"Spielemenü konnte nicht geladen werden",null,
                            new String[]{"Erneut versuchen","Systemupdate","Zur PC-Auswahl"},index->{
                        if(index==0){recovery.dismiss();web.reload();}
                        else if(index==1)ConsoleStudio.open(home.host,"updates",
                                home.host.getIntent().getStringExtra(AppView.UUID_EXTRA),null);
                        else home.host.finish();
                    },2);
                    recovery.setOnCancelListener(d->home.host.finish());
                }
                return;
            }
            if(recovery!=null){recovery.dismiss();recovery=null;}
            ready=true;triedReload=false;barState="";last="";
            updateBar();applyTheme();
            web.evaluateJavascript("restoreArtwork("+JSONObject.quote(home.host.getIntent().getStringExtra(AppView.UUID_EXTRA))+")",null);
            update();
        });
    }

    void dispose(){
        ++pageTicket;
        ready=false;
        if(recovery!=null){recovery.dismiss();recovery=null;}
    }

    Catalog(ConsoleHome owner){
        home=owner;web=new WebView(home.host);
        web.getSettings().setJavaScriptEnabled(true);web.getSettings().setMediaPlaybackRequiresUserGesture(false);web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
        web.setBackgroundColor(0xff10141e);
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                Uri uri=request.getUrl();
                String cdn=uri.getHost(),mediaPath=uri.getPath();
                if ("https".equals(uri.getScheme()) && (uri.getPort()==-1 || uri.getPort()==443) && mediaPath!=null) {
                    if ("www.rockstargames.com".equals(cdn) &&
                        mediaPath.matches("/VI/_next/static/media/[A-Za-z0-9._~-]+\\.(jpg|jpeg|png|webp)")) return null;
                    if ("media-rockstargames-com.akamaized.net".equals(cdn) &&
                        "/VI/downloads/videos/GTAVI_Launch_Trailer/GTAVI_Launch_Trailer.mp4".equals(mediaPath)) return null;
                }
                if("https".equals(uri.getScheme()) && cdn!=null &&
                   cdn.endsWith(".steamstatic.com") && mediaPath!=null && mediaPath.matches("/(?:store_item_assets/steam/apps|steam/apps)/.+\\.(?i:jpg|jpeg|png|webp)")){
                    try{return RemoteMedia.fetch(home.host,uri.toString(),false);}
                    catch(IOException e){return new WebResourceResponse("text/plain","UTF-8",404,"Unavailable",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));}
                }
                if("https".equals(uri.getScheme()) && cdn!=null && cdn.endsWith(".steamstatic.com") && mediaPath!=null &&
                    (mediaPath.startsWith("/store_trailers/")||mediaPath.startsWith("/store_item_assets/steam/apps/")||mediaPath.startsWith("/steam/apps/")))return null;
                if("https".equals(uri.getScheme()) && "shared.fastly.steamstatic.com".equals(uri.getHost()) && uri.getPath()!=null && uri.getPath().matches("/store_item_assets/steam/apps/[0-9]+/(library_hero|library_600x900|logo)\\.(jpg|png)"))return null;
                if("https".equals(uri.getScheme()) && "aster.invalid".equals(uri.getHost())){
                    String path=uri.getPath();
                    String uuid=home.host.getIntent().getStringExtra(AppView.UUID_EXTRA);
                    try{
                        if(path!=null && path.matches("/artwork/[0-9]{1,10}/(cover|hero|atlas)/[0-9]{1,14}")&&uuid!=null){
                            return RemoteMedia.hostArt(home.host,uuid,path);
                        }
                        if(path!=null && path.matches("/metadata/[0-9]{1,10}")){
                            java.net.URL url=new java.net.URL("https://store.steampowered.com/api/appdetails?cc=de&l=german&appids="+uri.getLastPathSegment());
                            return RemoteMedia.fetch(home.host,url.toString(),true);
                        }
                        if(path!=null && path.startsWith("/art/")){
                            String id=uri.getLastPathSegment();
                            AppView.AppObject game=entries.get(id);
                            if(game!=null && uuid!=null && uuid.matches("[a-zA-Z0-9-]+")){
                                File file=new File(new File(new File(home.host.getCacheDir(),"boxart"),uuid),id+".png");
                                if(file.isFile())return new WebResourceResponse("image/png",null,new FileInputStream(file));
                                com.limelight.grid.AppGridAdapter library=home.library;
                                InputStream stream=library==null?null:library.openCatalogCover(game);
                                if(stream!=null)return new WebResourceResponse("image/png",null,stream);
                            }
                        }
                        if("/enhanced.jpg".equals(path))return new WebResourceResponse("image/jpeg",null,home.host.getAssets().open("catalog/enhanced.jpg"));
                        if("/atelier.png".equals(path))return new WebResourceResponse("image/png",null,home.host.getAssets().open("catalog/atelier.png"));
                        if("/seal.svg".equals(path))return new WebResourceResponse("image/svg+xml","UTF-8",home.host.getAssets().open("catalog/seal.svg"));
                        if((BuildConfig.REMOTE_BUILD && "/remote-media.js".equals(path))||"/saver.js".equals(path)||"/hls-light.js".equals(path)||"/store-media.js".equals(path)||"/index.html".equals(path)||"/catalog.css".equals(path)||"/tv-keyboard.js".equals(path)||"/catalog.js".equals(path)||"/motion.js".equals(path)||"/manage.js".equals(path)){
                            return packagedCode(path.endsWith("js")?"application/javascript":path.endsWith("css")?"text/css":"text/html",
                                home.host.getAssets().open("catalog"+path));
                        }
                    }catch(IOException ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",404,"Missing",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){
                if((ORIGIN+"index.html").equals(url)){++pageTicket;ready=false;}
            }
            @Override public void onPageFinished(WebView view,String url){
                if((ORIGIN+"index.html").equals(url)&&!ready)verifyPage();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url){
                Uri u=Uri.parse(url);
                if(!"aster".equals(u.getScheme()))return true;
                AppView.AppObject g=entries.get(u.getLastPathSegment());
                String action=u.getHost();
                if("rockstartrailer".equals(action)){
                    try{home.host.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse("https://www.rockstargames.com/videos/76orsa95?resolution=1080p")));}
                    catch(android.content.ActivityNotFoundException e){Toast.makeText(home.host,"Kein Browser für den Trailer verfügbar.",Toast.LENGTH_LONG).show();}
                }
                else if(("filmaudio".equals(action)||"menuaudio".equals(action))&&home.host instanceof AppView)((AppView)home.host).setFilmAudio("filmaudio".equals(action));
                else if("saver".equals(action) && home.host instanceof AppView)((AppView)home.host).playSaver();
                else if("close".equals(action))home.host.finish();
                else if("studio".equals(action))ConsoleStudio.open(home.host,u.getLastPathSegment(),home.host.getIntent().getStringExtra(AppView.UUID_EXTRA),home.host.getSharedPreferences("studio",0).getString("lastHost",null));
                else if("settings".equals(action))ConsoleStudio.open(home.host,"video",home.host.getIntent().getStringExtra(AppView.UUID_EXTRA),home.host.getSharedPreferences("studio",0).getString("lastHost",null));
                else if("wifi".equals(action))ControllerPairing.wifi(home.host);
                else if("bluetooth".equals(action))ControllerPairing.show(home.host);
                else if("profile".equals(action))home.chooseProfile();
                else if("power".equals(action))home.power();
                else if("quit".equals(action))home.actions.quit();
                else if("setup".equals(action))ConsoleBoot.setup(home.host);
                else if("wake".equals(action))((AppView)home.host).wakeHost();
                else if(Arrays.asList("pair","status","transfers","measure","pause","resume").contains(action))home.link.run(action,"","");
                else if(Arrays.asList("confirm","cancel","dismiss","retry","downloadfirst","downloadcancel","downloadpause").contains(action))home.link.run(action,u.getLastPathSegment(),"");
                else if(g!=null && "trophies".equals(action))home.link.run("trophies",steamId(g.toString()),"");
                else if("savepath".equals(action))home.link.createSavePath(u.getLastPathSegment());
                else if(g!=null && "play".equals(action)){home.link.play(g);}
                else if(g!=null && ("install".equals(action)||"remove".equals(action))){
                    String id=steamId(g.toString());if(!id.isEmpty()){
                        if("remove".equals(action))new android.app.AlertDialog.Builder(home.host).setTitle(home.displayName(g)).setMessage("Spiel auf dem PC deinstallieren?")
                            .setNegativeButton("Abbrechen",null).setPositiveButton("Deinstallieren",(d,w)->home.link.run(action,id,home.displayName(g))).show();
                        else home.link.run(action,id,home.displayName(g),u.getQueryParameter("drive"));
                    }
                }
                else if(g!=null && ("pin".equals(action)||"unpin".equals(action))){
                    home.setPinned(g,"pin".equals(action));
                }
                return true;
            }
        });
        StickNavigation.attach(web);
        web.setFocusableInTouchMode(true);
        web.setOnKeyListener((v,key,event)->handleShortcut(event));
        web.requestFocus();web.loadUrl(ORIGIN+"index.html");
    }

    // Resolve focus and act on that exact element in one renderer task. A second
    // evaluateJavascript after an asynchronous callback could click a new selection.
    static void activateFocused(android.app.Activity activity, WebView view) {
        String command="(function(el){if(!el || el.disabled)return false;"+
                "if(el.tagName!=='INPUT'){el.click();return false;}"+
                "if("+ConsoleDock.isTV(activity)+" && typeof openTvKeyboard==='function'){"+
                "openTvKeyboard(el);return false;}return true;})(document.activeElement)";
        view.evaluateJavascript(command,showKeyboard->{
            if(!"true".equals(showKeyboard)||!view.hasFocus()||activity.isFinishing()||activity.isDestroyed())return;
            android.view.inputmethod.InputMethodManager ime=(android.view.inputmethod.InputMethodManager)
                    activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if(ime!=null)ime.showSoftInput(view,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    boolean handleShortcut(KeyEvent event){
        if(!ready || (event.getAction()!=KeyEvent.ACTION_DOWN && event.getAction()!=KeyEvent.ACTION_UP))return false;
        int key=event.getKeyCode();
        boolean activate=event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled();
        if(key==KeyEvent.KEYCODE_BUTTON_A || key==KeyEvent.KEYCODE_DPAD_CENTER){
            if(activate)activateFocused(home.host,web);
            return true;
        }
        if(key==KeyEvent.KEYCODE_BUTTON_L1||key==KeyEvent.KEYCODE_BUTTON_R1||key==KeyEvent.KEYCODE_BUTTON_L2||key==KeyEvent.KEYCODE_BUTTON_R2){
            if(activate){
                String route=key==KeyEvent.KEYCODE_BUTTON_L1?"home":key==KeyEvent.KEYCODE_BUTTON_R1?"store":key==KeyEvent.KEYCODE_BUTTON_R2?"next":"previous";
                web.evaluateJavascript("shoulder('"+route+"')",null);
            }return true;
        }
        if(key==KeyEvent.KEYCODE_BUTTON_X || key==KeyEvent.KEYCODE_BUTTON_Y){
            if(activate)web.evaluateJavascript(key==KeyEvent.KEYCODE_BUTTON_Y?"storeSearch()":"gameOptionsForFocus()",null);
            return true;
        }
        if(key==KeyEvent.KEYCODE_MENU || key==KeyEvent.KEYCODE_BUTTON_START || key==KeyEvent.KEYCODE_BUTTON_MODE){
            if(activate)web.evaluateJavascript("controls()",null);return true;
        }
        if(key!=KeyEvent.KEYCODE_BACK && key!=KeyEvent.KEYCODE_BUTTON_B)return false;
        if(activate)web.evaluateJavascript("back()",null);
        return true;
    }
}
