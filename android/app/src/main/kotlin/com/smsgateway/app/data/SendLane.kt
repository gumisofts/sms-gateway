package com.smsgateway.app.data

/**
 * A slice of the outbound queue that is sent independently of the others, so a rate-limited SIM
 * never holds up messages for another SIM. Lanes are disjoint: every queued message belongs to
 * exactly one lane of a set built by [forSims].
 */
sealed interface SendLane {
    /**
     * Messages for one active SIM: those naming its subscription id, those naming only its slot,
     * and, when it is the default SMS SIM, those naming neither. The subscription id wins over the
     * slot, as in `SimManager.resolveSubscriptionId`.
     */
    data class Sim(val subscriptionId: Int, val slot: Int, val isDefault: Boolean) : SendLane

    /**
     * Everything no [Sim] lane takes: a requested SIM that is not active (the send fails fast), or no
     * SIM info at all (no READ_PHONE_STATE), in which case this is the whole queue.
     */
    data class Rest(val subscriptionIds: List<Int>, val slots: List<Int>, val hasDefault: Boolean) : SendLane

    companion object {
        /** One lane per active SIM plus the [Rest] lane. [defaultSubscriptionId] is the default SMS SIM, if any. */
        fun forSims(sims: List<Pair<Int, Int>>, defaultSubscriptionId: Int?): List<SendLane> {
            val lanes = sims.map { (subscriptionId, slot) -> Sim(subscriptionId, slot, subscriptionId == defaultSubscriptionId) }
            return lanes + Rest(
                subscriptionIds = lanes.map { it.subscriptionId },
                slots = lanes.map { it.slot },
                hasDefault = lanes.any { it.isDefault },
            )
        }
    }
}
