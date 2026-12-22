package io.featurehub.db.api

import io.featurehub.mr.model.Person
import java.time.OffsetDateTime

/** an admin service account and the token made for it, with when the token expires */
data class CreatedServicePerson @JvmOverloads constructor(val person: Person, val token: String, val whenTokenExpires: OffsetDateTime? = null)
