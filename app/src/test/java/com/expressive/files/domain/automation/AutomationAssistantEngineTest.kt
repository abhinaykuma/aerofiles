package com.expressive.files.domain.automation

import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorTriggerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationAssistantEngineTest {

    @Test
    fun singleShotNaturalPrompt_fillsAllSlotsAndProducesReadyRule() {
        val initial = AutomationAssistantEngine.initialSession("/storage/emulated/0")
        assertEquals(AutomationAssistantEngine.AssistantStep.ASK_GOAL, initial.step)

        val next = AutomationAssistantEngine.processUserInput(
            initial,
            "Move APK files from Downloads to Installers right when a file appears"
        )
        assertEquals(AutomationAssistantEngine.AssistantStep.CONFIRM_RULE, next.step)
        val rule = next.readyRule
        assertNotNull(rule)
        assertEquals(JanitorActionType.MOVE_TO_FOLDER, requireNotNull(rule).actionType)
        assertEquals(JanitorTriggerType.ON_FILE_CREATED, rule.triggerType)
        assertEquals("/storage/emulated/0/Download", rule.sourceFolderPath)
        assertEquals("/storage/emulated/0/Download/Installers", rule.destinationFolderPath)
        assertTrue("apk" in rule.extensions)
    }

    @Test
    fun multiTurnGuidedConversation_asksOneQuestionAtATime() {
        var session = AutomationAssistantEngine.initialSession("/storage/emulated/0")

        // Turn 1: only action provided
        session = AutomationAssistantEngine.processUserInput(session, "Clean old files to Bin")
        assertEquals(AutomationAssistantEngine.AssistantStep.ASK_FILE_TYPES, session.step)
        assertNull(session.readyRule)

        // Turn 2: choose file type
        session = AutomationAssistantEngine.processUserInput(session, "APKs")
        assertEquals(AutomationAssistantEngine.AssistantStep.ASK_SOURCE_FOLDER, session.step)
        assertNull(session.readyRule)

        // Turn 3: choose folder
        session = AutomationAssistantEngine.processUserInput(session, "Downloads")
        assertEquals(AutomationAssistantEngine.AssistantStep.ASK_TRIGGER, session.step)
        assertNull(session.readyRule)

        // Turn 4: choose schedule + min age
        session = AutomationAssistantEngine.processUserInput(session, "Daily (older than 14 days)")
        assertEquals(AutomationAssistantEngine.AssistantStep.CONFIRM_RULE, session.step)
        val rule = session.readyRule
        assertNotNull(rule)
        assertEquals(JanitorActionType.MOVE_TO_TRASH, requireNotNull(rule).actionType)
        assertEquals(JanitorTriggerType.PERIODIC_DAILY, rule.triggerType)
        assertEquals(14, rule.minAgeDays)
        assertEquals("/storage/emulated/0/Download", rule.sourceFolderPath)
    }

    @Test
    fun restartCommand_clearsDraftSlotsAndRestartsPrompt() {
        var session = AutomationAssistantEngine.initialSession("/storage/emulated/0")
        session = AutomationAssistantEngine.processUserInput(session, "Lock private PDFs in Vault")
        session = AutomationAssistantEngine.processUserInput(session, "start over")
        assertEquals(AutomationAssistantEngine.AssistantStep.ASK_GOAL, session.step)
        assertNull(session.readyRule)
    }
}
