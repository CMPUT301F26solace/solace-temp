package com.example.solace_temp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.solace_temp.data.AppRepository
import com.example.solace_temp.data.MockAppRepository
import com.example.solace_temp.models.Profile
import com.example.solace_temp.models.Reservation
import com.example.solace_temp.ui.screens.EntrantReservationsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test

class PastReservationsScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(vararg bookings: Reservation) {
        val repository = object : AppRepository by MockAppRepository {
            override val currentProfile = MutableStateFlow(Profile(deviceId = "me"))
            override val reservations = MutableStateFlow(bookings.toList())
        }
        compose.setContent { EntrantReservationsScreen(repository) }
    }

    @Test fun opensCompletedStayAndClosesDetails() {
        val stay = Reservation(id = "abc", entrantId = "me", campsiteName = "Jasper Camp",
            bookedDates = listOf("2020-05-10", "2020-05-11"), totalPrice = 130.0)
        show(stay, stay.copy(id = "other", entrantId = "other", campsiteName = "Other Camp"))
        compose.onNodeWithText("Past (1)").performClick()
        compose.onNodeWithText("Other Camp").assertDoesNotExist()
        compose.onNodeWithText("Jasper Camp").performClick()
        compose.onNodeWithText("Past reservation details").assertIsDisplayed()
        compose.onNodeWithText("Check-out: 2020-05-12", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Past reservation details").assertDoesNotExist()
    }

    @Test fun showsEmptyHistory() {
        show()
        compose.onNodeWithText("Past (0)").performClick()
        compose.onNodeWithText("No past reservations yet.", substring = true).assertIsDisplayed()
    }
}
