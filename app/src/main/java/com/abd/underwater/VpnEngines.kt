package com.abd.underwater

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.tim.basevpn.state.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** محركات VPN الأربعة في Underwater (v1.5).
 * قاعدة صارمة: نفق واحد فقط على الجهاز في كل لحظة — قبل تشغيل أي
 * محرك يوقف المتحكم كل محرك آخر يعمل (VpnController.disconnect
 * لـ OpenVPN، WireGuardEngine.disconnect، إيقاف خدمة tun2socks،
 * MysteriumEngine.disconnect). */
enum class VpnEngine {
    OPENVPN, WIREGUARD, TUN2SOCKS, MYSTERIUM
}

fun vpnEngineLabel(e: VpnEngine): String = when (e) {
    VpnEngine.OPENVPN -> "OpenVPN"
    VpnEngine.WIREGUARD -> "WireGuard"
    VpnEngine.TUN2SOCKS -> "SOCKS5 عبر tun2socks"
    VpnEngine.MYSTERIUM -> "Mysterium dVPN"
}

fun vpnEngineLabelOf(code: String): String = when (code) {
    "openvpn" -> "OpenVPN"
    "wireguard" -> "WireGuard"
    "tun2socks" -> "SOCKS5 عبر tun2socks"
    "mysterium" -> "Mysterium dVPN"
    else -> "لا يوجد نفق"
}

fun vpnEngineCode(e: VpnEngine): String = when (e) {
    VpnEngine.OPENVPN -> "openvpn"
    VpnEngine.WIREGUARD -> "wireguard"
    VpnEngine.TUN2SOCKS -> "tun2socks"
    VpnEngine.MYSTERIUM -> "mysterium"
}

/** المتحكم الموحّد لمحركات VPN: يفرض «نفق واحد فقط» ويكتب المحرك
 * المالك للنفق في الحالة المشتركة (UnderwaterState.vpnEngine)
 * ليقرأها التبويب وشاشة VPN. */
