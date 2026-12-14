package io.featurehub.web.security.saml

import cd.connect.app.config.ThreadLocalConfigurationSource
import jakarta.ws.rs.client.Client
import spock.lang.Specification

import java.security.cert.X509Certificate

class SamlCertificateConverterSpec extends Specification {
  // two different self-signed certificates: the one in use and the one being rotated in
  static final String CURRENT_CERT = 'MIIDAjCCAeqgAwIBAgIUX+4uBXwlDNxIveMdfMa4lzs+wAEwDQYJKoZIhvcNAQELBQAwITEfMB0GA1UEAwwWY3VycmVudC5zcC5l' +
    'eGFtcGxlLmNvbTAeFw0yNjEyMTAyMzIyNDdaFw0zNjEyMDcyMzIyNDdaMCExHzAdBgNVBAMMFmN1cnJlbnQuc3AuZXhhbXBsZS5j' +
    'b20wggEiMA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQC8fsXn8FKgTm5Stqloc1AdsSA8A1q/3fCrDf1PHApUVhmJZ0ur1C33' +
    'HjgIqHqg3mZRe5huAasmDiYEAtTICq7pgkorZRgDn9zw2P1WuswDmUngPZraW1cP4UvhGdn1jmC5F4AwhVdpOzOdxn91MsgJyPUq' +
    'e4y+vz4IGgV3Bm+rOa8ORwxTLS/zo7zE6oC+yKdGF7EvNDNtpzmaocgwP89aSNMOEfk5+vkderfdcK2iRtTTJLs1jNcGhHi23UED' +
    'gz0c1DRLPY5pU1btrLhVhY6CCKaON9SRz6nOTCr1AZEfDZUCk+8aNOqq407CrO6A7eIoqcxRWs8z8WHcNpHwaIi7AgMBAAGjMjAw' +
    'MB0GA1UdDgQWBBRdwK5Vy8NSDSQ5ci3ZgeT1wW2SdzAPBgNVHRMBAf8EBTADAQH/MA0GCSqGSIb3DQEBCwUAA4IBAQCBtX8gvpBD' +
    'sJuKNFBEt0Ww5qQ2qXE016wLkvbwDSHZZNme8v2+HyQHEk8HhQJLgxdpcVMh5mEb7A0csHkykiA0uXK+5AeIl5mXv7p3eTzOeayR' +
    'IMb4JfLJzOnGlkJsCnD+wfAJQ0NHNyZ0vMTaXrymu6bTPVGD51Fe95l0GxAE95faamnG6oAJ2saEkoaWFDd5UphUv70+wg2wtXis' +
    'GNvfDpXNlYfhcDh0ifCGne8rRY3pM9nu39h4qkhzTTV41KuJiuuE8vwz72eJV4MwwQ9kJvsdjcIaZ40PsDbk5EEjtLGw0lubhn4Y' +
    'tYX/1nqQX6qcP+REkvUVY28lXlf2rnaY'

  static final String NEXT_CERT = 'MIIC/DCCAeSgAwIBAgIUGstgTtK/RXIGDBRsyKEyhvvjXIAwDQYJKoZIhvcNAQELBQAwHjEcMBoGA1UEAwwTbmV4dC5zcC5leGFt' +
    'cGxlLmNvbTAeFw0yNjEyMTAyMzIyNDdaFw0zNjEyMDcyMzIyNDdaMB4xHDAaBgNVBAMME25leHQuc3AuZXhhbXBsZS5jb20wggEi' +
    'MA0GCSqGSIb3DQEBAQUAA4IBDwAwggEKAoIBAQCkIqEHsW/WZ2b2nXYfU0xr8jVWYvfkR8ggKxtLSeVSGWJS/DEwaapuLvEy2Xpm' +
    'oAT7+OjRXuw8+xkEm/StJP7RHh/UWet0+h126R+YXPaOI097lSwX979xezgAXRpl7Ms+ZzNoxiwdqbJK5yhqQTxrARO/BxJozR9f' +
    '8Ca1YJ9O115RtktGUv2wQvX5SVkjmoiIh82rwQVAyg0eHRfav9ApqznL69MEr/VdO7IpE00pY3ZI1Lyc0tEk/zav4UUzCBzCK+Nv' +
    '03R/NiRh6k8X50J8wwWGxF6vqp2e9BMdbKsncmeiR6AANDM6ivql+3zqNc2GfX5QXRCZ/2gwzKJB2ruTAgMBAAGjMjAwMB0GA1Ud' +
    'DgQWBBQHpL1fqIdiNMDDwY5rgMw/l7CRXzAPBgNVHRMBAf8EBTADAQH/MA0GCSqGSIb3DQEBCwUAA4IBAQAcdZR8Kci2Y8hi/QFN' +
    'fSBqIG7h6pYt9Bg12yuPgOUNe3/T60bNqjjmJjyzMNz0pdJ+T0neNUExRZ89mFMGdIk+n/pkXHKqUNNZ7Ej7MtBWOUq7RjIjKWCB' +
    '454oiQtiLHiU99Ia5Yab0N1VkZPPaWEI5wVVdOI6vtkBcDMQigHyqZQJEKLin9O3ZO7WjLPmBii541eYckdnbSewByLkzS3+o3Tf' +
    '5NRLaA58ANc+KXoRYrC3QwZrhNOI1ZAXGlDt1S9ZOqlJDT4qdIMZ2tJbEmaDOoIcxq4igMO/zuRUTeCmGDpg4No3MkrRlgH6mQHw' +
    '1QtJN/E59Ek9z+1cxSXKlyZH'

