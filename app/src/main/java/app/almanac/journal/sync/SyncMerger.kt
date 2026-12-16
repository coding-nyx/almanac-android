package app.almanac.journal.sync

import app.almanac.journal.data.db.DirtyChannel

data class EntryMergeSnapshot(
    val entryDate: String,
    val title: String,
    val bodyMarkdown: String,
    val tags: List<String>,
    val mood: String?,
    val energy: Int?,
    val starred: Boolean,
    val aiVisible: Boolean,
    val authorType: String,
    val authorName: String?,
    val referencedEntryIds: List<String>,
    val inkFingerprint: String?,
    val inkStrokeCount: Int,
    val transcript: TranscriptDto?,
    val deletedAt: Long?,
)

sealed interface SmartMergeOutcome {
    data class Merged(
        val merged: EntryMergeSnapshot,
        val localStillDirtyChannels: Set<DirtyChannel>,
    ) : SmartMergeOutcome

    data class Conflict(val reason: String) : SmartMergeOutcome
}

object SyncMerger {
    private val TAG_CLEAN_RE = Regex("[^a-z0-9_-]")
    private val TAG_LEADING_INVALID_RE = Regex("^[^a-z0-9]+")
    private val TAG_VALID_RE = Regex("^[a-z0-9][a-z0-9_-]{0,47}$")

    fun sanitizeTag(raw: String): String? {
        val collapsed = raw.trim()
            .removePrefix("#")
            .lowercase()
            .replace(Regex("\\s+"), "-")
            .replace(TAG_CLEAN_RE, "")
            .replace(TAG_LEADING_INVALID_RE, "")
            .take(48)
        return collapsed.takeIf { TAG_VALID_RE.matches(it) }
    }

    fun sanitizeTags(tags: List<String>): List<String> =
        tags.mapNotNull(::sanitizeTag).distinct().sorted().take(50)

    fun sanitizeTitle(title: String): String =
        if (title.length <= 200) title else title.take(200)

    private fun normText(s: String): String = s.replace("\r\n", "\n")

    private fun sameTranscript(a: TranscriptDto?, b: TranscriptDto?): Boolean {
        if (a == null && b == null) return true
        if (a == null || b == null) return false
        return normText(a.text) == normText(b.text) &&
            a.inkFingerprint == b.inkFingerprint &&
            a.editedByUser == b.editedByUser
    }

    fun trySmartMergeTitle(remoteTitle: String, localTitle: String): String? {
        val r = remoteTitle.trim()
        val l = localTitle.trim()
        if (r == l) return remoteTitle
        if (r.isEmpty()) return localTitle
        if (l.isEmpty()) return remoteTitle
        return null
    }

    fun trySmartMergeText(remoteBody: String, localBody: String): String? {
        val r = normText(remoteBody)
        val l = normText(localBody)
        if (r == l) return r

        val rTrim = r.trimEnd()
        val lTrim = l.trimEnd()
        if (rTrim.isEmpty()) return l
        if (lTrim.isEmpty()) return r

        if (rTrim.startsWith(lTrim)) return r
        if (lTrim.startsWith(rTrim)) return l

        val rLines = rTrim.split('\n')
        val lLines = lTrim.split('\n')
        var prefix = 0
        while (prefix < rLines.size && prefix < lLines.size && rLines[prefix] == lLines[prefix]) {
            prefix++
        }
        if (prefix > 0) {
            val rTail = rLines.drop(prefix).joinToString("\n").trim()
            val lTail = lLines.drop(prefix).joinToString("\n").trim()
            if (rTail.isEmpty()) return l
            if (lTail.isEmpty()) return r
            if (rTail.contains(lTail)) return r
            if (lTail.contains(rTail)) return l
        }
        return null
    }

    fun buildCombinedBodyDraft(remoteBody: String, localBody: String): String {
        val r = normText(remoteBody).trim()
        val l = normText(localBody).trim()
        return when {
            r.isEmpty() -> l
            l.isEmpty() -> r
            r == l -> r
            r.startsWith(l) -> r
            l.startsWith(r) -> l
            else -> "$r\n\n---\n\n$l"
        }
    }

