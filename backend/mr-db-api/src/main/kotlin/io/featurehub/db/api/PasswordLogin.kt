package io.featurehub.db.api

import io.featurehub.mr.model.Person

/**
 * A password sign-in that matched: the person, and a fingerprint of their stored password as it matched, which
 * [AuthenticationApi.passwordUnchanged] checks it against later. The fingerprint isn't the password or its hash.
 */
data class PasswordLogin(val person: Person, val fingerprint: String)
