package app.cairn.browser.service

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import app.cairn.browser.data.CairnSearch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Cairn browser ⇄ Cairn Chat bridge. Cairn Chat (same signing key only) asks the browser to search the web with Cairn
 * Search or to browse a site live in a background WebView: open, click, use the site's search, go back. The answer
 * comes back as page text, links and a small screenshot, so the chat's AI sees exactly what this phone's browser sees.
 * Kairo (same signing key) uses the same bridge: it browses live, fills forms ("type"), scrolls, and shows each
 * screenshot in its chat. Kairo asks the user (with fingerprint) before clicking anything that pays.
 */
class WebBridgeProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: return err("not ready")
        val uid = Binder.getCallingUid()
        if (uid != Process.myUid() && ctx.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) throw SecurityException("Only Cairn apps (and Kairo, same signing key) can use the browser bridge")
        val args = runCatching { JSONObject(arg ?: "{}") }.getOrDefault(JSONObject())
        return try {
            val out = runBlocking {
                when (method) {
                    "search" -> withTimeout(13_000) { WebBridge.search(args) }
                    "browse" -> withTimeout(26_000) { WebBridge.browse(ctx.applicationContext, args) }
                    // Which sites have a login session in this browser (cookie presence only; values never leave).
                    "sessions" -> withTimeout(5_000) { WebBridge.sessions(args) }
                    // Log out of one site: drop its cookies and storage (Kairo's "Disconnect" in the session vault).
                    "clear_site" -> withTimeout(5_000) { WebBridge.clearSite(args) }
                    else -> throw IllegalArgumentException("Unknown request")
                }
            }
            Bundle().apply { putString("json", out.toString()) }
        } catch (e: Exception) { err(e.message ?: "failed") }
    }

    private fun err(m: String) = Bundle().apply { putString("error", m.take(200)) }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

