package com.cityofstars.uniapp.capture.push

import com.cityofstars.uniapp.capture.records.RecordException
import com.cityofstars.uniapp.capture.records.RecordStore
import com.cityofstars.uniapp.shared.GistCreateError
import com.cityofstars.uniapp.shared.GistCreateResult
import com.cityofstars.uniapp.shared.GistCreateService
import kotlin.random.Random
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

internal enum class PushError { E1004, E2001, E2002, E2003, E2004 }

internal data class PushResult(val recordId: String, val errorCode: PushError? = null) {
    val success: Boolean get() = errorCode == null
}

internal class PushService(
    private val records: RecordStore,
    private val gist: GistCreateService,
    private val isNetworkAvailable: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val randomCode: () -> Int = { Random.nextInt(10_000) },
) {
    private val inFlight = MutableStateFlow(false)
    val pushing = inFlight.asStateFlow()

    suspend fun pushAll(): List<PushResult> {
        if (!inFlight.compareAndSet(expect = false, update = true)) return emptyList()
        try {
            val snapshot = records.listMarkedForPush().toList()
            if (snapshot.isEmpty()) return emptyList()
            if (!isNetworkAvailable()) return snapshot.map { PushResult(it.id, PushError.E2001) }

            val request = buildGistRequest(snapshot, clock(), randomCode())
            return when (val result = gist.create(request)) {
                GistCreateResult.Created -> withContext(NonCancellable) {
                    // Finish local cleanup for the confirmed batch even if the screen closes.
                    snapshot.map { record ->
                        try {
                            records.deleteAfterPush(record.id)
                            PushResult(record.id)
                        } catch (_: RecordException) {
                            PushResult(record.id, PushError.E1004)
                        }
                    }
                }
                is GistCreateResult.Failed -> snapshot.map { PushResult(it.id, result.error.toPushError()) }
            }
        } finally {
            inFlight.value = false
        }
    }
}

private fun GistCreateError.toPushError(): PushError = when (this) {
    GistCreateError.NETWORK -> PushError.E2001
    GistCreateError.RATE_LIMIT -> PushError.E2002
    GistCreateError.NO_CREDENTIALS, GistCreateError.AUTH -> PushError.E2003
    GistCreateError.UNKNOWN -> PushError.E2004
}
