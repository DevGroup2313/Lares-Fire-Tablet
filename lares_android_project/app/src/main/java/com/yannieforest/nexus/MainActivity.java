/*
   LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
   NO LICENCE IS GRANTED. No copying, adaptation, redistribution, reverse
   engineering or commercial use without the author's written permission.
   See LICENCE.txt.
*/
package com.yannieforest.nexus;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;
import org.json.JSONException;
import org.json.JSONObject;

/* Lares for Fire tablets and Android: one web view holding the page the app carries (assets/lares.html), served from
   the app itself at a fixed secure address (https://appassets.androidplatform.net), so the page keeps its settings on
   the device as it would on a web address. Nothing is fetched from the network. A link to another site opens in the
   device's browser. The page is given three things only: the press felt under a finger (NexusNative.touch), the colour
   of the bars round it, which follow its day or night (NexusNative.look), and (from 0.15) the device's own protected
   store, to seal a few bytes and to open them again on this device alone (NexusNative.vault, and Vault.java). */
public class MainActivity extends Activity {
    private static final String HOME = "appassets.androidplatform.net";
    private static final String PAGE = "https://" + HOME + "/assets/lares.html";
    private static final String TAG = "NexusPage";
    private WebView web;
    private Vault vault;
    private boolean selfTest;

    /* the page says its theme and its colour whenever they change; given to the page once it has loaded */
    private static final String LOOK_JS =
            "(function(){if(window.__nxLook)return;window.__nxLook=1;"
            + "function say(){try{var d=document.documentElement,b=document.body||d;"
            + "NexusNative.look(d.getAttribute('data-mode')==='night',getComputedStyle(b).backgroundColor);}catch(e){}}"
            + "function later(){say();setTimeout(say,700);}later();"
            + "try{new MutationObserver(later).observe(document.documentElement,{attributes:true,attributeFilter:['data-mode','data-pal']});}catch(e){}"
            + "})();";

    /* the cloud build starts the app with nexus_selftest: the page reports what it holds */
    private static final String SELFTEST_JS =
            "(function(){return {title:document.title,sound:typeof window.NXSound!=='undefined',"
            + "drawing:typeof window.NX3!=='undefined',app:(typeof window.NexusNative!=='undefined')?'android':'',"
            + "chars:document.documentElement.outerHTML.length,crypto:window.__nxProbe||null};})()";

