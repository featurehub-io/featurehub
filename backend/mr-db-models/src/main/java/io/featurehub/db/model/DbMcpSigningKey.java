package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.WhenCreated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/**
 * A key that signs the client ids dynamic client registration hands out, so a registration writes nothing to the
 * database: the id carries the client's metadata, and this server can tell it made it. Keys are rotated; the
 * previous one is still accepted for a day after, as ids last a day.
 */
@Entity
@Table(name = "fh_mcp_signing_key")
public class DbMcpSigningKey extends Model {
  @Id
  @Column(name = "key_id", length = 40)
  private String keyId;

  /** 32 random bytes, base64 */
  @Column(name = "secret", nullable = false, length = 100)
  private String secret;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  public @NotNull String getKeyId() {
    return keyId;
  }

  public void setKeyId(@NotNull String keyId) {
    this.keyId = keyId;
  }

  public @NotNull String getSecret() {
    return secret;
  }

  public void setSecret(@NotNull String secret) {
    this.secret = secret;
  }

  public @NotNull Instant getWhenCreated() {
    return whenCreated;
  }
}
