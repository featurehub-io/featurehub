package io.featurehub.mr.auth

import io.featurehub.lifecycle.WebBaggageSource
import jakarta.ws.rs.container.ContainerRequestContext


class BaggageSourceAuth: WebBaggageSource {
  override fun sourceBaggage(carrier: ContainerRequestContext): List<Pair<String, String>> {
    carrier.securityContext?.userPrincipal?.let {
      val holder = it as AuthHolder
      // an identity provider's SCIM token acts for no person
      holder.person?.id?.let {  id ->
        return listOf(Pair("x-fh-uid", id.id.toString()))
      }
    }

    return listOf()
  }

  // only an authenticated request says who the caller is, and which personal access token it used (the auth
  // listener adds x-fh-pat): one sent by the caller could name anyone, so neither is ever taken from inbound baggage,
  // even if an operator lists it in opentelemetry.valid-baggage-headers. Any new x-fh- key the server sets about the
  // caller belongs here too.
  override fun ownedKeys(): Set<String> = setOf("x-fh-uid", "x-fh-pat", "x-fh-scim")
}
