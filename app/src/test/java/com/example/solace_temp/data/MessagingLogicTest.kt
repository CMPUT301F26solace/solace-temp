package com.example.solace_temp.data

import com.example.solace_temp.models.Campsite
import com.example.solace_temp.models.MessageDeliveryStatus
import com.example.solace_temp.models.MessageType
import com.example.solace_temp.models.OwnerEntrantMessage
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.UserRole
import com.example.solace_temp.ui.screens.computeUnreadMessageCount
import com.example.solace_temp.ui.screens.deriveConversationSummaries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagingLogicTest {

    private val ownerProfile = Profile(
        deviceId = "owner-1",
        name = "Sarah Owner",
        role = UserRole.CAMPSITE_OWNER
    )

    private val entrantProfile = Profile(
        deviceId = "entrant-1",
        name = "Alex Entrant",
        role = UserRole.ENTRANT
    )

    private val otherEntrantProfile = Profile(
        deviceId = "entrant-2",
        name = "Jamie Camper",
        role = UserRole.ENTRANT
    )

    private val campsites = listOf(
        Campsite(id = "camp-1", ownerId = "owner-1", name = "Banff Alpine Sanctuary"),
        Campsite(id = "camp-2", ownerId = "owner-1", name = "Jasper Wilderness Pines")
    )

    @Test
    fun deriveConversationSummaries_groupsByThreadSortsNewestFirstAndCountsUnread() {
        val messages = listOf(
            // Thread 1 (older latest message: 2000L), 1 unread from entrant-1
            OwnerEntrantMessage(
                id = "m1",
                ownerId = "owner-1",
                ownerName = "Old Owner Name",
                entrantId = "entrant-1",
                entrantName = "",
                campsiteId = "camp-1",
                campsiteName = "",
                senderId = "owner-1",
                senderRole = UserRole.CAMPSITE_OWNER,
                messageType = MessageType.TEXT,
                messageText = "Welcome to Banff!",
                timestampMillis = 1000L,
                status = MessageDeliveryStatus.SENT
            ),
            OwnerEntrantMessage(
                id = "m2",
                ownerId = "owner-1",
                ownerName = "Sarah Owner",
                entrantId = "entrant-1",
                entrantName = "Alex Entrant",
                campsiteId = "camp-1",
                campsiteName = "Banff Alpine Sanctuary",
                senderId = "entrant-1",
                senderRole = UserRole.ENTRANT,
                messageType = MessageType.GIF,
                messageText = "Campfire",
                mediaUrl = "https://cdn.example.com/campfire.gif",
                timestampMillis = 2000L,
                status = MessageDeliveryStatus.DELIVERED
            ),
            // Thread 2 (newer latest message: 5000L), 2 unread from entrant-2, 1 read
            OwnerEntrantMessage(
                id = "m3",
                ownerId = "owner-1",
                entrantId = "entrant-2",
                campsiteId = "camp-2",
                senderId = "entrant-2",
                senderRole = UserRole.ENTRANT,
                messageType = MessageType.TEXT,
                messageText = "Is water available?",
                timestampMillis = 3000L,
                status = MessageDeliveryStatus.READ
            ),
            OwnerEntrantMessage(
                id = "m4",
                ownerId = "owner-1",
                entrantId = "entrant-2",
                campsiteId = "camp-2",
                senderId = "entrant-2",
                senderRole = UserRole.ENTRANT,
                messageType = MessageType.TEXT,
                messageText = "Following up",
                timestampMillis = 4000L,
                status = MessageDeliveryStatus.SENT
            ),
            OwnerEntrantMessage(
                id = "m5",
                ownerId = "owner-1",
                entrantId = "entrant-2",
                campsiteId = "camp-2",
                senderId = "entrant-2",
                senderRole = UserRole.ENTRANT,
                messageType = MessageType.IMAGE,
                messageText = "",
                mediaUrl = "https://cdn.example.com/site.jpg",
                timestampMillis = 5000L,
                status = MessageDeliveryStatus.DELIVERED
            ),
            // Unrelated thread for a different owner -> should be excluded
            OwnerEntrantMessage(
                id = "m6",
                ownerId = "owner-other",
                entrantId = "entrant-1",
                campsiteId = "camp-9",
                senderId = "entrant-1",
                senderRole = UserRole.ENTRANT,
                messageType = MessageType.TEXT,
                messageText = "Different owner",
                timestampMillis = 9000L,
                status = MessageDeliveryStatus.SENT
            )
        )

        val summaries = deriveConversationSummaries(
            messages = messages,
            currentProfile = ownerProfile,
            profiles = listOf(ownerProfile, entrantProfile, otherEntrantProfile),
            campsites = campsites
        )

        assertEquals(2, summaries.size)

        // Newest thread first (owner-1_entrant-2 @ 5000L)
        val newest = summaries[0]
        assertEquals("owner-1_entrant-2", newest.conversationId)
        assertEquals("Jamie Camper", newest.entrantName)
        assertEquals("Sarah Owner", newest.ownerName)
        assertEquals("Jasper Wilderness Pines", newest.campsiteName)
        assertEquals("Sent a photo", newest.lastMessage)
        assertEquals(MessageType.IMAGE, newest.lastMessageType)
        assertEquals(5000L, newest.lastTimestampMillis)
        assertEquals(2, newest.unreadCount)

        // Older thread second (owner-1_entrant-1 @ 2000L)
        val older = summaries[1]
        assertEquals("owner-1_entrant-1", older.conversationId)
        assertEquals("Alex Entrant", older.entrantName)
        assertEquals("Banff Alpine Sanctuary", older.campsiteName)
        assertEquals("Sent a GIF", older.lastMessage)
        assertEquals(MessageType.GIF, older.lastMessageType)
        assertEquals(2000L, older.lastTimestampMillis)
        assertEquals(1, older.unreadCount)
    }

    @Test
    fun deriveConversationSummaries_scopesToEntrantAndHandlesLegacyBlankSenderId() {
        val messages = listOf(
            OwnerEntrantMessage(
                id = "legacy-owner-msg",
                ownerId = "owner-1",
                ownerName = "Owner Fallback",
                entrantId = "entrant-1",
                entrantName = "Entrant Fallback",
                campsiteId = "camp-missing",
                campsiteName = "Fallback Camp",
                senderId = "",
                senderRole = UserRole.CAMPSITE_OWNER,
                messageText = "Check-in starts at 2 PM.",
                timestampMillis = 1500L,
                status = MessageDeliveryStatus.SENT
            ),
            OwnerEntrantMessage(
                id = "entrant-own-msg",
                ownerId = "owner-1",
                entrantId = "entrant-1",
                campsiteId = "camp-missing",
                senderId = "entrant-1",
                senderRole = UserRole.ENTRANT,
                messageText = "Thanks!",
                timestampMillis = 2500L,
                status = MessageDeliveryStatus.SENT
            )
        )

        val summaries = deriveConversationSummaries(
            messages = messages,
            currentProfile = entrantProfile,
            profiles = emptyList(),
            campsites = emptyList()
        )

        assertEquals(1, summaries.size)
        val summary = summaries.single()
        assertEquals("Owner Fallback", summary.ownerName)
        assertEquals("Fallback Camp", summary.campsiteName)
        assertEquals("Thanks!", summary.lastMessage)
        // Only the incoming message from the owner is unread for the entrant
        assertEquals(1, summary.unreadCount)
    }

    @Test
    fun computeUnreadMessageCount_countsOnlyIncomingUnreadForActiveRole() {
        val messages = listOf(
            // Incoming unread for entrant-1
            OwnerEntrantMessage(
                id = "1",
                ownerId = "owner-1",
                entrantId = "entrant-1",
                senderId = "owner-1",
                senderRole = UserRole.CAMPSITE_OWNER,
                status = MessageDeliveryStatus.SENT
            ),
            // Incoming already read for entrant-1
            OwnerEntrantMessage(
                id = "2",
                ownerId = "owner-1",
                entrantId = "entrant-1",
                senderId = "owner-1",
                senderRole = UserRole.CAMPSITE_OWNER,
                status = MessageDeliveryStatus.READ
            ),
            // Outgoing from entrant-1 (even if SENT, does not count as unread for entrant-1)
            OwnerEntrantMessage(
                id = "3",
                ownerId = "owner-1",
                entrantId = "entrant-1",
                senderId = "entrant-1",
                senderRole = UserRole.ENTRANT,
                status = MessageDeliveryStatus.SENT
            ),
            // Incoming unread for owner-1 from entrant-2
            OwnerEntrantMessage(
                id = "4",
                ownerId = "owner-1",
                entrantId = "entrant-2",
                senderId = "entrant-2",
                senderRole = UserRole.ENTRANT,
                status = MessageDeliveryStatus.DELIVERED
            )
        )

        assertEquals(1, computeUnreadMessageCount(messages, entrantProfile))
        assertEquals(2, computeUnreadMessageCount(messages, ownerProfile))
        assertEquals(
            0,
            computeUnreadMessageCount(
                messages,
                Profile(deviceId = "admin-1", role = UserRole.ADMIN, isAdmin = true)
            )
        )
        assertEquals(0, computeUnreadMessageCount(messages, Profile(deviceId = "")))
    }

    @Test
    fun toggleReactionMap_addsRemovesAndCleansEmptyEmojiEntries() {
        var reactions = emptyMap<String, List<String>>()

        // First user reacts with fire
        reactions = toggleReactionMap(reactions, "🔥", "user-a")
        assertEquals(listOf("user-a"), reactions["🔥"])

        // Second user reacts with fire, first user also adds heart
        reactions = toggleReactionMap(reactions, "🔥", "user-b")
        reactions = toggleReactionMap(reactions, "❤️", "user-a")
        assertEquals(listOf("user-a", "user-b"), reactions["🔥"])
        assertEquals(listOf("user-a"), reactions["❤️"])

        // First user toggles fire off -> user-b remains
        reactions = toggleReactionMap(reactions, "🔥", "user-a")
        assertEquals(listOf("user-b"), reactions["🔥"])
        assertEquals(listOf("user-a"), reactions["❤️"])

        // Second user toggles fire off -> fire key is removed completely
        reactions = toggleReactionMap(reactions, "🔥", "user-b")
        assertFalse(reactions.containsKey("🔥"))
        assertEquals(listOf("user-a"), reactions["❤️"])

        // Removing last heart cleans up map completely
        reactions = toggleReactionMap(reactions, "❤️", "user-a")
        assertTrue(reactions.isEmpty())
    }
}
