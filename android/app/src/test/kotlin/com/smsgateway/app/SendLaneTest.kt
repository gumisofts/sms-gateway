package com.smsgateway.app

import com.smsgateway.app.data.SendLane
import org.junit.Assert.assertEquals
import org.junit.Test

class SendLaneTest {
    @Test
    fun oneLanePerSimPlusRest() {
        val lanes = SendLane.forSims(listOf(5 to 0, 7 to 1), defaultSubscriptionId = 7)
        assertEquals(
            listOf(
                SendLane.Sim(5, 0, isDefault = false),
                SendLane.Sim(7, 1, isDefault = true),
                SendLane.Rest(listOf(5, 7), listOf(0, 1), hasDefault = true),
            ),
            lanes,
        )
    }

    @Test
    fun defaultNotActiveLeavesUnpinnedMessagesToRest() {
        val lanes = SendLane.forSims(listOf(5 to 0), defaultSubscriptionId = null)
        assertEquals(SendLane.Rest(listOf(5), listOf(0), hasDefault = false), lanes.last())
    }

    @Test
    fun noSimInfoIsASingleRestLane() {
        assertEquals(listOf(SendLane.Rest(emptyList(), emptyList(), hasDefault = false)), SendLane.forSims(emptyList(), 3))
    }
}