object WebBridge {
    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).followRedirects(true).build()
    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    // ---------------------------------------------------------------- search
    suspend fun search(args: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val q = args.optString("query").trim().take(300)
        require(q.isNotBlank()) { "empty query" }
        val rs = CairnSearch.results(q).take(6)
        val read = args.optInt("read", 0).coerceIn(0, 3)
        // Read the top pages in parallel (short budget) so answers rest on the articles, not only snippets.
        val texts = withTimeoutOrNull(6_000) { rs.take(read).map { r -> async { runCatching { pageText(r.url) }.getOrNull() } }.awaitAll() }.orEmpty()
        JSONObject().put("results", JSONArray().apply {
            rs.forEachIndexed { i, r -> put(JSONObject().put("title", r.title).put("url", r.url).put("snippet", r.snippet).apply { texts.getOrNull(i)?.let { put("text", it) } }) }
        })
    }

    private fun pageText(url: String): String? {
        if (!publicUrl(url)) return null
        val html = http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful || r.body?.contentType()?.subtype?.contains("html") != true) return null
            r.body?.source()?.let { src -> src.request(1_500_000); src.buffer.clone().readUtf8() }
        } ?: return null
        val body = html.replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header|aside)\\b.*?</\\1>"), " ")
        return android.text.Html.fromHtml(body, 0).toString().replace(Regex("[\\t ]+"), " ").replace(Regex("\\n\\s*\\n+"), "\n").trim().take(2800).takeIf { it.length > 200 }
    }

    // ---------------------------------------------------------------- live browsing
    private class Session(val web: WebView) { var used = System.currentTimeMillis(); var loaded = CompletableDeferred<Unit>(); val quiet = Quiet() }

    /**
     * Event-based "page has settled" signal: a MutationObserver in the page reports each burst of DOM changes; the
     * bridge waits until none arrive for a short idle window (or a cap). Replaces fixed waits after load, click, type
     * and scroll. Mutation callbacks are microtasks, so this also works in this off-screen WebView where timers and
     * animation frames can be throttled.
     */
    private class Quiet {
        @Volatile var token: String = ""
        val events = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        @JavascriptInterface fun mutated(t: String) { if (t == token) events.trySend(Unit) }
    }    private val sessions = HashMap<String, Session>()
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    private fun newSession(ctx: Context): Session {
        val w = WebView(ctx)
        val s = Session(w)
        w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; userAgentString = UA; loadsImagesAutomatically = true; mediaPlaybackRequiresUserGesture = true }
        // Only completes a wait the bridge itself started (random token per wait); a page calling it can't do anything else.
        w.addJavascriptInterface(s.quiet, "__cairnQuiet")
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) { if (url != "about:blank") s.loaded.complete(Unit) }
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean = !publicUrl(req.url.toString())
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest) =
                if (!req.isForMainFrame && app.cairn.browser.browser.Shield.isBlocked(req.url.host)) app.cairn.browser.browser.Shield.blocked(req.url) else null
        }
        // Laid out like a phone screen so pages render their mobile layout and the screenshot looks right.
        val dm = ctx.resources.displayMetrics
        val wpx = dm.widthPixels.coerceIn(720, 1440); val hpx = (wpx * 1.8f).toInt()
        w.measure(android.view.View.MeasureSpec.makeMeasureSpec(wpx, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(hpx, android.view.View.MeasureSpec.EXACTLY))
        w.layout(0, 0, wpx, hpx)
        return s
    }

    private fun scheduleCleanup() {
        main.postDelayed({
            val now = System.currentTimeMillis()
            sessions.entries.removeAll { (_, s) -> (now - s.used > 150_000).also { if (it) runCatching { s.web.stopLoading(); s.web.destroy() } } }
            if (sessions.isNotEmpty()) scheduleCleanup()
        }, 60_000)
    }

    suspend fun browse(ctx: Context, args: JSONObject): JSONObject {
        val key = args.optString("session").ifBlank { "default" }.take(80)
        val action = args.optString("action", "open")
        val s = withContext(Dispatchers.Main) {
            sessions[key] ?: newSession(ctx).also { if (sessions.size >= 3) sessions.keys.firstOrNull()?.let { k -> sessions.remove(k)?.web?.destroy() }; sessions[key] = it; scheduleCleanup() }
        }
        s.used = System.currentTimeMillis()
        when (action) {
            "open" -> { val u = args.optString("url"); require(publicUrl(u)) { "Only public websites" }; go(s) { s.web.loadUrl(u) } }
            "click" -> {
                val r = js(s.web, "(function(t){t=t.toLowerCase().replace(/\\s+/g,' ').trim();const n=x=>(x||'').toLowerCase().replace(/\\s+/g,' ').trim();" +
                    "const els=[...document.querySelectorAll('a,button,[role=button],[role=link],[role=tab],[role=menuitem],input[type=submit],summary')];" +
                    "let best=null,bs=0;for(const e of els){const x=n(e.innerText||e.value||e.getAttribute('aria-label')||e.title);if(!x)continue;const sc=x===t?4:x.startsWith(t)?3:x.includes(t)?2:0;if(sc>bs){bs=sc;best=e;if(sc===4)break;}}" +
                    "if(!best)return 'none';if(best.tagName==='A'&&/^https?:/.test(best.href||''))return 'href:'+best.href;best.scrollIntoView({block:'center'});best.click();return 'clicked';})(" + JSONObject.quote(args.optString("target")) + ")")
                when {
                    r == null || r == "none" -> throw IllegalStateException("No link or button like “${args.optString("target")}” on this page")
                    r.startsWith("href:") -> { val u = r.removePrefix("href:"); require(publicUrl(u)) { "Only public websites" }; go(s) { s.web.loadUrl(u) } }
                    else -> go(s) {}
                }
            }
            "search" -> {
                val r = js(s.web, "(function(q){const i=document.querySelector('input[type=search],input[name=q],input[name=query],input[name=search],input[name=k],input[name=s],[role=searchbox],input[type=text]');if(!i)return 'none';" +
                    "i.focus();const d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');if(d&&d.set)d.set.call(i,q);else i.value=q;i.dispatchEvent(new Event('input',{bubbles:true}));i.dispatchEvent(new Event('change',{bubbles:true}));" +
                    "const f=i.form;if(f){if(f.requestSubmit)f.requestSubmit();else f.submit();}else{const o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true};i.dispatchEvent(new KeyboardEvent('keydown',o));i.dispatchEvent(new KeyboardEvent('keypress',o));i.dispatchEvent(new KeyboardEvent('keyup',o));}return 'ok';})(" + JSONObject.quote(args.optString("query")) + ")")
                if (r != "ok") throw IllegalStateException("This page has no search box")
                go(s) {}
            }
            "back" -> go(s) { if (s.web.canGoBack()) s.web.goBack() else throw IllegalStateException("Nothing to go back to") }
            // Fill a form field found by its label, placeholder, name or aria-label; optionally submit (Enter / form submit).
            "type" -> {
                val r = js(s.web, TYPE + "(" + JSONObject.quote(args.optString("field")) + "," + JSONObject.quote(args.optString("text")) + "," + args.optBoolean("submit", false) + ")")
                when (r) {
                    null, "none" -> throw IllegalStateException("No field like “${args.optString("field")}” on this page")
                    "submitted" -> go(s) {}
                    else -> settle(s, idleMs = 250, maxMs = 1500)
                }
            }
            "scroll" -> {
                js(s.web, "(function(d){window.scrollBy({top:(d==='up'?-1:1)*window.innerHeight*0.85,behavior:'instant'});return 'ok';})(" + JSONObject.quote(args.optString("direction", "down")) + ")")
                settle(s, idleMs = 300, maxMs = 2000)
            }
            "read" -> {}
            else -> throw IllegalArgumentException("Unknown browse action")
        }
        val page = js(s.web, READ)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: throw IllegalStateException("The page couldn't be read")
        shot(s.web)?.let { page.put("shot", it) }
        return page
    }

    /**
     * Runs [act] on the main thread, then waits for the page to finish loading (if it navigates) and for the DOM to
     * go quiet. A click that only updates the page in place (single-page apps) never fires onPageFinished, so the load
     * wait is short and the quiet wait does the real work.
     */
    private suspend fun go(s: Session, act: () -> Unit) {
        withContext(Dispatchers.Main) { s.loaded = CompletableDeferred(); act() }
        withTimeoutOrNull(12_000) { s.loaded.await() }
        settle(s)
    }

    /** Waits until the page's DOM has had no mutations for [idleMs] (capped at [maxMs]). Waits on events, no fixed sleep. */
    private suspend fun settle(s: Session, idleMs: Long = 500, maxMs: Long = 4000) {
        val token = java.util.UUID.randomUUID().toString()
        s.quiet.token = token
        s.quiet.events.tryReceive()
        if (js(s.web, QUIET + "(" + JSONObject.quote(token) + ")") != "ok") return
        val end = System.currentTimeMillis() + maxMs
        while (true) {
            val left = end - System.currentTimeMillis(); if (left <= 0) break
            withTimeoutOrNull(minOf(idleMs, left)) { s.quiet.events.receive() } ?: break
        }
        s.quiet.token = ""
        js(s.web, "(function(){if(window.__cairnQ){window.__cairnQ.disconnect();window.__cairnQ=null}return 'ok'})()")
    }

    private fun host(d: String) = d.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")

    suspend fun sessions(args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        val cm = CookieManager.getInstance()
        val list = args.optJSONArray("domains") ?: JSONArray()
        val out = JSONArray()
        for (i in 0 until minOf(list.length(), 40)) {
            val h = host(list.optString(i)); if (h.isBlank()) continue
            val names = (cm.getCookie("https://$h") ?: cm.getCookie("https://www.$h")).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
            out.put(JSONObject().put("domain", h).put("cookies", names.size))
        }
        JSONObject().put("sites", out)
    }

    suspend fun clearSite(args: JSONObject): JSONObject = withContext(Dispatchers.Main) {
        val h = host(args.optString("domain")); require(h.contains('.')) { "Which site?" }
        val cm = CookieManager.getInstance(); var n = 0
        for (origin in listOf("https://$h", "https://www.$h")) {
            val names = cm.getCookie(origin).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }
            for (name in names) for (dom in listOf("", "; domain=$h", "; domain=.$h")) { cm.setCookie(origin, "$name=; Max-Age=0; path=/$dom"); n++ }
            WebStorage.getInstance().deleteOrigin(origin)
        }
        cm.flush()
        sessions.values.forEach { runCatching { if (host(it.web.url.orEmpty()) == h) it.web.loadUrl("about:blank") } }
        JSONObject().put("domain", h).put("cleared", n)
    }

    private suspend fun js(w: WebView, code: String): String? = withContext(Dispatchers.Main) {
        val d = CompletableDeferred<String?>()
        w.evaluateJavascript(code) { r -> d.complete(runCatching { if (r == null || r == "null") null else JSONTokener(r).nextValue() as? String }.getOrNull()) }
        withTimeoutOrNull(5_000) { d.await() }
    }

    /** A small JPEG of the top of the page (base64), or null when the WebView hasn't drawn anything. */
    private suspend fun shot(w: WebView): String? = withContext(Dispatchers.Main) {
        runCatching {
            val bw = w.width; val bh = minOf(w.height, (bw * 1.25f).toInt())
            if (bw <= 0 || bh <= 0) return@runCatching null
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            w.draw(Canvas(bmp))
            // A blank capture (one flat colour) is worse than the server's thumbnail.
            val px = IntArray(64) { i -> bmp.getPixel((i % 8) * bw / 8 + bw / 16, (i / 8) * bh / 8 + bh / 16) }
            if (px.distinct().size < 3) { bmp.recycle(); return@runCatching null }
            val scale = 540f / bw
            val small = Bitmap.createScaledBitmap(bmp, 540, (bh * scale).toInt(), true)
            val out = ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 62, out)
            if (small !== bmp) small.recycle(); bmp.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }

    /** Public http(s) sites only: never the phone's local network. */
    fun publicUrl(u: String): Boolean {
        val uri = runCatching { Uri.parse(u) }.getOrNull() ?: return false
        if (uri.scheme != "http" && uri.scheme != "https") return false
        val h = uri.host?.lowercase()?.trim('[', ']') ?: return false
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".internal") || h == "search.cairn") return false
        if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)) {
            val p = h.split('.').map { it.toInt() }
            if (p[0] == 10 || p[0] == 127 || p[0] == 0 || (p[0] == 169 && p[1] == 254) || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) || (p[0] == 100 && p[1] in 64..127)) return false
        }
        if (h.contains(':') && (h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80") || h == "::1")) return false
        return true
    }

    private const val TYPE = "(function(f,v,sub){const n=x=>(x||'').toLowerCase().replace(/\\s+/g,' ').trim();f=n(f);" +
        "const els=[...document.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]):not([type=checkbox]):not([type=radio]),textarea,select,[contenteditable=true]')].filter(e=>e.offsetParent!==null||e.getClientRects().length);" +
        "const lab=e=>{let t=[e.getAttribute('aria-label'),e.placeholder,e.name,e.id,e.title,e.getAttribute('autocomplete')];if(e.id){const l=document.querySelector('label[for=\"'+CSS.escape(e.id)+'\"]');if(l)t.push(l.innerText);}const p=e.closest('label');if(p)t.push(p.innerText);return n(t.filter(Boolean).join(' | '));};" +
        "let best=null,bs=0;for(const e of els){const x=lab(e);const sc=!f?1:x===f?4:x.split(' | ').some(y=>y===f)?4:x.includes(f)?2:0;if(sc>bs){bs=sc;best=e;if(sc===4)break;}}if(!best)return 'none';" +
        "best.scrollIntoView({block:'center'});best.focus();if(best.isContentEditable){best.textContent=v;}else if(best.tagName==='SELECT'){const o=[...best.options].find(o=>n(o.text).includes(n(v))||o.value===v);if(o)best.value=o.value;}" +
        "else{const proto=best.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;const d=Object.getOwnPropertyDescriptor(proto,'value');if(d&&d.set)d.set.call(best,v);else best.value=v;}" +
        "best.dispatchEvent(new Event('input',{bubbles:true}));best.dispatchEvent(new Event('change',{bubbles:true}));" +
        "if(sub){const fm=best.form;if(fm){if(fm.requestSubmit)fm.requestSubmit();else fm.submit();}else{const o={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true};best.dispatchEvent(new KeyboardEvent('keydown',o));best.dispatchEvent(new KeyboardEvent('keypress',o));best.dispatchEvent(new KeyboardEvent('keyup',o));}return 'submitted';}return 'typed';})"

    /** Starts a MutationObserver that calls __cairnQuiet.mutated(token) once per burst of DOM changes. */
    private const val QUIET = "(function(tok){if(typeof __cairnQuiet==='undefined')return 'no';if(window.__cairnQ)window.__cairnQ.disconnect();let pend=false;" +
        "const ob=new MutationObserver(()=>{if(pend)return;pend=true;Promise.resolve().then(()=>{pend=false;__cairnQuiet.mutated(tok)})});" +
        "ob.observe(document.documentElement||document,{subtree:true,childList:true,attributes:true,characterData:true});window.__cairnQ=ob;return 'ok';})"

    private const val READ = "(function(){const main=document.querySelector('main,article,[role=main]')||document.body;if(!main)return JSON.stringify({url:location.href,title:document.title,text:'',links:[]});" +
        "let text=(main.innerText||'').replace(/\\n{3,}/g,'\\n\\n');if(text.length<400&&document.body)text=document.body.innerText||'';text=text.slice(0,12000);" +
        "const seen=new Set(),links=[];for(const a of document.querySelectorAll('a[href]')){const h=(a.href||'').split('#')[0];if(!/^https?:/.test(h)||seen.has(h))continue;" +
        "const t=(a.innerText||a.getAttribute('aria-label')||a.title||'').replace(/\\s+/g,' ').trim().slice(0,90);if(!t)continue;seen.add(h);links.push({text:t,url:h});if(links.length>=150)break;}" +
        "const canSearch=!!document.querySelector('input[type=search],input[name=q],input[name=query],input[name=search],input[name=k],input[name=s],[role=searchbox]');" +
        // What the page is asking for, so an agent knows when to hand off to the user instead of guessing.
        "const low=(document.body&&document.body.innerText||'').slice(0,20000).toLowerCase();" +
        "const signals={login:!!document.querySelector('input[type=password]')||/\\b(log ?in|sign ?in)\\b.{0,40}\\b(continue|password|mobile number|phone number)\\b/.test(low)," +
        "otp:!!document.querySelector('input[autocomplete=one-time-code]')||/\\b(otp|one[- ]time password|verification code|enter the code)\\b/.test(low)," +
        "captcha:!!document.querySelector('iframe[src*=recaptcha],iframe[src*=hcaptcha],iframe[src*=turnstile],.g-recaptcha,.h-captcha,.cf-turnstile')||/\\b(captcha|verify you are human|i.m not a robot)\\b/.test(low)," +
        "payment:!!document.querySelector('input[autocomplete^=cc-],input[name*=card],input[name*=cvv]')||/\\b(upi id|card number|cvv|pay now|place order|proceed to pay)\\b/.test(low)};" +
        "const vis=e=>e.offsetParent!==null||e.getClientRects().length;" +
        "const buttons=[...document.querySelectorAll('button,[role=button],input[type=submit],a[role=button]')].filter(vis).map(e=>(e.innerText||e.value||e.getAttribute('aria-label')||'').replace(/\\s+/g,' ').trim().slice(0,60)).filter(Boolean).filter((v,i,a)=>a.indexOf(v)===i).slice(0,60);" +
        "const fields=[...document.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]),textarea,select')].filter(vis).map(e=>({label:(e.getAttribute('aria-label')||e.placeholder||e.name||e.id||'').slice(0,60),type:e.type||e.tagName.toLowerCase(),secret:e.type==='password'||e.autocomplete==='one-time-code'})).slice(0,30);" +
        "return JSON.stringify({url:location.href,title:document.title,text:text,links:links,canSearch:canSearch,signals:signals,buttons:buttons,fields:fields});})()"
}
