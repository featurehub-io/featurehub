package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.UUID;

/**
 * A refresh token an AI assistant connection has already used: a copy of it used again means the token was taken, so
 * the connection ends. Kept for as long as the connection is.
 */
@Entity
@Table(name = "fh_mcp_retired_refresh")
@Index(name = "idx_mcp_retired_refresh_session", columnNames = {"session_id"})
public class DbMcpRetiredRefresh extends Model {
  /** the token's hash */
  @Id
  @Column(name = "refresh_hash", length = 64)
  private final String refreshHash;

  @Column(name = "session_id", nullable = false)
  private final UUID sessionId;

  @Column(name = "when_retired", nullable = false)
  private final Instant whenRetired;

  public DbMcpRetiredRefresh(@NotNull String refreshHash, @NotNull UUID sessionId, @NotNull Instant whenRetired) {
    this.refreshHash = refreshHash;
    this.sessionId = sessionId;
    this.whenRetired = whenRetired;
  }

  public @NotNull String getRefreshHash() {
    return refreshHash;
  }

  public @NotNull UUID getSessionId() {
    return sessionId;
  }

  public @NotNull Instant getWhenRetired() {
    return whenRetired;
  }
}
