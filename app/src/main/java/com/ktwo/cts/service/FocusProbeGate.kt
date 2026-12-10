package com.ktwo.cts.service

/** Main-thread state. A slow WMS reply must not replace a newer accessibility observation. */
internal class FocusProbeGate {
    class Ticket internal constructor(internal val observation: Long)

    private var observation = 0L
    private var checked = -1L
    private var lastStart: Long? = null
    private var inFlight: Ticket? = null

    fun observeChange() { observation++ }

    fun reset() {
        observeChange()
        lastStart = null
        // Keep the outstanding permit until its callback returns; never queue probes behind it.
    }

    fun begin(nowMs: Long): Ticket? {
        if (inFlight != null) return null
        val minInterval = if (checked == observation) 4_000L else 1_000L
        if (lastStart?.let { nowMs - it < minInterval } == true) return null
        lastStart = nowMs
        return Ticket(observation).also { inFlight = it }
    }

    fun finish(ticket: Ticket): Boolean {
        if (inFlight !== ticket) return false
        inFlight = null
        if (ticket.observation != observation) return false
        checked = observation
        return true
    }
}
