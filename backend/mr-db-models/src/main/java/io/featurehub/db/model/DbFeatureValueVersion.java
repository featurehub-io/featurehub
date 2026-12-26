package io.featurehub.db.model;

import io.ebean.annotation.DbJson;
import io.featurehub.mr.model.FeatureValueType;
import io.featurehub.mr.model.RolloutStrategy;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Entity
@Table(name = "fh_fv_version")
public class DbFeatureValueVersion extends DbBaseFeatureValue {
  @EmbeddedId
  private final DbFeatureValueVersionKey id;

  public DbFeatureValueVersion(@NotNull DbFeatureValueVersionKey id,
                               @NotNull LocalDateTime whenCreated,
                               @NotNull DbPerson whoCreated,
                               @Nullable String defaultValue,
                               boolean locked, boolean retired,
                               @NotNull List<RolloutStrategy> rolloutStrategies,
                               @NotNull List<SharedRolloutStrategyVersion> sharedRolloutStrategies,
                               @NotNull List<SharedRolloutStrategyVersion> sharedPortfolioRolloutStrategies,
                               @NotNull List<RolloutStrategy> featureGroupStrategies,
                               DbApplicationFeature feature,
                               @Nullable Long versionFrom) {
    super(whoCreated, locked);

    this.id = id;
    this.whenCreated = whenCreated;

    this.retired = retired;
    this.sharedRolloutStrategies = sharedRolloutStrategies;
    this.sharedPortfolioRolloutStrategies = sharedPortfolioRolloutStrategies;
    this.featureGroupStrategies = featureGroupStrategies;
    this.feature = feature;
    this.versionFrom = versionFrom;

    setDefaultValue(defaultValue);
    setRolloutStrategies(rolloutStrategies);
  }

  @ManyToOne(optional = false)
  @Column(name = "id")
  @JoinColumn(name="id", referencedColumnName = "id", nullable = false, insertable = false, updatable = false)
  @MapsId("id")
  private DbFeatureValue featureValue;

  @NotNull public DbFeatureValue getFeatureValue() {
    return featureValue;
  }

  private boolean retired;

  @ManyToOne(optional = false)
  private DbApplicationFeature feature;

  /**
   * The version the user was updating when they saved this record. Allows us to look  up  that version, do
   *  a diff between these records and send the details of the diff back.
   */
  @Column(name = "v_from")
  @Nullable
  private Long versionFrom;

  /**
   * The feature's key and type when this version was recorded. A feature's key and type can change, and the value
   * is stored as text that is read by its type, so history needs both to show what the value was. Versions recorded
   * before these were kept have neither, and are read with the feature's current key and type.
   */
  @Column(name = "f_key")
  @Nullable
  private String featureKey;

  @Enumerated(value = EnumType.STRING)
  @Column(name = "v_type")
  @Nullable
  private FeatureValueType valueType;

  /**
   * The scheduled rollout that made this version, if one did, the point it was applying (or was stepped back to, null
   * for before the first) and whether it was a step back. The scheduled rollout isn't linked: this is only for showing.
   */
  @Column(name = "rollout_id")
  @Nullable
  private UUID rolloutId;

  @Column(name = "rollout_point_at")
  @Nullable
  private Instant rolloutPointAt;

  @Column(name = "rollout_step_back")
  @Nullable
  private Boolean rolloutStepBack;

  @DbJson
  @Column(name = "shared_strat")
  protected List<SharedRolloutStrategyVersion> sharedRolloutStrategies;

  @DbJson
  @Column(name = "shared_pstrat")
  protected List<SharedRolloutStrategyVersion> sharedPortfolioRolloutStrategies;

  /**
   * Strategies that applied to this feature value because of feature group membership at the time this
   * version was recorded. These are resolved/denormalised (not a strategy-id reference like the shared
   * strategies above) because a feature group's strategy applies uniformly to every feature in the group,
   * rather than being an individually-attached, independently versioned strategy.
   */
  @DbJson
  @Column(name = "fg_strat")
  protected List<RolloutStrategy> featureGroupStrategies;

