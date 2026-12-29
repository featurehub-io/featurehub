package io.featurehub.db.model;

import io.ebean.annotation.ChangeLog;
import io.ebean.annotation.ConstraintMode;
import io.ebean.annotation.DbDefault;
import io.ebean.annotation.DbForeignKey;
import io.ebean.annotation.Index;
import io.featurehub.mr.model.PersonType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Index(unique = true, name = "idx_person_email", columnNames = {"email"})
@Index(unique = true, name = "idx_person_external_id", columnNames = {"external_id"})
@Entity
@Table(name = "fh_person")
@ChangeLog
public class DbPerson extends DbVersionedBase {
  public static final String DEFAULT_PASSWORD_ALGORITHM = "PBKDF2WithHmacSHA512";

  @Column(name = "password_alg", length = 60, nullable = false)
  @DbDefault("PBKDF2WithHmacSHA1")
  private String passwordAlgorithm = DEFAULT_PASSWORD_ALGORITHM;

  public DbPerson() {}

  private Instant whenLastAuthenticated;

  @Column(name = "name", length = 100)
  private String name;
  @Column(name = "email", nullable = false, length = 100)
  private String email;
  @Column(name = "password", length = 255)
  private String password;
  private boolean passwordRequiresReset;
  private String token;
  private LocalDateTime tokenExpiry;

  @Column(name = "person_type", length = 100)
  @DbDefault("PERSON")
  @Enumerated(value = EnumType.STRING)
  private PersonType personType;

  @Column(name = "fk_person_who_changed")
  @ManyToOne
  private DbPerson whoChanged;

  @Column(name = "when_archived")
  private LocalDateTime whenArchived;

  @ManyToOne(optional = true)
  @JoinColumn(name = "fk_person_who_created")
  @Column(name = "fk_person_who_created")
  private DbPerson whoCreated;

  @DbForeignKey(onDelete = ConstraintMode.CASCADE)
  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  private List<DbGroupMember> groupMembers;

  /**
   * Counts the revocations that covered this person. A personal access token keeps the count from when it was created,
   * so tokens from before a revocation can be told from those made after it without comparing times. It only goes up.
   */
  @DbDefault("0")
  @Column(name = "revocation_epoch", nullable = false)
  private long revocationEpoch;

  /**
   * The identity provider's id for this person, set through SCIM (its externalId). Unique, so an identity provider's
   * id names one person. Null for anyone SCIM hasn't touched.
   */
  @Column(name = "external_id", length = 200)
  private String externalId;

  public String getExternalId() {
    return externalId;
  }

  public void setExternalId(String externalId) {
    this.externalId = externalId;
  }

  public long getRevocationEpoch() {
    return revocationEpoch;
  }

  public void setRevocationEpoch(long revocationEpoch) {
    this.revocationEpoch = revocationEpoch;
  }

  public String getPasswordAlgorithm() {
    return passwordAlgorithm;
  }

  public void setPasswordAlgorithm(String passwordAlgorithm) {
    this.passwordAlgorithm = passwordAlgorithm;
  }

  public Instant getWhenLastAuthenticated() {
    return whenLastAuthenticated;
  }

  public void setWhenLastAuthenticated(Instant whenLastAuthenticated) {
    this.whenLastAuthenticated = whenLastAuthenticated;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getEmail() {
    return email;
  }

  /**
   * Emails are always stored in lower case (and trimmed), so the email index finds a person whatever capitals their
   * address was typed in. Every save of an email goes through here; a row loaded from the database is not changed.
   */
  public void setEmail(String email) {
    this.email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public boolean isPasswordRequiresReset() {
    return passwordRequiresReset;
  }

  public void setPasswordRequiresReset(boolean passwordRequiresReset) {
    this.passwordRequiresReset = passwordRequiresReset;
  }

  public DbPerson getWhoChanged() {
    return whoChanged;
  }

  public void setWhoChanged(DbPerson whoChanged) {
    this.whoChanged = whoChanged;
  }

  public DbPerson getWhoCreated() {
    return whoCreated;
  }

  public void setWhoCreated(DbPerson whoCreated) {
    this.whoCreated = whoCreated;
  }

  public List<DbGroupMember> getGroupMembers() {
    return groupMembers;
  }

  public void setGroupMembers(List<DbGroupMember> groupMembers) {
    this.groupMembers = groupMembers;
  }

  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }

  public LocalDateTime getTokenExpiry() {
    return tokenExpiry;
  }

  public void setTokenExpiry(LocalDateTime tokenExpiry) {
    this.tokenExpiry = tokenExpiry;
  }

  public LocalDateTime getWhenArchived() {
    return whenArchived;
  }

  public void setWhenArchived(LocalDateTime whenArchived) {
    this.whenArchived = whenArchived;
  }

  public PersonType getPersonType() {
    return personType;
  }

  public void setPersonType(PersonType personType) {
    this.personType = personType;
  }

  public static final class Builder {
    private String token;
    private LocalDateTime tokenExpiry;
    private String name;
    private String email;
    private DbPerson whoCreated;
    private PersonType personType = PersonType.PERSON;

    public Builder() {
    }

    public Builder personType(PersonType val) {
      personType = val;
      return this;
    }

    public Builder name(String val) {
      name = val;
      return this;
    }

    public Builder email(String val) {
      email = val;
      return this;
    }

    public Builder token(String val) {
      token = val;
      return this;
    }

    public Builder tokenExpiry(LocalDateTime val) {
      tokenExpiry = val;
      return this;
    }

    public Builder whoCreated(DbPerson val) {
      whoCreated = val;
      return this;
    }

    @NotNull
    public DbPerson build() {
      DbPerson dbPerson = new DbPerson();
      dbPerson.setToken(token);
      dbPerson.setTokenExpiry(tokenExpiry);
      dbPerson.setName(name);
      dbPerson.setEmail(email);
      dbPerson.setWhoCreated(whoCreated);
      dbPerson.setPersonType(personType);
      return dbPerson;
    }
  }
}
