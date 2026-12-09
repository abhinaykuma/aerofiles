package com.expressive.files.domain.automation

import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.JanitorTriggerType
import java.util.Locale
import java.util.UUID

/**
 * Pure on-device conversational NLU engine for AeroFiles Automation.
 *
 * Parses plain-English intent into structured [JanitorRule] fields and guides the
 * user through one concise question at a time without external APIs or GMS dependencies.
 */
object AutomationAssistantEngine {

    enum class AssistantStep {
        ASK_GOAL,
        ASK_ACTION,
        ASK_FILE_TYPES,
        ASK_SOURCE_FOLDER,
        ASK_DESTINATION_FOLDER,
        ASK_TRIGGER,
        CONFIRM_RULE,
        COMPLETED
    }

    data class DraftRuleSlots(
        val actionType: JanitorActionType? = null,
        val extensions: List<String>? = null, // null = not asked yet; emptyList() = all files
        val allFileTypesExplicit: Boolean = false,
        val sourceFolderPath: String? = null,
        val sourceFolderLabel: String? = null,
        val destinationFolderPath: String? = null,
        val destinationFolderLabel: String? = null,
        val triggerType: JanitorTriggerType? = null,
        val minAgeDays: Int? = null,
        val ruleName: String? = null
    ) {
        val requiresDestination: Boolean
            get() = actionType == JanitorActionType.MOVE_TO_FOLDER ||
                actionType == JanitorActionType.COPY_TO_FOLDER

        fun toRule(enabled: Boolean = true, existingId: String? = null): JanitorRule? {
            val action = actionType ?: return null
            val source = sourceFolderPath ?: return null
            val trigger = triggerType ?: JanitorTriggerType.PERIODIC_DAILY
            val exts = extensions ?: emptyList()
            val dest = if (requiresDestination) destinationFolderPath.orEmpty() else ""
            val age = minAgeDays ?: 0
            val name = ruleName?.takeIf { it.isNotBlank() } ?: buildRuleName(
                action = action,
                extensions = exts,
                sourceLabel = sourceFolderLabel ?: source.substringAfterLast('/').ifBlank { "Folder" },
                destLabel = destinationFolderLabel ?: dest.substringAfterLast('/')
            )
            return JanitorRule(
                id = existingId ?: "auto_${UUID.randomUUID().toString().take(8)}",
                name = name,
                isEnabled = enabled,
                triggerType = trigger,
                sourceFolderPath = source,
                extensions = exts,
                actionType = action,
                destinationFolderPath = dest,
                minAgeDays = age
            )
        }
    }

    data class ChatMessage(
        val id: String = UUID.randomUUID().toString(),
        val fromAssistant: Boolean,
        val text: String,
        val quickReplies: List<String> = emptyList(),
        val previewRule: JanitorRule? = null
    )

    data class AssistantSession(
        val storageRoot: String,
        val step: AssistantStep,
        val slots: DraftRuleSlots,
        val messages: List<ChatMessage>,
        val quickReplies: List<String>,
        val readyRule: JanitorRule? = null
    )

    fun initialSession(storageRoot: String = "/storage/emulated/0"): AssistantSession {
        val normalizedRoot = storageRoot.trimEnd('/').ifBlank { "/storage/emulated/0" }
        val welcome = "Hi! Tell me in plain words what you want to automate, or pick an option below and I'll guide you step by step."
        val chips = listOf(
            "Move files to a folder",
            "Compress screenshots to WebP",
            "Clean old files to Bin",
            "Extract downloaded ZIPs",
            "Lock sensitive files in Vault"
        )
        return AssistantSession(
            storageRoot = normalizedRoot,
            step = AssistantStep.ASK_GOAL,
            slots = DraftRuleSlots(),
            messages = listOf(
                ChatMessage(
                    fromAssistant = true,
                    text = welcome,
                    quickReplies = chips
                )
            ),
            quickReplies = chips,
            readyRule = null
        )
    }

