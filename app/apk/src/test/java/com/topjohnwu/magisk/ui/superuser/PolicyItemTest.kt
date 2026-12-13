package com.topjohnwu.magisk.ui.superuser

import com.topjohnwu.magisk.core.model.su.SuPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyItemTest {
    private fun item(value: Int) = PolicyItem(1, "sample", "Sample", false, value, true, true)

    @Test
    fun displaysOnlyTheFourKnownStates() {
        for (code in listOf(SuPolicy.QUERY, SuPolicy.DENY)) {
            assertTrue(item(code).isKnown)
            assertFalse(item(code).isEnabled)
        }
        assertTrue(item(SuPolicy.ALLOW).isEnabled)
        assertFalse(item(SuPolicy.ALLOW).isRestricted)
        assertTrue(item(SuPolicy.RESTRICT).isEnabled)
        assertTrue(item(SuPolicy.RESTRICT).isRestricted)
    }

    @Test
    fun unknownValuesAreNeverShownAsEnabled() {
        for (code in listOf(-1, 4, Int.MAX_VALUE)) {
            assertFalse(item(code).isKnown)
            assertFalse(item(code).isEnabled)
            assertFalse(item(code).isRestricted)
        }
    }
}