    /* what the sign-in needs from the web view (from 0.8): a secure context, the browser's own cryptography (PBKDF2,
       AES-GCM, ECDSA P-256 with its keys exported and taken back) and the page's storage; from 0.12 ECDH and HKDF,
       Argon2id against a known answer, the page's own rules (a script put in does not run, nothing is asked of any
       address), and a household made through the door itself, with (from 0.13) a recovery sheet of its own, tried
       together with its ten words, and (from 0.15) the device's own store at work, then cleared away. Run once, in test mode only, and
       never where someone has already made Lares theirs. The same check as the iPhone app's. */
    private static final String PROBE_JS =
            "(function(){if(window.__nxProbe)return;var o={done:false};window.__nxProbe=o;var c=window.crypto,s=c&&c.subtle;"
            + "o.href=String(location.href).slice(0,40);o.secure=!!window.isSecureContext;o.subtle=!!s;try{localStorage.setItem('nexus-selftest','1');"
            + "o.storage=localStorage.getItem('nexus-selftest')==='1';localStorage.removeItem('nexus-selftest');}catch(e){o.storage=false;}if(!s){o.done=true;"
            + "return;}var te=new TextEncoder(),ad=te.encode('nexus-selftest'),iv=c.getRandomValues(new Uint8Array(12)),t0=Date.now();function later(ms){"
            + "return new Promise(function(r){setTimeout(r,ms);});}function until(f,n){return new Promise(function(yes,no){(function go(){var v;try{v=f();"
            + "}catch(e){v=null;}if(v){yes(v);return;}if(n--<1){no(new Error('waited in vain: '+String(f).slice(0,60)));return;}setTimeout(go,150);})();});"
            + "}function rules(){window.__nxRan=0;var e=document.createElement('script');e.textContent='window.__nxRan=1';document.body.appendChild(e);"
            + "e.remove();o.noscript=window.__nxRan===0;return fetch(location.href).then(function(){o.nofetch=false;},function(){o.nofetch=true;});"
            + "}function worker(){return new Promise(function(r){try{var w=new Worker(URL.createObjectURL(new Blob(['postMessage(1)'],{"
            + "type:'text/javascript'})));w.onmessage=function(){o.worker=true;r();};w.onerror=function(){o.worker=false;r();};setTimeout(r,3000);}catch(e){"
            + "o.worker=false;r();}});}function q(x){return document.querySelector(x);}function put(n,v){q('#sgCard [name='+n+']').value=v;}function next(){"
            + "q('#sgCard button[type=submit]').click();}function walk(){var had={},i,t2=Date.now(),pw='quiet-lantern-brook-41',words=[];for(i=0;"
            + "i<localStorage.length;i++)had[localStorage.key(i)]=1;if(had['nexus-signin-people']||had['nexus-signin-mark']||had['nexus-signin-lock@owner']){"
            + "o.walk='a household is here';return;}function clean(){try{window.__nx.room('home');}catch(e){}for(var j=localStorage.length-1;j>=0;j--){"
            + "var k=localStorage.key(j);if(!had[k])localStorage.removeItem(k);}}function sheet(){var t3=Date.now(),rows,kept;function open(s){"
            + "q('#sgKey').click();return until(function(){return q('#sgMenu [data-sgm=sheet]');},20).then(function(e){e.click();return until(function(){"
            + "return q(s);},40);});}return open('#sgCard [name=p]').then(function(){put('p',pw);next();return until(function(){"
            + "return document.querySelectorAll('#sgCard .sg-code li').length===4;},300);}).then(function(){"
            + "rows=Array.from(document.querySelectorAll('#sgCard .sg-code li')).map(function(l){return l.textContent.replace(/[^0-9A-Z]/g,'');});next();"
            + "return until(function(){return q('#sgCard [name=rw]');},40);}).then(function(){put('rw',"
            + "rows[parseInt(q('#sgCard .sg-f>span').textContent.replace(/[^0-9]/g,''),10)-1]);next();return until(function(){"
            + "return document.getElementById('introDoor').hidden&&window.__sg.state().sheet;},400);}).then(function(){return window.__sg.room.get('storage');"
            + "}).then(function(v){kept=v.a==='kept';return open('#sgCard [data-sg=sheetcode]');}).then(function(){next();return until(function(){"
            + "return q('#sgCard [name=sk]');},40);}).then(function(){put('ph',words.join(' '));put('sk',rows.join(' '));next();return until(function(){"
            + "return /Both papers are right/.test((q('#sgCard .sg-msg')||{}).textContent||'');},300);}).then(function(){o.sheet=kept;o.sheetms=Date.now()-t3;});"
            + "}function store(){var t4=Date.now(),g=window.__sg.state().store,had2=Object.keys(localStorage);o.store=g;if(!g.on)return;"
            + "window.__nx.room('people');return until(function(){return q('#room .rhead [data-a=sgAdd]');},40).then(function(e){e.click();"
            + "return until(function(){return q('#sgCard [name=name]');},40);}).then(function(){put('name','Cleo');"
            + "q('#sgCard [data-sg=lvl][data-v=little]').click();q('#sgCard [data-sg=pw][data-v=none]').click();next();return until(function(){"
            + "return /is on the door now/.test(q('#sgCard').textContent);},200);}).then(function(){next();return until(function(){"
            + "return document.getElementById('introDoor').hidden;},100);}).then(function(){var k=Object.keys(localStorage).filter(function(x){"
            + "return had2.indexOf(x)<0&&/^nexus-signin-lock@/.test(x);})[0],r=JSON.parse(localStorage.getItem(k));"
            + "o.quiet=!!r.dev.b&&!r.dev.iv&&!localStorage.getItem('nexus-signin-device');o.storems=Date.now()-t4;if(['face','touch','finger',"
            + "'code'].indexOf(g.by)<0)return;q('#sgKey').click();return until(function(){return q('#sgMenu [data-sgm=here]');},20).then(function(e){e.click();"
            + "return until(function(){return q('#sgCard .sg-note');},40);}).then(function(){next();return until(function(){return q('#sgCard [name=p]');},40);"
            + "}).then(function(){put('p',pw);next();return until(function(){var m=(q('#sgCard .sg-msg')||{}).textContent||'';if(m)o.heresaid=m;"
            + "return document.getElementById('introDoor').hidden&&window.__sg.state().here;},400);}).then(function(){"
            + "var h=JSON.parse(localStorage.getItem('nexus-signin-lock@owner')).dek.hw;o.here=h.length===1&&!!h[0].b;});});}return until(function(){"
            + "return window.__sg&&window.__sg.ready&&q('#ndStars .star');},80).then(function(e){e.click();return until(function(){return q('#sgCard [name=p1]');"
            + "},40);}).then(function(){put('name','Test');put('p1',pw);put('p2',pw);next();return until(function(){"
            + "return document.querySelectorAll('#sgCard .sg-words li').length===10;},200);}).then(function(){"
            + "words=Array.from(document.querySelectorAll('#sgCard .sg-words li')).map(function(l){return l.textContent.trim();});next();return until(function(){"
            + "return q('#sgCard [name=w1]');},40);}).then(function(){"
            + "var a=Array.from(document.querySelectorAll('#sgCard .sg-f>span:first-child')).map(function(e){return parseInt(e.textContent.replace(/[^0-9]/g,''),"
            + "10);});put('w1',words[a[0]-1]);put('w2',words[a[1]-1]);next();return until(function(){return document.getElementById('introDoor').hidden;},200);"
            + "}).then(function(){var g=window.__sg.state();o.kdf=g.kdf.name+' '+(g.kdf.m?Math.round(g.kdf.m/1024)+' MB x '+g.kdf.t:g.kdf.iter);"
            + "o.held=g.held.join();return window.__sg.room.put('storage',{a:'kept'});}).then(function(){return window.__sg.room.get('storage');"
            + "}).then(function(v){o.walk=v.a==='kept'&&o.held==='little,some,all';o.walkms=Date.now()-t2;return sheet();}).then(store).then(clean,function(e){"
            + "clean();throw e;});}function seal(k){return s.encrypt({name:'AES-GCM',iv:iv,additionalData:ad},k,te.encode('sealed')).then(function(x){"
            + "return s.decrypt({name:'AES-GCM',iv:iv,additionalData:ad},k,x);}).then(function(p){return new TextDecoder().decode(p)==='sealed';});"
            + "}s.importKey('raw',te.encode('selftest passkey'),'PBKDF2',false,['deriveKey']).then(function(b){return s.deriveKey({name:'PBKDF2',hash:'SHA-256',"
            + "salt:c.getRandomValues(new Uint8Array(16)),iterations:100000},b,{name:'AES-GCM',length:256},false,['encrypt','decrypt']);}).then(function(k){"
            + "o.ms=Date.now()-t0;return seal(k);}).then(function(v){o.aes=v;return s.importKey('raw',c.getRandomValues(new Uint8Array(32)),{name:'AES-GCM'},"
            + "false,['encrypt','decrypt']).then(seal);}).then(function(v){o.raw=v;return s.generateKey({name:'ECDSA',namedCurve:'P-256'},true,['sign',"
            + "'verify']);}).then(function(kp){var m=te.encode('household');return s.sign({name:'ECDSA',hash:'SHA-256'},kp.privateKey,m).then(function(g){"
            + "return s.verify({name:'ECDSA',hash:'SHA-256'},kp.publicKey,g,m);}).then(function(v){o.ecdsa=v;return s.exportKey('pkcs8',kp.privateKey);"
            + "}).then(function(p8){o.pkcs8=p8.byteLength>0;return s.importKey('pkcs8',p8,{name:'ECDSA',namedCurve:'P-256'},false,['sign']);}).then(function(){"
            + "o.reimport=true;return s.exportKey('spki',kp.publicKey);}).then(function(sp){return s.importKey('spki',sp,{name:'ECDSA',namedCurve:'P-256'},false,"
            + "['verify']);}).then(function(){o.spki=true;});}).then(function(){return Promise.all([1,2].map(function(){return s.generateKey({name:'ECDH',"
            + "namedCurve:'P-256'},true,['deriveBits']);}));}).then(function(k){return Promise.all([s.deriveBits({name:'ECDH',public:k[1].publicKey},"
            + "k[0].privateKey,256),s.deriveBits({name:'ECDH',public:k[0].publicKey},k[1].privateKey,256),s.exportKey('pkcs8',k[0].privateKey),"
            + "s.exportKey('spki',k[0].publicKey)]);}).then(function(b){var x=new Uint8Array(b[0]),y=new Uint8Array(b[1]);"
            + "o.ecdh=x.length===32&&x.every(function(v,i){return v===y[i];})&&b[2].byteLength>0&&b[3].byteLength>0;return s.importKey('raw',b[0],'HKDF',false,"
            + "['deriveKey']);}).then(function(k){return s.deriveKey({name:'HKDF',hash:'SHA-256',salt:new Uint8Array(32),info:te.encode('selftest')},k,{"
            + "name:'AES-GCM',length:256},false,['encrypt','decrypt']).then(seal);}).then(function(v){o.hkdf=v;if(typeof LaresArgon2!=='function')return;"
            + "var t1=Date.now(),salt=new Uint8Array(16).fill(7),h=LaresArgon2()(te.encode('correct horse'),salt,2,19456,1,32);o.argonms=Date.now()-t1;"
            + "o.argon=Array.from(h).map(function(x){return ('0'+x.toString(16)).slice(-2);"
            + "}).join('')==='7132e6a6028b7abb94eb36beb767146777cd7c75426211a827c8a7a5c50d7307';return rules().then(worker).then(walk);}).catch(function(e){"
            + "o.error=String(e&&e.name||e)+': '+String(e&&e.message||'').slice(0,80);}).then(function(){o.done=true;});})();";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent start = getIntent();
        selfTest = start != null && start.getBooleanExtra("nexus_selftest", false);

