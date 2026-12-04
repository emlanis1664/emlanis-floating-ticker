package com.emlanis.floatingticker

import org.json.JSONObject

data class ScrapedRates(
    val btcRate: String?,
    val ethRate: String?,
    val loginRequired: Boolean
) {
    val btcNumeric: Double?
        get() = parseNumber(btcRate)

    val ethNumeric: Double?
        get() = parseNumber(ethRate)

    companion object {
        private fun parseNumber(value: String?): Double? {
            if (value.isNullOrBlank()) return null
            val cleaned = value.replace(Regex("[^0-9.]"), "")
            return cleaned.toDoubleOrNull()
        }
    }
}

object RateScraper {

    /**
     * Extracts BTC and ETH NGN-per-USDT rates from the rendered emlanis.com DOM.
     * Targets the "USDT rate" section first and falls back to the full page text.
     */
    const val EXTRACT_JS = """
        (function() {
            try {
                var text = (document.body && document.body.innerText) ? document.body.innerText : '';
                var idx = text.search(/USDT\s*rate/i);
                var scope = idx >= 0 ? text.slice(idx, idx + 700) : text;

                var btcRegex = /\bBTC\b[\s\S]{0,40}?([₦N]?\s*[\d,]+(?:\.\d+)?)\s*per\s*USDT/i;
                var ethRegex = /\bETH\b[\s\S]{0,40}?([₦N]?\s*[\d,]+(?:\.\d+)?)\s*per\s*USDT/i;

                var btcMatch = scope.match(btcRegex) || text.match(btcRegex);
                var ethMatch = scope.match(ethRegex) || text.match(ethRegex);

                var btcVal = btcMatch ? btcMatch[1].replace(/\s+/g, '') : null;
                var ethVal = ethMatch ? ethMatch[1].replace(/\s+/g, '') : null;

                var looksLikeLogin = !btcVal && !ethVal &&
                    (/login\s*required|sign\s*in|log\s*in|password/i.test(text) || !!document.querySelector('input[type="password"]'));

                return JSON.stringify({
                    btc: btcVal,
                    eth: ethVal,
                    login: looksLikeLogin
                });
            } catch (e) {
                return JSON.stringify({ btc: null, eth: null, login: false });
            }
        })();
    """

    fun parseResult(rawEvalResult: String?): ScrapedRates {
        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") {
            return ScrapedRates(null, null, false)
        }
        return try {
            // WebView.evaluateJavascript wraps JSON string output in quotes and escapes it.
            val unwrapped = if (rawEvalResult.startsWith("\"") && rawEvalResult.endsWith("\"")) {
                JSONObject("{\"v\":$rawEvalResult}").getString("v")
            } else {
                rawEvalResult
            }
            val json = JSONObject(unwrapped)
            val btc = json.optString("btc", "").takeIf { it.isNotBlank() && it != "null" }?.let(::formatNaira)
            val eth = json.optString("eth", "").takeIf { it.isNotBlank() && it != "null" }?.let(::formatNaira)
            val login = json.optBoolean("login", false)
            ScrapedRates(btc, eth, login)
        } catch (_: Exception) {
            ScrapedRates(null, null, false)
        }
    }

    private fun formatNaira(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("₦") -> trimmed
            trimmed.startsWith("N", ignoreCase = true) -> "₦${trimmed.substring(1)}"
            else -> "₦$trimmed"
        }
    }
}
