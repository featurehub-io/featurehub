package io.featurehub.db.api

import io.featurehub.mr.model.Person
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * The scopes an MCP session may hold. OAuth clients ask for `mcp:read` and `mcp:full`; they are stored as `read` and
 * `full`, the same names personal access tokens use, and mean the same: `read` allows the read tools, `full` every
 * tool. A scope only ever narrows what the person may do: their own permissions are always checked too.
 */
object McpScopes {
  const val READ = "read"
  const val FULL = "full"

  /** the OAuth scope names, as clients ask for them and the discovery documents list them */
  const val OAUTH_READ = "mcp:read"
  const val OAUTH_FULL = "mcp:full"

  val oauthNames = listOf(OAUTH_READ, OAUTH_FULL)

  private val rank = mapOf(READ to 1, FULL to 2)

  /**
   * What a client asked for, as one of [READ] or [FULL]. Asking for nothing, or only for names we don't know, gets
   * [READ], never [FULL]: clients differ in how they ask, so the least is assumed.
   */
  fun requested(scope: String?): String {
    val names = (scope ?: "").split(Regex("\\s+")).map { it.trim().lowercase() }
    return if (OAUTH_FULL in names || FULL in names) FULL else READ
  }

  /** the lower of two scopes */
  fun min(a: String, b: String): String = if ((rank[a] ?: 1) <= (rank[b] ?: 1)) a else b

  /** the higher of two scopes */
  fun max(a: String, b: String): String = if ((rank[a] ?: 1) >= (rank[b] ?: 1)) a else b

  /** the stored value as one scope: anything not known reads as [READ] */
  fun parse(stored: String?): String = if (stored?.trim()?.lowercase() == FULL) FULL else READ

  /** the scopes a session with this one may use: full includes read */
  fun expand(scope: String): Set<String> = if (scope == FULL) setOf(READ, FULL) else setOf(READ)

  /** the OAuth form, for a token response */
  fun oauth(scope: String): String = if (scope == FULL) "$OAUTH_READ $OAUTH_FULL" else OAUTH_READ

  fun isKnown(scope: String?): Boolean = scope == READ || scope == FULL
}

/** who may connect an AI assistant (System Config `mcp.access`) */
enum class McpAccessMode { NONE, EVERYONE, GROUPS }

/** whether any client may connect, or only those on the allowlist (System Config `mcp.client-policy`) */
enum class McpClientPolicy { ANY, ALLOWLIST }

/**
 * what MCP may change in a production environment (System Config `mcp.production-writes`). It covers changing a value;
 * creating a feature isn't covered, although a new boolean feature starts false and locked in every environment.
 * The check uses the environment as it was read at the start of the call, so an environment marked production while a
 * change is being saved isn't caught: an accepted gap, as permissions by environment label will replace this.
 */
enum class McpProductionWrites { ALLOW, CONFIRM, DENY }

/**
 * A group of MCP tools an organisation can switch off: each is on unless the organisation turns it off (System Config
 * `mcp.skills.<key>`). Every tool that changes something belongs to one. A tool in no skill is always offered, as far
 * as the session's scope allows: the tools that only read are in none.
 */
enum class McpSkill(
  /** the part of its System Config key after `mcp.skills.`, and how the admin app names it */
  val key: String,
) {
  /** Setting a feature's own value in an environment: turning it on or off, or changing what it is */
  FEATURE_VALUES("feature-values"),

  /**
   * Setting the value a strategy serves, for strategies already attached to a feature value: its own, and the
   * application or portfolio strategies linked to it. Nothing else about the strategy or the value changes.
   */
  STRATEGY_VALUES("strategy-values"),

  /** Retiring a feature in an environment, and bringing it back. Its value doesn't change */
  RETIRE_FEATURES("retire-features"),

  /** Creating a feature in an application, which gives it its starting value in every environment */
  CREATE_FEATURES("create-features"),

  /** Changing a feature's name and description, but not its key or type */
  FEATURE_DETAILS("feature-details");

  companion object {
    fun ofKey(key: String): McpSkill? = entries.firstOrNull { it.key == key }
  }
}

