package blbl.cat3399.feature.settings

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.lifecycle.lifecycleScope
import blbl.cat3399.core.log.AppLog
import blbl.cat3399.core.net.BiliClient
import blbl.cat3399.core.tip.TipQrRepository
import blbl.cat3399.core.ui.BaseActivity
import blbl.cat3399.core.ui.Immersive
import blbl.cat3399.core.ui.cloneInUserScale
import blbl.cat3399.databinding.ActivityTipBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TipActivity : BaseActivity() {
    private lateinit var binding: ActivityTipBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTipBinding.inflate(layoutInflater.cloneInUserScale(this))
        setContentView(binding.root)
        Immersive.apply(this, BiliClient.prefs.fullscreenEnabled)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnRetry.setOnClickListener { load() }
        load()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Immersive.apply(this, BiliClient.prefs.fullscreenEnabled)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && currentFocus == null && isNavKey(event.keyCode)) {
            binding.btnBack.post { binding.btnBack.requestFocus() }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun load() {
        binding.tvStatus.text = "正在获取收款码…"
        binding.tvStatus.visibility = View.VISIBLE
        binding.btnRetry.visibility = View.GONE
        binding.ivAlipay.alpha = 0.2f
        binding.ivWechat.alpha = 0.2f
        binding.tvAlipay.visibility = View.INVISIBLE
        binding.tvWechat.visibility = View.INVISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { TipQrRepository.load(applicationContext) }
            result.onSuccess { qr ->
                binding.ivAlipay.setImageBitmap(qr.alipay)
                binding.ivWechat.setImageBitmap(qr.wechat)
                binding.ivAlipay.alpha = 1f
                binding.ivWechat.alpha = 1f
                binding.tvAlipay.visibility = View.VISIBLE
                binding.tvWechat.visibility = View.VISIBLE
                binding.tvStatus.visibility = View.GONE
            }.onFailure { t ->
                AppLog.w("TipActivity", "load tip qr failed", t)
                binding.tvStatus.text = "收款码加载失败"
                binding.tvStatus.visibility = View.VISIBLE
                binding.btnRetry.visibility = View.VISIBLE
                binding.btnRetry.requestFocus()
            }
        }
    }

    private fun isNavKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_TAB,
            -> true

            else -> false
        }
    }
}
