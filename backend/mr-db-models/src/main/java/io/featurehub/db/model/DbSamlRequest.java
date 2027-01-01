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
 * A SAML AuthnRequest this server sent. The IdP's response must name it (InResponseTo), and may answer it only once.
 * It is in the database because the response may be posted to a different server than the one that sent the request.
 */
@Entity
@Table(name = "fh_saml_request")
@Index(name = "idx_saml_request_expires", columnNames = {"when_expires"})
public class DbSamlRequest extends Model {
  @Id
  @Column(name = "request_id", length = 255)
  private String requestId;

  @Column(name = "registration_id", nullable = false, length = 100)
  private String registrationId;

  @Column(name = "when_expires", nullable = false)
  private Instant whenExpires;

  @Column(name = "when_answered")
  private Instant whenAnswered;

  public DbSamlRequest(@NotNull String requestId, @NotNull String registrationId, @NotNull Instant whenExpires) {
    this.requestId = requestId;
    this.registrationId = registrationId;
    this.whenExpires = whenExpires;
  }

  public String getRequestId() {
    return requestId;
  }

  public String getRegistrationId() {
    return registrationId;
  }

  public Instant getWhenExpires() {
    return whenExpires;
  }

  public Instant getWhenAnswered() {
    return whenAnswered;
  }
}
