package io.featurehub.db.model;

import io.ebean.Model;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;

/**
 * One person's read state for a notification. It is per person because a notification addressed to a role is seen by
 * several people, and one of them dismissing it mustn't hide it from the others.
 */
@Entity
@Table(name = "fh_notification_read")
public class DbNotificationRead extends Model {
  @EmbeddedId
  private final DbNotificationReadKey id;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_notification", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_fh_notification_read_fk_notification"))
  private DbNotification notification;

  @ManyToOne(optional = false)
  @JoinColumn(name = "fk_person", referencedColumnName = "id", foreignKey = @ForeignKey(name = "fk_fh_notification_read_fk_person"))
  private DbPerson person;

  @Column(name = "when_read")
  private Instant whenRead;

  @Column(name = "when_dismissed")
  private Instant whenDismissed;

  public DbNotificationRead(DbNotificationReadKey id) {
    this.id = id;
  }

  public DbNotificationReadKey getId() {
    return id;
  }

  public @NotNull DbNotification getNotification() {
    return notification;
  }

  public @Nullable Instant getWhenRead() {
    return whenRead;
  }

  public void setWhenRead(@Nullable Instant whenRead) {
    this.whenRead = whenRead;
  }

  public @Nullable Instant getWhenDismissed() {
    return whenDismissed;
  }

  public void setWhenDismissed(@Nullable Instant whenDismissed) {
    this.whenDismissed = whenDismissed;
  }
}
