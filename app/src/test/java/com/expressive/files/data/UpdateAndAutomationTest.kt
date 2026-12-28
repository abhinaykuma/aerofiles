package com.expressive.files.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateAndAutomationTest {

    @Test
    fun automationActions_excludeDriveAndWhatsappUploadActions() {
        val actionNames = JanitorActionType.entries.map { it.name }.toSet()
        assertFalse("UPLOAD_TO_DRIVE" in actionNames)
        assertFalse("SEND_TO_WHATSAPP" in actionNames)
        assertTrue("MOVE_TO_FOLDER" in actionNames)
        assertTrue("MOVE_TO_TRASH" in actionNames)
    }
}
