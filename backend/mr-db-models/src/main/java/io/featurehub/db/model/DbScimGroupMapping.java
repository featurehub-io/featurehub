package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import io.ebean.annotation.WhenCreated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A superuser's choice that the members of a directory group are members of a FeatureHub group. The membership is
 * derived from it, never stored as its own: see fh_person_group_link.manual.
 */
@Entity
@Table(name = "fh_scim_group_mapping")
@Index(unique = true, name = "idx_scim_mapping", columnNames = {"fk_directory_group", "fk_group"})
@Index(name = "idx_scim_mapping_group", columnNames = {"fk_group"})
public class DbScimGroupMapping extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_directory_group")
  @Column(name = "fk_directory_group", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  private DbDirectoryGroup directoryGroup;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_group")
  @Column(name = "fk_group", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  private DbGroup group;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  @Column(name = "who_created")
  private UUID whoCreated;

  public DbScimGroupMapping() {
  }

  public DbScimGroupMapping(DbOrganization organization, DbDirectoryGroup directoryGroup, DbGroup group,
                            UUID whoCreated) {
    this.id = UUID.randomUUID();
    this.organization = organization;
    this.directoryGroup = directoryGroup;
    this.group = group;
    this.whoCreated = whoCreated;
  }

  public UUID getId() {
    return id;
  }

  public DbOrganization getOrganization() {
    return organization;
  }

  public DbDirectoryGroup getDirectoryGroup() {
    return directoryGroup;
  }

  public DbGroup getGroup() {
    return group;
  }

  public Instant getWhenCreated() {
    return whenCreated;
  }

  public UUID getWhoCreated() {
    return whoCreated;
  }
}