object VpnEngineController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** أوقف كل محرك ما عدا [except] (null = أوقف الكل). تُستدعى
     * قبل تشغيل أي محرك. */
    fun stopOtherEngines(ctx: Context, except: VpnEngine?) {
        if (except != VpnEngine.OPENVPN) {
            VpnController.disconnect()
        }
        if (except != VpnEngine.WIREGUARD) {
            WireGuardEngine.disconnect()
        }
        if (except != VpnEngine.TUN2SOCKS) {
            stopTun2SocksService(ctx)
        }
        if (except != VpnEngine.MYSTERIUM) {
            MysteriumEngine.disconnect()
            UnderwaterVpnService.requestMysteriumStop(ctx)
        }
    }

    fun stopAll(ctx: Context) = stopOtherEngines(ctx, null)

    fun stopTun2SocksService(ctx: Context) {
        runCatching {
            val i = Intent(ctx, UnderwaterVpnService::class.java)
            i.action = UnderwaterVpnService.ACTION_DISCONNECT
            ctx.stopService(i)
        }
    }

    /** بدء نفق tun2socks (تُستدعى بعد التأكد من إذن VpnService). */
    fun startTun2Socks(ctx: Context, host: String, port: Int, user: String, pass: String) {
        stopOtherEngines(ctx, VpnEngine.TUN2SOCKS)
        val i = Intent(ctx, UnderwaterVpnService::class.java)
        i.action = UnderwaterVpnService.ACTION_CONNECT
        i.putExtra(UnderwaterVpnService.EXTRA_HOST, host)
        i.putExtra(UnderwaterVpnService.EXTRA_PORT, port)
        i.putExtra(UnderwaterVpnService.EXTRA_USER, user)
        i.putExtra(UnderwaterVpnService.EXTRA_PASS, pass)
        ContextCompat.startForegroundService(ctx, i)
        UnderwaterState.update(ctx) {
            it.copy(vpnEngine = "tun2socks", vpnStatus = "connecting", vpnServer = "$host:$port", vpnDetail = "جارٍ بناء النفق…")
        }
    }

    data class Tun2SocksTarget(val host: String, val port: Int, val user: String, val pass: String)

    private var pendingTun2Socks: Tun2SocksTarget? = null

    /** اتصال tun2socks مع تدفق إذن VpnService: إن احتاج الإذن
     * يُحفظ الهدف ويُستدعى [onNeedPermission]، وتُتابع
     * [retryPendingTun2Socks] بعد منح الإذن. */
    fun connectTun2Socks(
        ctx: Context, host: String, port: Int, user: String, pass: String,
        onNeedPermission: (Intent) -> Unit
    ) {
        val prepare = VpnService.prepare(ctx)
        if (prepare != null) {
            pendingTun2Socks = Tun2SocksTarget(host, port, user, pass)
            onNeedPermission(prepare)
            return
        }
        startTun2Socks(ctx, host, port, user, pass)
    }

    /** يُستدعى بعد منح إذن VPN (RESULT_OK) لمتابعة tun2socks. */
    fun retryPendingTun2Socks(ctx: Context) {
        val t = pendingTun2Socks ?: return
        pendingTun2Socks = null
        startTun2Socks(ctx, t.host, t.port, t.user, t.pass)
    }

    /** حدّث الحالة المشتركة عندما يملك محركٌ ما النفق. */
    fun markEngine(ctx: Context, engine: VpnEngine, status: String, server: String, detail: String, ip: String = "") {
        UnderwaterState.update(ctx) { s ->
            s.copy(
                vpnEngine = vpnEngineCode(engine),
                vpnStatus = status,
                vpnServer = server,
                vpnDetail = detail,
                vpnIp = if (ip.isNotEmpty()) ip else s.vpnIp
            )
        }
    }

    /** محرك ما سقط بشكل غير متوقع: امسح ملكية النفق وسجّل السقوط
     * ليُظهر حارس Kill Switch طبقة الحظر (إن كان مفعّلاً). */
    fun markDropped(ctx: Context) {
        UnderwaterState.update(ctx) {
            it.copy(vpnEngine = "none", vpnStatus = "disconnected", vpnDropped = true, vpnDetail = "انقطع النفق فجأة")
        }
    }

    /** محرك ما توقف بأمر من المستخدم: امسح ملكية النفق دون سقوط. */
    fun markStopped(ctx: Context) {
        UnderwaterState.update(ctx) {
            it.copy(vpnEngine = "none", vpnStatus = "disconnected", vpnDetail = "")
        }
    }

    /** v1.7 — مصالحة حالة VPN المحفوظة مع النفق الحقيقي
     * (إصلاح خلل v1.3): إن أُعيد إنشاء عملية المدير تُصفَّر
     * حالات الذاكرة بينما يبقى الملف المشترك يقول «متصل»
     * ونفقٌ قد يكون ميتاً. إن قال الملف «متصل» ولم يوجد نفق
     * حي فعلاً لذلك المحرك، يُصحَّح الملف إلى «غير متصل»
     * ويُرجع true (لإظهار تنبيه للمستخدم). */
    fun reconcileState(ctx: Context): Boolean {
        val s = UnderwaterState.read(ctx)
        if (s.vpnStatus != "connected") return false
        val alive = when (s.vpnEngine) {
            "openvpn" -> VpnController.state == ConnectionState.CONNECTED
            "wireguard" -> WireGuardEngine.status == "connected"
            "tun2socks" -> UnderwaterVpnService.running
            "mysterium" -> MysteriumEngine.connState == "connected"
            else -> false
        }
        if (alive) return false
        UnderwaterState.update(ctx) {
            it.copy(
                vpnEngine = "none",
                vpnStatus = "disconnected",
                vpnDetail = "انقطع النفق (أُعيد تشغيل التطبيق أو توقفت الخدمة)"
            )
        }
        return true
    }

    /** يُستدعى من عمليات التبويب: هل يوجد نفق يعمل الآن؟ */
    fun hasActiveTunnel(ctx: Context): Boolean =
        UnderwaterState.read(ctx).vpnStatus == "connected"

    /** تحقق من IP العام عبر النفق الحالي (بعد ~2 ثوانٍ من الاتصال)
     * وكتابته في الحالة المشتركة. */
    fun refreshPublicIpLater(ctx: Context) {
        scope.launch {
            kotlinx.coroutines.delay(2000)
            VpnController.refreshPublicIp()
        }
    }
}
