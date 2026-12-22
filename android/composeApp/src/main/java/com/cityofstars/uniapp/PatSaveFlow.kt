package com.cityofstars.uniapp

import com.cityofstars.uniapp.shared.CredentialConfigService
import com.cityofstars.uniapp.shared.PatValidationOutcome
import com.cityofstars.uniapp.shared.PatValidator
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class PatSaveFlow(
    private val credentials: CredentialConfigService,
    private val validator: PatValidator,
) {
    private val revision = AtomicLong()
    private val writes = Mutex()

    suspend fun delete() {
        val deletingRevision = revision.incrementAndGet()
        writes.withLock {
            withContext(Dispatchers.IO) {
                if (deletingRevision == revision.get()) credentials.delete()
            }
        }
    }

    suspend fun saveAndValidate(pat: String, onSaved: suspend () -> Unit = {}): PatValidationOutcome {
        currentCoroutineContext().ensureActive()
        if (pat.isBlank()) return PatValidationOutcome.INDETERMINATE

        val savingRevision = revision.incrementAndGet()
        val saved = writes.withLock {
            withContext(Dispatchers.IO) {
                savingRevision == revision.get() && credentials.save(pat)
            }
        }
        currentCoroutineContext().ensureActive()
        if (savingRevision != revision.get()) return PatValidationOutcome.STALE
        if (!saved) return PatValidationOutcome.INDETERMINATE

        onSaved()
        currentCoroutineContext().ensureActive()
        if (savingRevision != revision.get()) return PatValidationOutcome.STALE
        val outcome = validator.validateSaved()
        currentCoroutineContext().ensureActive()
        return if (savingRevision == revision.get()) outcome else PatValidationOutcome.STALE
    }
}
