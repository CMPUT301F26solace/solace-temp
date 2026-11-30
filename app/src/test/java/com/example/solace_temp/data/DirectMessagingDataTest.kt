package com.example.solace_temp.data

import com.example.solace_temp.BuildConfig
import com.example.solace_temp.models.ConversationSummary
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.ReservationStatus
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.models.buildConversationId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectMessagingDataTest {

    @Test
    fun buildConfigFields_areExposed() {
        assertNotNull(BuildConfig.KLIPY_API_KEY)
        assertNotNull(BuildConfig.CLOUDINARY_CLOUD_NAME)
        assertNotNull(BuildConfig.CLOUDINARY_UPLOAD_PRESET)
        assertTrue(BuildConfig.KLIPY_API_KEY.isNotBlank())
        assertEquals("ma5o8a74", BuildConfig.CLOUDINARY_CLOUD_NAME)
        assertEquals("solace_photos", BuildConfig.CLOUDINARY_UPLOAD_PRESET)
    }

    @Test
    fun ownerEntrantMessage_preservesLegacyDefaultsAndDeterministicConversationId() {
        val legacyMsg = OwnerEntrantMessage(
            id = "legacy-1",
            ownerId = "owner-A",
            ownerName = "Owner A",
            entrantId = "entrant-B",
            entrantName = "Entrant B",
            campsiteId = "camp-1",
            campsiteName = "Camp One",
            reservationId = "res-1",
            reservationStatus = ReservationStatus.ACTIVE,
            messageText = "Hello",
            status = MessageDeliveryStatus.SENT
        )

        assertEquals("", legacyMsg.conversationId)
        assertEquals("owner-A_entrant-B", legacyMsg.effectiveConversationId())
        assertEquals("owner-A_entrant-B", buildConversationId("owner-A", "entrant-B"))
        assertEquals("owner-A", legacyMsg.effectiveSenderId())
        assertEquals(MessageType.TEXT, legacyMsg.messageType)
        assertNull(legacyMsg.mediaUrl)
        assertNull(legacyMsg.mediaPreviewUrl)
        assertTrue(legacyMsg.reactions.isEmpty())
        assertTrue(legacyMsg.hasReservationContext)
    }

    @Test
    fun conversationSummary_defaultsAndFieldsWork() {
        val summary = ConversationSummary(
            conversationId = "owner-1_entrant-1",
            ownerId = "owner-1",
            ownerName = "John",
            entrantId = "entrant-1",
            entrantName = "Alex",
            campsiteId = "camp-1",
            campsiteName = "Banff",
            lastMessage = "Sent a GIF",
            lastMessageType = MessageType.GIF,
            lastTimestampMillis = 123456L,
            unreadCount = 2
        )

        assertEquals("owner-1_entrant-1", summary.conversationId)
        assertEquals(MessageType.GIF, summary.lastMessageType)
        assertEquals(2, summary.unreadCount)
    }

    @Test
    fun mockRepository_sendDirectMessage_supportsTextGifImageAndValidation() {
        var textResult: Result<OwnerEntrantMessage>? = null
        MockAppRepository.sendDirectMessage(
            ownerId = "owner-test-1",
            ownerName = "Owner Test",
            entrantId = "entrant-test-1",
            entrantName = "Entrant Test",
            senderId = "entrant-test-1",
            senderRole = UserRole.ENTRANT,
            campsiteId = "camp-1",
            campsiteName = "Tunnel Mountain",
            reservationId = "",
            messageType = MessageType.TEXT,
            messageText = "Is firewood included?"
        ) { textResult = it }

        val sentText = textResult?.getOrNull()
        assertNotNull(sentText)
        assertEquals("owner-test-1_entrant-test-1", sentText?.conversationId)
        assertEquals(MessageDeliveryStatus.SENT, sentText?.status)
        assertFalse(sentText?.hasReservationContext ?: true)

        var gifResult: Result<OwnerEntrantMessage>? = null
        MockAppRepository.sendDirectMessage(
            ownerId = "owner-test-1",
            ownerName = "Owner Test",
            entrantId = "entrant-test-1",
            entrantName = "Entrant Test",
            senderId = "owner-test-1",
            senderRole = UserRole.CAMPSITE_OWNER,
            campsiteId = "camp-1",
            campsiteName = "Tunnel Mountain",
            messageType = MessageType.GIF,
            mediaUrl = "https://cdn.example.com/full.gif",
            mediaPreviewUrl = "https://cdn.example.com/sm.gif"
        ) { gifResult = it }

        val sentGif = gifResult?.getOrNull()
        assertNotNull(sentGif)
        assertEquals(MessageType.GIF, sentGif?.messageType)
        assertEquals("https://cdn.example.com/full.gif", sentGif?.mediaUrl)

        var emptyTextError: Result<OwnerEntrantMessage>? = null
        MockAppRepository.sendDirectMessage(
            ownerId = "owner-test-1",
            ownerName = "Owner Test",
            entrantId = "entrant-test-1",
            entrantName = "Entrant Test",
            senderId = "entrant-test-1",
            senderRole = UserRole.ENTRANT,
            campsiteId = "camp-1",
            campsiteName = "Tunnel Mountain",
            messageType = MessageType.TEXT,
            messageText = "   "
        ) { emptyTextError = it }

        assertTrue(emptyTextError?.isFailure == true)
    }

    @Test
    fun mockRepository_toggleReactionAndMarkConversationRead() {
        var sentMessage: OwnerEntrantMessage? = null
        MockAppRepository.sendDirectMessage(
            ownerId = "owner-react-1",
            ownerName = "Owner React",
            entrantId = "entrant-react-1",
            entrantName = "Entrant React",
            senderId = "owner-react-1",
            senderRole = UserRole.CAMPSITE_OWNER,
            campsiteId = "camp-1",
            campsiteName = "Camp One",
            messageType = MessageType.TEXT,
            messageText = "Welcome!"
        ) { sentMessage = it.getOrNull() }

        val msgId = sentMessage!!.id
        val convId = sentMessage!!.conversationId

        MockAppRepository.toggleMessageReaction(msgId, "🔥", "entrant-react-1")
        MockAppRepository.toggleMessageReaction(msgId, "🔥", "owner-react-1")
        var updated = MockAppRepository.ownerEntrantMessages.value.first { it.id == msgId }
        assertEquals(listOf("entrant-react-1", "owner-react-1"), updated.reactions["🔥"])

        MockAppRepository.toggleMessageReaction(msgId, "🔥", "entrant-react-1")
        MockAppRepository.toggleMessageReaction(msgId, "🔥", "owner-react-1")
        updated = MockAppRepository.ownerEntrantMessages.value.first { it.id == msgId }
        assertFalse(updated.reactions.containsKey("🔥"))

        // Reader is the sender -> should remain SENT
        MockAppRepository.markConversationRead(convId, readerId = "owner-react-1")
        updated = MockAppRepository.ownerEntrantMessages.value.first { it.id == msgId }
        assertEquals(MessageDeliveryStatus.SENT, updated.status)

        // Reader is the recipient -> should become READ
        MockAppRepository.markConversationRead(convId, readerId = "entrant-react-1")
        updated = MockAppRepository.ownerEntrantMessages.value.first { it.id == msgId }
        assertEquals(MessageDeliveryStatus.READ, updated.status)
    }
}
