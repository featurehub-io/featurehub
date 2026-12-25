package io.featurehub.mr.mcp.oauth

import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import java.time.Duration

/**
 * The few pages a person sees while connecting an AI assistant. They are plain HTML with no script, every value is
 * escaped, and they can't be framed (so a site can't trick someone into approving by overlaying the page).
 */
object McpPages {
  private const val CSP = "default-src 'none'; style-src 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'; " +
    "base-uri 'none'"

  fun escape(value: String?): String = buildString {
    (value ?: "").forEach {
      when (it) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&#39;")
        else -> append(it)
      }
    }
  }

  private fun page(title: String, body: String): String = """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="no-referrer"><title>${escape(title)}</title>
<style>
body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#f4f5f7;color:#1d1d1f;margin:0}
main{max-width:30rem;margin:3rem auto;background:#fff;border-radius:12px;padding:2rem;box-shadow:0 1px 4px rgba(0,0,0,.12)}
h1{font-size:1.3rem;margin-top:0}.muted{color:#5f6368;font-size:.9rem}.error{color:#b00020}
label{display:block;margin:.8rem 0 .3rem}input[type=email],input[type=password]{width:100%;padding:.5rem;box-sizing:border-box}
button,.button{display:inline-block;padding:.6rem 1.1rem;border-radius:6px;border:1px solid #1a73e8;background:#1a73e8;
color:#fff;font-size:1rem;text-decoration:none;cursor:pointer;margin:.3rem .3rem .3rem 0}
.secondary{background:#fff;color:#1a73e8}.choice{display:flex;gap:.5rem;align-items:flex-start;margin:.6rem 0}
.box{border:1px solid #dadce0;border-radius:8px;padding:.8rem;margin:1rem 0}
</style></head><body><main>$body</main></body></html>"""

  private fun respond(status: Int, html: String, cookies: List<NewCookie>): Response =
    Response.status(status).type("text/html; charset=utf-8")
      .header("Cache-Control", "no-store")
      .header("Content-Security-Policy", CSP)
      .header("X-Frame-Options", "DENY")
      .header("Referrer-Policy", "no-referrer")
      .entity(html)
      .apply { cookies.forEach { cookie(it) } }
      .build()

  fun error(status: Int, title: String, message: String, cookies: List<NewCookie> = listOf()): Response =
    respond(status, page(title, "<h1>${escape(title)}</h1><p>${escape(message)}</p>" +
      "<p class=\"muted\">You can close this window and try connecting again from your AI assistant.</p>"), cookies)

  /**
   * A way of signing in: a link to [url], or with [provider], a form posting the request and the provider to [url] (so
   * starting it can keep the request first).
   */
  data class LoginOption @JvmOverloads constructor(val name: String, val url: String, val provider: String? = null)

  /**
   * The client, as the person should judge it. It is only said to be on this computer when [redirectUri] certainly is:
   * the app that opens an app's link may be a browser, which sends the code on to a website.
   */
  private fun clientLine(clientName: String, redirectHost: String, verified: Boolean, redirectUri: String?): String =
    "<strong>${escape(clientName)}</strong> " + when {
      verified -> "<span class=\"muted\">(will receive access at ${escape(redirectHost)})</span>"
      McpRedirects.isThisComputer(redirectUri) ->
        "<span class=\"muted\">(an app on this computer: FeatureHub can't confirm which)</span>"
      McpRedirects.appLink(redirectUri) != null ->
        "<span class=\"muted\">(will receive access through the app that opens " +
          "${escape(McpRedirects.appLink(redirectUri))} links: FeatureHub can't confirm which app that is, and it " +
          "could pass access on to a website)</span>"
      // https to an IP address: not this computer, and not a site anyone can check. Or the redirect URI wasn't given
      else -> "<span class=\"muted\">(will receive access at ${escape(redirectHost)}, which FeatureHub can't " +
        "confirm)</span>"
    }

  fun login(
    here: String, requestId: String, clientName: String, redirectHost: String, verified: Boolean,
    providers: List<LoginOption>, passwordLogin: Boolean, error: String?, cookies: List<NewCookie>,
    redirectUri: String? = null,
  ): Response {
    val body = StringBuilder()
    body.append("<h1>Connect an AI assistant to FeatureHub</h1>")
    body.append("<p>${clientLine(clientName, redirectHost, verified, redirectUri)} wants to use FeatureHub as you. " +
      "Sign in to continue; you will be asked to approve it next.</p>")
    error?.let { body.append("<p class=\"error\">${escape(it)}</p>") }
    if (passwordLogin) {
      body.append("<form method=\"post\" action=\"${escape(here)}login\">" +
        "<input type=\"hidden\" name=\"request\" value=\"${escape(requestId)}\">" +
        "<label for=\"email\">Email</label><input id=\"email\" type=\"email\" name=\"email\" autocomplete=\"username\" required>" +
        "<label for=\"password\">Password</label><input id=\"password\" type=\"password\" name=\"password\" " +
        "autocomplete=\"current-password\" required><p><button type=\"submit\">Sign in</button></p></form>")
    }
    providers.forEach {
      if (it.provider == null) {
        body.append("<p><a class=\"button secondary\" href=\"${escape(it.url)}\">Sign in with ${escape(it.name)}</a></p>")
      } else {
        body.append("<form method=\"post\" action=\"${escape(it.url)}\">" +
          "<input type=\"hidden\" name=\"request\" value=\"${escape(requestId)}\">" +
          "<input type=\"hidden\" name=\"provider\" value=\"${escape(it.provider)}\">" +
          "<p><button type=\"submit\" class=\"secondary\">Sign in with ${escape(it.name)}</button></p></form>")
      }
    }
    if (!passwordLogin && providers.isEmpty()) {
      body.append("<p class=\"error\">There is no way to sign in here that can connect an AI assistant.</p>")
    }
    return respond(200, page("Connect an AI assistant", body.toString()), cookies)
  }

  fun consent(
    here: String, requestId: String, consentToken: String, personName: String, organisation: String?,
    clientName: String, redirectHost: String, verified: Boolean, mayChooseFull: Boolean, fullRequested: Boolean,
    sessionLength: Duration, cookies: List<NewCookie>, redirectUri: String? = null,
  ): Response {
    val body = StringBuilder()
    body.append("<h1>Allow this AI assistant?</h1>")
    body.append("<p>${clientLine(clientName, redirectHost, verified, redirectUri)} wants to use FeatureHub as " +
      "<strong>${escape(personName)}</strong>${organisation?.let { " in <strong>${escape(it)}</strong>" } ?: ""}.</p>")
    body.append("<form method=\"post\" action=\"${escape(here)}consent\">" +
      "<input type=\"hidden\" name=\"request\" value=\"${escape(requestId)}\">" +
      "<input type=\"hidden\" name=\"consent\" value=\"${escape(consentToken)}\"><div class=\"box\">")
    body.append("<div class=\"choice\"><input type=\"radio\" id=\"read\" name=\"scope\" value=\"read\"" +
      (if (!mayChooseFull || !fullRequested) " checked" else "") + "><label for=\"read\"><strong>Read only</strong>: " +
      "see portfolios, applications, environments, features and their values, including those marked secret.</label></div>")
    // read and change only when the assistant asked for it: it is given no more than it asked for, so offering it
    // otherwise would give a read-only connection to someone who chose to allow changes
    if (mayChooseFull && fullRequested) {
      body.append("<div class=\"choice\"><input type=\"radio\" id=\"full\" name=\"scope\" value=\"full\"" +
        (if (fullRequested) " checked" else "") + "><label for=\"full\"><strong>Read and change</strong>: also " +
        "change feature values and create or rename features, wherever you could yourself.</label></div>")
    }
    if (mayChooseFull && !fullRequested) body.append("<p class=\"muted\">This assistant only asked to read.</p>")
    body.append("</div><p class=\"muted\">It can do no more than you can. It stays connected for up to " +
      "${escape(describe(sessionLength))} unless you disconnect it sooner (in FeatureHub, under your AI assistant " +
      "connections).</p>")
    body.append("<button type=\"submit\" name=\"decision\" value=\"approve\">Allow</button>" +
      "<button type=\"submit\" name=\"decision\" value=\"deny\" class=\"secondary\">Deny</button></form>")
    return respond(200, page("Allow this AI assistant?", body.toString()), cookies)
  }

  fun describe(duration: Duration): String = when {
    duration.toDays() >= 2 && duration.toHours() % 24 == 0L -> "${duration.toDays()} days"
    duration.toHours() >= 2 && duration.toMinutes() % 60 == 0L -> "${duration.toHours()} hours"
    duration.toHours() == 1L && duration.toMinutes() == 60L -> "1 hour"
    duration.toDays() == 1L && duration.toHours() == 24L -> "1 day"
    else -> "${duration.toMinutes()} minutes"
  }
}