        // 0.12: no inspecting the page from a computer (Android's default for an app such as this one, said here so that it stays)
        WebView.setWebContentsDebuggingEnabled(false);
        vault = new Vault(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setBackgroundColor(Color.parseColor("#EEF2FB"));
        // the owner's rule for every app in the family: no scroll bar is ever drawn; everything still scrolls
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.addJavascriptInterface(new Native(), "NexusNative");

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Log.w(TAG, "page: " + m.message() + " (line " + m.lineNumber() + ")");
                }
                return true;
            }
        });

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web.setWebViewClient(new WebViewClientCompat() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (u != null && HOME.equals(u.getHost())) return false;
                openOutside(u);
                return true;
            }

            @Override
            public void onPageFinished(final WebView view, String url) {
                view.evaluateJavascript(LOOK_JS, null);
                if (selfTest) {
                    view.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            view.evaluateJavascript(PROBE_JS, null);
                        }
                    }, 3000);
                    view.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            report(view, 90);
                        }
                    }, 9000);
                }
            }
        });

        setContentView(web);
        if (start != null && start.getBooleanExtra("nexus_vaulttest", false)) {
            // once the app stands on the screen, for the device's own question needs it there
            web.postDelayed(() -> vault.selfTest(said -> Log.i(TAG, "LARES_SELFTEST VAULT " + said)), 2500);
            return;
        }
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(PAGE);
    }

    /* test mode only: say what the page answered, once its check is done (or after a minute more, as it stands) */
    private static void report(final WebView view, final int turns) {
        view.evaluateJavascript(SELFTEST_JS, value -> {
            if (turns > 0 && (value == null || !value.contains("\"done\":true"))) {
                view.postDelayed(() -> report(view, turns - 1), 1500);
            } else {
                Log.i(TAG, "LARES_SELFTEST PAGE " + value);
            }
        });
    }

    private void openOutside(Uri u) {
        if (u == null) return;
        String sc = u.getScheme();
        if (sc == null || !(sc.equals("https") || sc.equals("http") || sc.equals("mailto"))) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception ignored) {
        }
    }

    /* "rgb(21, 16, 29)" or "rgba(...)" to a colour; 0 for anything else, a transparent colour included */
    private static int cssColour(String css) {
        if (css == null || !css.startsWith("rgb")) return 0;
        String[] p = css.replaceAll("[^0-9.,]", "").split(",");
        if (p.length < 3) return 0;
        try {
            if (p.length >= 4 && Double.parseDouble(p[3]) <= 0.5) return 0;
            return Color.rgb((int) Math.round(Double.parseDouble(p[0])), (int) Math.round(Double.parseDouble(p[1])),
                    (int) Math.round(Double.parseDouble(p[2])));
        } catch (Exception e) {
            return 0;
        }
    }

    private void applyLook(boolean dark, String bg) {
        int c = cssColour(bg);
        if (c == 0) c = dark ? Color.parseColor("#0B101E") : Color.parseColor("#EEF2FB");
        Window w = getWindow();
        w.setStatusBarColor(c);
        w.setNavigationBarColor(c);
        w.getDecorView().setBackgroundColor(c);
        View decor = w.getDecorView();
        int f = decor.getSystemUiVisibility();
        if (dark) f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) {
            if (dark) f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        decor.setSystemUiVisibility(f);
    }

    /* an answer for the page, if it is still Lares' own page that asked */
    private void tell(int n, JSONObject answer) {
        if (web != null && ours()) web.evaluateJavascript("window.__sg&&window.__sg.keyBack(" + n + "," + answer + ")", null);
    }

    private boolean ours() {
        String u = web.getUrl();
        return u != null && u.split("[?#]", 2)[0].equals(PAGE);
    }

    @Override
    protected void onActivityResult(int asked, int result, Intent data) {
        super.onActivityResult(asked, result, data);
        if (asked == Vault.ASKED && vault != null) vault.answered(result == RESULT_OK ? "" : "cancel");
    }

    /* what the page may ask of the app */
    final class Native {
        /* the device's own protected store: what is asked comes as JSON ({op, arg, n}), the answer goes to SG.keyBack */
        @JavascriptInterface
        public void vault(final String asked) {
            if (asked == null || asked.length() > 40000) return;
            runOnUiThread(() -> {
                if (web == null || !ours()) return;
                try {
                    JSONObject o = new JSONObject(asked), arg = o.optJSONObject("arg");
                    final int n = o.getInt("n");
                    vault.ask(o.getString("op"), arg == null ? new JSONObject() : arg, answer -> tell(n, answer));
                } catch (JSONException ignored) {
                }
            });
        }

        /* a key pressed under a finger: the device's own firm press (her words, 4 December 2026: "the buttons feel
           empty with no heavy press"); a device with no motor, as most Fire tablets are, feels nothing */
        @JavascriptInterface
        public void touch() {
            final WebView w = web;
            if (w == null) return;
            w.post(new Runnable() {
                @Override
                public void run() {
                    w.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                }
            });
        }

        @JavascriptInterface
        public void look(final boolean dark, final String bg) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    applyLook(dark, bg);
                }
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
