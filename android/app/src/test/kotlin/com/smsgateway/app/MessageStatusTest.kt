package com.smsgateway.app

import com.smsgateway.app.data.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageStatusTest {
    @Test
    fun unconfirmedSendGoesOnTheWireAsSent() {
        assertEquals("sent", MessageStatus.SENT_UNCONFIRMED.wire)
        assertEquals("sent", MessageStatus.SENT.wire)
        assertEquals("delivered", MessageStatus.DELIVERED.wire)
    }
}
