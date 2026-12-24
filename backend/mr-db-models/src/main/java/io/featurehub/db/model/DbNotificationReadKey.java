package io.featurehub.db.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.UUID;

@Embeddable
public class DbNotificationReadKey {
  @Column(name = "fk_notification")
  private final UUID notificationId;

  @Column(name = "fk_person")
  private final UUID personId;

  public DbNotificationReadKey(@NotNull UUID notificationId, @NotNull UUID personId) {
    this.notificationId = notificationId;
    this.personId = personId;
  }

  public UUID getNotificationId() {
    return notificationId;
  }

  public UUID getPersonId() {
    return personId;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    DbNotificationReadKey that = (DbNotificationReadKey) o;
    return notificationId.equals(that.notificationId) && personId.equals(that.personId);
  }

  @Override
  public int hashCode() {
    return Objects.hash(notificationId, personId);
  }
}
