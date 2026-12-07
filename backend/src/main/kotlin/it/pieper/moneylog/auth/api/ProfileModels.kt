package it.pieper.moneylog.auth.api

import it.pieper.moneylog.Gender
import java.time.LocalDate

data class ProfileResponse(
    val birthDate: LocalDate?,
    val gender: Gender,
    val country: String? = null,
)

data class UpdateProfileRequest(
    val birthDate: LocalDate? = null,
    val gender: Gender = Gender.UNSPECIFIED,
    /** The country the user lives in, as an ISO 3166 code. */
    val country: String? = null,
)