  // a throwaway RSA key generated only for this test, matching CURRENT_CERT. It protects nothing and is not a
  // leaked secret.
  static final String PRIVATE_KEY = 'MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQC8fsXn8FKgTm5Stqloc1AdsSA8A1q/3fCrDf1PHApUVhmJZ0ur' +
    '1C33HjgIqHqg3mZRe5huAasmDiYEAtTICq7pgkorZRgDn9zw2P1WuswDmUngPZraW1cP4UvhGdn1jmC5F4AwhVdpOzOdxn91MsgJ' +
    'yPUqe4y+vz4IGgV3Bm+rOa8ORwxTLS/zo7zE6oC+yKdGF7EvNDNtpzmaocgwP89aSNMOEfk5+vkderfdcK2iRtTTJLs1jNcGhHi2' +
    '3UEDgz0c1DRLPY5pU1btrLhVhY6CCKaON9SRz6nOTCr1AZEfDZUCk+8aNOqq407CrO6A7eIoqcxRWs8z8WHcNpHwaIi7AgMBAAEC' +
    'ggEAAnwpX8VrUXG3Qp/l29qpU7riEeh5ac4jPh4RGNnlyPbZn1YdSUai1H8xfeu6siQ8dRaMC+c5uma1WZgv9fMuGyX8lFXg2ytg' +
    'Xkx+Coar6eA7eRlW0Uoi+7KcrXsJxJL783S72+fmHx0IsSvMwl7JBFgB4219jYY36yNsrwUGs9so/b7B+/ZidAUJtZvjkdmsv/dl' +
    '1eivT0xPik+tjRmbcTOdeb9ey/xcGXi5Vdq3pz0Mcw71ssCmtJFXGJ9XkAbU6vqKOL9DPJLu0eT6Px9Gg7oxRIIM4xxQuOlMXJcy' +
    'ngSZJTxkNDCFwaInZnBLSRjrQ1/QNL9L8oRj5hS0s1PmAQKBgQD4S17+l1ANQ52SFelO7VLUY74JRVJgZMyI7qMQX1UJiIM9HGaS' +
    'GLm52W0jVQGEUVj1SZ+okKkWD9SJyFuhjkUmhHz8bneA1MG6/vGbBebFP/SIVQH7sOX4fj4LjaGv1OeDY5/RTXbvyWT9FTwa+oXn' +
    'ViLgWrbfK27vqUTDThrVYwKBgQDCWFBuHPCRYfPgavm7+DPeP++j+Irx2r6XAY9Z9LjVlGvnUWs91taOIXBN19N0lqWrW3j/LH1l' +
    'V9vif4/KT8rYbdWtaC+KEr2j+9P2K50ds6WZ3ic2Kgm9/H5WjD7t92sOtQRIS1d6Pfbm1dPe9vArU/xhIXRTDSZ4k/NaedRqyQKB' +
    'gBSsqfdHACpqk+dDHc8tobT/rSY2eHqASiuouzk0xu7pSAxBniTSHDzmZtkHTf4HjAG4pKuzh/DHVqo2XbLhFs7zPzkBtb+rd4or' +
    'ilCfOCz6e1ESyvx7KVr8oAv0Oh9a+gANvpP+AEZNHbSZHQ0eCSJPIM5Pn2SLyEv6azhb+44DAoGAHepKNyjtPvO8/oZ4+p4yHbvp' +
    'v2u6t4/cVpI+5rHs4bN/CJRX1aUEUcyD5Peb7Q5jYgUqktzeUIM9rZfFInc12irOAWtQJgjMeDmDXxlHjhLhItY3YvcFmOEM8XWV' +
    'GjxDlnf2uMogJQj0wIOZoXCRd5nt92WW6lHT4iukAgFO2UECgYEAujJ482lhRqivw7CLnXTRItmx0FMNN8fj7wfA3J76d9TlAZAF' +
    'r0IZ4kUHOkUE9RQLOWiSnnSnesnXuCnLLklzf/qhfMEsqOjLcuJ05bnjp5MaZ9UaXWT7XL4uTcwt3FTXkL9hVozJ0uLyWGWxO0U0' +
    'b+sWBIQZJe7TEKZpKrE+O+k='

  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  private static String der(X509Certificate cert) {
    return Base64.encoder.encodeToString(cert.encoded)
  }

  def "the new certificate slot holds the new certificate, not the current one"() {
    when:
      def converter = new SamlCertificateConverter(CURRENT_CERT, NEXT_CERT, PRIVATE_KEY, "RSA")
    then:
      der(converter.x509Certificate) == CURRENT_CERT
      der(converter.x509CertificateNew) == NEXT_CERT
      converter.x509CertificateNew.subjectX500Principal.name == "CN=next.sp.example.com"
  }

  def "without a new certificate the slot is empty"() {
    when:
      def converter = new SamlCertificateConverter(CURRENT_CERT, null, PRIVATE_KEY, "RSA")
    then:
      der(converter.x509Certificate) == CURRENT_CERT
      converter.x509CertificateNew == null
  }

  def "the service provider metadata publishes both certificates during a rotation"() {
    given:
      ThreadLocalConfigurationSource.createContext([
        "saml.kwong.idp.entity-id": "http://entityid",
        "saml.kwong.sp.base-url": "https://featurehub.example.com",
        "saml.kwong.sp.x509-cert": CURRENT_CERT,
        "saml.kwong.sp.x509-cert-new": NEXT_CERT,
        "saml.kwong.sp.private-key": PRIVATE_KEY,
        "saml.kwong.idp.metadata-file": getClass().getResource("/file-metadata.xml").file,
      ])
    when:
      // the metadata wraps base64 across lines
      def metadata = new EnvironmentalSamlServiceProviderConfig("kwong", Mock(Client)).saml2Settings().SPMetadata
        .replaceAll("\\s", "")
    then:
      metadata.contains(CURRENT_CERT)
      metadata.contains(NEXT_CERT)
  }
}
