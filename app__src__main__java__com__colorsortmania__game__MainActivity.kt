package com.colorsortmania.game

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.gms.ads.*
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/** Ad rules the game reads from window.GameBridge.config */
object GameConfig {
    const val ADS_ENABLED = true
    const val INTERSTITIAL_EVERY = 3
    const val INTERSTITIAL_MIN_GAP_SEC = 90
    const val FIRST_INTERSTITIAL_LEVEL = 3
}

class MainActivity : AppCompatActivity() {
    private val host = "appassets.androidplatform.net"
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private var banner: AdView? = null
    private var bannerDp = 0
    private var inter: InterstitialAd? = null
    private var rewarded: RewardedAd? = null
    private var docStart = false

    private val shim = """
(function(){var cb={},n=0;
window.__gbResolve=function(i,v){var r=cb[i];if(r){delete cb[i];r(v)}};
function call(f){return new Promise(function(r){var i=++n;cb[i]=r;AndroidAds[f](i)})}
window.GameBridge={isNative:true,
showBanner:function(){AndroidAds.showBanner()},
hideBanner:function(){AndroidAds.hideBanner()},
showInterstitial:function(){return call('showInterstitial')},
showRewarded:function(){return call('showRewarded')},
exitApp:function(){AndroidAds.exitApp()},
config:{adsEnabled:${GameConfig.ADS_ENABLED},interstitialEvery:${GameConfig.INTERSTITIAL_EVERY},interstitialMinGapSec:${GameConfig.INTERSTITIAL_MIN_GAP_SEC},firstInterstitialLevel:${GameConfig.FIRST_INTERSTITIAL_LEVEL}}};
})();"""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MobileAds.initialize(this) { loadInterstitial(); loadRewarded() }

        root = FrameLayout(this).apply { setBackgroundColor(0xFF0E1330.toInt()) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }

        web = WebView(this).apply {
            setBackgroundColor(0xFF0E1330.toInt())
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isLongClickable = false
            setOnLongClickListener { true }
            isHapticFeedbackEnabled = false
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
            }
            addJavascriptInterface(Bridge(), "AndroidAds")
        }
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == host) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (_: Exception) {}
                return true
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!docStart) view.evaluateJavascript(shim, null)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, shim, setOf("https://$host"))
            docStart = true
        }
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        web.loadUrl("https://$host/assets/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = js("window.dispatchEvent(new Event('gamebridge:back'))")
        })
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }
    private fun resolve(id: Int, v: Boolean) = js("window.__gbResolve($id,$v)")
    private fun dispatchBanner(h: Int) =
        js("window.dispatchEvent(new CustomEvent('gamebridge:banner',{detail:{height:$h}}))")

    // ---------- Banner ----------
    private fun showBannerUi() {
        val existing = banner
        if (existing != null) { existing.visibility = View.VISIBLE; dispatchBanner(bannerDp); return }
        val dm = resources.displayMetrics
        val v = AdView(this)
        v.adUnitId = getString(R.string.ad_banner)
        v.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(this, (dm.widthPixels / dm.density).toInt()))
        v.adListener = object : AdListener() {
            override fun onAdLoaded() {
                bannerDp = ((v.adSize?.getHeightInPixels(this@MainActivity) ?: 0) / dm.density).toInt()
                dispatchBanner(bannerDp)
            }
            override fun onAdFailedToLoad(e: LoadAdError) { bannerDp = 0; dispatchBanner(0) }
        }
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        banner = v
        v.loadAd(AdRequest.Builder().build())
    }
    private fun hideBannerUi() { banner?.visibility = View.GONE; dispatchBanner(0) }

    // ---------- Interstitial ----------
    private fun loadInterstitial() {
        InterstitialAd.load(this, getString(R.string.ad_interstitial), AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) { inter = ad }
                override fun onAdFailedToLoad(e: LoadAdError) { inter = null }
            })
    }
    private fun showInterstitialUi(id: Int) {
        val ad = inter
        if (ad == null) { resolve(id, true); loadInterstitial(); return }
        inter = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { resolve(id, true); loadInterstitial() }
            override fun onAdFailedToShowFullScreenContent(e: AdError) { resolve(id, true); loadInterstitial() }
        }
        ad.show(this)
    }

    // ---------- Rewarded ----------
    private fun loadRewarded() {
        RewardedAd.load(this, getString(R.string.ad_rewarded), AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) { rewarded = ad }
                override fun onAdFailedToLoad(e: LoadAdError) { rewarded = null }
            })
    }
    private fun showRewardedUi(id: Int) {
        val ad = rewarded
        if (ad == null) { resolve(id, false); loadRewarded(); return }
        rewarded = null
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { resolve(id, earned); loadRewarded() }
            override fun onAdFailedToShowFullScreenContent(e: AdError) { resolve(id, false); loadRewarded() }
        }
        ad.show(this) { earned = true }
    }

    inner class Bridge {
        @JavascriptInterface fun showBanner() = runOnUiThread { showBannerUi() }
        @JavascriptInterface fun hideBanner() = runOnUiThread { hideBannerUi() }
        @JavascriptInterface fun showInterstitial(id: Int) = runOnUiThread { showInterstitialUi(id) }
        @JavascriptInterface fun showRewarded(id: Int) = runOnUiThread { showRewardedUi(id) }
        @JavascriptInterface fun exitApp() = runOnUiThread { finishAffinity() }
    }

    override fun onPause() {
        js("window.dispatchEvent(new Event('gamebridge:pause'))")
        banner?.pause(); web.onPause(); super.onPause()
    }
    override fun onResume() {
        super.onResume(); web.onResume(); banner?.resume()
        js("window.dispatchEvent(new Event('gamebridge:resume'))")
    }
    override fun onDestroy() { banner?.destroy(); web.destroy(); super.onDestroy() }
}
