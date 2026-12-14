package dev.odinportal.lumen.core.saves

import org.junit.Assert.assertEquals
import org.junit.Test

class SaveHistoryTest {
    private val first = SaveVersion("first", emptySet(), "hash-a")
    private val second = SaveVersion("second", setOf("first"), "hash-b")

    @Test
    fun comparesChangesAgainstLastSyncedVersion() {
        val history = listOf(first, second)
        assertEquals(SaveDecision.Unchanged, SaveHistory.compare(LocalSave("hash-b", "second"), history))
        assertEquals(SaveDecision.Restore("second"), SaveHistory.compare(LocalSave("hash-a", "first"), history))
        assertEquals(SaveDecision.UploadAfterExit, SaveHistory.compare(LocalSave("hash-c", "second"), history))
        assertEquals(SaveDecision.Conflict, SaveHistory.compare(LocalSave("hash-c", "first"), history))
    }

    @Test
    fun firstSyncNeverOverwritesAnExistingLocalSave() {
        assertEquals(SaveDecision.Unchanged, SaveHistory.compare(LocalSave(null, null), emptyList()))
        assertEquals(SaveDecision.UploadAfterExit, SaveHistory.compare(LocalSave("local", null), emptyList()))
        assertEquals(SaveDecision.Restore("first"), SaveHistory.compare(LocalSave(null, null), listOf(first)))
        assertEquals(SaveDecision.Conflict, SaveHistory.compare(LocalSave("hash-a", null), listOf(first)))
    }

    @Test
    fun concurrentBranchesConflictEvenWhenLocalIsUnchanged() {
        val concurrent = SaveVersion("other", setOf("first"), "hash-c")
        assertEquals(
            SaveDecision.Conflict,
            SaveHistory.compare(LocalSave("hash-a", "first"), listOf(first, second, concurrent)),
        )
    }

    @Test
    fun resolvedMergeCanAdvanceFromEitherParent() {
        val concurrent = SaveVersion("other", setOf("first"), "hash-c")
        val merge = SaveVersion("merge", setOf("second", "other"), "hash-d")
        val history = listOf(first, second, concurrent, merge)
        assertEquals(SaveDecision.Restore("merge"), SaveHistory.compare(LocalSave("hash-c", "other"), history))
    }

    @Test
    fun missingLocalSaveRequiresReviewRatherThanRestoreOrUpload() {
        assertEquals(SaveDecision.LocalSaveMissing, SaveHistory.compare(LocalSave(null, "first"), listOf(first, second)))
    }

    @Test
    fun incompleteOrInvalidHistoryNeverProducesAnAutomaticAction() {
        val cycleA = SaveVersion("a", setOf("b"), "hash-a")
        val cycleB = SaveVersion("b", setOf("a"), "hash-b")
        val local = LocalSave("hash-a", "first")
        listOf(
            emptyList(),
            listOf(second),
            listOf(first, first),
            listOf(first, cycleA, cycleB),
            listOf(first, SaveVersion("", emptySet(), "hash")),
            listOf(first, SaveVersion("bad", emptySet(), "")),
        ).forEach { history ->
            assertEquals(SaveDecision.IncompleteHistory, SaveHistory.compare(local, history))
        }
    }
}
