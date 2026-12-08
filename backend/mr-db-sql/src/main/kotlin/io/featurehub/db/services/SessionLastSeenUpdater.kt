package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.featurehub.db.model.query.QDbLogin
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Keeps a session's last seen time (fh_login.last_seen) up to date without a database write on every request.
 *
 * Every authenticated request looks up its session, and used to write last_seen back each time, turning every read
 * into a write. Last seen only needs to be accurate to about a minute, so the session is only written when the last
 * seen time it was read with is older than [interval]: a busy client writes at most once per interval.
 *
 * The write is itself conditional (`... where last_seen < now - interval`), so when several instances read the same
 * stale value at once, only the first writes, and a write can never move last_seen backwards.
 *
 * `auth.session.last-seen-update-seconds` sets the interval, 60 seconds by default. 0 writes on every request (the
 * old behaviour), although still never backwards.
 */
open class SessionLastSeenUpdater @JvmOverloads constructor(
  interval: Duration? = null,
  private val clock: Clock = Clock.systemUTC()
) {
  @ConfigKey("auth.session.last-seen-update-seconds")
  var updateSeconds: Long? = 60

  val interval: Duration

  init {
    if (interval == null) {
      DeclaredConfigResolver.resolve(this)
      val seconds = updateSeconds ?: 60
      require(seconds >= 0) { "auth.session.last-seen-update-seconds must be 0 or more, was $seconds" }
      this.interval = Duration.ofSeconds(seconds)
    } else {
      require(!interval.isNegative) { "the last seen update interval must not be negative, was $interval" }
      this.interval = interval
    }
  }

  /**
   * Whether a session last seen at [lastSeen] is due to have its last seen time written.
   */
  fun isDue(lastSeen: Instant?, now: Instant = clock.instant()): Boolean =
    lastSeen == null || lastSeen.isBefore(now.minus(interval))

  /**
   * Records that the session [token] has just been used, if it is due.
   *
   * @param lastSeen the last seen time the session was just read with
   * @return true if last_seen was written, false if it was not due or another instance had already written it
   */
  fun seen(token: String, lastSeen: Instant?): Boolean {
    val now = clock.instant()

    if (!isDue(lastSeen, now)) {
      return false
    }

    return QDbLogin()
      .token.eq(token)
      .or()
        .lastSeen.isNull()
        .lastSeen.lt(now.minus(interval))
      .endOr()
      .asUpdate()
      .set("lastSeen", now)
      .update() > 0
  }
}
