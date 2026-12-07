package io.featurehub.db.password

import spock.lang.Specification


class PasswordSalterSpec extends Specification {
  private final String ALG = 'PBKDF2WithHmacSHA512'

  def "i can validated a salted password"() {
    given: "i have a salted password"
      String original = "Muppet\$%^actor"
    and: "I have a salter"
      PasswordSalter salter = new PasswordSalter()
    when: "i salt it"
      String salted = salter.saltPassword(original, ALG).get()
    then: "it validates"
      salter.validatePassword(original, salted, ALG)
  }

  def "i cannot salt a null password"() {
    when: "i salt a null password"
      String val = null;
      new PasswordSalter().saltPassword(null, ALG).ifPresent({v -> val = v})
    then:
      val == null
  }

  def "i cannot salt an empty password"() {
    when: "i salt an empty password"
      String val = null;
      new PasswordSalter().saltPassword("", ALG).ifPresent({v -> val = v})
    then:
      val == null
  }

  def "the configured iteration count is used, and stored with the hash"() {
    given:
      PasswordSalter salter = new PasswordSalter()
      salter.iterations = 2500
    when:
      String salted = salter.saltPassword("kwong-pastry", ALG).get()
    then:
      salted.startsWith("2500:")
      salter.validatePassword("kwong-pastry", salted, ALG)
    and: "a hash made with another count still validates"
      new PasswordSalter().validatePassword("kwong-pastry", salted, ALG)
  }

  def "a person with no password, or an unreadable hash, does not match rather than failing"() {
    expect:
      !new PasswordSalter().validatePassword("ormkorn", stored, ALG)
    where:
      stored << [null, "", "abc", "x:00:00", "1000:zz", "1000:0011:", "0:0011:0011"]
  }

  def "a wrong password does not match"() {
    given:
      PasswordSalter salter = new PasswordSalter()
      String salted = salter.saltPassword("always-wonder", ALG).get()
    expect:
      !salter.validatePassword("keep-silent", salted, ALG)
      !salter.validatePassword(null, salted, ALG)
  }

  def "a password with whitespace around it can be used to sign in"() {
    given:
      PasswordSalter salter = new PasswordSalter()
      String salted = salter.saltPassword("  sirilak tofu ", ALG).get()
    expect:
      salter.validatePassword("  sirilak tofu ", salted, ALG)
      !salter.validatePassword("sirilak tofu", salted, ALG)
  }

  def "a password hashed with its whitespace removed, as they used to be, still signs in"() {
    given: "what was stored for '  lingling  '"
      PasswordSalter salter = new PasswordSalter()
      String salted = salter.saltPassword("lingling", ALG).get()
    expect:
      salter.validatePassword("  lingling  ", salted, ALG)
      salter.validatePassword("lingling", salted, ALG)
  }

  def "matchingPassword gives the form of the password that matched"() {
    given:
      def salter = new PasswordSalter()
      def asTyped = salter.saltAnyPassword(" ormkorn ", "PBKDF2WithHmacSHA512")
      // passwords used to be trimmed before hashing, so an old hash is of the trimmed form
      def oldTrimmed = salter.saltAnyPassword("ormkorn", "PBKDF2WithHmacSHA512")
    expect:
      salter.matchingPassword(" ormkorn ", asTyped, "PBKDF2WithHmacSHA512") == " ormkorn "
      salter.matchingPassword("ormkorn ", oldTrimmed, "PBKDF2WithHmacSHA512") == "ormkorn"
      salter.matchingPassword("ormkorn", oldTrimmed, "PBKDF2WithHmacSHA512") == "ormkorn"
      salter.matchingPassword("kornaphat", oldTrimmed, "PBKDF2WithHmacSHA512") == null
      salter.matchingPassword("ormkorn", null, "PBKDF2WithHmacSHA512") == null
  }
}
