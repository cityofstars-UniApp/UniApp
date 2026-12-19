package com.cityofstars.uniapp

import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.CredentialStatus
import com.cityofstars.uniapp.shared.PatValidationOutcome
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PatSaveFlowTest {
    @Test
    fun savedCredentialSurvivesEveryValidationOutcome() = runBlocking {
        for (outcome in PatValidationOutcome.entries - PatValidationOutcome.STALE) {
            val credentials = FakePatCredentials()
            var savedCallback = false
            val flow = PatSaveFlow(credentials) {
                assertTrue(savedCallback && credentials.savedPat == "test-token")
                outcome
            }
            assertEquals(outcome, flow.saveAndValidate("test-token") { savedCallback = true })
            assertTrue(credentials.savedPat == "test-token")
            assertEquals(0, credentials.deletions)
        }
    }

    @Test
    fun blankDoesNotWriteValidateOrInvalidateAnInFlightValidation() = runBlocking {
        val credentials = FakePatCredentials()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val flow = PatSaveFlow(credentials) {
            started.complete(Unit)
            release.await()
            PatValidationOutcome.VALID
        }
        withTimeout(5_000) {
            val first = async { flow.saveAndValidate("existing") }
            started.await()
            assertEquals(PatValidationOutcome.INDETERMINATE, flow.saveAndValidate("  "))
            release.complete(Unit)
            assertEquals(PatValidationOutcome.VALID, first.await())
        }
        assertTrue(credentials.savedPat == "existing")
        assertEquals(1, credentials.writes)
    }

    @Test
    fun newSaveInvalidatesOldValidationBeforeItsWriteCompletes() = runBlocking {
        val secondWriteStarted = CountDownLatch(1)
        val releaseSecondWrite = CountDownLatch(1)
        val credentials = FakePatCredentials(beforeWrite = { pat ->
            if (pat == "new") {
                secondWriteStarted.countDown()
                check(releaseSecondWrite.await(5, TimeUnit.SECONDS))
            }
        })
        val oldValidationStarted = CompletableDeferred<Unit>()
        val releaseOldValidation = CompletableDeferred<Unit>()
        val flow = PatSaveFlow(credentials) {
            if (credentials.savedPat == "old") {
                oldValidationStarted.complete(Unit)
                releaseOldValidation.await()
                PatValidationOutcome.VALID
            } else {
                PatValidationOutcome.INVALID
            }
        }
        withTimeout(8_000) {
            val old = async { flow.saveAndValidate("old") }
            oldValidationStarted.await()
            val new = async(start = CoroutineStart.UNDISPATCHED) { flow.saveAndValidate("new") }
            try {
                assertTrue(secondWriteStarted.await(5, TimeUnit.SECONDS))
                releaseOldValidation.complete(Unit)
                assertEquals(PatValidationOutcome.STALE, old.await())
            } finally {
                releaseSecondWrite.countDown()
            }
            assertEquals(PatValidationOutcome.INVALID, new.await())
        }
        assertTrue(credentials.savedPat == "new")
    }

    @Test
    fun cancellationAfterSavingKeepsTheTokenAndCancellationPrecedesBlankGuard() = runBlocking {
        val credentials = FakePatCredentials()
        val started = CompletableDeferred<Unit>()
        val flow = PatSaveFlow(credentials) {
            started.complete(Unit)
            CompletableDeferred<PatValidationOutcome>().await()
        }
        withTimeout(5_000) {
            val validation = async { flow.saveAndValidate("kept-token") }
            started.await()
            validation.cancel()
            assertTrue(runCatching { validation.await() }.exceptionOrNull() is CancellationException)
            val cancelled = launch(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                assertTrue(runCatching { flow.saveAndValidate(" ") }.exceptionOrNull() is CancellationException)
            }
            cancelled.join()
        }
        assertTrue(credentials.savedPat == "kept-token")
        assertEquals(1, credentials.writes)
        assertEquals(0, credentials.deletions)
    }
}

internal class FakePatCredentials(
    initialPat: String? = null,
    private val beforeWrite: (String) -> Unit = {},
) : CredentialConfigService {
    @Volatile var savedPat = initialPat
        private set
    @Volatile var writes = 0
        private set
    var deletions = 0
        private set

    override fun savePat(pat: String): Boolean {
        beforeWrite(pat)
        savedPat = pat
        writes++
        return true
    }

    override fun deletePat() {
        savedPat = null
        deletions++
    }

    override fun patStatus(): CredentialStatus =
        savedPat?.let { CredentialStatus.Configured(it.take(4) + "***" + it.takeLast(4)) }
            ?: CredentialStatus.NotConfigured
}
