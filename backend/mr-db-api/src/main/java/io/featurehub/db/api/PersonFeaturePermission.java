package io.featurehub.db.api;

import io.featurehub.mr.model.ApplicationRoleType;
import io.featurehub.mr.model.Person;
import io.featurehub.mr.model.RoleType;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class PersonFeaturePermission {
  public Person person;
  private final Set<RoleType> roles;
  private final Set<ApplicationRoleType> appRoles;

  public PersonFeaturePermission(Person person, Set<RoleType> roles) {
    this.person = person;
    this.roles = roles;
    this.appRoles = new HashSet<>();
  }

  private PersonFeaturePermission(Builder builder) {
    person = builder.person;
    roles = builder.roles;
    appRoles = builder.appRoles;
  }

  public boolean hasNoRoles() {
    return roles.isEmpty() && appRoles.isEmpty();
  }

  public boolean hasWriteRole() {
    return hasChangeValueRole() || hasRetireRole() || roles.contains(RoleType.UNLOCK) || roles.contains(RoleType.LOCK) || hasCreateFeatureRole() || hasEditFeatureRole();
  }

  /** can set values and strategies. Retiring is {@link #hasRetireRole()} */
  public boolean hasChangeValueRole() {
    return EnvironmentPermissions.canSetValue(roles);
  }

  /** can retire a value, and bring it back */
  public boolean hasRetireRole() {
    return EnvironmentPermissions.canRetire(roles);
  }

  public boolean hasCreateApplicationStrategyRole() {
    return appRoles.contains(ApplicationRoleType.APP_STRATEGY_CREATE);
  }

  public boolean hasEditApplicationStrategyRole() {
    return appRoles.contains(ApplicationRoleType.APP_STRATEGY_EDIT) || appRoles.contains(ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE);
  }

  public boolean hasDeleteApplicationStrategyRole() {
    return appRoles.contains(ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE);
  }

  public boolean hasCreateFeatureRole() {
    return appRoles.contains(ApplicationRoleType.FEATURE_EDIT) || appRoles.contains(ApplicationRoleType.FEATURE_CREATE);
  }

  public boolean hasEditFeatureRole() {
    return appRoles.contains(ApplicationRoleType.FEATURE_EDIT) || appRoles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE);
  }

  public boolean hasLockRole() {
    return roles.contains(RoleType.LOCK) || hasCreateFeatureRole();
  }

  public boolean hasUnlockRole() {
    return roles.contains(RoleType.UNLOCK) || hasCreateFeatureRole();
  }

  @Override
  public String toString() {
    return "PersonFeaturePermission{" +
      "roles=" + roles +
      ", appRoles=" + appRoles +
      '}';
  }

  public static final class Builder {
    private Person person;
    private Set<RoleType> roles = Collections.emptySet();
    private Set<ApplicationRoleType> appRoles = Collections.emptySet();

    public Builder() {
    }

    public Builder person(Person val) {
      person = val;
      return this;
    }

    public Builder roles(Set<RoleType> val) {
      roles = val;
      return this;
    }

    public Builder appRoles(Set<ApplicationRoleType> val) {
      appRoles = val;
      return this;
    }

    public PersonFeaturePermission build() {
      return new PersonFeaturePermission(this);
    }
  }
}
