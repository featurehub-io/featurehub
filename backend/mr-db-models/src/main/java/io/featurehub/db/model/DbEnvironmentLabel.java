package io.featurehub.db.model;

import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A label a portfolio's environments can carry. It says how a new feature's value starts in an environment that has it
 * (locked or not, retired or not, or neither: a label can be for information only), and whether an environment that
 * has it is shown as a production environment in the API.
 */
@Index(unique = true, name = "idx_env_label_name", columnNames = {"fk_portfolio_id", "name"})
@Entity
@Table(name = "fh_env_label")
public class DbEnvironmentLabel extends DbVersionedBase {
  /** what an AI assistant (MCP) may change in an environment with this label */
  public enum McpWrites {
    ALLOW, CONFIRM, DENY
  }

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_portfolio_id")
  @Column(name = "fk_portfolio_id", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  @NotNull
  private DbPortfolio portfolio;

  @Column(name = "name", length = 60, nullable = false)
  @NotNull
  private String name;

  @Column(name = "description", length = 300)
  @Nullable
  private String description;

  /** true: new values start locked, false: unlocked, null: this label says nothing about locking */
  @Column(name = "lock_default")
  @Nullable
  private Boolean lockDefault;

  /** true: new values start retired, false: not retired, null: this label says nothing about retiring */
  @Column(name = "retire_default")
  @Nullable
  private Boolean retireDefault;

  /**
   * What an AI assistant (MCP) may change in an environment with this label; null: this label doesn't say. Stored only:
   * nothing reads it yet.
   */
  @Enumerated(EnumType.STRING)
  @Column(name = "mcp_writes", length = 7)
  @Nullable
  private McpWrites mcpWrites;

  /** an environment with a label with this set is shown as a production environment in the API */
  @Column(name = "legacy_prod", nullable = false)
  private boolean legacyProduction;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_who_created")
  @Column(name = "fk_who_created")
  @DbForeignKey(onDelete = ConstraintMode.SET_NULL)
  @Nullable
  private DbPerson whoCreated;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_who_updated")
  @Column(name = "fk_who_updated")
  @DbForeignKey(onDelete = ConstraintMode.SET_NULL)
  @Nullable
  private DbPerson whoUpdated;

  @ManyToMany(mappedBy = "labels")
  private List<DbEnvironment> environments = new ArrayList<>();

  public DbEnvironmentLabel() {
  }

  public DbEnvironmentLabel(@NotNull DbPortfolio portfolio, @NotNull String name, @Nullable DbPerson whoCreated) {
    this.portfolio = portfolio;
    this.name = name;
    this.whoCreated = whoCreated;
    this.whoUpdated = whoCreated;
  }

  @NotNull
  public DbPortfolio getPortfolio() {
    return portfolio;
  }

  public void setPortfolio(@NotNull DbPortfolio portfolio) {
    this.portfolio = portfolio;
  }

  @NotNull
  public String getName() {
    return name;
  }

  public void setName(@NotNull String name) {
    this.name = name;
  }

  @Nullable
  public String getDescription() {
    return description;
  }

  public void setDescription(@Nullable String description) {
    this.description = description;
  }

  @Nullable
  public Boolean getLockDefault() {
    return lockDefault;
  }

  public void setLockDefault(@Nullable Boolean lockDefault) {
    this.lockDefault = lockDefault;
  }

  @Nullable
  public Boolean getRetireDefault() {
    return retireDefault;
  }

  public void setRetireDefault(@Nullable Boolean retireDefault) {
    this.retireDefault = retireDefault;
  }

  @Nullable
  public McpWrites getMcpWrites() {
    return mcpWrites;
  }

  public void setMcpWrites(@Nullable McpWrites mcpWrites) {
    this.mcpWrites = mcpWrites;
  }

  public boolean isLegacyProduction() {
    return legacyProduction;
  }

  public void setLegacyProduction(boolean legacyProduction) {
    this.legacyProduction = legacyProduction;
  }

  @Nullable
  public DbPerson getWhoCreated() {
    return whoCreated;
  }

  public void setWhoCreated(@Nullable DbPerson whoCreated) {
    this.whoCreated = whoCreated;
  }

  @Nullable
  public DbPerson getWhoUpdated() {
    return whoUpdated;
  }

  public void setWhoUpdated(@Nullable DbPerson whoUpdated) {
    this.whoUpdated = whoUpdated;
  }

  public List<DbEnvironment> getEnvironments() {
    return environments;
  }
}
