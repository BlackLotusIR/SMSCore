package com.smscore.guard

/**
 * V1.6: one-to-one SMS conversations that ended up holding messages to or from more than one number.
 *
 * Up to V1.5 a new message got its conversation id from Android's getOrCreateThreadId. On the owner's
 * phone that call gave two different new numbers the same conversation, so the second "new message"
 * was filed with the first and later replies went to both. SMS Core now lets the SMS store file each
 * message by its own address (as it does for received SMS), and these helpers find and check the
 * conversations that were already mixed, so they can be separated again.
 */
object ThreadSplit {
    /** The different numbers among [addresses] (the same number written differently counts once), in first-seen order. */
    fun distinctNumbers(addresses: List<String>): List<String> {
        val out = ArrayList<String>()
        for (a in addresses) {
            val t = a.trim()
            if (t.isEmpty()) continue
            if (out.none { PhoneNumbers.same(it, t) }) out += t
        }
        return out
    }

    /**
     * True when a conversation should be separated: it has SMS with two or more different numbers and
     * no MMS. A real group conversation is MMS, so it is never treated as mixed.
     */
    fun isMixed(smsAddresses: List<String>, hasMms: Boolean): Boolean =
        !hasMms && distinctNumbers(smsAddresses).size > 1

    /** Index in [numbers] of the entry that is the same number as [address], or -1. */
    fun groupOf(address: String, numbers: List<String>): Int = numbers.indexOfFirst { PhoneNumbers.same(it, address) }

    /** True when every address in a conversation is the same number as [address]. An empty conversation counts as true. */
    fun onlyNumber(conversationAddresses: List<String>, address: String): Boolean =
        conversationAddresses.all { it.isBlank() || PhoneNumbers.same(it, address) }

    /**
     * Checks where separated copies landed: [landing] maps each number to the conversation its copies
     * went to. Separation worked only when no two numbers share a conversation.
     */
    fun landedSeparately(landing: Map<String, Long>): Boolean {
        val ids = landing.values.filter { it > 0 }
        return ids.size == landing.size && ids.toSet().size == ids.size
    }
}