    fun processUserInput(session: AssistantSession, rawInput: String): AssistantSession {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return session

        val userMsg = ChatMessage(fromAssistant = false, text = trimmed)
        val lower = trimmed.lowercase(Locale.ROOT)

        // Support restarting anytime
        if (lower in setOf("start over", "restart", "reset", "new rule", "cancel")) {
            val fresh = initialSession(session.storageRoot)
            return fresh.copy(
                messages = session.messages + userMsg + ChatMessage(
                    fromAssistant = true,
                    text = "No problem — let's start fresh! What would you like to automate?",
                    quickReplies = fresh.quickReplies
                )
            )
        }

        // If user confirms on ready step
        if (session.step == AssistantStep.CONFIRM_RULE && session.readyRule != null) {
            if (isAffirmative(lower)) {
                val reply = ChatMessage(
                    fromAssistant = true,
                    text = "Done! Your automation rule \"${session.readyRule.name}\" is ready.",
                    previewRule = session.readyRule.copy(isEnabled = true)
                )
                return session.copy(
                    step = AssistantStep.COMPLETED,
                    messages = session.messages + userMsg + reply,
                    quickReplies = emptyList(),
                    readyRule = session.readyRule.copy(isEnabled = true)
                )
            }
        }

        // Context-aware slot parsing: extract everything stated naturally PLUS interpret
        // short answers specifically for the current prompt step.
        var updatedSlots = mergeExtractedSlots(
            current = session.slots,
            step = session.step,
            rawInput = trimmed,
            storageRoot = session.storageRoot
        )

        // Smart sensible defaults when action uniquely implies file types and none chosen yet
        if (updatedSlots.actionType == JanitorActionType.EXTRACT_ZIP && updatedSlots.extensions == null) {
            updatedSlots = updatedSlots.copy(extensions = listOf("zip", "rar", "7z"))
        } else if (updatedSlots.actionType == JanitorActionType.COMPRESS_WEBP && updatedSlots.extensions == null &&
            (lower.contains("screenshot") || lower.contains("compress") || lower.contains("webp"))
        ) {
            updatedSlots = updatedSlots.copy(extensions = listOf("png", "jpg", "jpeg"))
        }

        return advanceSession(
            storageRoot = session.storageRoot,
            previousMessages = session.messages + userMsg,
            slots = updatedSlots
        )
    }

