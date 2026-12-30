package io.featurehub.db.api;

public enum FillOpts {
  Environments,
  People,
  SimplePeople,
  PersonLastLoggedIn,
  Applications,
  ApplicationIds,
  Portfolios,
  PortfolioIds,
  PortfolioCounts, // how many applications and groups each has, without including them
  Members,
  MembersV2, // also whether a person is a superuser
  CountMembers, // how many members, without including them
  Groups,
  Acls,
  Features,
  Permissions,
  ServiceAccounts,
  SdkURL,
  IgnoreEmptyPermissions,
  ServiceAccountPermissionFilter,
  ServiceAccountFilters,
  FeatureFilters,
  RolloutStrategies,
  MetaData, // include meta-data for features and feature values
  Archived, // include archived records
  Details, // full details of the current object type (e.g. if people, all details about people)
  CountGroups, // only count groups don't include them

  DecryptWebhookDetails,
  Usage // include usage data if it exists
}
