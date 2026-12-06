package io.featurehub.mr.dacha2.rest

import cd.connect.openapi.support.ApiResponse
import io.featurehub.dacha2.api.Dacha2Service
import io.featurehub.dacha2.api.Dacha2ServiceClient
import io.featurehub.mr.dacha2.MRDacha2ApiFeature
import io.featurehub.mr.events.dacha2.CacheApi
import io.featurehub.mr.model.Dacha2Environment
import io.featurehub.mr.model.Dacha2ServiceAccount
import jakarta.inject.Inject
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.NotFoundException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.*

/**
 * MR's API that a standalone Dacha2 calls to fill its cache. If any keys are given, every call must carry one of them.
 */
class Dacha2Resource(private val cacheApi: CacheApi, apiKeys: List<String>) : Dacha2Service {
  @Inject
  constructor(cacheApi: CacheApi) : this(cacheApi, MRDacha2ApiFeature.configuredApiKeys())

  // blank keys don't count, whoever constructs this, so a blank key can never be matched by an empty header
  private val apiKeys: List<ByteArray> = apiKeys.map { it.trim() }.filter { it.isNotEmpty() }
    .map { it.toByteArray(StandardCharsets.UTF_8) }

  override fun getEnvironment(id: UUID, key: String?): Dacha2Environment {
    checkKey(key)

    val env = cacheApi.getEnvironment(id) ?: throw NotFoundException()

    return Dacha2Environment().env(env)
  }

  override fun getServiceAccount(id: String, key: String?): Dacha2ServiceAccount {
    checkKey(key)

    val serviceAccount = cacheApi.getServiceAccount(id) ?: throw NotFoundException()

    return Dacha2ServiceAccount().serviceAccount(serviceAccount)
  }

  private fun checkKey(key: String?) {
    // with keys configured this API is on the public interface, so a key is required: leaving the header out must not
    // get around the check. Without keys it is only ever mounted on the internal port (see MRDacha2ApiFeature).
    if (apiKeys.isEmpty()) {
      return
    }

    if (key == null) {
      throw ForbiddenException()
    }

    val supplied = key.toByteArray(StandardCharsets.UTF_8)

    // compare against every key in constant time so the response time doesn't give away how much of a key matched
    var matched = false
    apiKeys.forEach { if (MessageDigest.isEqual(it, supplied)) matched = true }

    if (!matched) {
      throw ForbiddenException()
    }
  }
}

/**
 * For party-server, where Dacha2 runs in the same process as MR: Dacha2 binds this as its client and so reads MR's
 * cache directly, without going through the REST API.
 */
class Dacha2ProxyClient @Inject constructor(private val cacheApi: CacheApi) : Dacha2ServiceClient {
  override fun getEnvironment(id: UUID, key: String?): Dacha2Environment {
    val env = cacheApi.getEnvironment(id) ?: throw NotFoundException()

    return Dacha2Environment().env(env)
  }

  override fun getEnvironment(id: UUID, key: String?, extraHeaders: MutableMap<String, String>?): Dacha2Environment {
    throw NotImplementedError()
  }

  override fun getEnvironmentWithHttpInfo(id: UUID, key: String?): ApiResponse<Dacha2Environment> {
    throw NotImplementedError()
  }

  override fun getServiceAccount(id: String, key: String?): Dacha2ServiceAccount {
    val serviceAccount = cacheApi.getServiceAccount(id) ?: throw NotFoundException()

    return Dacha2ServiceAccount().serviceAccount(serviceAccount)
  }

  override fun getServiceAccount(
    id: String,
    key: String?,
    extraHeaders: MutableMap<String, String>?
  ): Dacha2ServiceAccount {
    throw NotImplementedError()
  }

  override fun getServiceAccountWithHttpInfo(id: String, key: String?): ApiResponse<Dacha2ServiceAccount> {
    throw NotImplementedError()
  }
}
