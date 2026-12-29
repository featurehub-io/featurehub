package io.featurehub.db.model;

import io.ebean.annotation.ChangeLog;
import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Index(unique = true, name = "idx_portfolio_name", columnNames = {"name", "fk_org_id"})
@Entity
@Table(name = "fh_portfolio")
@ChangeLog
public class DbPortfolio extends DbVersionedBase {

  public DbPortfolio() {}

  private DbPortfolio(Builder builder) {
    setWhoCreated(builder.whoCreated);
    setOrganization(builder.organization);
    setName(builder.name);
    setDescription(builder.description);
  }

  @Column(name = "when_archived")
  private LocalDateTime whenArchived;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_person_who_created")
  @Column(name = "fk_person_who_created")
  private DbPerson whoCreated;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_org_id", referencedColumnName = "id")
  @Column(name = "fk_org_id", nullable = false)
  private DbOrganization organization;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "fk_portfolio_id")
  private Set<DbApplication> applications;
  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "fk_portfolio_id")
  private Set<DbGroup> groups;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "fk_portfolio_id")
  private Set<DbServiceAccount> serviceAccounts;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "fk_portfolio_id")
  private List<DbFeatureFilter> featureFilters;

  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "fk_portfolio_id")
  private List<DbPortfolioRolloutStrategy> sharedRolloutStrategies;

  /**
   * The portfolio's original production policy, which an environment created or updated as a production one gets. It is
   * found by this, not its name, so it can be renamed, and it can't be removed. It is made with the portfolio, or by the
   * upgrade, along with the dev and test ones: null only for a portfolio an older server made since, or that the upgrade
   * couldn't do, until its policies are first needed or the server next starts.
   */
  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_prod_policy_id")
  @Column(name = "fk_prod_policy_id")
  @DbForeignKey(onDelete = ConstraintMode.SET_NULL)
  @Nullable
  private DbEnvironmentPolicy productionPolicy;

  @Column
  private String name;
  private String description;

  @Nullable
  public DbPerson getWhoCreated() {
    return whoCreated;
  }

  public void setWhoCreated(DbPerson whoCreated) {
    this.whoCreated = whoCreated;
  }

  @NotNull
  public DbOrganization getOrganization() {
    return organization;
  }

  public void setOrganization(@NotNull DbOrganization organization) {
    this.organization = organization;
  }

  public Set<DbApplication> getApplications() {
    return applications;
  }

  public void setApplications(Set<DbApplication> applications) {
    this.applications = applications;
  }

  public Set<DbGroup> getGroups() {
    return groups;
  }

  public void setGroups(Set<DbGroup> groups) {
    this.groups = groups;
  }

  @Nullable
  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  @Nullable
  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public Set<DbServiceAccount> getServiceAccounts() {
    return serviceAccounts;
  }

  public void setServiceAccounts(Set<DbServiceAccount> serviceAccounts) {
    this.serviceAccounts = serviceAccounts;
  }

  @Nullable
  public LocalDateTime getWhenArchived() {
    return whenArchived;
  }

  public void setWhenArchived(@Nullable LocalDateTime whenArchived) {
    this.whenArchived = whenArchived;
  }

  @Nullable
  public DbEnvironmentPolicy getProductionPolicy() {
    return productionPolicy;
  }

  public void setProductionPolicy(@Nullable DbEnvironmentPolicy productionPolicy) {
    this.productionPolicy = productionPolicy;
  }

  public List<DbFeatureFilter> getFeatureFilters() {
    return featureFilters;
  }

  public void setFeatureFilters(List<DbFeatureFilter> featureFilters) {
    this.featureFilters = featureFilters;
  }

  public List<DbPortfolioRolloutStrategy> getSharedRolloutStrategies() {
    return sharedRolloutStrategies;
  }

  public void setSharedRolloutStrategies(List<DbPortfolioRolloutStrategy> sharedRolloutStrategies) {
    this.sharedRolloutStrategies = sharedRolloutStrategies;
  }

  public static final class Builder {
    private DbPerson whoCreated;
    private DbOrganization organization;
    private String name;
    private String description;

    public Builder() {
    }

    public Builder whoCreated(DbPerson val) {
      whoCreated = val;
      return this;
    }

    public Builder organization(DbOrganization val) {
      organization = val;
      return this;
    }

    public Builder name(String val) {
      name = val;
      return this;
    }

    public Builder description(String val) {
      description = val;
      return this;
    }

    public DbPortfolio build() {
      return new DbPortfolio(this);
    }
  }
}