    private fun advanceSession(
        storageRoot: String,
        previousMessages: List<ChatMessage>,
        slots: DraftRuleSlots
    ): AssistantSession {
        // Determine exact next missing piece — ask ONE question at a time.
        if (slots.actionType == null) {
            val chips = listOf(
                "Move files",
                "Copy files",
                "Compress images to WebP",
                "Extract ZIPs",
                "Lock in Vault",
                "Move to Bin"
            )
            val msg = ChatMessage(
                fromAssistant = true,
                text = "What should this automation do when matching files are found?",
                quickReplies = chips
            )
            return AssistantSession(
                storageRoot = storageRoot,
                step = AssistantStep.ASK_ACTION,
                slots = slots,
                messages = previousMessages + msg,
                quickReplies = chips
            )
        }

        if (slots.extensions == null && !slots.allFileTypesExplicit) {
            val chips = when (slots.actionType) {
                JanitorActionType.COMPRESS_WEBP -> listOf("Screenshots (PNG)", "All photos (JPG & PNG)", "Only PNG files")
                JanitorActionType.EXTRACT_ZIP -> listOf("ZIP files", "ZIP, RAR & 7z archives")
                JanitorActionType.LOCK_IN_VAULT -> listOf("PDFs & Documents", "Photos & Videos", "All files")
                else -> listOf("APKs", "Images / Photos", "Videos", "PDFs & Docs", "Archives (ZIP)", "All files")
            }
            val msg = ChatMessage(
                fromAssistant = true,
                text = "Which types of files should it look for?",
                quickReplies = chips
            )
            return AssistantSession(
                storageRoot = storageRoot,
                step = AssistantStep.ASK_FILE_TYPES,
                slots = slots,
                messages = previousMessages + msg,
                quickReplies = chips
            )
        }

        if (slots.sourceFolderPath == null) {
            val chips = listOf("Downloads", "Screenshots", "Camera", "Documents", "Pictures", "WhatsApp Media")
            val msg = ChatMessage(
                fromAssistant = true,
                text = "Which folder should I watch?",
                quickReplies = chips
            )
            return AssistantSession(
                storageRoot = storageRoot,
                step = AssistantStep.ASK_SOURCE_FOLDER,
                slots = slots,
                messages = previousMessages + msg,
                quickReplies = chips
            )
        }

        if (slots.requiresDestination && slots.destinationFolderPath.isNullOrBlank()) {
            val extHint = slots.extensions.orEmpty()
            val chips = when {
                extHint.any { it in setOf("apk", "xapk", "apkm") } ->
                    listOf("Downloads/Installers", "Documents", "SD / Backups")
                extHint.any { it in setOf("jpg", "jpeg", "png", "webp") } ->
                    listOf("Pictures/Sorted", "Pictures/Archive", "Documents")
                extHint.any { it in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx") } ->
                    listOf("Documents/Sorted", "Documents/PDFs", "Downloads/Docs")
                else -> listOf("Documents", "Downloads/Organized", "Pictures", "Music")
            }
            val verb = if (slots.actionType == JanitorActionType.COPY_TO_FOLDER) "copied" else "moved"
            val msg = ChatMessage(
                fromAssistant = true,
                text = "Where should those files be $verb to? (Pick a folder or type a folder name/path.)",
                quickReplies = chips
            )
            return AssistantSession(
                storageRoot = storageRoot,
                step = AssistantStep.ASK_DESTINATION_FOLDER,
                slots = slots,
                messages = previousMessages + msg,
                quickReplies = chips
            )
        }

        if (slots.triggerType == null || slots.minAgeDays == null) {
            val chips = listOf(
                "Right when a file appears",
                "Daily (right away)",
                "Daily (older than 7 days)",
                "Daily (older than 14 days)",
                "Wi-Fi + Charging"
            )
            val msg = ChatMessage(
                fromAssistant = true,
                text = "When should this automation run?",
                quickReplies = chips
            )
            return AssistantSession(
                storageRoot = storageRoot,
                step = AssistantStep.ASK_TRIGGER,
                slots = slots,
                messages = previousMessages + msg,
                quickReplies = chips
            )
        }

        val rule = slots.toRule(enabled = true)
        val exts = rule?.extensions.orEmpty()
        val typeText = if (exts.isEmpty()) {
            "All files"
        } else {
            exts.joinToString(", ") { ".${it.uppercase(Locale.ROOT)}" }
        }
        val minAge = rule?.minAgeDays ?: 0
        val ageText = if (minAge > 0) " older than $minAge days" else ""
        val destPath = rule?.destinationFolderPath.orEmpty()
        val destText = if (slots.requiresDestination && destPath.isNotBlank()) {
            " → ${prettyPath(destPath, storageRoot)}"
        } else {
            ""
        }
        val summary = buildString {
            append("I've prepared your rule:\n\n")
            append("• Action: ${rule?.actionType?.label}\n")
            append("• Files: $typeText$ageText\n")
            append("• Source: ${prettyPath(rule?.sourceFolderPath.orEmpty(), storageRoot)}$destText\n")
            append("• Trigger: ${rule?.triggerType?.label}\n\n")
            append("Tap Save & Enable below, or tell me anything you'd like to adjust.")
        }
        val confirmChips = listOf("Change trigger", "Change folder", "Start over")
        val msg = ChatMessage(
            fromAssistant = true,
            text = summary,
            quickReplies = confirmChips,
            previewRule = rule
        )
        return AssistantSession(
            storageRoot = storageRoot,
            step = AssistantStep.CONFIRM_RULE,
            slots = slots,
            messages = previousMessages + msg,
            quickReplies = confirmChips,
            readyRule = rule
        )
    }

    private fun mergeExtractedSlots(
        current: DraftRuleSlots,
        step: AssistantStep,
        rawInput: String,
        storageRoot: String
    ): DraftRuleSlots {
        val lower = rawInput.lowercase(Locale.ROOT)
        var next = current

        // Step-specific change requests during confirmation
        if (step == AssistantStep.CONFIRM_RULE) {
            if (lower == "change trigger" || lower.contains("change schedule")) {
                return next.copy(triggerType = null, minAgeDays = null)
            }
            if (lower == "change folder" || lower.contains("change source")) {
                return next.copy(sourceFolderPath = null, sourceFolderLabel = null)
            }
            if (lower.contains("change destination") || lower.contains("change target")) {
                return next.copy(destinationFolderPath = null, destinationFolderLabel = null)
            }
            if (lower.contains("change file") || lower.contains("change type")) {
                return next.copy(extensions = null, allFileTypesExplicit = false)
            }
        }

        // 1. Extract action
        val detectedAction = detectAction(lower)
        if (detectedAction != null) {
            next = next.copy(actionType = detectedAction)
        } else if (step == AssistantStep.ASK_ACTION) {
            when {
                lower.contains("copy") || lower.contains("backup") ->
                    next = next.copy(actionType = JanitorActionType.COPY_TO_FOLDER)
                lower.contains("move") || lower.contains("organize") || lower.contains("sort") ->
                    next = next.copy(actionType = JanitorActionType.MOVE_TO_FOLDER)
            }
        }

        // 2. Extract file extensions / categories
        val (detectedExts, explicitAll) = detectExtensions(lower, step == AssistantStep.ASK_FILE_TYPES)
        if (explicitAll) {
            next = next.copy(extensions = emptyList(), allFileTypesExplicit = true)
        } else if (detectedExts.isNotEmpty()) {
            next = next.copy(extensions = detectedExts, allFileTypesExplicit = false)
        }

        // 3. Extract source & destination folders (handles "from X to Y", "in Downloads", etc.)
        val (detectedSrc, detectedDst) = extractFolders(rawInput, lower, storageRoot, step, next.requiresDestination)
        if (detectedSrc != null) {
            next = next.copy(
                sourceFolderPath = detectedSrc.first,
                sourceFolderLabel = detectedSrc.second
            )
        }
        if (detectedDst != null) {
            next = next.copy(
                destinationFolderPath = detectedDst.first,
                destinationFolderLabel = detectedDst.second
            )
        }

        // Infer source Screenshots if user said "screenshots" and source still empty
        if (next.sourceFolderPath == null && lower.contains("screenshot")) {
            val resolved = resolveKnownFolder("screenshots", storageRoot)
            next = next.copy(sourceFolderPath = resolved.first, sourceFolderLabel = resolved.second)
        }

        // 4. Extract trigger + minAgeDays
        val ageDays = detectAgeDays(lower)
        if (ageDays != null) {
            next = next.copy(minAgeDays = ageDays)
        }
        val detectedTrigger = detectTrigger(lower, step == AssistantStep.ASK_TRIGGER)
        if (detectedTrigger != null) {
            next = next.copy(
                triggerType = detectedTrigger,
                minAgeDays = next.minAgeDays ?: 0
            )
        } else if (ageDays != null && next.triggerType == null) {
            next = next.copy(triggerType = JanitorTriggerType.PERIODIC_DAILY)
        }

        return next
    }

    private fun detectAction(lower: String): JanitorActionType? = when {
        Regex("""\b(webp|compress|shrink|reduce size|optimize image)\b""").containsMatchIn(lower) ->
            JanitorActionType.COMPRESS_WEBP
        Regex("""\b(extract|unzip|unpack|decompress)\b""").containsMatchIn(lower) ->
            JanitorActionType.EXTRACT_ZIP
        Regex("""\b(vault|encrypt|lock|hide|secure)\b""").containsMatchIn(lower) ->
            JanitorActionType.LOCK_IN_VAULT
        Regex("""\b(delete|trash|bin|clean up|clean old|remove|purge|recycle)\b""").containsMatchIn(lower) ->
            JanitorActionType.MOVE_TO_TRASH
        Regex("""\b(copy|duplicate|backup|back up)\b""").containsMatchIn(lower) ->
            JanitorActionType.COPY_TO_FOLDER
        Regex("""\b(move|transfer|sort|organize|organise|put|route)\b""").containsMatchIn(lower) ->
            JanitorActionType.MOVE_TO_FOLDER
        else -> null
    }

    private fun detectExtensions(lower: String, isTypeStep: Boolean): Pair<List<String>, Boolean> {
        if (Regex("""\b(all files|everything|any file|anything|all)\b""").containsMatchIn(lower) &&
            (isTypeStep || lower.contains("all files"))
        ) {
            return emptyList<String>() to true
        }

        val collected = linkedSetOf<String>()

        // Explicit extensions like .apk, .pdf, apk, pdf, docx
        val knownExts = setOf(
            "apk", "xapk", "apkm", "pdf", "jpg", "jpeg", "png", "webp", "heic", "gif",
            "mp4", "mkv", "mov", "webm", "avi", "mp3", "m4a", "wav", "ogg", "flac", "opus",
            "doc", "docx", "xls", "xlsx", "csv", "ppt", "pptx", "txt", "md", "epub",
            "zip", "rar", "7z", "tar", "gz"
        )
        Regex("""\.?([a-z0-9]{2,5})\b""").findAll(lower).forEach { match ->
            val token = match.groupValues[1]
            if (token in knownExts && (lower.contains(".$token") || isTypeStep || token in setOf(
                    "apk", "xapk", "pdf", "png", "jpg", "jpeg", "webp", "mp4", "mp3", "zip", "rar", "7z", "docx", "xlsx", "pptx"
                ))
            ) {
                collected += token
            }
        }

        // Semantic file group aliases
        if (Regex("""\b(apks|installers?|apps?)\b""").containsMatchIn(lower)) {
            collected += listOf("apk", "xapk", "apkm")
        }
        if (Regex("""\b(screenshots?)\b""").containsMatchIn(lower) && !lower.contains("only jpg")) {
            collected += listOf("png", "jpg", "jpeg")
        }
        if (Regex("""\b(images?|photos?|pictures?|pics)\b""").containsMatchIn(lower)) {
            collected += listOf("jpg", "jpeg", "png", "webp", "heic")
        }
        if (Regex("""\b(videos?|movies?|clips?|recordings)\b""").containsMatchIn(lower)) {
            collected += listOf("mp4", "mkv", "mov", "webm")
        }
        if (Regex("""\b(audio|music|songs?|tracks?|voice)\b""").containsMatchIn(lower)) {
            collected += listOf("mp3", "m4a", "wav", "ogg", "flac")
        }
        if (Regex("""\b(pdfs?)\b""").containsMatchIn(lower)) {
            collected += "pdf"
        }
        if (Regex("""\b(documents?|docs?|office|word|excel|spreadsheets?|presentations?)\b""").containsMatchIn(lower)) {
            collected += listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt")
        }
        if (Regex("""\b(archives?|zips?|compressed|rar)\b""").containsMatchIn(lower)) {
            collected += listOf("zip", "rar", "7z")
        }

        return collected.toList() to false
    }

    private fun extractFolders(
        rawInput: String,
        lower: String,
        storageRoot: String,
        step: AssistantStep,
        requiresDestination: Boolean
    ): Pair<Pair<String, String>?, Pair<String, String>?> {
        var source: Pair<String, String>? = null
        var dest: Pair<String, String>? = null

        // Pattern: "from <src> to <dst>" or "in <src> to <dst>"
        val fromToMatch = Regex(
            """\b(?:from|in)\s+([a-zA-Z0-9_./\- ]{2,45}?)\s+(?:to|into|->|→)\s+([a-zA-Z0-9_./\- ]{2,45}?)(?:\s+(?:right|as soon as|when|daily|every|older|on|immediately|automatically)|$)""",
            RegexOption.IGNORE_CASE
        ).find(rawInput)
        if (fromToMatch != null) {
            source = resolveKnownFolder(fromToMatch.groupValues[1], storageRoot)
            dest = resolveKnownFolder(fromToMatch.groupValues[2], storageRoot)
            return source to dest
        }

        // Pattern: "from <src>" or "in <src>"
        val fromOnlyMatch = Regex(
            """\b(?:from|in|inside|watch)\s+([a-zA-Z0-9_./\- ]{2,45}?)(?:\s+(?:to|into|right|as soon as|when|daily|every|older|on|immediately)|$)""",
            RegexOption.IGNORE_CASE
        ).find(rawInput)
        if (fromOnlyMatch != null) {
            val candidate = fromOnlyMatch.groupValues[1].trim()
            if (!candidate.equals("vault", ignoreCase = true) && !candidate.equals("bin", ignoreCase = true)) {
                source = resolveKnownFolder(candidate, storageRoot)
            }
        }

        // Pattern: "to <dst>" or "into <dst>"
        if (requiresDestination) {
            val toOnlyMatch = Regex(
                """\b(?:to|into)\s+([a-zA-Z0-9_./\- ]{2,45}?)(?:\s+(?:right|as soon as|when|daily|every|older|on|immediately)|$)""",
                RegexOption.IGNORE_CASE
            ).find(rawInput)
            if (toOnlyMatch != null) {
                val candidate = toOnlyMatch.groupValues[1].trim()
                if (!candidate.lowercase(Locale.ROOT).let { it in setOf("webp", "bin", "trash", "vault", "a folder") }) {
                    dest = resolveKnownFolder(candidate, storageRoot)
                }
            }
        }

        // Direct step answer (user clicked chip or typed folder name/path directly)
        if (step == AssistantStep.ASK_SOURCE_FOLDER && source == null) {
            source = resolveKnownFolder(rawInput, storageRoot)
        } else if (step == AssistantStep.ASK_DESTINATION_FOLDER && dest == null) {
            dest = resolveKnownFolder(rawInput, storageRoot)
        } else if (source == null) {
            // Check known folder keywords anywhere in a multi-slot sentence
            val knownKeys = listOf(
                "downloads" to "Download",
                "download" to "Download",
                "screenshots" to "Pictures/Screenshots",
                "camera" to "DCIM/Camera",
                "dcim" to "DCIM",
                "whatsapp media" to "Android/media/com.whatsapp/WhatsApp/Media",
                "whatsapp" to "Android/media/com.whatsapp/WhatsApp/Media",
                "telegram" to "Telegram",
                "documents" to "Documents",
                "pictures" to "Pictures",
                "movies" to "Movies",
                "music" to "Music"
            )
            for ((kw, rel) in knownKeys) {
                if (Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(lower)) {
                    source = "$storageRoot/$rel" to rel.substringAfterLast('/')
                    break
                }
            }
        }

        return source to dest
    }

    fun resolveKnownFolder(input: String, storageRoot: String): Pair<String, String> {
        val clean = input.trim().trim('"', '\'', '`')
        if (clean.startsWith("/")) {
            return clean.trimEnd('/') to clean.trimEnd('/').substringAfterLast('/').ifBlank { "Folder" }
        }
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower == "downloads" || lower == "download" ->
                "$storageRoot/Download" to "Download"
            lower == "screenshots" || lower == "screenshot" ->
                "$storageRoot/Pictures/Screenshots" to "Screenshots"
            lower == "camera" ->
                "$storageRoot/DCIM/Camera" to "Camera"
            lower == "dcim" ->
                "$storageRoot/DCIM" to "DCIM"
            lower == "documents" || lower == "docs" ->
                "$storageRoot/Documents" to "Documents"
            lower == "pictures" || lower == "photos" ->
                "$storageRoot/Pictures" to "Pictures"
            lower == "videos" || lower == "movies" ->
                "$storageRoot/Movies" to "Movies"
            lower == "music" || lower == "audio" ->
                "$storageRoot/Music" to "Music"
            lower.contains("whatsapp") ->
                "$storageRoot/Android/media/com.whatsapp/WhatsApp/Media" to "WhatsApp Media"
            lower.startsWith("downloads/") -> {
                val sub = clean.substringAfter("/")
                "$storageRoot/Download/$sub" to "Download/$sub"
            }
            lower.startsWith("download/") -> {
                val sub = clean.substringAfter("/")
                "$storageRoot/Download/$sub" to "Download/$sub"
            }
            lower.startsWith("sd / ") -> {
                val sub = clean.substringAfter("SD / ")
                "$storageRoot/$sub" to sub
            }
            else -> {
                val trimmedRel = clean.trimStart('/')
                if (trimmedRel.contains('/')) {
                    "$storageRoot/$trimmedRel" to trimmedRel
                } else {
                    "$storageRoot/Download/${trimmedRel.replaceFirstChar { it.uppercaseChar() }}" to trimmedRel
                }
            }
        }
    }

