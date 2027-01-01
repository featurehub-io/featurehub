package io.featurehub.web.security.saml

import jakarta.ws.rs.core.MediaType
import jakarta.ws.rs.core.NewCookie
import jakarta.ws.rs.core.Response
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/**
 * The two pages a SAML login can show before it signs anyone in. Neither can be framed, cached or load anything.
 */
object SamlPages {
  /** the form field the identity provider posts its response in */
  const val RESPONSE_FIELD = "SAMLResponse"

  /** the form field a Continue carries its token in */
  const val CONFIRM_FIELD = "fh_confirm"

  /** the query parameter a response posted again from [repost] arrives with, so it is only posted again once */
  const val REPOSTED_PARAMETER = "fh_reposted"

  private const val SUBMIT_SCRIPT = "document.forms[0].submit();"
  private val submitScriptHash = "sha256-" + Base64.getEncoder().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(SUBMIT_SCRIPT.toByteArray(StandardCharsets.UTF_8)))

  private const val STYLE = "body{font-family:system-ui,sans-serif;max-width:32rem;margin:4rem auto;padding:0 1rem;" +
    "line-height:1.5}button{font-size:1rem;padding:.5rem 1.5rem;margin-right:1rem}"
  private val styleHash = "sha256-" + Base64.getEncoder().encodeToString(
    MessageDigest.getInstance("SHA-256").digest(STYLE.toByteArray(StandardCharsets.UTF_8)))

  fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&#39;")

  private fun page(html: String, script: Boolean, vararg cookies: NewCookie): Response =
    Response.ok(html, MediaType.TEXT_HTML_TYPE.withCharset("UTF-8"))
      .header("Content-Security-Policy", "default-src 'none'; style-src '$styleHash'; " +
        (if (script) "script-src '$submitScriptHash'; " else "") + "frame-ancestors 'none'; base-uri 'none'")
      .header("X-Frame-Options", "DENY")
      .header("Cache-Control", "no-store")
      // not no-referrer: a browser would then send these pages' own posts with Origin: null, and one that doesn't send
      // Sec-Fetch-Site couldn't be told apart from another site's (SamlBrowserBinding.postedFromHere)
      .header("Referrer-Policy", "same-origin")
      .cookie(*cookies)
      .build()

  /**
   * Posts the identity provider's response again, from this server's own page, so the cookies this browser has for
   * it are sent with it. Without script, the person presses the button.
   */
  fun repost(assertionConsumerUrl: String, samlResponse: String): Response = page("""
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Signing in</title><style>$STYLE</style></head>
<body><form method="post" action="${escape(assertionConsumerUrl)}?$REPOSTED_PARAMETER=1">
<input type="hidden" name="$RESPONSE_FIELD" value="${escape(samlResponse)}">
<noscript><p>Your identity provider has signed you in.</p><button type="submit">Carry on</button></noscript>
</form><script>$SUBMIT_SCRIPT</script></body></html>
""".trimIndent(), true)

  /**
   * Asks the person whether to sign in, before anything is: the login didn't start in this browser, so it may be
   * someone else's account being pushed into it.
   */
  fun confirm(assertionConsumerUrl: String, samlResponse: String, token: String, signInTo: String, email: String,
              cancelUrl: String, vararg cookies: NewCookie): Response = page("""
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Sign in?</title><style>$STYLE</style></head>
<body><h1>Sign in to ${escape(signInTo)}?</h1>
<p>Your identity provider has signed you in as <strong>${escape(email)}</strong>.</p>
<p>If you didn't just ask to sign in to ${escape(signInTo)}, or that isn't you, cancel: someone may be trying to sign
you in to their account, to see what you then enter.</p>
<form method="post" action="${escape(assertionConsumerUrl)}">
<input type="hidden" name="$RESPONSE_FIELD" value="${escape(samlResponse)}">
<input type="hidden" name="$CONFIRM_FIELD" value="${escape(token)}">
<button type="submit">Continue</button><a href="${escape(cancelUrl)}">Cancel</a>
</form></body></html>
""".trimIndent(), false, *cookies)
}