/** why a session stopped working. Refusing a refresh with one of these makes the person log in again */
enum class McpEndReason { REVOKED, EXPIRED, POLICY_DENIED, USER_DISABLED, REFRESH_REUSED }

/** an organisation's MCP settings, from System Config */
data class McpPolicy @JvmOverloads constructor(
  val access: McpAccessMode,
  val maxSessionTtl: Duration,
  val accessTokenTtl: Duration,
  val clientPolicy: McpClientPolicy,
  /** https client metadata URLs, and https redirect hosts (no scheme) */
  val allowedClients: Set<String>,
  val productionWrites: McpProductionWrites,
  /**
   * With the allowlist, whether assistants on the person's own computer that receive access at a loopback address or
   * localhost (such as desktop and editor assistants) may also connect. Which program they are can't be verified, so
   * they can't be listed by name. Not an app's link: see [trustedAppSchemes] (System Config `mcp.allow-local-assistants`)
   */
  val allowLocalAssistants: Boolean = false,
  /**
   * With the allowlist, the app-link schemes (such as `cursor`, lowercase and without the colon) whose links may
   * receive access. Nothing shows which app opens a link, and a browser's (`x-safari-https:`) opens a website, so an
   * app's link is only let in when a superuser has listed its scheme (System Config `mcp.trusted-app-schemes`)
   */
  val trustedAppSchemes: Set<String> = setOf(),
  /** the skills the organisation has switched off: their tools aren't offered, and calling one is refused */
  val disabledSkills: Set<McpSkill> = setOf(),
) {
  fun allowsSkill(skill: McpSkill?): Boolean = skill == null || skill !in disabledSkills

  /**
   * Whether [client] may be used: one verified as an allowed identifier; one receiving access through an app's link
   * whose scheme is trusted; or with local assistants allowed, one that receives access at a loopback address or
   * localhost. One that was verified as nothing and receives access elsewhere (https to an IP address) may only connect
   * with [McpClientPolicy.ANY].
   */
  fun allowsClient(client: McpClientInfo): Boolean =
    clientPolicy == McpClientPolicy.ANY || when {
      client.clientIdentifier != null -> client.clientIdentifier in allowedClients
      client.appScheme != null -> client.appScheme in trustedAppSchemes
      else -> allowLocalAssistants && client.local
    }

  companion object {
    val DEFAULT_MAX_SESSION_TTL: Duration = Duration.ofDays(1)
    val LONGEST_SESSION_TTL: Duration = Duration.ofDays(30)
    val DEFAULT_ACCESS_TOKEN_TTL: Duration = Duration.ofMinutes(30)
    val SHORTEST_ACCESS_TOKEN_TTL: Duration = Duration.ofMinutes(5)
    val LONGEST_ACCESS_TOKEN_TTL: Duration = Duration.ofHours(24)

    /** what an organisation that has set nothing gets: nobody may connect */
    val DEFAULT = McpPolicy(McpAccessMode.NONE, DEFAULT_MAX_SESSION_TTL, DEFAULT_ACCESS_TOKEN_TTL,
      McpClientPolicy.ANY, setOf(), McpProductionWrites.DENY)
  }
}

