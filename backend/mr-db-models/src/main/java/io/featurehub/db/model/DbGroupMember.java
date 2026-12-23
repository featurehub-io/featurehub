package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.DbDefault;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "fh_person_group_link")
public class DbGroupMember extends Model {
  @EmbeddedId
  private final DbGroupMemberKey id;

  @ManyToOne(optional = false)
  @JoinColumn(name="fk_person_id", referencedColumnName = "id", foreignKey = @ForeignKey(name="fk_fh_person_group_link_fh_person"))
  private DbPerson person;

  @ManyToOne(optional = false)
  @JoinColumn(name="fk_group_id", referencedColumnName = "id", foreignKey = @ForeignKey(name=
    "fk_fh_person_group_link_fh_group"))
  private DbGroup group;

  /**
   * Whether an admin added them (rather than only a directory group mapped to this group through SCIM). The row stays
   * while this is set or a SCIM mapping provides it: removing someone by hand clears only this, and the SCIM sync
   * deletes the row only when it isn't set.
   */
  @DbDefault("true")
  @Column(name = "manual", nullable = false)
  private boolean manual = true;

  public DbGroupMember(DbGroupMemberKey id) {
    this.id = id;
  }

  public DbGroupMemberKey getId() {
    return id;
  }

  public DbPerson getPerson() {
    return person;
  }

  public DbGroup getGroup() {
    return group;
  }

  public boolean isManual() {
    return manual;
  }

  public void setManual(boolean manual) {
    this.manual = manual;
  }
}
