package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import io.ebean.annotation.WhenCreated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One change to an environment label: what it was after the change, who made it and when. It isn't linked to the
 * label, so a removed label's history stays.
 */
@Entity
@Table(name = "fh_env_label_hist")
@Index(name = "idx_env_label_hist_label", columnNames = {"label_id"})
public class DbEnvironmentLabelHistory extends Model {
  public enum ChangeType {
    CREATED, UPDATED, DELETED
  }

  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_portfolio_id")
  @Column(name = "fk_portfolio_id", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  @NotNull
  private DbPortfolio portfolio;

  @Column(name = "label_id", nullable = false)
  @NotNull
  private UUID labelId;

  @Column(name = "label_version", nullable = false)
  private long labelVersion;

  @Enumerated(EnumType.STRING)
  @Column(name = "change_type", nullable = false, length = 10)
  @NotNull
  private ChangeType changeType;

  @Column(name = "name", length = 60, nullable = false)
  @NotNull
  private String name;

  @Column(name = "description", length = 300)
  @Nullable
  private String description;

  @Column(name = "lock_default")
  @Nullable
  private Boolean lockDefault;

  @Column(name = "retire_default")
  @Nullable
  private Boolean retireDefault;

  @Column(name = "legacy_prod", nullable = false)
  private boolean legacyProduction;

  @Enumerated(EnumType.STRING)
  @Column(name = "mcp_writes", length = 7)
  @Nullable
  private DbEnvironmentLabel.McpWrites mcpWrites;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_who_changed")
  @Column(name = "fk_who_changed")
  @DbForeignKey(onDelete = ConstraintMode.SET_NULL)
  @Nullable
  private DbPerson whoChanged;

  @WhenCreated
  @Column(name = "when_changed", nullable = false)
  private Instant whenChanged;

  public DbEnvironmentLabelHistory() {
  }

  public DbEnvironmentLabelHistory(@NotNull DbEnvironmentLabel label, @NotNull ChangeType changeType,
                                   @Nullable DbPerson whoChanged) {
    this.id = UUID.randomUUID();
    this.portfolio = label.getPortfolio();
    this.labelId = label.getId();
    this.labelVersion = label.getVersion();
    this.changeType = changeType;
    this.name = label.getName();
    this.description = label.getDescription();
    this.lockDefault = label.getLockDefault();
    this.retireDefault = label.getRetireDefault();
    this.legacyProduction = label.isLegacyProduction();
    this.mcpWrites = label.getMcpWrites();
    this.whoChanged = whoChanged;
  }

  public UUID getId() {
    return id;
  }

  @NotNull
  public DbPortfolio getPortfolio() {
    return portfolio;
  }

  @NotNull
  public UUID getLabelId() {
    return labelId;
  }

  public long getLabelVersion() {
    return labelVersion;
  }

  @NotNull
  public ChangeType getChangeType() {
    return changeType;
  }

  @NotNull
  public String getName() {
    return name;
  }

  @Nullable
  public String getDescription() {
    return description;
  }

  @Nullable
  public Boolean getLockDefault() {
    return lockDefault;
  }

  @Nullable
  public Boolean getRetireDefault() {
    return retireDefault;
  }

  public boolean isLegacyProduction() {
    return legacyProduction;
  }

  @Nullable
  public DbEnvironmentLabel.McpWrites getMcpWrites() {
    return mcpWrites;
  }

  @Nullable
  public DbPerson getWhoChanged() {
    return whoChanged;
  }

  public Instant getWhenChanged() {
    return whenChanged;
  }
}
