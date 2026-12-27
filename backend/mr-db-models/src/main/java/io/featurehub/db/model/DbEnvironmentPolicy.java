package io.featurehub.db.model;

import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A policy a portfolio's environments can have: an environment has one, or none. It alone says how a new feature's value
 * starts in the environment, whether AI assistants can make changes in it, whether deleting it shows the red
 * warning, and whether it is shown as a production environment in the API.
 */
@Index(unique = true, name = "idx_env_policy_name", columnNames = {"fk_portfolio_id", "name"})
@Entity
@Table(name = "fh_env_policy")
public class DbEnvironmentPolicy extends DbVersionedBase {
  /** drawn by the Admin UI in a shade that suits its theme. New policies are given them in this order, with SLATE last */
  public enum Colour {
    SLATE, RED, ORANGE, AMBER, GREEN, TEAL, BLUE, VIOLET, PINK, BROWN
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

  @Enumerated(EnumType.STRING)
  @Column(name = "colour", length = 10, nullable = false)
  @NotNull
  private Colour colour;

  /** new values start locked */
  @Column(name = "lock_default", nullable = false)
  private boolean lockDefault;

  /** new values start retired */
  @Column(name = "retire_default", nullable = false)
  private boolean retireDefault;

  /** whether AI assistants can make changes in the environment. They can always read what the person using one can */
  @Column(name = "ai_changes", nullable = false)
  private boolean aiChanges;

  /** whether deleting the environment shows the red warning */
  @Column(name = "delete_warning", nullable = false)
  private boolean deleteWarning;

  /** an environment with a policy with this set is shown as a production environment in the API */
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

  @OneToMany(mappedBy = "policy")
  private List<DbEnvironment> environments = new ArrayList<>();

  public DbEnvironmentPolicy() {
  }

  /** with the settings of a dev policy, which are those of any policy that isn't told otherwise */
  public DbEnvironmentPolicy(@NotNull DbPortfolio portfolio, @NotNull String name, @NotNull Colour colour,
                             @Nullable DbPerson whoCreated) {
    this.portfolio = portfolio;
    this.name = name;
    this.colour = colour;
    this.aiChanges = true;
    this.deleteWarning = true;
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

  @NotNull
  public Colour getColour() {
    return colour;
  }

  public void setColour(@NotNull Colour colour) {
    this.colour = colour;
  }

  public boolean isLockDefault() {
    return lockDefault;
  }

  public void setLockDefault(boolean lockDefault) {
    this.lockDefault = lockDefault;
  }

  public boolean isRetireDefault() {
    return retireDefault;
  }

  public void setRetireDefault(boolean retireDefault) {
    this.retireDefault = retireDefault;
  }

  public boolean isAiChanges() {
    return aiChanges;
  }

  public void setAiChanges(boolean aiChanges) {
    this.aiChanges = aiChanges;
  }

  public boolean isDeleteWarning() {
    return deleteWarning;
  }

  public void setDeleteWarning(boolean deleteWarning) {
    this.deleteWarning = deleteWarning;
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
