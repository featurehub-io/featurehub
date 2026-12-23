package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import io.ebean.annotation.WhenCreated;
import jakarta.persistence.Column;
import io.ebean.annotation.ConstraintMode;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/**
 * A group whose members may connect an AI assistant when mcp.access is GROUPS, and the most it may do for them. A
 * person in several gets the highest. Deleting the group deletes this; an archived group no longer counts.
 */
@Entity
@Table(name = "fh_mcp_access_group")
@Index(unique = true, name = "idx_mcp_access_group", columnNames = {"fk_group"})
@Index(name = "idx_mcp_access_group_org", columnNames = {"fk_organization"})
public class DbMcpAccessGroup extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_organization")
  @Column(name = "fk_organization", nullable = false)
  private DbOrganization organization;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_group")
  @Column(name = "fk_group", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  private DbGroup group;

  /** read or full */
  @Column(name = "max_scope", nullable = false, length = 20)
  private String maxScope;

  @WhenCreated
  @Column(name = "when_created", nullable = false)
  private Instant whenCreated;

  @Column(name = "who_created")
  private UUID whoCreated;

  public @NotNull UUID getId() {
    return id;
  }

  public void setId(@NotNull UUID id) {
    this.id = id;
  }

  public @NotNull DbOrganization getOrganization() {
    return organization;
  }

  public void setOrganization(@NotNull DbOrganization organization) {
    this.organization = organization;
  }

  public @NotNull DbGroup getGroup() {
    return group;
  }

  public void setGroup(@NotNull DbGroup group) {
    this.group = group;
  }

  public @NotNull String getMaxScope() {
    return maxScope;
  }

  public void setMaxScope(@NotNull String maxScope) {
    this.maxScope = maxScope;
  }

  public @NotNull Instant getWhenCreated() {
    return whenCreated;
  }

  public @Nullable UUID getWhoCreated() {
    return whoCreated;
  }

  public void setWhoCreated(@Nullable UUID whoCreated) {
    this.whoCreated = whoCreated;
  }
}
