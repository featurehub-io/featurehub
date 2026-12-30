package io.featurehub.db.model;

import io.ebean.annotation.Aggregation;
import io.ebean.annotation.View;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import java.time.LocalDateTime;
import java.util.UUID;

/** How many groups each portfolio has. */
@Entity
@View(name = "fh_group", dependentTables = "fh_group")
public class PortfolioGroupsAgg {
  @Aggregation("count(id)")
  public Integer counter;

  @Column(name = "fk_portfolio_id")
  public UUID portfolioId;

  // to leave out those that are archived
  @Column(name = "when_archived")
  public LocalDateTime whenArchived;
}
