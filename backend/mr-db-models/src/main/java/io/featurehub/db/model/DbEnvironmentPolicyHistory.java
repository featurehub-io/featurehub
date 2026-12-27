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
 * One change to an environment policy: what it was after the change, who made it and when. It isn't linked to the
 * policy, so a removed policy's history stays.
 */
@Entity
@Table(name = "fh_env_policy_hist")
@Index(name = "idx_env_policy_hist_policy", columnNames = {"policy_id"})
public class DbEnvironmentPolicyHistory extends Model {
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

  @Column(name = "policy_id", nullable = false)
  @NotNull
  private UUID policyId;

  @Column(name = "policy_version", nullable = false)
  private long policyVersion;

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

  @Enumerated(EnumType.STRING)
  @Column(name = "colour", length = 10, nullable = false)
  @NotNull
  private DbEnvironmentPolicy.Colour colour;

  @Column(name = "lock_default", nullable = false)
  private boolean lockDefault;

  @Column(name = "retire_default", nullable = false)
  private boolean retireDefault;

  @Column(name = "ai_changes", nullable = false)
  private boolean aiChanges;

  @Column(name = "delete_warning", nullable = false)
  private boolean deleteWarning;

  @Column(name = "legacy_prod", nullable = false)
  private boolean legacyProduction;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_who_changed")
  @Column(name = "fk_who_changed")
  @DbForeignKey(onDelete = ConstraintMode.SET_NULL)
  @Nullable
  private DbPerson whoChanged;

  @WhenCreated
  @Column(name = "when_changed", nullable = false)
  private Instant whenChanged;

  public DbEnvironmentPolicyHistory() {
  }

  public DbEnvironmentPolicyHistory(@NotNull DbEnvironmentPolicy policy, @NotNull ChangeType changeType,
                                   @Nullable DbPerson whoChanged) {
    this.id = UUID.randomUUID();
    this.portfolio = policy.getPortfolio();
    this.policyId = policy.getId();
    this.policyVersion = policy.getVersion();
    this.changeType = changeType;
    this.name = policy.getName();
    this.description = policy.getDescription();
    this.colour = policy.getColour();
    this.lockDefault = policy.isLockDefault();
    this.retireDefault = policy.isRetireDefault();
    this.aiChanges = policy.isAiChanges();
    this.deleteWarning = policy.isDeleteWarning();
    this.legacyProduction = policy.isLegacyProduction();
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
  public UUID getPolicyId() {
    return policyId;
  }

  public long getPolicyVersion() {
    return policyVersion;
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

  @NotNull
  public DbEnvironmentPolicy.Colour getColour() {
    return colour;
  }

  public boolean isLockDefault() {
    return lockDefault;
  }

  public boolean isRetireDefault() {
    return retireDefault;
  }

  public boolean isAiChanges() {
    return aiChanges;
  }

  public boolean isDeleteWarning() {
    return deleteWarning;
  }

  public boolean isLegacyProduction() {
    return legacyProduction;
  }

  @Nullable
  public DbPerson getWhoChanged() {
    return whoChanged;
  }

  public Instant getWhenChanged() {
    return whenChanged;
  }
}