  public @NotNull List<RolloutStrategy> getFeatureGroupStrategies() {
    if (featureGroupStrategies == null) {
      featureGroupStrategies = new LinkedList<>();
    }

    return featureGroupStrategies;
  }

  public @NotNull List<SharedRolloutStrategyVersion> getSharedRolloutStrategies() {
    if (sharedRolloutStrategies == null) {
      sharedRolloutStrategies = new LinkedList<>();
    }

    return sharedRolloutStrategies;
  }

  @NotNull
  public List<SharedRolloutStrategyVersion> getSharedPortfolioRolloutStrategies() {
    if (sharedPortfolioRolloutStrategies == null) {
      sharedPortfolioRolloutStrategies = new LinkedList<>();
    }

    return sharedPortfolioRolloutStrategies;
  }

  public boolean isRetired() {
    return retired;
  }

  public DbApplicationFeature getFeature() {
    return feature;
  }

  public DbFeatureValueVersionKey getId() {
    return id;
  }

  public static DbFeatureValueVersion fromDbFeatureValue(
    DbFeatureValue from, @Nullable Long versionFrom, @NotNull List<RolloutStrategy> featureGroupStrategies) {
    final DbFeatureValueVersion newVersion = new DbFeatureValueVersion(
      new DbFeatureValueVersionKey(from.getId(), from.getVersion()),
      from.getVersion() == 1L ? from.getWhenCreated() : from.getWhenUpdated(),
      from.getWhoUpdated(),
      from.getDefaultValue(),
      from.isLocked(),
      from.getRetired() == Boolean.TRUE,
      from.getRolloutStrategies(),
      transformSharedStrategies(from.getSharedRolloutStrategies()),
      transformPortfolioStrategies(from.getSharedPortfolioRolloutStrategies()),
      featureGroupStrategies,
      from.getFeature(),
      versionFrom
    );

    newVersion.featureKey = from.getFeature().getKey();
    newVersion.valueType = from.getFeature().getValueType();

    return newVersion;
  }

  private static List<SharedRolloutStrategyVersion> transformSharedStrategies(@NotNull List<DbStrategyForFeatureValue> sharedRolloutStrategies) {
    return sharedRolloutStrategies.stream().map(shared -> new SharedRolloutStrategyVersion(shared.getRolloutStrategy().getId(),
      shared.getRolloutStrategy().getVersion(),
      shared.isEnabled(), shared.getValue(), shared.getPercentageOverride())).collect(Collectors.toList());
  }

  private static List<SharedRolloutStrategyVersion> transformPortfolioStrategies(@NotNull List<DbPortfolioStrategyForFeatureValue> sharedRolloutStrategies) {
    return sharedRolloutStrategies.stream().map(shared -> new SharedRolloutStrategyVersion(shared.getRolloutStrategy().getId(),
      shared.getRolloutStrategy().getVersion(),
      shared.isEnabled(), shared.getValue(), shared.getPercentageOverride())).collect(Collectors.toList());
  }

  public @Nullable Long getVersionFrom() {
    return versionFrom;
  }

  public @Nullable String getFeatureKey() {
    return featureKey;
  }

  public void setFeatureKey(@Nullable String featureKey) {
    this.featureKey = featureKey;
  }

  public @Nullable FeatureValueType getValueType() {
    return valueType;
  }

  public void setValueType(@Nullable FeatureValueType valueType) {
    this.valueType = valueType;
  }

  public @Nullable UUID getRolloutId() {
    return rolloutId;
  }

  public void setRolloutId(@Nullable UUID rolloutId) {
    this.rolloutId = rolloutId;
  }

  public @Nullable Instant getRolloutPointAt() {
    return rolloutPointAt;
  }

  public void setRolloutPointAt(@Nullable Instant rolloutPointAt) {
    this.rolloutPointAt = rolloutPointAt;
  }

  public @Nullable Boolean getRolloutStepBack() {
    return rolloutStepBack;
  }

  public void setRolloutStepBack(@Nullable Boolean rolloutStepBack) {
    this.rolloutStepBack = rolloutStepBack;
  }
}
