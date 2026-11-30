package com.example.solace_temp

import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.Lottery
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.UserRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EntrantProfileDeletionTest {

    private lateinit var originalProfile: Profile
    private var originalLot01: Lottery? = null

    @Before
    fun resetMockState() {
        originalProfile = MockAppRepository.currentProfile.value
        originalLot01 = MockAppRepository.lotteries.value.firstOrNull { it.id == "lot-01" }
        MockAppRepository.updateProfile(
            Profile(
                deviceId = "8F92-A104",
                name = "Alex Morgan",
                email = "alex.morgan@ualberta.ca",
                phone = "(780) 555-0142",
                role = UserRole.ENTRANT,
                isAdmin = true
            )
        )
        MockAppRepository.updateLottery(
            Lottery(
                id = "lot-01",
                campsiteIds = listOf("camp-banff-01"),
                ownerId = "8F92-A104",
                maxWinners = 5,
                waitlistCapacity = 100,
                waitingListEntrantIds = listOf("8F92-A104", "user-2", "user-3"),
                waitlistJoinedAtMillis = mapOf(
                    "8F92-A104" to 1_700_000_000_000L,
                    "user-2" to 1_700_000_100_000L,
                    "user-3" to 1_700_000_200_000L
                )
            )
        )
    }

    @After
    fun restoreMockState() {
        MockAppRepository.updateProfile(originalProfile)
        originalLot01?.let { MockAppRepository.updateLottery(it) }
    }

    @Test
    fun deleteEntrantProfile_removesProfileFromProfilesList() {
        var deletionResult: Result<Unit>? = null

        MockAppRepository.deleteEntrantProfile("8F92-A104") { result ->
            deletionResult = result
        }

        assertTrue(deletionResult?.isSuccess == true)
        assertFalse(MockAppRepository.profiles.value.any { it.deviceId == "8F92-A104" })
    }

    @Test
    fun deleteEntrantProfile_removesEntrantFromAllActiveWaitingLists() {
        MockAppRepository.createLottery(
            Lottery(
                id = "lot-02",
                campsiteIds = listOf("camp-hinton-02"),
                ownerId = "8F92-A104",
                maxWinners = 2,
                waitingListEntrantIds = listOf("8F92-A104", "user-4"),
                waitlistJoinedAtMillis = mapOf("8F92-A104" to 1_700_000_500_000L)
            )
        )

        MockAppRepository.deleteEntrantProfile("8F92-A104") {}

        val lot01 = MockAppRepository.lotteries.value.first { it.id == "lot-01" }
        val lot02 = MockAppRepository.lotteries.value.first { it.id == "lot-02" }

        assertFalse("8F92-A104" in lot01.waitingListEntrantIds)
        assertFalse("8F92-A104" in lot01.waitlistJoinedAtMillis)
        assertEquals(listOf("user-2", "user-3"), lot01.waitingListEntrantIds)

        assertFalse("8F92-A104" in lot02.waitingListEntrantIds)
        assertFalse("8F92-A104" in lot02.waitlistJoinedAtMillis)
        assertEquals(listOf("user-4"), lot02.waitingListEntrantIds)
    }

    @Test
    fun deleteEntrantProfile_resetsCurrentProfileSessionState() {
        MockAppRepository.deleteEntrantProfile("8F92-A104") {}

        val current = MockAppRepository.currentProfile.value
        assertEquals("8F92-A104", current.deviceId)
        assertEquals("", current.name)
        assertEquals("", current.email)
        assertEquals("", current.phone)
        assertEquals(UserRole.ENTRANT, current.role)
        assertFalse(current.isAdmin)
    }

    @Test
    fun deleteEntrantProfile_doesNotClearSessionWhenDeletingDifferentProfileId() {
        MockAppRepository.deleteEntrantProfile("other-entrant-99") {}

        val current = MockAppRepository.currentProfile.value
        assertEquals("8F92-A104", current.deviceId)
        assertEquals("Alex Morgan", current.name)
        assertTrue(current.isAdmin)
    }
}