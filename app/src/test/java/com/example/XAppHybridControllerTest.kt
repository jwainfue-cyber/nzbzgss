package com.example

import com.example.xapp.XAppHybridController
import com.example.xapp.XAppHybridUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class XAppHybridControllerTest {

    @Test
    fun defaultsMatchRequestedHybridSplit() {
        val state = XAppHybridUiState()
        // User requested: Mail, OTP, Password, Username manual
        assertTrue(state.manualMail)
        assertTrue(state.manualOtp)
        assertTrue(state.manualPassword)
        assertTrue(state.manualUsername)
        // User requested: Everything else automatic
        assertTrue(state.autoWelcomeAndButtons)
        assertTrue(state.autoNameAndDob)
        assertTrue(state.autoCustomizeAndSignUp)
        assertTrue(state.autoOnboardingAndPrivacy)
        assertTrue(state.humanTypoAndSpeed)
    }

    @Test
    fun rollRandomIdentity_producesAdultAgeAndDistinctName() {
        val first = XAppHybridController.rollRandomIdentity("")
        val second = XAppHybridController.rollRandomIdentity(first.name)
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)

        assertTrue(XAppHybridController.BD_NAMES.contains(first.name))
        assertTrue(XAppHybridController.BD_NAMES.contains(second.name))
        assertNotEquals(first.name, second.name)
        assertTrue((currentYear - first.year) in 21..37)
        assertTrue(first.month in 1..12)
        assertTrue(first.day in 1..28)
        assertEquals("May 14, 1999", XAppHybridController.formatDobDisplay(1999, 5, 14))
    }

    @Test
    fun startFreshRun_rollsIdentityAndClearsPause() {
        val before = XAppHybridController.state.value
        XAppHybridController.startFreshRun()
        val after = XAppHybridController.state.value

        assertTrue(after.runId > before.runId)
        assertNotEquals(before.generatedName, after.generatedName)
        assertEquals(false, after.isPaused)
    }
}
