package io.featurehub.db.model;

import io.ebean.annotation.DbDefault;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A group an identity provider has pushed through SCIM. It gives no access by itself: a superuser maps it to
 * FeatureHub groups (DbScimGroupMapping), and its members are then in those groups for as long as they are in it.
 */
@Entity
@Table(name = "fh_directory_group")
// not unique: Oracle counts (organisation, null) twice as a duplicate. Uniqueness is checked under the organisation lock
@Index(name = "idx_directory_group_external", columnNames = {"fk_organization", "external_id"})
@Index(name = "idx_directory_group_name", columnNames = {"fk_organization", "display_name"})
public class DbDirectoryGroup extends DbVersionedBase {
  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  @Column(name = "display_name", nullable = false, length = 255)
  private String displayName;

  @Column(name = "external_id", length = 200)
  private String externalId;

  /**
   * Counts the changes to this group's mappings, which superusers make. A save of them names the count it was made
   * from, so one made from an older list is refused. The identity provider's changes (name, members) don't change it,
   * so they never make a superuser's save fail.
   */
  @DbDefault("0")
  @Column(name = "mappings_version", nullable = false)
  private long mappingsVersion;

  public long getMappingsVersion() {
    return mappingsVersion;
  }

  public void setMappingsVersion(long mappingsVersion) {
    this.mappingsVersion = mappingsVersion;
  }

  public DbOrganization getOrganization() {
    return organization;
  }

  public void setOrganization(DbOrganization organization) {
    this.organization = organization;
  }

  public String getDisplayName() {
    return displayName;
  }

  public void setDisplayName(String displayName) {
    this.displayName = displayName;
  }

  public String getExternalId() {
    return externalId;
  }

  public void setExternalId(String externalId) {
    this.externalId = externalId;
  }
}
