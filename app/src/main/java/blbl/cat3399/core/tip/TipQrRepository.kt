package blbl.cat3399.core.tip

import android.content.Context
import android.graphics.Bitmap
import blbl.cat3399.core.log.AppLog
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class TipQrCodes(
    val alipay: Bitmap,
    val wechat: Bitmap,
)

/**
 * 从博客首页读取收款码内容，本地生成二维码。
 *
 * 博客目前由前端根据 data-qr-text 渲染二维码，没有独立的收款码图片；
 * 这里直接复用同一份 payload，不请求任何 B 站接口或携带登录 Cookie。
 */
object TipQrRepository {
    private const val TAG = "TipQrRepository"
    private const val BLOG_URL = "https://blog.sunyin.fun/"
    private const val PREFS = "tip_qr_cache"
    private const val KEY_ALIPAY = "alipay_payload"
    private const val KEY_WECHAT = "wechat_payload"
    private const val MAX_HTML_BYTES = 1_000_000
    private const val QR_SIZE_PX = 768
    private val QR_TEXT_REGEX = Regex("""data-qr-text=(?:"([^"]+)"|'([^']+)'|([^\s>]+))""")
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    fun load(context: Context): Result<TipQrCodes> = runCatching {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            val payloads = parsePayloads(fetchHomeHtml())
            prefs.edit()
                .putString(KEY_ALIPAY, payloads.first)
                .putString(KEY_WECHAT, payloads.second)
                .apply()
            buildQrCodes(payloads.first, payloads.second)
        } catch (t: Throwable) {
            val alipay = prefs.getString(KEY_ALIPAY, null)
            val wechat = prefs.getString(KEY_WECHAT, null)
            if (alipay != null && wechat != null) {
                AppLog.w(TAG, "blog fetch failed, use cached payloads", t)
                buildQrCodes(alipay, wechat)
            } else {
                throw t
            }
        }
    }

    private fun fetchHomeHtml(): String {
        val req = Request.Builder()
            .url(BLOG_URL)
            .header("User-Agent", "blbl-tv")
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            check(res.isSuccessful) { "HTTP ${res.code}" }
            val body = res.body ?: error("empty response")
            check(body.contentLength() <= MAX_HTML_BYTES) { "response too large" }
            val text = body.string()
            check(text.length <= MAX_HTML_BYTES) { "response too large" }
            return text
        }
    }

    private fun parsePayloads(html: String): Pair<String, String> {
        var alipay: String? = null
        var wechat: String? = null
        for (match in QR_TEXT_REGEX.findAll(html)) {
            val raw = match.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
            val value = raw.trim().replace("&amp;", "&")
            if (value.length > 512) continue
            when {
                value.startsWith("https://qr.alipay.com/") && alipay == null -> alipay = value
                value.startsWith("wxp://") && wechat == null -> wechat = value
            }
        }
        return Pair(
            alipay ?: error("未找到支付宝收款码"),
            wechat ?: error("未找到微信收款码"),
        )
    }

    private fun buildQrCodes(alipayPayload: String, wechatPayload: String): TipQrCodes {
        return TipQrCodes(
            alipay = makeQr(alipayPayload),
            wechat = makeQr(wechatPayload),
        )
    }

    private fun makeQr(text: String): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 2)
        val matrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, QR_SIZE_PX, QR_SIZE_PX, hints)
        val pixels = IntArray(QR_SIZE_PX * QR_SIZE_PX)
        for (y in 0 until QR_SIZE_PX) {
            val offset = y * QR_SIZE_PX
            for (x in 0 until QR_SIZE_PX) {
                pixels[offset + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        val bmp = Bitmap.createBitmap(QR_SIZE_PX, QR_SIZE_PX, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, QR_SIZE_PX, 0, 0, QR_SIZE_PX, QR_SIZE_PX)
        return bmp
    }
}
