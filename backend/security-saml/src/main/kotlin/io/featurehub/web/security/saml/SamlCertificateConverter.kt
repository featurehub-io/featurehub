package io.featurehub.web.security.saml

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.*

class SamlCertificateConverter(x509Cert: String, x509CertNew: String?, spPrivateKey: String, spPrivateKeyAlgorithm: String) {
  /**
   * Logger.
   */
  private val log: Logger =
    LoggerFactory.getLogger(SamlCertificateConverter::class.java)

  val x509Certificate: X509Certificate
  val x509CertificateNew: X509Certificate?
  val privateKey: PrivateKey

  init {
    val cert = convertBase64EncodedStringToCert(x509Cert)

    x509Certificate = if (cert is X509Certificate) cert else {
      log.error("Certificate `{}` is not a valid X509 certificate", x509Cert)
      throw RuntimeException("Certificate not valid")
    }

    if (x509CertNew != null) {
      val newCert = convertBase64EncodedStringToCert(x509CertNew)
      x509CertificateNew = if (newCert is X509Certificate) newCert else {
        log.error("New Certificate `{}` is not a valid X509 certificate", x509CertNew)
        throw RuntimeException("Certificate not valid")
      }
    } else {
      x509CertificateNew = null
    }

    val kf = KeyFactory.getInstance(spPrivateKeyAlgorithm)

    val keySpecPKCS8 = PKCS8EncodedKeySpec(decode(spPrivateKey))
    privateKey = kf.generatePrivate(keySpecPKCS8)
  }

  companion object {
    private val log: Logger = LoggerFactory.getLogger(SamlCertificateConverter::class.java)
    val certFactory = CertificateFactory.getInstance("X.509")

    /**
     * The certificates and key for a provider set in the server's config, failing with a message that names the
     * setting that is wrong.
     */
    fun forProvider(provider: String, x509Cert: String, x509CertNew: String?, spPrivateKey: String,
                    spPrivateKeyAlgorithm: String): SamlCertificateConverter {
      certProblem(x509Cert)?.let {
        throw SamlMisconfigured("saml.$provider.sp.x509-cert isn't a base64 X.509 certificate (the text between its " +
          "BEGIN CERTIFICATE and END CERTIFICATE lines): $it")
      }
      x509CertNew?.let { certProblem(it) }?.let {
        throw SamlMisconfigured("saml.$provider.sp.x509-cert-new isn't a base64 X.509 certificate (the text between " +
          "its BEGIN CERTIFICATE and END CERTIFICATE lines): $it")
      }
      try {
        KeyFactory.getInstance(spPrivateKeyAlgorithm).generatePrivate(PKCS8EncodedKeySpec(decode(spPrivateKey)))
      } catch (e: Exception) {
        throw SamlMisconfigured("saml.$provider.sp.private-key isn't a base64 PKCS#8 $spPrivateKeyAlgorithm private " +
          "key (the text between BEGIN PRIVATE KEY and END PRIVATE KEY; convert a BEGIN RSA PRIVATE KEY one with " +
          "`openssl pkcs8 -topk8 -nocrypt`), or saml.$provider.sp.private-key-alg is wrong: " +
          "${e.javaClass.simpleName}: ${e.message}")
      }
      return SamlCertificateConverter(x509Cert, x509CertNew, spPrivateKey, spPrivateKeyAlgorithm)
    }

    private fun certProblem(cert: String): String? = try {
      if (convertBase64EncodedStringToCert(cert) is X509Certificate) null else "it isn't an X.509 certificate"
    } catch (e: Exception) {
      "${e.javaClass.simpleName}: ${e.message}"
    }

    /** base64, ignoring line breaks and spaces, as a certificate or key pasted from a PEM file has them */
    fun decode(text: String): ByteArray = Base64.getMimeDecoder().decode(text.trim())

    fun convertBase64EncodedStringToCert(x509Cert: String): Certificate {
      return certFactory.generateCertificate(ByteArrayInputStream(decode(x509Cert)))
    }
  }
}
