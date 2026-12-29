package io.featurehub.db.model;

import io.ebean.annotation.Aggregation;
import io.ebean.annotation.View;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.util.UUID;

/** How many members each group has, as {@link GroupMemberAgg} is how many groups each person is in. */
@Entity
@View(name = "fh_person_group_link", dependentTables = "fh_person_group_link")
public class GroupMembersAgg {
  @Aggregation("count(fk_person_id)")
  public Integer counter;

  @Column(name = "fk_group_id")
  public UUID groupId;

  // to count only those who are active
  @ManyToOne
  @JoinColumn(name = "fk_person_id")
  public DbPerson person;
}
