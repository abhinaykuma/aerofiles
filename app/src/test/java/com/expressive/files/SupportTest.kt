package com.expressive.files

import com.expressive.files.data.Support
import com.expressive.files.data.FileManagerUiState
import org.junit.Assert.*
import org.junit.Test

class SupportTest {
    @Test fun paymentRequiresConfiguredRecipientAndPositiveAmount() {
        assertNull(Support.upiLink("", "Dev", "99"))
        assertNull(Support.upiLink("demo@bank", "", "99"))
        assertNull(Support.upiLink("demo@bank&pa=other@bank", "Dev", "99"))
        for (amount in listOf("", "-10", "0", "0.00", "2.005", "1e3", "20&pa=evil")) {
            assertNull(Support.upiLink("demo@bank", "Dev", amount))
        }
    }

    @Test fun upiPresentsOnlyTheSelectedAmountAndEscapedRecipient() {
        assertEquals("upi://pay?pa=demo%40bank&pn=Dev%20%26%20Co&am=49.50&cu=INR&tn=AeroFiles",
            Support.upiLink("demo@bank", "Dev & Co", "49.5"))
        for (amount in listOf("49", "99", "199", "499")) {
            assertTrue(requireNotNull(Support.upiLink("demo@bank", "Dev", amount)).contains("&am=$amount.00&"))
        }
    }

    @Test fun contributionUsesTheDesignatedRecipient() {
        val link = requireNotNull(Support.upiLink(Support.upiId, Support.payee, "99"))
        assertEquals("upi://pay?pa=vivekme9099-1%40okaxis&pn=Abhinay%20kumar&am=99.00&cu=INR&tn=AeroFiles", link)
    }

    @Test fun sharingPointsToBothFreeEditions() {
        assertEquals("https://github.com/abhinaykuma/aerofiles/releases/latest", Support.release)
        assertTrue(Support.shareText.contains(Support.release))
        assertFalse(Support.shareText.contains("upi://"))
        assertEquals("https://github.com/sponsors/abhinaykuma", Support.sponsors)
        assertEquals("https://buymeacoffee.com/abhinaykumh", Support.coffee)
    }

    @Test fun supportIsOptInAndDoesNotReplaceSettings() {
        val settings = FileManagerUiState(showSettings = true)
        assertFalse(settings.showSupport)
        assertEquals(settings, settings.copy(showSupport = true).copy(showSupport = false))
    }
}
