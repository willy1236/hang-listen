package dev.willy1236.hanglisten

/** The last reported balance and the positive changes observed during this broadcast. */
data class ChannelPoints(val balance: Long, val earned: Long, val name: String = DEFAULT_POINTS_NAME)

internal const val DEFAULT_POINTS_NAME = "忠誠點數"

internal class TwitchPointsLedger {
    enum class Reason { WATCH, BONUS }
    data class Change(val old: Long, val new: Long, val reason: Reason) {
        val delta get() = new - old
    }

    private class Broadcast(val id: String) {
        var points: ChannelPoints? = null
        var name = DEFAULT_POINTS_NAME
        var bonusPending = false
        val claimed = LinkedHashSet<String>()
    }

    private val broadcasts = mutableMapOf<String, Broadcast>()

    fun retain(channels: Set<String>) {
        broadcasts.keys.retainAll(channels)
    }

    /** Returns true for a different broadcast from the one previously observed. */
    fun startBroadcast(channel: String, broadcastId: String): Boolean {
        val previous = broadcasts[channel]
        if (previous?.id == broadcastId) return false
        broadcasts[channel] = Broadcast(broadcastId)
        return previous != null
    }

    fun observe(channel: String, rawBalance: Any?): Change? {
        val value = when (rawBalance) {
            is Int -> rawBalance.toLong()
            is Long -> rawBalance
            else -> return null
        }
        if (value !in 0L..Int.MAX_VALUE.toLong()) return null
        val broadcast = broadcasts[channel] ?: return null
        val previous = broadcast.points
        if (previous == null) {
            broadcast.points = ChannelPoints(value, 0, broadcast.name)
            broadcast.bonusPending = false
            return null
        }
        if (previous.balance == value) return null

        val increase = (value - previous.balance).coerceAtLeast(0)
        broadcast.points = ChannelPoints(value, previous.earned + increase, broadcast.name)
        val bonus = broadcast.bonusPending && increase > 0
        if (bonus) broadcast.bonusPending = false
        return Change(previous.balance, value, if (bonus) Reason.BONUS else Reason.WATCH)
    }

    fun setName(channel: String, rawName: Any?) {
        val broadcast = broadcasts[channel] ?: return
        val name = (rawName as? String)?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_POINTS_NAME
        if (broadcast.name == name) return
        broadcast.name = name
        broadcast.points = broadcast.points?.copy(name = name)
    }

    fun name(channel: String): String = broadcasts[channel]?.name ?: DEFAULT_POINTS_NAME

    fun recordClaim(channel: String, claimId: String) {
        val broadcast = broadcasts[channel] ?: return
        if (!broadcast.claimed.add(claimId)) return
        if (broadcast.claimed.size > 64) broadcast.claimed.remove(broadcast.claimed.first())
        broadcast.bonusPending = true
    }

    fun wasClaimed(channel: String, claimId: String): Boolean =
        broadcasts[channel]?.claimed?.contains(claimId) == true

    fun selectedBalances(selected: Set<String>): Map<String, ChannelPoints> = buildMap {
        for (channel in selected) {
            broadcasts[channel]?.points?.let { put(channel, it) }
        }
    }
}
