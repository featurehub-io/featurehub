package io.featurehub.db.model;

import io.ebean.Model;
import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/** a person in a directory group, as the identity provider says */
@Entity
@Table(name = "fh_directory_group_member")
@Index(unique = true, name = "idx_directory_member", columnNames = {"fk_directory_group", "fk_person"})
@Index(name = "idx_directory_member_person", columnNames = {"fk_person"})
public class DbDirectoryGroupMember extends Model {
  @Id
  private UUID id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_directory_group")
  @Column(name = "fk_directory_group", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  private DbDirectoryGroup directoryGroup;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_person")
  @Column(name = "fk_person", nullable = false)
  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  private DbPerson person;

  public DbDirectoryGroupMember() {
  }

  public DbDirectoryGroupMember(DbDirectoryGroup directoryGroup, DbPerson person) {
    this.id = UUID.randomUUID();
    this.directoryGroup = directoryGroup;
    this.person = person;
  }

  public UUID getId() {
    return id;
  }

  public DbDirectoryGroup getDirectoryGroup() {
    return directoryGroup;
  }

  public DbPerson getPerson() {
    return person;
  }
}
