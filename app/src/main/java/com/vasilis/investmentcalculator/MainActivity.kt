package com.vasilis.investmentcalculator

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.vasilis.investmentcalculator.ui.theme.InvestmentCalculatorTheme
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "AppOpenAd"
        private const val KEY_SHOW_ADS = "key_show_ads"
        private const val KEY_HAS_CHOSEN_ADS = "key_has_chosen_ads"

        // Google's official App Open test ad unit ID.
        private const val TEST_AD_UNIT_ID =
            "ca-app-pub-3940256099942544/9257395921"

        // Your real App Open ad unit ID.
        private const val RELEASE_AD_UNIT_ID =
            "ca-app-pub-3707930885555910/9364900764"

        // App Open ads expire after 4 hours.
        private const val AD_EXPIRY_MS = 4 * 60 * 60 * 1000L

        private var isMobileAdsInitialized by mutableStateOf(false)
        private var isInitializingAds = false
    }

    private var appOpenAd: AppOpenAd? = null
    private var adLoadTime = 0L

    private var isLoadingAd = false
    private var isShowingAd = false
    private lateinit var consentInformation: ConsentInformation
    private var consentRequested = false
    private var retryConsentOnForeground = false
    private var canRequestAds by mutableStateOf(false)
    private var privacyOptionsRequired by mutableStateOf(false)
    private var consentFlowInProgress by mutableStateOf(false)
    private var adLoadGeneration = 0

    private var isAppForeground = false

    // Prevents another ad from appearing during the same foreground session.
    private var hasShownAdThisForeground = false

    var showAds by mutableStateOf(true)
    var hasChosenAdsPreference by mutableStateOf(false)

    private val appOpenAdUnitId: String
        get() = if (BuildConfig.DEBUG) {
            TEST_AD_UNIT_ID
        } else {
            RELEASE_AD_UNIT_ID
        }

    /**
     * Observes the whole app's lifecycle rather than Activity onResume().
     * Showing or dismissing an ad must not trigger another ad immediately.
     */
    private val appLifecycleObserver = object : DefaultLifecycleObserver {

        override fun onStart(owner: LifecycleOwner) {
            // The app has entered the foreground.
            isAppForeground = true
            if (isShowingAd) return
            hasShownAdThisForeground = false

            if (retryConsentOnForeground && showAds) {
                requestConsent()
            }

            if (isMobileAdsInitialized && showAds) {
                if (isAdAvailable()) {
                    showAppOpenAd()
                } else {
                    loadAppOpenAd()
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            // The app has gone into the background.
            isAppForeground = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            showAds = savedInstanceState.getBoolean(KEY_SHOW_ADS, true)
            hasChosenAdsPreference = savedInstanceState.getBoolean(KEY_HAS_CHOSEN_ADS, false)
        }

        AnalyticsHelper.init(applicationContext)
        consentInformation = UserMessagingPlatform.getConsentInformation(applicationContext)

        // Register once to observe app-level foreground/background changes.
        ProcessLifecycleOwner.get().lifecycle
            .addObserver(appLifecycleObserver)

        // Your existing Compose UI.
        setContent {
            InvestmentCalculatorTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (BuildConfig.DEBUG && !hasChosenAdsPreference) {
                        DebugAdChoiceScreen(
                            showAds = showAds,
                            onShowAdsChanged = { showAds = it },
                            onContinueClicked = {
                                hasChosenAdsPreference = true
                            }
                        )
                    } else {
                        LaunchedEffect(showAds) {
                            if (showAds) requestConsent()
                        }
                        val adsReady = showAds && canRequestAds && isMobileAdsInitialized &&
                            !consentFlowInProgress
                        LaunchedEffect(adsReady) {
                            if (adsReady) loadAppOpenAd()
                        }
                        InvestmentCalculatorScreen(
                            showAds = adsReady,
                            onPrivacyOptionsClicked = if (privacyOptionsRequired) {
                                ::showPrivacyOptions
                            } else {
                                null
                            },
                            privacyOptionsEnabled = !consentFlowInProgress
                        )
                    }
                }
            }
        }
    }

    private fun requestConsent() {
        if (consentFlowInProgress || isFinishing || isDestroyed) return
        if (consentRequested && !retryConsentOnForeground) return
        consentRequested = true
        retryConsentOnForeground = false
        consentFlowInProgress = true
        invalidateAppOpenAd()

        consentInformation.requestConsentInfoUpdate(
            this,
            ConsentRequestParameters.Builder().build(),
            ::loadRequiredConsentForm,
            { error ->
                Log.w(TAG, "Consent update failed: ${error.message}")
                retryConsentOnForeground = true
                finishConsentFlow()
            }
        )
    }

    private fun loadRequiredConsentForm() {
        if (isFinishing || isDestroyed) return
        if (consentInformation.consentStatus != ConsentInformation.ConsentStatus.REQUIRED) {
            finishConsentFlow()
            return
        }
        if (!consentInformation.isConsentFormAvailable) {
            finishStartupConsentForm("Required consent form is unavailable")
            return
        }

        UserMessagingPlatform.loadConsentForm(
            this,
            { form ->
                lifecycleScope.launch {
                    lifecycle.withResumed {
                        if (!isFinishing) {
                            form.show(this@MainActivity) { error ->
                                finishStartupConsentForm(error?.message)
                            }
                        }
                    }
                }
            },
            { error -> finishStartupConsentForm(error.message) }
        )
    }

    private fun finishStartupConsentForm(errorMessage: String?) {
        errorMessage?.let { Log.w(TAG, "Consent form failed: $it") }
        retryConsentOnForeground = errorMessage != null
        finishConsentFlow()
    }

    private fun showPrivacyOptions() {
        if (consentFlowInProgress || isFinishing || isDestroyed) return
        consentFlowInProgress = true
        invalidateAppOpenAd()
        UserMessagingPlatform.showPrivacyOptionsForm(this) { error ->
            error?.let { Log.w(TAG, "Privacy options form failed: ${it.message}") }
            finishConsentFlow()
        }
    }

    private fun invalidateAppOpenAd() {
        appOpenAd = null
        adLoadGeneration++
        isLoadingAd = false
    }

    private fun finishConsentFlow() {
        if (isFinishing || isDestroyed) return
        consentFlowInProgress = false
        updateAdEligibility()
    }

    private fun updateAdEligibility() {
        canRequestAds = consentInformation.canRequestAds()
        privacyOptionsRequired = consentInformation.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (!showAds || !canRequestAds || isMobileAdsInitialized || isInitializingAds) return
        isInitializingAds = true
        val mainExecutor = ContextCompat.getMainExecutor(applicationContext)
        MobileAds.initialize(applicationContext) {
            mainExecutor.execute {
                isInitializingAds = false
                isMobileAdsInitialized = true
            }
        }
    }

    /**
     * Preloads for a future foreground transition. Loading never interrupts input.
     */
    private fun loadAppOpenAd() {
        if (!showAds || !canRequestAds || consentFlowInProgress) return
        if (!isMobileAdsInitialized) return
        if (isLoadingAd) return
        if (isAdAvailable()) return

        isLoadingAd = true
        val loadGeneration = adLoadGeneration

        val request = AdRequest.Builder().build()

        AppOpenAd.load(
            applicationContext,
            appOpenAdUnitId,
            request,
            object : AppOpenAd.AppOpenAdLoadCallback() {

                override fun onAdLoaded(ad: AppOpenAd) {
                    Log.d(TAG, "App Open ad loaded")

                    if (isDestroyed || loadGeneration != adLoadGeneration) return
                    appOpenAd = ad
                    adLoadTime = System.currentTimeMillis()
                    isLoadingAd = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (isDestroyed || loadGeneration != adLoadGeneration) return
                    Log.e(TAG, "Failed to load App Open ad: ${error.message}")

                    isLoadingAd = false
                    appOpenAd = null
                }
            }
        )
    }

    /**
     * Shows at most one App Open ad per foreground session.
     */
    private fun showAppOpenAd() {
        if (!showAds || !canRequestAds || consentFlowInProgress) return
        if (!isAppForeground) return
        if (isShowingAd) return
        if (hasShownAdThisForeground) return
        if (isFinishing || isDestroyed) return

        val ad = appOpenAd

        if (ad == null || !isAdAvailable()) {
            loadAppOpenAd()
            return
        }

        // Mark it as shown BEFORE displaying it, preventing lifecycle
        // callbacks from causing another ad to appear.
        hasShownAdThisForeground = true
        isShowingAd = true
        appOpenAd = null

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {

            override fun onAdShowedFullScreenContent() {
                Log.d(TAG, "App Open ad displayed")
            }

            override fun onAdDismissedFullScreenContent() {
                Log.d(TAG, "App Open ad dismissed")

                isShowingAd = false

                // Prepare the next ad, but do not display it immediately.
                // It can be displayed on the next genuine app foreground.
                loadAppOpenAd()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Log.e(TAG, "Failed to show App Open ad: ${error.message}")

                isShowingAd = false
                loadAppOpenAd()
            }
        }

        ad.show(this)
    }

    /**
     * Checks that the loaded ad exists and has not expired.
     */
    private fun isAdAvailable(): Boolean {
        val ad = appOpenAd ?: return false

        if (System.currentTimeMillis() - adLoadTime >= AD_EXPIRY_MS) {
            appOpenAd = null
            return false
        }

        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHOW_ADS, showAds)
        outState.putBoolean(KEY_HAS_CHOSEN_ADS, hasChosenAdsPreference)
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle
            .removeObserver(appLifecycleObserver)

        super.onDestroy()
    }
}