    fun smartMergeOnPull(
        remote: EntryMergeSnapshot,
        local: EntryMergeSnapshot,
        localDirty: Set<DirtyChannel>,
        remoteDirty: Set<DirtyChannel>,
    ): SmartMergeOutcome {
        if ((remote.deletedAt != null) != (local.deletedAt != null)) {
            return SmartMergeOutcome.Conflict("delete_vs_edit")
        }

        var merged = remote.copy(
            tags = sanitizeTags(remote.tags),
            referencedEntryIds = remote.referencedEntryIds.distinct(),
        )
        val stillDirty = linkedSetOf<DirtyChannel>()

        // 1. TEXT
        if (DirtyChannel.TEXT in localDirty) {
            if (DirtyChannel.TEXT !in remoteDirty) {
                merged = merged.copy(title = local.title, bodyMarkdown = local.bodyMarkdown)
                stillDirty += DirtyChannel.TEXT
            } else {
                val mergedTitle = trySmartMergeTitle(remote.title, local.title)
                val mergedBody = trySmartMergeText(remote.bodyMarkdown, local.bodyMarkdown)
                if (mergedTitle == null || mergedBody == null) {
                    return SmartMergeOutcome.Conflict("text_overlap")
                }
                merged = merged.copy(title = mergedTitle, bodyMarkdown = mergedBody)
                if (mergedTitle != remote.title || normText(mergedBody) != normText(remote.bodyMarkdown)) {
                    stillDirty += DirtyChannel.TEXT
                }
            }
        }

        // 2. INK
        if (DirtyChannel.INK in localDirty) {
            if (DirtyChannel.INK !in remoteDirty) {
                merged = merged.copy(inkFingerprint = local.inkFingerprint, inkStrokeCount = local.inkStrokeCount)
                stillDirty += DirtyChannel.INK
            } else if (remote.inkFingerprint == local.inkFingerprint) {
                // Identical ink
            } else if (remote.inkFingerprint == null && local.inkFingerprint != null) {
                merged = merged.copy(inkFingerprint = local.inkFingerprint, inkStrokeCount = local.inkStrokeCount)
                stillDirty += DirtyChannel.INK
            } else {
                return SmartMergeOutcome.Conflict("ink_overlap")
            }
        }

        // 3. TRANSCRIPT
        if (DirtyChannel.TRANSCRIPT in localDirty) {
            if (DirtyChannel.TRANSCRIPT !in remoteDirty) {
                merged = merged.copy(transcript = local.transcript)
                stillDirty += DirtyChannel.TRANSCRIPT
            } else if (sameTranscript(remote.transcript, local.transcript)) {
                // Identical transcript
            } else if (remote.transcript == null && local.transcript != null) {
                merged = merged.copy(transcript = local.transcript)
                stillDirty += DirtyChannel.TRANSCRIPT
            } else {
                return SmartMergeOutcome.Conflict("transcript_overlap")
            }
        }

        // 4. META
        if (DirtyChannel.META in localDirty) {
            val cleanLocalTags = sanitizeTags(local.tags)
            val cleanRemoteTags = sanitizeTags(remote.tags)
            if (DirtyChannel.META !in remoteDirty) {
                merged = merged.copy(
                    entryDate = local.entryDate,
                    tags = cleanLocalTags,
                    mood = local.mood,
                    energy = local.energy,
                    starred = local.starred,
                    aiVisible = local.aiVisible,
                    authorType = local.authorType,
                    authorName = local.authorName,
                    referencedEntryIds = local.referencedEntryIds.distinct(),
                )
                stillDirty += DirtyChannel.META
            } else {
                if (remote.entryDate != local.entryDate) return SmartMergeOutcome.Conflict("meta_date_overlap")
                if (remote.aiVisible != local.aiVisible) return SmartMergeOutcome.Conflict("meta_privacy_overlap")
                if (remote.authorType != local.authorType) return SmartMergeOutcome.Conflict("meta_author_overlap")
                if (remote.mood != null && local.mood != null && remote.mood != local.mood) {
                    return SmartMergeOutcome.Conflict("meta_mood_overlap")
                }
                if (remote.energy != null && local.energy != null && remote.energy != local.energy) {
                    return SmartMergeOutcome.Conflict("meta_energy_overlap")
                }
                val nextMood = remote.mood ?: local.mood
                val nextEnergy = remote.energy ?: local.energy
                val nextStarred = remote.starred || local.starred
                val nextAuthorName = remote.authorName ?: local.authorName
                val nextTags = (cleanRemoteTags + cleanLocalTags).distinct().sorted().take(50)
                val nextRefs = (remote.referencedEntryIds + local.referencedEntryIds).distinct()
                merged = merged.copy(
                    mood = nextMood,
                    energy = nextEnergy,
                    starred = nextStarred,
                    authorName = nextAuthorName,
                    tags = nextTags,
                    referencedEntryIds = nextRefs,
                )
                if (nextMood != remote.mood ||
                    nextEnergy != remote.energy ||
                    nextStarred != remote.starred ||
                    nextAuthorName != remote.authorName ||
                    nextTags != cleanRemoteTags ||
                    nextRefs != remote.referencedEntryIds.distinct()
                ) {
                    stillDirty += DirtyChannel.META
                }
            }
        }

        return SmartMergeOutcome.Merged(merged = merged, localStillDirtyChannels = stillDirty)
    }
}
