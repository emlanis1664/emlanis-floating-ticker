package com.emlanis.floatingticker

import java.util.concurrent.CopyOnWriteArraySet

object TickerState {
    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var latestRates: ScrapedRates? = null
        private set

    private val listeners = CopyOnWriteArraySet<(Boolean, ScrapedRates?) -> Unit>()

    fun addListener(listener: (Boolean, ScrapedRates?) -> Unit) {
        listeners.add(listener)
        listener(isRunning, latestRates)
    }

    fun removeListener(listener: (Boolean, ScrapedRates?) -> Unit) {
        listeners.remove(listener)
    }

    fun updateRunning(running: Boolean) {
        isRunning = running
        notifyListeners()
    }

    fun updateRates(rates: ScrapedRates) {
        latestRates = rates
        notifyListeners()
    }

    private fun notifyListeners() {
        val running = isRunning
        val rates = latestRates
        for (listener in listeners) {
            listener(running, rates)
        }
    }
}