/** who a session's client is, as far as anything was verified */
data class McpClientInfo(
  /** the client_id it used: a metadata document URL, or the signed id registration returned */
  val clientId: String,
  /** what the client calls itself. Never trusted on its own */
  val clientName: String,
  /** what was verified: its https metadata URL, or the https host all its redirect URIs are on. Null for nothing */
  val clientIdentifier: String?,
  /**
   * where the authorization code went: the https or http host, or for an app's link, the link as far as its host
   * (`cursor://anysphere.cursor-mcp`, or `vscode:` with none), so its scheme is kept with a session
   */
  val redirectHost: String,
  /** whether that redirect was https, so only that host could receive the code */
  val redirectVerified: Boolean,
) {
  /**
   * Whether nothing was verified and the client receives access on the person's own computer: at a loopback address or
   * localhost, as desktop and editor assistants do, rather than at an IP address that could be anywhere. Never an app's
   * link, which opens whatever app claims its scheme: that may be a browser, which passes the access on to a website.
   */
  val local: Boolean
    get() = clientIdentifier == null && appScheme == null && isLocalHost(redirectHost)

  /** for a client receiving access through an app's link, the link's scheme (`cursor`); null for http and https */
  val appScheme: String?
    get() = if (redirectVerified) null else appLinkPattern.find(redirectHost)?.groupValues?.get(1)

  companion object {
    /** schemes a browser runs or shows itself, which no app may claim, so are never a redirect */
    val REFUSED_SCHEMES = setOf("javascript", "data", "vbscript", "file", "about", "blob", "ws", "wss", "ftp",
      "mailto", "chrome", "chrome-extension", "view-source")
    private val loopbackAddresses = setOf("127.0.0.1", "[::1]", "::1")
    // a host never has a colon in it, apart from an IPv6 address, which starts with [ (or a colon, for ::1)
    private val appLinkPattern = Regex("^([a-z][a-z0-9+.-]*):")

    /**
     * Whether a redirect that can't be verified, to [host], is to the person's own computer: a loopback address,
     * localhost or a name under it. Only the host is kept with a session, so any other IP address isn't counted.
     */
    fun isLocalHost(host: String): Boolean = host.lowercase().trimEnd('.').let {
      it in loopbackAddresses || it == "localhost" || it.endsWith(".localhost")
    }
  }
}

data class NewMcpSession(
  val personId: UUID,
  val organisationId: UUID,
  val client: McpClientInfo,
  /** what the person approved: [McpScopes.READ] or [McpScopes.FULL] */
  val scope: String,
  /** `local`, or the identity provider's code */
  val loginProvider: String,
  val whenAuthenticated: Instant,
)

/** tokens to hand to the client once; only their hashes are kept */
data class IssuedMcpTokens(
  val sessionId: UUID,
  val accessToken: String,
  val refreshToken: String,
  val accessExpiresAt: Instant,
  /** what the session may do now, which may be less than was granted */
  val scope: String,
)

sealed class McpRefreshResult {
  class Refreshed(val tokens: IssuedMcpTokens) : McpRefreshResult()

  /** the session has ended (or never existed): the person must log in again */
  class Ended(val reason: McpEndReason?) : McpRefreshResult()

  /**
   * the refresh token was used a moment ago, by another refresh from the same client that won the race. The session
   * is left alone, and the client keeps the tokens that refresh got.
   */
  object AlreadyRefreshed : McpRefreshResult()
}

/** a session that may make this call */
data class ActiveMcpSession(
  val id: UUID,
  /** only the id, email, name, person type and whether the password must be reset are filled in */
  val person: Person,
  val organisationId: UUID,
  /** what was approved */
  val grantedScope: String,
  /** what it may do now: the granted scope capped by the person's groups */
  val scope: String,
  val client: McpClientInfo,
  val policy: McpPolicy,
)

sealed class McpSessionCheck {
  /** no session has this token, or its access token has expired: the client should refresh */
  object Unknown : McpSessionCheck()

  /** the session exists but may not be used now */
  class Refused(val reason: McpEndReason, val message: String) : McpSessionCheck()

  class Active(val session: ActiveMcpSession) : McpSessionCheck()
}

/** a session as people and admins see it in lists */
data class McpSessionSummary(
  val id: UUID,
  val personId: UUID,
  val personName: String?,
  val personEmail: String?,
  val client: McpClientInfo,
  val scope: String,
  val loginProvider: String,
  val whenCreated: Instant,
  val whenAuthenticated: Instant,
  /** when the person must log in again, with today's limit applied */
  val expiresAt: Instant,
  val whenLastUsed: Instant?,
  val whenRevoked: Instant?,
  val revokeReason: McpEndReason?,
)

