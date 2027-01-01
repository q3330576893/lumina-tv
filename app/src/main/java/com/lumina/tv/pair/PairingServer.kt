package com.lumina.tv.pair

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import fi.iki.elonen.NanoHTTPD
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import org.json.JSONObject
import com.lumina.tv.data.parseServerAddress

data class PairConfig(
    val alias: String,
    val note: String,
    val scheme: String,
    val host: String,
    val port: String,
    val path: String,
    val user: String,
    val pass: String,
)

/**
 * TV 端内置的局域网小服务：
 *  - 电视屏幕显示二维码，手机扫码打开网页，直接填服务器 / 账号 / 密码 → 自动写入电视
 *  - 同一页面切到「遥控器」，手机变成电视遥控（方向键 / 确认 / 返回 / 播放 / 快进）
 */
class PairingServer internal constructor(
    port: Int,
    private val stateProvider: () -> String,
    private val onConfig: (token: String, server: String, user: String, pass: String) -> Boolean,
    private val onPairRequest: (PairRequestTicket, PairConfig) -> Boolean,
    private val pairingExpiresAt: (String) -> Long?,
    private val authorize: (token: String) -> Boolean,
    private val onRemote: (action: String) -> Unit,
    private val phoneSeek: (Long, Boolean) -> Boolean,
    private val onSearch: (keyword: String) -> Unit,
    private val remoteExpiresAt: (String) -> Long? = pairingExpiresAt,
    private val remotePermit: (String) -> (() -> Boolean) = { token -> { remoteExpiresAt(token) != null } },
) : NanoHTTPD(port) {

    private val main = Handler(Looper.getMainLooper())
    private val requests = PairRequestLedger(SystemClock::elapsedRealtime)
    private val delivery = MainThreadDelivery(post = { task ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
            true
        } else main.post(task)
    })

    override fun stop() {
        requests.clear()
        super.stop()
    }

    private fun mainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    override fun serve(session: IHTTPSession): Response {
        // NanoHTTPD may reuse its session for keep-alive; parsing state belongs to this request.
        val request = PairingRequestSession(session)
        val uri = request.uri
        return try {
            when {
                uri == "/" || uri == "/index.html" -> page()
                uri == "/api/state" && authorized(request) { remoteExpiresAt(it) != null } -> newFixedLengthResponse(
                    Response.Status.OK, "application/json; charset=utf-8", stateFor(request)
                )
                uri == "/api/config" && authorized(request, authorize) -> handleConfig(request)
                uri == "/api/pair/request" -> handlePairRequest(request)
                uri == "/api/pair/pending" -> handlePairPending(request)
                uri == "/api/pair/confirm" -> handlePairResolution(request, confirm = true)
                uri == "/api/pair/cancel" -> handlePairResolution(request, confirm = false)
                uri == "/api/remote" && authorized(request) { remoteExpiresAt(it) != null } -> handleRemote(request)
                uri == "/api/search" && authorized(request) { remoteExpiresAt(it) != null } -> handleSearch(request)
                uri.startsWith("/api/") -> json("{\"ok\":false,\"msg\":\"配对授权无效或已过期\"}")
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "not found")
            }
        } catch (e: Exception) {
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "error: ${e.message}")
        }
    }

    private fun param(session: IHTTPSession, key: String): String {
        val files = HashMap<String, String>()
        session.parseBody(files)
        return session.parameters[key]?.firstOrNull() ?: ""
    }

    private fun handleConfig(session: IHTTPSession): Response {
        if (session.method != Method.POST) return json("{\"ok\":false,\"msg\":\"仅支持 POST\"}")
        val token = session.parameters["token"]?.firstOrNull().orEmpty()
        if (token.isBlank() || !authorize(token)) return json("{\"ok\":false,\"msg\":\"配对二维码无效，请重新扫码\"}")
        val files = HashMap<String, String>()
        session.parseBody(files)
        val server = session.parameters["server"]?.firstOrNull().orEmpty().trim()
        val user = session.parameters["user"]?.firstOrNull().orEmpty().trim()
        val pass = session.parameters["pass"]?.firstOrNull().orEmpty()
        if (server.isEmpty() || user.isEmpty()) {
            return json("{\"ok\":false,\"msg\":\"服务器地址和用户名不能为空\"}")
        }
        return when (delivery.deliver { onConfig(token, server, user, pass) }) {
            DeliveryOutcome.Accepted -> json(JSONObject().put("ok", true).put("msg", "已发送到电视，请看电视屏幕").toString())
            DeliveryOutcome.Processing -> newFixedLengthResponse(Response.Status.ACCEPTED, "application/json; charset=utf-8",
                JSONObject().put("ok", true).put("state", "processing").put("msg", "电视正在处理，请勿重复发送").toString())
            DeliveryOutcome.Rejected -> json(JSONObject().put("ok", false).put("msg", "二维码已失效或已使用，请重新扫码").toString())
            DeliveryOutcome.Unavailable -> newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "application/json; charset=utf-8",
                JSONObject().put("ok", false).put("msg", "电视暂未准备好接收配置").toString())
        }
    }

    private fun form(session: IHTTPSession): Map<String, String> {
        val files = HashMap<String, String>()
        session.parseBody(files)
        return session.parameters.mapValues { it.value.firstOrNull().orEmpty() }
    }

    private fun handlePairRequest(session: IHTTPSession): Response {
        if (session.method != Method.POST) return json(JSONObject().put("ok", false).put("msg", "仅支持 POST").toString())
        val fields = form(session)
        val token = fields["token"].orEmpty()
        val expiresAt = pairingExpiresAt(token) ?: return json(JSONObject().put("ok", false)
            .put("msg", "配对二维码无效或已过期").toString())
        val config = PairConfig(
            alias = fields["alias"].orEmpty().trim(),
            note = fields["note"].orEmpty().trim(),
            scheme = if (fields["scheme"] == "https") "https" else "http",
            host = fields["host"].orEmpty().trim(),
            port = fields["port"].orEmpty().trim().ifBlank { "8096" },
            path = fields["path"].orEmpty().trim().ifBlank { "/" },
            user = fields["user"].orEmpty().trim(),
            pass = fields["pass"].orEmpty(),
        )
        if (config.host.isBlank() || config.user.isBlank()) {
            return json(JSONObject().put("ok", false).put("msg", "地址和用户名不能为空").toString())
        }
        if (parseServerAddress(config.host, config.scheme, config.port, config.path) == null) {
            return json(JSONObject().put("ok", false).put("msg", "地址或端口无效").toString())
        }
        val legacyClient = fields["requestIds"] != "1"
        val pending = requests.begin(token, expiresAt, config, legacyClient)
            ?: return json(JSONObject().put("ok", false).put("msg", "已有配对请求，旧手机页面请重新扫码").toString())
        return when (deliverPairRequestToUi(pending)) {
            DeliveryOutcome.Accepted -> json(JSONObject().put("ok", true).put("state", "pending").put("requestId", pending.id).toString())
            DeliveryOutcome.Processing -> json(JSONObject().put("ok", true).put("state", if (legacyClient) "pending" else "processing")
                .put("deliveryState", "processing").put("requestId", pending.id)
                .put("msg", "电视正在处理，请勿重复发送").toString())
            DeliveryOutcome.Rejected, DeliveryOutcome.Unavailable ->
                json(JSONObject().put("ok", false).put("state", "unavailable")
                    .put("msg", pairMessage(PairRequestState.Unavailable)).toString())
        }
    }

    private fun deliverPairRequestToUi(request: PairRequestTicket): DeliveryOutcome {
        val result = delivery.deliver {
            val config = requests.takeForm(request) ?: return@deliver false
            deliverPairRequest({ onPairRequest(request, it) }, config) {
                requests.resolve(request, PairRequestState.Unavailable)
            } == PairRequestDeliveryResult.DELIVERED
        }
        if (result == DeliveryOutcome.Unavailable || result == DeliveryOutcome.Rejected) {
            requests.resolve(request, PairRequestState.Unavailable)
        }
        return result
    }

    private fun stateFor(session: IHTTPSession): String {
        val token = session.parameters["token"]?.firstOrNull().orEmpty()
        val state = JSONObject(stateProvider())
        for (action in listOf("rewind", "forward")) {
            val delta = checkNotNull(phoneDelta(action))
            state.put(action, delivery.deliver { phoneSeek(delta, false) } == DeliveryOutcome.Accepted)
        }
        val expiresAt = remoteExpiresAt(token) ?: 0L
        state.put("remainingMs", (expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (requests.hasLegacyBinding(token)) state.put("pairingStatus", pairMessage(requests.status(token, null)))
        return state.toString()
    }

    private fun handlePairPending(session: IHTTPSession): Response {
        val token = session.parameters["token"]?.firstOrNull().orEmpty()
        val requestId = session.parameters["requestId"]?.firstOrNull()
        val state = requests.status(token, requestId)
        val legacyTerminal = requestId == null && state in setOf(PairRequestState.Failed, PairRequestState.Unavailable)
        return json(JSONObject().put("state", if (legacyTerminal) "cancelled" else state.wireValue)
            .put("msg", pairMessage(state)).toString())
    }

    private fun pairMessage(state: PairRequestState): String =
        when (state) {
            PairRequestState.Pending -> "已发送到电视，请在电视上确认…"
            PairRequestState.Confirmed -> "已同步并登录"
            PairRequestState.Cancelled -> "已在电视上取消"
            PairRequestState.Unavailable -> "电视暂未准备好接收请求，请保持登录界面打开后重试"
            PairRequestState.Failed -> "电视登录失败，请检查电视上的提示"
            PairRequestState.Expired -> "请求已过期"
        }

    private fun handlePairResolution(session: IHTTPSession, confirm: Boolean): Response {
        if (session.method != Method.POST) return json(JSONObject().put("ok", false).toString())
        val fields = form(session)
        val token = fields["token"].orEmpty()
        val id = fields["requestId"]
        // Only the television can attest to a successful login.
        val ok = if (confirm) requests.status(token, id) == PairRequestState.Confirmed else requests.cancel(token, id)
        return json(JSONObject().put("ok", ok).put("state", requests.status(token, id).wireValue).toString())
    }

    internal fun resolvePending(ticket: PairRequestTicket, state: PairRequestState, commit: () -> Unit) =
        requests.resolve(ticket, state, commit)

    internal fun reservePendingCommit(ticket: PairRequestTicket) = requests.reserveCommit(ticket)

    internal fun isPending(ticket: PairRequestTicket): Boolean = requests.isPending(ticket)

    private fun handleRemote(session: IHTTPSession): Response {
        val action = param(session, "action")
        val permit = remotePermit(param(session, "token"))
        phoneDelta(action)?.let { delta ->
            val result = delivery.deliver { permit() && phoneSeek(delta, true) }
            val msg = when (result) {
                DeliveryOutcome.Accepted -> "已请求跳转，请看电视确认"
                DeliveryOutcome.Processing -> "电视处理中，请勿重复操作"
                else -> "当前不可跳转"
            }
            return json(JSONObject().put("ok", result == DeliveryOutcome.Accepted).put("msg", msg).toString())
        }
        if (action.isNotEmpty()) mainThread { if (permit()) onRemote(action) }
        return json("{\"ok\":true}")
    }

    private fun handleSearch(session: IHTTPSession): Response {
        val k = param(session, "keyword").trim()
        val permit = remotePermit(param(session, "token"))
        if (k.isNotEmpty()) mainThread { if (permit()) onSearch(k) }
        return json("{\"ok\":true}")
    }

    private fun json(body: String) = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", body)

    private fun page(): Response = newFixedLengthResponse(
        Response.Status.OK, "text/html; charset=utf-8", HTML
    )

    companion object {
        const val DEFAULT_PORT = 8971

        internal fun authorized(session: IHTTPSession, authorize: (String) -> Boolean): Boolean {
            return try {
                if (session is PairingRequestSession && session.bodyParseFailed) return false
                var token = session.parameters["token"]?.firstOrNull { it.isNotBlank() }.orEmpty()
                if (token.isEmpty() && session.method == Method.POST) {
                    session.parseBody(HashMap())
                    token = session.parameters["token"]?.firstOrNull { it.isNotBlank() }.orEmpty()
                }
                token.isNotEmpty() && authorize(token)
            } catch (_: Exception) {
                false
            }
        }

        internal fun start(
            stateProvider: () -> String,
            onConfig: (String, String, String, String) -> Boolean,
            onPairRequest: (PairRequestTicket, PairConfig) -> Boolean,
            pairingExpiresAt: (String) -> Long?,
            authorize: (String) -> Boolean,
            onRemote: (String) -> Unit,
            phoneSeek: (Long, Boolean) -> Boolean,
            onSearch: (String) -> Unit,
            remoteExpiresAt: (String) -> Long? = pairingExpiresAt,
            remotePermit: (String) -> (() -> Boolean) = { token -> { remoteExpiresAt(token) != null } },
        ): PairingServer? {
            var port = DEFAULT_PORT
            while (port < DEFAULT_PORT + 10) {
                try {
                    val s = PairingServer(port, stateProvider, onConfig, onPairRequest, pairingExpiresAt, authorize, onRemote, phoneSeek, onSearch, remoteExpiresAt, remotePermit)
                    s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                    return s
                } catch (_: IOException) {
                    port++
                }
            }
            return null
        }

        /** Prefer the TV's active Wi-Fi/Ethernet path, even during local-only connectivity. */
        fun localIp(context: Context): String? {
            fun addresses(values: Sequence<java.net.InetAddress>) =
                values.filterIsInstance<Inet4Address>()
                    .filterNot { it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress }
                    .mapNotNull { it.hostAddress }

            val manager = context.getSystemService(ConnectivityManager::class.java)
            val lanAddress = runCatching {
                val active = manager?.activeNetwork
                manager?.allNetworks.orEmpty().sortedBy { it != active }.firstNotNullOfOrNull { network ->
                    val caps = manager?.getNetworkCapabilities(network)
                    val isLan = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                        caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
                    if (!isLan || caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) null
                    else addresses(manager?.getLinkProperties(network)?.linkAddresses.orEmpty().asSequence().map { it.address })
                        .firstOrNull()
                }
            }.getOrNull()
            if (lanAddress != null) return lanAddress
            return runCatching {
                NetworkInterface.getNetworkInterfaces().toList().firstNotNullOfOrNull { nif ->
                    val lanInterface = listOf("eth", "wlan", "en", "ap", "swlan").any(nif.name::startsWith)
                    if (!lanInterface || !nif.isUp || nif.isLoopback) null
                    else addresses(nif.inetAddresses.toList().asSequence()).firstOrNull()
                }
            }.getOrNull()
        }
    }

    private val HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>Lumina TV · 手机配对</title>
<style>
:root{--bg:#070A12;--gl:#6EA8FF;--gl2:#9B8CFF;--txt:#EAF1FF;--sub:#8C9AB4}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;min-height:100vh;font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;
  background:radial-gradient(120% 80% at 10% 0%,#1B2A5B 0%,transparent 55%),radial-gradient(100% 70% at 90% 10%,#3B2B6B 0%,transparent 50%),var(--bg);
  color:var(--txt);padding:22px 18px 40px}
h1{font-size:20px;font-weight:600;letter-spacing:.5px;margin:6px 0 2px}
.sub{color:var(--sub);font-size:13px;margin-bottom:18px}
.tabs{display:flex;gap:8px;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.1);
  padding:5px;border-radius:16px;margin-bottom:18px;backdrop-filter:blur(18px)}
.tab{flex:1;text-align:center;padding:10px;border-radius:12px;font-size:14px;color:var(--sub);transition:.25s}
.tab.on{background:linear-gradient(135deg,rgba(110,168,255,.9),rgba(155,140,255,.9));color:#08101F;font-weight:600}
.card{background:rgba(255,255,255,.055);border:1px solid rgba(255,255,255,.1);border-radius:22px;
  padding:18px;backdrop-filter:blur(24px);box-shadow:0 18px 50px rgba(0,0,0,.45)}
label{display:block;font-size:12px;color:var(--sub);margin:14px 2px 7px;letter-spacing:.4px}
input{width:100%;padding:14px;border-radius:14px;border:1px solid rgba(255,255,255,.12);
  background:rgba(0,0,0,.35);color:var(--txt);font-size:16px;outline:none;transition:.2s}
input:focus{border-color:rgba(110,168,255,.8);box-shadow:0 0 0 3px rgba(110,168,255,.15)}
select{width:100%;padding:14px;border-radius:14px;border:1px solid rgba(255,255,255,.12);background:#111522;color:var(--txt);font-size:16px;outline:none}
.group{margin:18px 0 4px;color:var(--txt);font-size:14px;font-weight:600}
.check{display:flex;align-items:center;gap:10px;margin:14px 2px 0;color:var(--txt);font-size:14px}
.check input{width:20px;height:20px;margin:0;accent-color:#7FB4FF}
.warning{color:#E9B66D;font-size:12px;margin:6px 2px}
button{width:100%;margin-top:20px;padding:15px;border:none;border-radius:16px;font-size:16px;font-weight:600;
  color:#08101F;background:linear-gradient(135deg,#7FB4FF,#A79BFF);transition:transform .15s;box-shadow:0 10px 26px rgba(110,168,255,.28)}
.key:disabled{opacity:.38}
button.key{margin:0;width:auto;color:inherit}
button:active{transform:scale(.97)}
.pad{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:6px}
.key{height:64px;border-radius:18px;display:flex;align-items:center;justify-content:center;font-size:15px;
  background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.1);color:var(--txt);user-select:none;transition:.12s}
.key:active{background:rgba(110,168,255,.35);transform:scale(.95)}
.key.blank{background:transparent;border:none}
.key.ok{background:linear-gradient(135deg,rgba(110,168,255,.85),rgba(155,140,255,.85));color:#08101F;font-weight:700}
.row{display:flex;gap:10px;margin-top:10px}
.row .key{flex:1;height:54px;font-size:14px}
.status{margin-top:16px;font-size:12px;color:var(--sub);text-align:center;min-height:18px}
.toast{position:fixed;left:50%;bottom:34px;transform:translateX(-50%) translateY(20px);opacity:0;
  background:rgba(20,26,40,.92);border:1px solid rgba(255,255,255,.14);padding:12px 20px;border-radius:14px;
  font-size:13px;transition:.3s;pointer-events:none}
.toast.on{opacity:1;transform:translateX(-50%) translateY(0)}
.hide{display:none}
</style>
</head>
<body>
<h1>Lumina TV</h1>
<div class="sub" id="hint">扫码填写配置，确认后在电视上登录</div>

<div class="tabs">
  <div class="tab on" id="t1" onclick="showTab(1)">连接电视</div>
  <div class="tab" id="t2" onclick="showTab(2)">遥控器</div>
</div>

<div class="card" id="pane1">
  <div class="group">服务器</div>
  <label for="alias">别名</label>
  <input id="alias" placeholder="显示在首页的名称" autocapitalize="off">
  <label for="note">备注</label>
  <input id="note" placeholder="可选">
  <label for="scheme">协议</label>
  <select id="scheme"><option value="http">HTTP</option><option value="https">HTTPS</option></select>
  <label for="host">地址</label>
  <input id="host" placeholder="192.168.1.100" autocapitalize="off" autocorrect="off">
  <label for="port">端口</label>
  <input id="port" type="number" inputmode="numeric" value="8096" placeholder="8096">
  <label for="path">路径</label>
  <input id="path" value="/" placeholder="/" autocapitalize="off">
  <div class="group">账号</div>
  <label for="user">用户名</label>
  <input id="user" placeholder="Emby 用户名" autocapitalize="off" autocorrect="off">
  <label for="pass">密码</label>
  <input id="pass" type="password" placeholder="密码（可留空）">
  <button onclick="sendConfig()">同步到电视</button>
  <div class="status" id="cfgStatus"></div>
</div>

<div class="card hide" id="pane2">
  <div class="pad">
    <div class="key blank"></div><div class="key" onclick="k('up')">▲</div><div class="key blank"></div>
    <div class="key" onclick="k('left')">◀</div><div class="key ok" onclick="k('ok')">确定</div><div class="key" onclick="k('right')">▶</div>
    <div class="key blank"></div><div class="key" onclick="k('down')">▼</div><div class="key blank"></div>
  </div>
  <div class="row">
    <div class="key" onclick="k('back')">返回</div>
    <div class="key" onclick="k('home')">主页</div>
    <div class="key" onclick="k('menu')">菜单</div>
  </div>
  <div class="row">
    <button class="key" disabled id="rewind" onclick="k('rewind')">« ${PHONE_STEP_SECONDS}s</button>
    <div class="key" onclick="k('playpause')">播放/暂停</div>
    <button class="key" disabled id="forward" onclick="k('forward')">${PHONE_STEP_SECONDS}s »</button>
  </div>
  <div class="row">
    <div class="key" onclick="k('voldown')">音量 −</div>
    <div class="key" onclick="k('mute')">静音</div>
    <div class="key" onclick="k('volup')">音量 +</div>
  </div>
  <div class="status" id="remoteStatus"></div>
</div>

<div class="toast" id="toast"></div>

<script>
function showTab(n){
  document.getElementById('pane1').className = 'card' + (n===1?'':' hide');
  document.getElementById('pane2').className = 'card' + (n===2?'':' hide');
  document.getElementById('t1').className = 'tab' + (n===1?' on':'');
  document.getElementById('t2').className = 'tab' + (n===2?' on':'');
}
function toast(t){var e=document.getElementById('toast');e.innerText=t;e.classList.add('on');setTimeout(()=>e.classList.remove('on'),1800);}
function post(path,obj,cb,onFailure){
  obj.token=new URLSearchParams(location.search).get('token')||'';
  var body=Object.keys(obj).map(k=>encodeURIComponent(k)+'='+encodeURIComponent(obj[k])).join('&');
  fetch(path,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body})
    .then(r=>r.json()).then(cb).catch(e=>{if(onFailure)onFailure();toast('连接失败，请确认手机与电视同一 WiFi');});
}
var pairRequestId=null;
var pairSubmitting=false;
function sendConfig(){
  if(pairSubmitting)return;
  var h=document.getElementById('host').value.trim();
  var u=document.getElementById('user').value.trim();
  var p=document.getElementById('pass').value;
  if(!h||!u){toast('请填写地址与用户名');return;}
  document.getElementById('cfgStatus').innerText='正在发送…';
  pairSubmitting=true;
  post('/api/pair/request',{
    requestIds:'1',
    alias:document.getElementById('alias').value,
    note:document.getElementById('note').value,
    scheme:document.getElementById('scheme').value,
    host:h,
    port:document.getElementById('port').value||'8096',
    path:document.getElementById('path').value||'/',
    user:u,pass:p
  },function(r){
    pairSubmitting=false;
    document.getElementById('cfgStatus').innerText=r.msg||'';
    if(r.ok&&(r.state==='pending'||r.state==='processing')){
      if(r.state==='pending')document.getElementById('cfgStatus').innerText='已发送到电视，请在电视上确认…';
      document.getElementById('pass').value='';
      pairRequestId=r.requestId;
      pollPairStatus(pairRequestId);
    }else toast(r.msg||'发送失败');
  },function(){pairSubmitting=false;});
}
var token=encodeURIComponent(new URLSearchParams(location.search).get('token')||'');
var validUntil=Date.now()+${PAIRING_TOKEN_TTL_MS};
function poller(interval,url,accept){
  var key=null,timer=null,running=null,failures=0,revision=0;
  function schedule(delay){
    clearTimeout(timer);
    if(!key||document.hidden||running)return;
    timer=setTimeout(tick,Math.max(0,Math.min(delay,validUntil-Date.now())));
  }
  async function tick(){
    if(!key||document.hidden||running)return;
    if(Date.now()>=validUntil){expire();return;}
    var id=key,version=revision,started=Date.now(),controller=new AbortController();
    running=controller;
    var timeout=setTimeout(()=>controller.abort(),12000);
    try{
      var response=await fetch(url(id),{signal:controller.signal,cache:'no-store'});
      if(response.status===401||response.status===403){expire();return;}
      if(!response.ok)throw Error();
      var data=await response.json();
      if(version!==revision||document.hidden)return;
      failures=0;
      if(!accept(data,started))key=null;
    }catch(e){
      if(version===revision&&!document.hidden)failures=Math.min(4,failures+1);
    }finally{
      clearTimeout(timeout);
      running=null;
      schedule(version!==revision?0:Math.min(30000,interval*Math.pow(2,failures)));
    }
  }
  function pause(){
    revision++;
    clearTimeout(timer);
    if(running)running.abort();
  }
  document.addEventListener('visibilitychange',function(){
    if(document.hidden)pause();
    else schedule(0);
  });
  return function(id){pause();key=id;failures=0;schedule(0);};
}
function expire(){
  validUntil=0;
  pairPoll(null);
  statePoll(null);
  document.getElementById('hint').innerText='授权已过期，请重新扫码';
}
var pairPoll=poller(2000,id=>'/api/pair/pending?token='+token+'&requestId='+encodeURIComponent(id),function(r){
  document.getElementById('cfgStatus').innerText=r.msg||'';
  return r.state==='pending'||r.state==='processing';
});
function pollPairStatus(id){
  if(id===pairRequestId)pairPoll(id);
}
function k(a){
  post('/api/remote',{action:a},function(r){
    var s=document.getElementById('remoteStatus');
    if(r&&r.msg){s.innerText=r.msg;return;}
    if(!(r&&r.ok)){s.innerText='失败：'+((r&&r.msg)||'未授权或已过期');return;}
    s.innerText='已发送：'+a;
    if(navigator.vibrate)navigator.vibrate(8);
  });
}

var statePoll=poller(2500,()=>'/api/state?token='+token,function(s,started){
  if(s.ok===false||s.remainingMs<=0){expire();return false;}
  if(Number.isFinite(s.remainingMs))validUntil=Math.min(validUntil,started+s.remainingMs);
  ['rewind','forward'].forEach(a=>document.getElementById(a).disabled=s[a]!==true);
  if(s.screen)document.getElementById('hint').innerText=s.screen;
  if(!pairRequestId&&s.pairingStatus){
    document.getElementById('cfgStatus').innerText=s.pairingStatus;
    if(s.pairingStatus.indexOf('成功')>=0)document.getElementById('hint').innerText='登录成功，电视已连接';
  }
  return true;
});
statePoll(token);
document.getElementById('host').addEventListener('paste',function(e){
  var t=(e.clipboardData||window.clipboardData).getData('text').trim();
  if(/^https?:\/\//i.test(t)){setTimeout(()=>toast('已识别服务器地址'),50);}
});
</script>
</body>
</html>
""".trimIndent()
}

/** Share one body parse between authorization and handlers, including a failed parse. */
internal class PairingRequestSession(private val session: NanoHTTPD.IHTTPSession) : NanoHTTPD.IHTTPSession by session {
    private var parsed = false
    private var failure: Exception? = null
    private val bodyFiles = HashMap<String, String>()
    val bodyParseFailed: Boolean get() = failure != null

    override fun parseBody(files: MutableMap<String, String>) {
        if (!parsed) {
            parsed = true
            try {
                session.parseBody(bodyFiles)
            } catch (error: Exception) {
                failure = error
            }
        }
        failure?.let { throw it }
        files.putAll(bodyFiles)
    }
}

// Phone commands are independent of the physical media keys (30 seconds).
private const val PHONE_STEP_SECONDS = 10L
internal fun phoneDelta(action: String): Long? = when (action) {
    "forward" -> PHONE_STEP_SECONDS * 1000
    "rewind" -> -PHONE_STEP_SECONDS * 1000
    else -> null
}
