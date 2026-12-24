package io.featurehub.db.utils

import io.ebean.Database
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbPerson
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.Locale
import java.util.UUID

/**
 * Emails are stored in lower case (see [DbPerson.setEmail]). Before that, an admin could edit an address in capitals,
 * and the first superuser kept the capitals they typed at setup. This lower-cases those stored addresses.
 *
 * Two people whose addresses differ only in their capitals can't both have the lower case address, and merging them
 * would be wrong, so both are left as they are. [logClashes] reports them on every start until an admin changes one.
 *
 * Every address is compared here rather than in SQL, because some databases (MySQL and MariaDB by default) compare
 * text without case, so `email <> lower(email)` finds nothing there.
 */
class LowerCaseEmails(private val db: Database) {
  private val log: Logger = LoggerFactory.getLogger(LowerCaseEmails::class.java)

  data class Stored(val id: UUID, val email: String)

  /** lower-cases every stored address that has capitals and doesn't clash; returns how many it changed */
  fun lowerCase(): Int {
    val clashing = clashes().flatten().map { it.id }.toSet()
    var changed = 0
    stored().filter { it.email != lower(it.email) && it.id !in clashing }.forEach {
      // straight to the column: this is not an edit of the person, so their version and history stay as they are
      QDbPerson(db).id.eq(it.id).asUpdate().set("email", lower(it.email)).update()
      changed++
    }
    if (changed > 0) log.info("lower-cased the stored email address of {} people", changed)
    return changed
  }

  /** each group of people whose addresses differ only in their capitals */
  fun clashes(): List<List<Stored>> =
    stored().groupBy { lower(it.email) }.values.filter { it.size > 1 }

  /** logs each clash, so an admin can give one of the people another address */
  fun logClashes() {
    clashes().forEach { group ->
      log.warn("these people have email addresses that differ only in their capitals, so they aren't stored in " +
        "lower case and SCIM and sign-in find only an exact match: {}. Change one of the addresses to fix it",
        group.joinToString { "${it.id} (${it.email})" })
    }
  }

  private fun stored(): List<Stored> =
    QDbPerson(db).select(QDbPerson.Alias.id, QDbPerson.Alias.email).findList().map { Stored(it.id, it.email) }

  private fun lower(email: String) = email.trim().lowercase(Locale.ROOT)
}
