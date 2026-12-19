package app.letsdive.provider

import android.content.Context

/**
 * Persisted owner routing choices. AppSettings/DataStore is
 * sibling-owned with no generic setter, so these live in a dedicated
 * SharedPreferences file owned by the provider layer:
 * - trial providers explicitly enabled (default: none/off)
 * - recorded Test passes (verification gate for auto-routing)
 * - manual order override for the master sequence (empty = default)
 * No secrets are stored here; keys/account ID stay in SecureKeyStore.
 */
class ProviderRoutingStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("provider_routing", Context.MODE_PRIVATE)

    fun trialEnabledIds(): Set<String> =
        prefs.getStringSet(KEY_TRIAL, emptySet()) ?: emptySet()

    fun setTrialEnabled(providerId: String, enabled: Boolean) {
        val next = trialEnabledIds().toMutableSet()
        if (enabled) next += providerId else next -= providerId
        prefs.edit().putStringSet(KEY_TRIAL, next).apply()
    }

    fun testPassedIds(): Set<String> =
        prefs.getStringSet(KEY_TEST_PASSED, emptySet()) ?: emptySet()

    fun recordTestPass(providerId: String) {
        prefs.edit()
            .putStringSet(KEY_TEST_PASSED, testPassedIds() + providerId)
            .apply()
    }

    /** Manual order of provider IDs; empty = master sequence. */
    fun manualOrder(): List<String> =
        prefs.getString(KEY_ORDER, null)
            ?.split(",")?.filter { it.isNotBlank() } ?: emptyList()

    fun setManualOrder(order: List<String>) {
        prefs.edit().putString(KEY_ORDER, order.joinToString(",")).apply()
    }

    fun clearManualOrder() {
        prefs.edit().remove(KEY_ORDER).apply()
    }

    /** Cloud microphone owner-enabled. Default OFF. */
    fun cloudMicEnabled(): Boolean = prefs.getBoolean(KEY_CLOUD_MIC, false)
    fun setCloudMicEnabled(on: Boolean) =
        prefs.edit().putBoolean(KEY_CLOUD_MIC, on).apply()

    /** Cloud OCR for private documents owner-authorised. Default OFF. */
    fun cloudOcrEnabled(): Boolean = prefs.getBoolean(KEY_CLOUD_OCR, false)
    fun setCloudOcrEnabled(on: Boolean) =
        prefs.edit().putBoolean(KEY_CLOUD_OCR, on).apply()

    companion object {
        private const val KEY_CLOUD_MIC = "cloud_mic_enabled"
        private const val KEY_CLOUD_OCR = "cloud_ocr_enabled"
        private const val KEY_TRIAL = "trial_enabled"
        private const val KEY_TEST_PASSED = "test_passed"
        private const val KEY_ORDER = "manual_order"

        /** SecureKeyStore id for the Cloudflare account ID. */
        const val CLOUDFLARE_ACCOUNT_KEY_ID = "cloudflare-account-id"
    }
}
