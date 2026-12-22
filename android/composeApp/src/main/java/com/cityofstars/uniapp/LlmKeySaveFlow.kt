package com.cityofstars.uniapp

import com.cityofstars.uniapp.llm.LlmKeyStatus
import com.cityofstars.uniapp.llm.LlmKeyValidator
import com.cityofstars.uniapp.shared.CredentialConfigService
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class LlmKeySaveFlow(
    private val credentials: CredentialConfigService,
    private val validator: LlmKeyValidator,
) {
    private val writes = Mutex()
    private val revision = AtomicLong()

    suspend fun saveAndValidate(key: String, onSaved: suspend () -> Unit): LlmKeyStatus? {
        if (key.isBlank()) return null
        val current = revision.incrementAndGet()
        val saved = writes.withLock {
            withContext(Dispatchers.IO) { current == revision.get() && credentials.save(key) }
        }
        if (!saved || current != revision.get()) return null
        onSaved()
        if (current != revision.get()) return null
        return validator.validateSaved().takeIf { current == revision.get() }
    }

    suspend fun remove(): Boolean {
        val current = revision.incrementAndGet()
        return writes.withLock {
            withContext(Dispatchers.IO) {
                if (current != revision.get()) return@withContext false
                credentials.delete()
                true
            }
        }
    }
}
