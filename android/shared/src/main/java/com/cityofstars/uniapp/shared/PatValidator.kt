package com.cityofstars.uniapp.shared

fun interface PatValidator {
    /** Only the host save flow produces STALE. */
    suspend fun validateSaved(): PatValidationOutcome
}

enum class PatValidationOutcome { VALID, INVALID, INDETERMINATE, STALE }
