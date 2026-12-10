package io.featurehub.encryption

import spock.lang.Specification

class SymmetricEncrypterIntegrationSpec extends Specification {

  def password = "SuperStrongPassword"
  def symmetricEncrypter = new SymmetricEncrypterImpl(password)

  def "should encrypt and decrypt plain text"() {
    given: "i have the source, password and salt"
      def source = "text to encrypt"

      def salt = "pink salt"
    when:
      def actual = symmetricEncrypter.encrypt(source, salt)
    then:
      actual != null
      def decryptedValue = symmetricEncrypter.decrypt(actual, salt)
      decryptedValue == source
  }

  def "should not decrypt when password is different"() {
    given: "i have the source, password and salt"
    def source = "text to encrypt"
    def password = "SuperStrongPassword"
    def salt = "pink salt"
    and:
    def encrypted = symmetricEncrypter.encrypt(source, salt)
    encrypted != null
    when:
      new SymmetricEncrypterImpl("wrongpassword").decrypt(encrypted, salt)
    then:
    thrown(RuntimeException)
  }

  def "should not decrypt when salt is different"() {
    given: "i have the source, password and salt"
    def source = "text to encrypt"
    def password = "SuperStrongPassword"
    def salt = "pink salt"
    and:
    def encrypted = symmetricEncrypter.encrypt(source, salt)
    encrypted != null
    when:
    symmetricEncrypter.decrypt(encrypted, "unknown")
    then:
    thrown(RuntimeException)
  }


  private static String everythingLogged(Throwable t) {
    def out = new StringWriter()
    t.printStackTrace(new PrintWriter(out))
    return out.toString()
  }

  def "a failure to encrypt never puts the secret in the exception"() {
    given:
      def secret = "xoxb-kwong-pastry-slack-token"
    when: "an empty salt makes key derivation fail"
      symmetricEncrypter.encrypt(secret, "")
    then:
      def e = thrown(RuntimeException)
      e.message == "Error occurred when trying to encrypt a secret"
      e.cause != null
      !everythingLogged(e).contains(secret)
  }

  def "a failure to decrypt never puts the encrypted secret in the exception"() {
    given:
      def encrypted = symmetricEncrypter.encrypt("Authorization: Bearer orm-and-ling", "pink salt")
    when:
      new SymmetricEncrypterImpl("wrongpassword").decrypt(encrypted, "pink salt")
    then:
      def e = thrown(RuntimeException)
      e.message == "Error occurred when trying to decrypt a secret"
      e.cause != null
      !everythingLogged(e).contains(encrypted)
      !everythingLogged(e).contains("orm-and-ling")
  }
}
