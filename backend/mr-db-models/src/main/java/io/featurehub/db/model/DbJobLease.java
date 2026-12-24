package io.featurehub.db.model;

import io.ebean.Model;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;

/**
 * Lets only one server run a periodic job at a time. A server takes the lease with a conditional update (only when it
 * has run out, or it already holds it), which works on every database FeatureHub supports.
 */
@Entity
@Table(name = "fh_job_lease")
public class DbJobLease extends Model {
  @Id
  @Column(name = "job_name", length = 100)
  private String jobName;

  @Column(name = "holder", nullable = false, length = 100)
  private String holder;

  @Column(name = "lease_until", nullable = false)
  private Instant leaseUntil;

  public DbJobLease(@NotNull String jobName, @NotNull String holder, @NotNull Instant leaseUntil) {
    this.jobName = jobName;
    this.holder = holder;
    this.leaseUntil = leaseUntil;
  }

  public @NotNull String getJobName() {
    return jobName;
  }

  public @NotNull String getHolder() {
    return holder;
  }

  public @NotNull Instant getLeaseUntil() {
    return leaseUntil;
  }
}
