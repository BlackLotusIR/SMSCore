package com.smscore.guard

/** One existing message evaluated during a dry run. */
data class SimulatedItem<T>(val item: T, val decision: Decision)

data class SimulationReport<T>(
    val total: Int,
    val wouldQuarantine: List<SimulatedItem<T>>,
    /** A quarantine rule matched, but OTP/contact protection kept the message. */
    val protected: List<SimulatedItem<T>>,
    val keptByAllowRule: Int,
    val errors: Int,
    val perRule: Map<Long, Int>,
)

/**
 * Dry run over existing messages. Pure function: it never changes anything,
 * the caller decides what (if anything) to apply after the user confirms.
 */
fun <T> simulate(engine: GuardEngine, items: List<T>, toMessage: (T) -> GuardMessage): SimulationReport<T> {
    val quarantine = ArrayList<SimulatedItem<T>>()
    val protected = ArrayList<SimulatedItem<T>>()
    var allow = 0
    var errors = 0
    val perRule = HashMap<Long, Int>()
    for (item in items) {
        val d = engine.decide(toMessage(item), Mode.HISTORY)
        when {
            d.error != null -> errors++
            d.quarantined -> quarantine += SimulatedItem(item, d)
            d.protectedBy != null -> protected += SimulatedItem(item, d)
            d.ruleId != null -> allow++
        }
        if (d.ruleId != null && d.protectedBy == null) perRule.merge(d.ruleId, 1, Int::plus)
    }
    return SimulationReport(items.size, quarantine, protected, allow, errors, perRule)
}
