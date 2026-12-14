package dev.odinportal.lumen.core.saves

/** An immutable, authenticated save version. All parents must be present in the supplied history. */
data class SaveVersion(
    val id: String,
    val parents: Set<String>,
    val contentHash: String,
)

/** Null [contentHash] means the selected save does not exist, not that it could not be read. */
data class LocalSave(
    val contentHash: String?,
    val lastSyncedVersion: String?,
)

sealed interface SaveDecision {
    data object Unchanged : SaveDecision
    data object UploadAfterExit : SaveDecision
    data class Restore(val versionId: String) : SaveDecision
    data object Conflict : SaveDecision
    data object LocalSaveMissing : SaveDecision
    data object IncompleteHistory : SaveDecision
}

/**
 * Compares a complete, authenticated listing with the last common version. Decisions must be rechecked before
 * applying them: a concurrent upload can become visible after this listing.
 */
object SaveHistory {
    fun compare(local: LocalSave, versions: List<SaveVersion>): SaveDecision {
        val byId = versions.associateBy { it.id }
        if (byId.size != versions.size ||
            versions.any { it.id.isBlank() || it.contentHash.isBlank() || it.parents.any { parent -> parent !in byId } }
        ) {
            return SaveDecision.IncompleteHistory
        }

        val children = versions.associate { it.id to mutableListOf<String>() }
        versions.forEach { version -> version.parents.forEach { parent -> children.getValue(parent).add(version.id) } }
        val remainingParents = versions.associate { it.id to it.parents.size }.toMutableMap()
        val queue = ArrayDeque(versions.filter { it.parents.isEmpty() }.map { it.id })
        var visited = 0
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            visited++
            children.getValue(id).forEach { child ->
                val remaining = remainingParents.getValue(child) - 1
                remainingParents[child] = remaining
                if (remaining == 0) queue.addLast(child)
            }
        }
        if (visited != versions.size) return SaveDecision.IncompleteHistory

        val base = local.lastSyncedVersion
        if (base != null && base !in byId) return SaveDecision.IncompleteHistory
        val heads = versions.filter { children.getValue(it.id).isEmpty() }
        if (heads.size > 1) return SaveDecision.Conflict
        val head = heads.singleOrNull()
        if (base == null) {
            return when {
                head == null && local.contentHash == null -> SaveDecision.Unchanged
                head == null -> SaveDecision.UploadAfterExit
                local.contentHash == null -> SaveDecision.Restore(head.id)
                else -> SaveDecision.Conflict
            }
        }

        val latest = head ?: return SaveDecision.IncompleteHistory
        val ancestors = mutableSetOf<String>()
        val pending = ArrayDeque(listOf(latest.id))
        while (pending.isNotEmpty()) {
            val id = pending.removeFirst()
            if (ancestors.add(id)) pending.addAll(byId.getValue(id).parents)
        }
        if (base !in ancestors) return SaveDecision.Conflict
        if (local.contentHash == null) return SaveDecision.LocalSaveMissing

        val localChanged = local.contentHash != byId.getValue(base).contentHash
        val cloudChanged = latest.id != base
        return when {
            localChanged && cloudChanged -> SaveDecision.Conflict
            localChanged -> SaveDecision.UploadAfterExit
            cloudChanged -> SaveDecision.Restore(latest.id)
            else -> SaveDecision.Unchanged
        }
    }
}