    private fun detectAgeDays(lower: String): Int? {
        val daysMatch = Regex("""(?:older than|after|aged?|over)\s+(\d{1,3})\s*(?:day|days|d)\b""").find(lower)
            ?: Regex("""\b(\d{1,3})\s*(?:day|days)\b""").find(lower)
        if (daysMatch != null) {
            return daysMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 3650)
        }
        val weekMatch = Regex("""(?:older than|after|over)?\s*(\d{1,2})\s*(?:week|weeks)\b""").find(lower)
        if (weekMatch != null) {
            return weekMatch.groupValues[1].toIntOrNull()?.times(7)?.coerceIn(0, 3650)
        }
        val monthMatch = Regex("""(?:older than|after|over)?\s*(\d{1,2})\s*(?:month|months)\b""").find(lower)
        if (monthMatch != null) {
            return monthMatch.groupValues[1].toIntOrNull()?.times(30)?.coerceIn(0, 3650)
        }
        if (Regex("""\b(right away|immediately|right when|instantly|as soon as|no age)\b""").containsMatchIn(lower)) {
            return 0
        }
        return null
    }

    private fun detectTrigger(lower: String, isTriggerStep: Boolean): JanitorTriggerType? = when {
        Regex("""\b(wifi|wi-fi|charging|overnight|plugged in|night)\b""").containsMatchIn(lower) ->
            JanitorTriggerType.ON_WIFI_CHARGING
        Regex("""\b(right when|file appears|when created|new file|immediately|as soon as|instant|downloaded)\b""").containsMatchIn(lower) ->
            JanitorTriggerType.ON_FILE_CREATED
        Regex("""\b(daily|every day|once a day|schedule|periodic)\b""").containsMatchIn(lower) ->
            JanitorTriggerType.PERIODIC_DAILY
        isTriggerStep && lower.contains("appear") -> JanitorTriggerType.ON_FILE_CREATED
        else -> null
    }

    private fun isAffirmative(lower: String): Boolean =
        lower in setOf("yes", "y", "ok", "okay", "sure", "confirm", "save", "enable", "create", "save & enable", "looks good")

    private fun buildRuleName(
        action: JanitorActionType,
        extensions: List<String>,
        sourceLabel: String,
        destLabel: String
    ): String {
        val what = when {
            extensions.isEmpty() -> "Files"
            extensions.size <= 2 -> extensions.joinToString("/") { it.uppercase(Locale.ROOT) }
            extensions.contains("apk") -> "APKs"
            extensions.contains("png") || extensions.contains("jpg") -> "Photos"
            extensions.contains("mp4") -> "Videos"
            extensions.contains("pdf") -> "Docs"
            extensions.contains("zip") -> "Archives"
            else -> "${extensions.size} types"
        }
        return when (action) {
            JanitorActionType.MOVE_TO_FOLDER -> "Move $what → $destLabel"
            JanitorActionType.COPY_TO_FOLDER -> "Copy $what → $destLabel"
            JanitorActionType.EXTRACT_ZIP -> "Auto-extract in $sourceLabel"
            JanitorActionType.COMPRESS_WEBP -> "Compress $what in $sourceLabel"
            JanitorActionType.LOCK_IN_VAULT -> "Vault $what from $sourceLabel"
            JanitorActionType.MOVE_TO_TRASH -> "Clean $what in $sourceLabel"
        }
    }

    private fun prettyPath(path: String, storageRoot: String): String {
        if (path.startsWith(storageRoot)) {
            val rel = path.removePrefix(storageRoot).trimStart('/')
            return if (rel.isBlank()) "Internal Storage" else rel
        }
        return path
    }
}
