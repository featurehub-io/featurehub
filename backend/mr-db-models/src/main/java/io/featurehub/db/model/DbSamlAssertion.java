package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/**
 * A SAML assertion that has been used to sign in, kept until it would no longer be accepted, so it can't be replayed.
 * The primary key makes the check and the record one step: a second insert of the same id fails.
 */
@Entity
@Table(name = "fh_saml_assertion")
@Index(name = "idx_saml_assertion_expires", columnNames = {"when_expires"})
public class DbSamlAssertion extends Model {
  @Id
  @Column(name = "assertion_id", length = 400)
  private String assertionId;

  @Column(name = "when_expires", nullable = false)
  private Instant whenExpires;

  public DbSamlAssertion(@NotNull String assertionId, @NotNull Instant whenExpires) {
    this.assertionId = assertionId;
    this.whenExpires = whenExpires;
  }

  public String getAssertionId() {
    return assertionId;
  }

  public Instant getWhenExpires() {
    return whenExpires;
  }
}