data class McpAccessGroup(
  val groupId: UUID,
  val maxScope: String,
)

data class McpAccessGroupDetail(
  val groupId: UUID,
  val groupName: String,
  /** null for the superuser group, which is in no portfolio */
  val portfolioId: UUID?,
  val portfolioName: String?,
  val maxScope: String,
)

interface McpSessionApi {
  class NoAccessException(message: String) : RuntimeException(message)
  class UnknownGroupException(groupId: UUID) : RuntimeException("there is no group $groupId in this organisation")

  /** the organisation this server serves */
  fun organisationHere(): UUID

  /** the organisation's settings, from a short cache */
  fun policy(organisationId: UUID): McpPolicy

  /** forget cached settings, after they change */
  fun forgetPolicy()

  /**
   * The most an AI assistant may do for this person, given the organisation's settings and the person's groups now,
   * or null for nothing. Someone in no group of the organisation may do nothing, whatever the settings.
   */
  fun scopeCeiling(personId: UUID, organisationId: UUID, policy: McpPolicy): String?

  /**
   * A new session for an approved client, after a login. The scope is capped by [scopeCeiling].
   *
   * @throws NoAccessException when the person may not connect an AI assistant, or not this client
   */
  fun create(session: NewMcpSession): IssuedMcpTokens

  /** the session holding this access token, checked against today's settings, its person and its groups */
  fun check(accessToken: String, ipAddress: String?): McpSessionCheck

  /**
   * As [check], for a server that only accepts sessions of `organisationId` (any, when it is null): another
   * organisation's session is unknown, and its use isn't recorded.
   */
  fun check(accessToken: String, ipAddress: String?, organisationId: UUID?): McpSessionCheck

  /**
   * New tokens for a refresh token, with the same checks as [check]. The old refresh token is single use: presented
   * again within a few seconds it lost a race and changes nothing; after that, it was copied, so the session is
   * revoked. The old access token still works for a minute, for calls already on their way.
   */
  fun refresh(refreshToken: String): McpRefreshResult

  /** the client id of the session this refresh token (or the one it just replaced) belongs to, or null if none */
  fun refreshClient(refreshToken: String): String? = null

  /** the person's own sessions, live ones first, then ended ones still kept */
  fun sessionsFor(personId: UUID): List<McpSessionSummary>

  /** every live session in the organisation */
  fun liveSessions(organisationId: UUID): List<McpSessionSummary>

  /**
   * End a session. With [ownerId], only if it is theirs.
   * @return whether a live session was ended
   */
  fun revoke(sessionId: UUID, revokedBy: UUID, ownerId: UUID?): Boolean

  /** end every live session of this person, such as when they are disabled or must reset their password */
  fun revokeAllFor(personId: UUID, revokedBy: UUID?, reason: McpEndReason): Int

  /**
   * Apply a lower `mcp.session.max-ttl` to live sessions: those already past it end, the others' hard expiry comes
   * down. Raising it later never brings an ended session back.
   */
  fun applyMaxSessionTtl(organisationId: UUID, maxSessionTtl: Duration): Int

  fun accessGroups(organisationId: UUID): List<McpAccessGroupDetail>

  /**
   * Replace the groups whose members may connect when `mcp.access` is GROUPS.
   * @throws UnknownGroupException for a group not in the organisation
   */
  fun replaceAccessGroups(organisationId: UUID, groups: List<McpAccessGroup>, changedBy: UUID): List<McpAccessGroupDetail>

  /**
   * Delete sessions that ended before [before], with the authorization codes that got them.
   * @return how many sessions were deleted
   */
  fun deleteEndedBefore(before: Instant, limit: Int): Int

  /**
   * Delete sign-ins that never became a session: pending requests that expired before [before], and authorization
   * codes that did without getting a session. At most [limit] of each.
   * @return how many were deleted: 0 when there are none left
   */
  fun deleteExpiredSignIns(before: Instant, limit: Int): Int
}
