package android.webkit

class WebSettings {

    private var jsEnabled: Boolean = false
    private var domStorage: Boolean = false
    private var blockImg: Boolean = false
    private var loadOverview: Boolean = false
    private var wideViewPort: Boolean = false
    private var ua: String? = null
    private var mixedMode: Int = MIXED_CONTENT_NEVER_ALLOW

    fun setJavaScriptEnabled(flag: Boolean) { jsEnabled = flag }
    fun getJavaScriptEnabled(): Boolean = jsEnabled
    fun setJavaScriptCanOpenWindowsAutomatically(flag: Boolean) {}
    fun setDomStorageEnabled(flag: Boolean) { domStorage = flag }
    fun getDomStorageEnabled(): Boolean = domStorage
    fun setDatabaseEnabled(flag: Boolean) {}
    fun setUserAgentString(ua: String?) { this.ua = ua }
    fun getUserAgentString(): String? = ua
    fun setLoadWithOverviewMode(flag: Boolean) { loadOverview = flag }
    fun getLoadWithOverviewMode(): Boolean = loadOverview
    fun setUseWideViewPort(flag: Boolean) { wideViewPort = flag }
    fun getUseWideViewPort(): Boolean = wideViewPort
    fun setLoadsImagesAutomatically(flag: Boolean) {}
    fun setBlockNetworkImage(flag: Boolean) { blockImg = flag }
    fun getBlockNetworkImage(): Boolean = blockImg
    fun setMediaPlaybackRequiresUserGesture(flag: Boolean) {}
    fun setCacheMode(mode: Int) {}
    fun setMixedContentMode(mode: Int) { mixedMode = mode }
    fun getMixedContentMode(): Int = mixedMode
    fun setAllowFileAccess(flag: Boolean) {}
    fun setAllowContentAccess(flag: Boolean) {}
    fun setAllowFileAccessFromFileURLs(flag: Boolean) {}
    fun setAllowUniversalAccessFromFileURLs(flag: Boolean) {}
    fun setBlockNetworkLoads(flag: Boolean) {}
    fun setBuiltInZoomControls(flag: Boolean) {}
    fun setDisplayZoomControls(flag: Boolean) {}
    fun setSupportZoom(flag: Boolean) {}
    fun setTextZoom(zoom: Int) {}
    fun setDefaultTextEncodingName(encoding: String) {}
    fun setSupportMultipleWindows(flag: Boolean) {}
    fun setJavaScriptCanOpenWindowsAutomatically() {}

    companion object {
        const val LOAD_DEFAULT = -1
        const val LOAD_NORMAL = 0
        const val LOAD_CACHE_ELSE_NETWORK = 1
        const val LOAD_NO_CACHE = 2
        const val LOAD_CACHE_ONLY = 3
        const val MIXED_CONTENT_NEVER_ALLOW = 0
        const val MIXED_CONTENT_ALWAYS_ALLOW = 1
        const val MIXED_CONTENT_COMPATIBILITY_MODE = 2
    }
}
