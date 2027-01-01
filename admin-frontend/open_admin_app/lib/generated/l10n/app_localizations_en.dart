// ignore: unused_import
import 'package:intl/intl.dart' as intl;

import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for English (`en`).
class AppLocalizationsEn extends AppLocalizations {
  AppLocalizationsEn([String locale = 'en']) : super(locale);

  @override
  String get refreshCacheDescription =>
      'Publish the entire feature, environment and service account cache to Dacha';

  @override
  String get refreshCacheTitle => 'Publish all data to cache';

  @override
  String get refreshConfigurationSubtitle =>
      'Publishes all feature and related data to the cache. Used for system updates.';

  @override
  String get refreshCacheAction => 'Start refresh now';

  @override
  String get signInTitle => 'Sign in to FeatureHub';

  @override
  String get signInWithCredentials => 'or sign in with a username and password';

  @override
  String get emailLabel => 'Email address';

  @override
  String get emailRequired => 'Please enter your email';

  @override
  String get passwordLabel => 'Password';

  @override
  String get passwordRequired => 'Please enter your password';

  @override
  String get incorrectCredentials => 'Incorrect email address or password';

  @override
  String get signInButton => 'Sign in';

  @override
  String get forgotPassword => 'Forgot password?';

  @override
  String get forgotPasswordTitle => 'Forgot your password?';

  @override
  String get forgotPasswordHelp =>
      'Ask a FeatureHub administrator to reset it for you: an administrator can reset it from Users, and give you a new password to sign in with. FeatureHub doesn\'t send an email.';

  @override
  String get backToSignIn => 'Back to sign in';

  @override
  String get theme => 'Theme';

  @override
  String get themeLight => 'Light';

  @override
  String get themeDark => 'Dark';

  @override
  String get themeSystem => 'System';

  @override
  String get screenReaderSupportOn => 'Turn on screen reader support';

  @override
  String get screenReaderSupportOff => 'Turn off screen reader support';

  @override
  String get signOut => 'Sign out';

  @override
  String get applicationSettings => 'Application Settings';

  @override
  String get portfolioSettings => 'Portfolio Settings';

  @override
  String get organizationSettings => 'Organization Settings';

  @override
  String get portfolios => 'Portfolios';

  @override
  String get users => 'Users';

  @override
  String get adminServiceAccounts => 'Admin Service Accounts';

  @override
  String get systemConfig => 'System Config';

  @override
  String get groups => 'Groups';

  @override
  String get serviceAccounts => 'Service Accounts';

  @override
  String get environments => 'Environments';

  @override
  String get groupPermissions => 'Group permissions';

  @override
  String get serviceAccountPermissions => 'Service account permissions';

  @override
  String get integrations => 'Integrations';

  @override
  String get applications => 'Applications';

  @override
  String get features => 'Features';

  @override
  String get featureGroups => 'Feature Groups';

  @override
  String get applicationStrategies => 'Application Strategies';

  @override
  String get portfolioStrategies => 'Portfolio Strategies';

  @override
  String get apiKeys => 'API Keys';

  @override
  String deleteConfirmTitle(String thing) {
    return 'Delete $thing?';
  }

  @override
  String applicationStrategyThingLabel(String name) {
    return 'application strategy \'$name\'';
  }

  @override
  String portfolioStrategyThingLabel(String name) {
    return 'portfolio strategy \'$name\'';
  }

  @override
  String featureGroupThingLabel(String name) {
    return 'feature group \'$name\'';
  }

  @override
  String get cannotBeUndone => 'This cannot be undone!';

  @override
  String get cancel => 'Cancel';

  @override
  String get delete => 'Delete';

  @override
  String get reset => 'Reset';

  @override
  String get ok => 'OK';

  @override
  String get edit => 'Edit';

  @override
  String get viewDocumentation => 'View documentation';

  @override
  String get createNewApplication => 'Create new application';

  @override
  String get applicationsDocumentation => 'Applications Documentation';

  @override
  String get republishPortfolioCache => 'Republish portfolio cache';

  @override
  String get republishPortfolioCacheWarningTitle =>
      'Warning: Intensive system operation';

  @override
  String get republishPortfolioCacheWarningContent =>
      'Are you sure you want to republish this entire portfolio\'s cache?';

  @override
  String get featureFlags => 'Feature flags';

  @override
  String environmentCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count environments',
      one: '1 environment',
    );
    return '$_temp0';
  }

  @override
  String featureCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count features',
      one: '1 feature',
    );
    return '$_temp0';
  }

  @override
  String get showMore => 'Show more';

  @override
  String get republishCacheForApp => 'Republish cache for this app';

  @override
  String get manageUsers => 'Manage users';

  @override
  String get manageUsersDocumentation => 'Manage Users Documentation';

  @override
  String get columnName => 'Name';

  @override
  String get columnStatus => 'Status';

  @override
  String get columnActions => 'Actions';

  @override
  String get notYetRegistered => 'Not yet registered';

  @override
  String get statusActive => 'active';

  @override
  String get activate => 'Activate';

  @override
  String userActivated(String name) {
    return 'User \'$name\' activated!';
  }

  @override
  String userDeactivated(String name) {
    return 'User \'$name\' deactivated!';
  }

  @override
  String get copyUrlToClipboard => 'Copy URL to Clipboard';

  @override
  String get managePortfolios => 'Manage portfolios';

  @override
  String get managePortfoliosDocumentation => 'Manage Portfolios Documentation';

  @override
  String get featureFilters => 'Feature Filters';

  @override
  String get manageFeatureFilters => 'Manage feature filters';

  @override
  String get featureFiltersDocumentation => 'Feature Filters Documentation';

  @override
  String get createNewFeatureFilter => 'Create New Feature Filter';

  @override
  String get editFeatureFilter => 'Edit Feature Filter';

  @override
  String get noFeatureFiltersFound => 'No filters were found in the portfolio.';

  @override
  String get filterNameLabel => 'Filter name';

  @override
  String get filterDescriptionLabel => 'Filter description';

  @override
  String get filterTableDescriptionLabel => 'Description';

  @override
  String get filterNameRequired => 'Please enter a filter name';

  @override
  String get filterNameTooShort =>
      'Filter name needs to be at least 4 characters long';

  @override
  String get filterDescriptionRequired => 'Please enter a filter description';

  @override
  String get filterDescriptionTooShort =>
      'Filter description needs to be at least 4 characters long';

  @override
  String filterCreated(String name) {
    return 'Feature filter \'$name\' created!';
  }

  @override
  String filterUpdated(String name) {
    return 'Feature filter \'$name\' updated!';
  }

  @override
  String filterDeleted(String name) {
    return 'Feature filter \'$name\' deleted!';
  }

  @override
  String appPlusFeatureCountSingular(String appName, int count) {
    return '$appName ($count feature)';
  }

  @override
  String appPlusFeatureCountPlural(String appName, int count) {
    return '$appName ($count features)';
  }

  @override
  String get filterDeleteContent =>
      'Deleting this filter will remove it from all features and service accounts.\n\nThis cannot be undone!';

  @override
  String get appsUsingFilter => 'Applications/Features';

  @override
  String get saUsingFilter => 'Service Accounts';

  @override
  String get selectFiltersToApply => 'Select feature filters to apply';

  @override
  String get matchingServiceAccounts => 'Service Accounts using filter';

  @override
  String get matchingFeatures => 'Applications using filter';

  @override
  String get createNewPortfolio => 'Create new portfolio';

  @override
  String get editPortfolio => 'Edit portfolio';

  @override
  String get portfolioNameLabel => 'Portfolio name';

  @override
  String get portfolioNameRequired => 'Please enter a portfolio name';

  @override
  String get portfolioNameTooShort =>
      'Portfolio name needs to be at least 4 characters long';

  @override
  String get portfolioDescriptionLabel => 'Portfolio description';

  @override
  String get portfolioDescriptionRequired =>
      'Please enter a portfolio description';

  @override
  String get portfolioDescriptionTooShort =>
      'Portfolio description needs to be at least 4 characters long';

  @override
  String portfolioDescriptionTooLong(int max) {
    return 'Portfolio description can\'t be longer than $max characters';
  }

  @override
  String portfolioCreated(String name) {
    return 'Portfolio \'$name\' created!';
  }

  @override
  String portfolioUpdated(String name) {
    return 'Portfolio \'$name\' updated!';
  }

  @override
  String portfolioDeleted(String name) {
    return 'Portfolio \'$name\' deleted!';
  }

  @override
  String portfolioAlreadyExists(String name) {
    return 'Portfolio \'$name\' already exists';
  }

  @override
  String get searchPortfolios => 'Search portfolios';

  @override
  String get republishSystemCache => 'Republish system cache';

  @override
  String get republishEntireCacheWarningContent =>
      'Are you sure you want to republish the entire cache?';

  @override
  String get manageGroupMembers => 'Manage group members';

  @override
  String get userGroupsDocumentation => 'User Groups Documentation';

  @override
  String get fetchingGroups => 'Fetching Groups...';

  @override
  String get createNewGroup => 'Create new group';

  @override
  String get removeFromGroup => 'Remove from group';

  @override
  String get noGroupsFound => 'No groups found in the portfolio';

  @override
  String get portfolioGroups => 'Portfolio groups';

  @override
  String get selectGroup => 'Select group';

  @override
  String get addToGroup => 'Add to group';

  @override
  String groupUpdated(String name) {
    return 'Group \'$name\' updated!';
  }

  @override
  String get manageServiceAccounts => 'Manage service accounts';

  @override
  String get serviceAccountsDocumentation => 'Service Accounts Documentation';

  @override
  String get createNewServiceAccount => 'Create new service account';

  @override
  String saDeleteError(String name) {
    return 'Couldn\'t delete service account $name';
  }

  @override
  String saDeleted(String name) {
    return 'Service account \'$name\' deleted!';
  }

  @override
  String get editServiceAccount => 'Edit service account';

  @override
  String get saNameLabel => 'Service account name';

  @override
  String get saNameRequired => 'Please enter a service account name';

  @override
  String get saNameTooShort =>
      'Service account name needs to be at least 4 characters long';

  @override
  String get saDescriptionLabel => 'Service account description';

  @override
  String get saDescriptionRequired =>
      'Please enter service account description';

  @override
  String get saDescriptionTooShort =>
      'Service account description needs to be at least 4 characters long';

  @override
  String get update => 'Update';

  @override
  String get create => 'Create';

  @override
  String saUpdated(String name) {
    return 'Service account \'$name\' updated!';
  }

  @override
  String saCreated(String name) {
    return 'Service account \'$name\' created!';
  }

  @override
  String saAlreadyExists(String name) {
    return 'Service account \'$name\' already exists';
  }

  @override
  String get featuresConsole => 'Features console';

  @override
  String get featuresDocumentation => 'Features Documentation';

  @override
  String get createNewFeature => 'Create New Feature';

  @override
  String get noApplicationsInPortfolio =>
      'There are no applications in this portfolio';

  @override
  String get noApplicationsAccessMessage =>
      'Either there are no applications in this portfolio or you don\'t have access to any of the applications.\nPlease contact your administrator.';

  @override
  String get apiKeysDocumentation => 'API Keys Documentation';

  @override
  String get goToServiceAccountsSettings => 'Go to service accounts settings';

  @override
  String get noServiceAccountsAvailable => 'No service accounts available';

  @override
  String get permissions => 'Permissions';

  @override
  String apiKeysShowDetails(String environment) {
    return 'Show details for $environment';
  }

  @override
  String apiKeysHideDetails(String environment) {
    return 'Hide details for $environment';
  }

  @override
  String get clientServerApiKeys => 'Client & Server API Keys';

  @override
  String get clientEvalApiKey => 'Client eval API Key';

  @override
  String get serverEvalApiKey => 'Server eval API Key';

  @override
  String get noPermissionsDefined => 'No permissions defined';

  @override
  String get apiKeyUnavailable =>
      'API Key is unavailable because your current permissions for this environment are lower level';

  @override
  String get manageAdminSdkServiceAccounts =>
      'Manage admin SDK service accounts';

  @override
  String get adminServiceAccountsDocumentation =>
      'Admin Service Accounts Documentation';

  @override
  String get createAdminServiceAccount => 'Create Admin Service Account';

  @override
  String get invalidEmailAddress => 'Please enter a valid email address';

  @override
  String get close => 'Close';

  @override
  String get appSettingsTitle => 'Application settings';

  @override
  String get tabEnvironments => 'Environments';

  @override
  String get tabGroupPermissions => 'Group Permissions';

  @override
  String get tabServiceAccountPermissions => 'Service Account Permissions';

  @override
  String get tabIntegrations => 'Integrations';

  @override
  String get oauth2NotAuthorized =>
      'You are not authorised to access FeatureHub';

  @override
  String get oauth2ContactAdmin =>
      'Please contact your administrator and ask them nicely to add your email to your organization\'s user list';

  @override
  String get oauth2ProviderRefusedTitle => 'You weren\'t signed in';

  @override
  String get oauth2ProviderRefused =>
      'Your identity provider didn\'t sign you in. If you cancelled, you can try again. If it refused you, please contact your FeatureHub administrator.';

  @override
  String get oauth2ConfigurationTitle => 'Signing in isn\'t set up correctly';

  @override
  String get oauth2Configuration =>
      'FeatureHub\'s settings for this identity provider don\'t match the provider\'s, so no one can sign in with it yet. Please contact your FeatureHub administrator: the server\'s log says which setting to fix.';

  @override
  String get oauth2CodeRefusedTitle => 'Your sign-in couldn\'t be finished';

  @override
  String get oauth2CodeRefused =>
      'Your identity provider refused the sign-in when FeatureHub checked it. That happens when signing in takes too long or the page is reloaded, so please try again. If it keeps happening, contact your FeatureHub administrator: the server\'s log says why.';

  @override
  String get oauth2UnreachableTitle =>
      'FeatureHub couldn\'t reach your identity provider';

  @override
  String get oauth2Unreachable =>
      'Please try again in a few minutes. If it keeps happening, contact your FeatureHub administrator: the server\'s log says why.';

  @override
  String get oauth2NoIdentityTitle =>
      'Your identity provider didn\'t say who you are';

  @override
  String get oauth2NoIdentity =>
      'It signed you in, but didn\'t give FeatureHub your email address and name. Please contact your FeatureHub administrator, who needs to let FeatureHub ask for them.';

  @override
  String get oauth2ExpiredTitle => 'Your sign-in expired';

  @override
  String get oauth2Expired =>
      'It took too long, or was finished in a different browser from the one it started in. Please sign in again.';

  @override
  String get oauth2NotSetUpTitle => 'FeatureHub isn\'t set up yet';

  @override
  String get oauth2NotSetUp =>
      'FeatureHub needs to be set up before anyone can sign in with an identity provider.';

  @override
  String get oauth2ErrorTitle => 'Something went wrong signing you in';

  @override
  String get oauth2Error =>
      'Please try again. If it keeps happening, contact your FeatureHub administrator: the server\'s log says what went wrong.';

  @override
  String get oauth2SignInAgain => 'Sign in again';

  @override
  String oauth2ProviderErrorCode(String code) {
    return 'Error code to give your administrator: $code';
  }

  @override
  String get registerUrlUnexpectedError =>
      'Unexpected error occured\n.Please contact your FeatureHub administrator.';

  @override
  String get registerUrlExpiredOrInvalid =>
      'This Register URL is either expired or invalid.\n\nCheck your URL is correct or contact your FeatureHub administrator.';

  @override
  String get validatingInvitationUrl => 'Validating your invitation URL';

  @override
  String get welcomeToFeatureHub => 'Welcome to FeatureHub';

  @override
  String get registerCompleteDetails =>
      'To register please complete the following details';

  @override
  String get nameLabel => 'Name';

  @override
  String get nameRequired => 'Please enter your name';

  @override
  String get passwordMustBe7Chars => 'Password must be at least 7 characters!';

  @override
  String get passwordsDoNotMatch => 'Passwords don\'t match';

  @override
  String get confirmPasswordLabel => 'Confirm Password';

  @override
  String get confirmPasswordRequired => 'Please confirm your password';

  @override
  String get registerButton => 'Register';

  @override
  String get passwordStrengthWeak => 'Weak';

  @override
  String get passwordStrengthBelowAverage => 'Below average';

  @override
  String get passwordStrengthGood => 'Good';

  @override
  String get passwordStrengthStrong => 'Strong';

  @override
  String get notFoundMessage => 'Sorry, we couldn\'t find the page!';

  @override
  String get pageNotFoundMessage =>
      'Looks like we couldn\'t find any relevant information to display!';

  @override
  String get featureGroupsDocumentation => 'Feature Groups Documentation';

  @override
  String get createFeatureGroup => 'Create feature group';

  @override
  String get applicationStrategiesDocumentation =>
      'Application Strategies Documentation';

  @override
  String get portfolioStrategiesDocumentation =>
      'Portfolio Strategies Documentation';

  @override
  String get editUser => 'Edit user';

  @override
  String get resetPassword => 'Reset password';

  @override
  String get editEmailAddress => 'Edit email address';

  @override
  String get editNames => 'Edit names';

  @override
  String get removeOrAddUserToGroup =>
      'Remove user from a group or add a new one';

  @override
  String get saveAndClose => 'Save and close';

  @override
  String userUpdated(String name) {
    return 'User $name has been updated';
  }

  @override
  String get resetPasswordInstructions =>
      'After you reset the password below, make sure you email the new password to the user.';

  @override
  String get newPasswordLabel => 'New password';

  @override
  String get newPasswordRequired => 'Please enter new password';

  @override
  String get confirmNewPasswordLabel => 'Confirm new password';

  @override
  String get confirmNewPasswordRequired => 'Please confirm new password';

  @override
  String get save => 'Save';

  @override
  String get groupPrefix => 'Group: ';

  @override
  String get applicationPrefix => 'Application: ';

  @override
  String get environmentPrefix => 'Environment: ';

  @override
  String get applyAllChanges => 'Apply all changes';

  @override
  String get featureGroupLockedTitle => 'Nothing was saved';

  @override
  String featureGroupLockedMessage(String locked) {
    return 'The value of a locked feature can\'t be changed. Unlock it from the main Features dashboard first.\n\n$locked';
  }

  @override
  String featureGroupSettingsUpdated(String name) {
    return 'Settings for group \'$name\' have been updated';
  }

  @override
  String get noPermissions => 'No permissions';

  @override
  String get editSplitTargetingRules => 'Edit split targeting rules';

  @override
  String get viewSplitTargetingRules => 'View split targeting rules';

  @override
  String get removeStrategy => 'Remove strategy';

  @override
  String get addRolloutStrategy => 'Add rollout strategy';

  @override
  String get featuresList => 'Features List';

  @override
  String get addFeature => 'Add Feature';

  @override
  String get featureValueLocked =>
      'Feature value is locked. Unlock from the main Features dashboard to enable editing';

  @override
  String get adminSaNameRequired =>
      'Please provide a name for the Admin Service Account';

  @override
  String get adminSaGroupsHint =>
      'Assign to some portfolio groups or leave it blank to add them later';

  @override
  String adminSaCreated(String name) {
    return 'Admin Service Account \'$name\' created!';
  }

  @override
  String get createAnotherServiceAccount => 'Create another Service Account';

  @override
  String adminSaAlreadyExists(String name) {
    return 'Service Account with name \'$name\' already exists';
  }

  @override
  String get editAdminSdkServiceAccount => 'Edit admin SDK service account';

  @override
  String get editName => 'Edit name';

  @override
  String get removeOrAddAdminSaToGroup =>
      'Remove Admin Service Account from a group or add a new one';

  @override
  String adminSaUpdated(String name) {
    return 'Admin Service Account $name has been updated';
  }

  @override
  String createApplicationStrategyTitle(String name) {
    return 'Create Application Strategy for $name';
  }

  @override
  String editApplicationStrategyTitle(String name) {
    return 'Edit Application Strategy for $name';
  }

  @override
  String createPortfolioStrategyTitle(String name) {
    return 'Create Portfolio Strategy for $name';
  }

  @override
  String editPortfolioStrategyTitle(String name) {
    return 'Edit Portfolio Strategy for $name';
  }

  @override
  String get editApplication => 'Edit application';

  @override
  String get appNameLabel => 'Application name';

  @override
  String get appNameRequired => 'Please enter an application name';

  @override
  String get appNameTooShort =>
      'Application name needs to be at least 4 characters long';

  @override
  String get appDescriptionLabel => 'Application description';

  @override
  String get appDescriptionRequired => 'Please enter app description';

  @override
  String get appDescriptionTooShort =>
      'Application description needs to be at least 4 characters long';

  @override
  String appUpdated(String name) {
    return 'Application $name updated!';
  }

  @override
  String appCreated(String name) {
    return 'Application $name created!';
  }

  @override
  String appAlreadyExists(String name) {
    return 'Application \'$name\' already exists';
  }

  @override
  String get createNewFeatureGroup => 'Create new Feature Group';

  @override
  String get editFeatureGroup => 'Edit Feature Group';

  @override
  String get featureGroupNameLabel => 'Feature group name';

  @override
  String get featureGroupNameRequired => 'Please enter feature group name';

  @override
  String get featureGroupNameTooShort =>
      'Group name needs to be at least 4 characters long';

  @override
  String get featureGroupDescriptionLabel => 'Feature group description';

  @override
  String get featureGroupDescriptionRequired =>
      'Please enter feature group description';

  @override
  String get featureGroupDescriptionTooShort =>
      'Description needs to be at least 4 characters long';

  @override
  String featureGroupUpdated(String name) {
    return 'Feature group $name updated!';
  }

  @override
  String featureGroupCreated(String name) {
    return 'Feature group $name created!';
  }

  @override
  String featureGroupAlreadyExists(String name) {
    return 'Feature group \'$name\' already exists';
  }

  @override
  String get editGroup => 'Edit group';

  @override
  String get groupNameLabel => 'Group name';

  @override
  String get groupNameRequired => 'Please enter a group name';

  @override
  String get groupNameTooShort =>
      'Group name needs to be at least 4 characters long';

  @override
  String groupCreated(String name) {
    return 'Group \'$name\' created!';
  }

  @override
  String groupAlreadyExists(String name) {
    return 'Group \'$name\' already exists';
  }

  @override
  String groupDeleteTitle(String name) {
    return 'Delete group \'$name\'?';
  }

  @override
  String get groupDeleteContent =>
      'All permissions belonging to this group will be deleted \n\nThis cannot be undone!';

  @override
  String groupDeleted(String name) {
    return 'Group \'$name\' deleted!';
  }

  @override
  String couldNotDeleteGroup(String name) {
    return 'Could not delete group $name';
  }

  @override
  String get portfolioRoleLabel => 'Portfolio role';

  @override
  String get portfolioRoleNone => 'No portfolio role';

  @override
  String get portfolioRoleGroupMemberManager => 'Group Member Manager';

  @override
  String get portfolioRolePortfolioStrategyEdit => 'Portfolio Strategy Editor';

  @override
  String get portfolioRolePortfolioStrategyEditAndDelete =>
      'Portfolio Strategy Editor & Deleter';

  @override
  String get viewFeature => 'View feature';

  @override
  String get editFeature => 'Edit feature';

  @override
  String get featureNameLabel => 'Feature name';

  @override
  String get featureNameRequired => 'Please enter feature name';

  @override
  String get featureNameTooShort =>
      'Feature name needs to be at least 4 characters long';

  @override
  String get featureKeyLabel => 'Feature key';

  @override
  String get featureKeyHint => 'To be used in the code with FeatureHub SDK';

  @override
  String get featureKeyRequired => 'Please enter feature key';

  @override
  String get featureKeyNoWhitespace => 'Cannot contain whitespace';

  @override
  String get featureDescriptionLabel => 'Description (optional)';

  @override
  String get featureDescriptionHint => 'Some information about feature';

  @override
  String get featureLinkLabel => 'Reference link (optional)';

  @override
  String get featureLinkHint =>
      'Optional link to external tracking system, e.g. Jira';

  @override
  String get selectFeatureType => 'Select feature type';

  @override
  String featureUpdated(String name) {
    return 'Feature $name updated!';
  }

  @override
  String featureCreated(String name) {
    return 'Feature $name created!';
  }

  @override
  String featureKeyAlreadyExists(String key) {
    return 'Feature with key \'$key\' already exists';
  }

  @override
  String get featureTypeString => 'String';

  @override
  String get featureTypeNumber => 'Number';

  @override
  String get featureTypeBoolean => 'Standard flag (boolean)';

  @override
  String get featureTypeJson => 'Remote configuration (JSON)';

  @override
  String get unableToResetToken => 'Unable to reset access token';

  @override
  String get unableToResetApiKey => 'Unable to reset API Key';

  @override
  String viewMetadataFor(String name) {
    return 'View metadata for \'$name\'';
  }

  @override
  String editMetadataFor(String name) {
    return 'Edit metadata for \'$name\'';
  }

  @override
  String get setValue => 'Set value';

  @override
  String featureMetadataUpdated(String name) {
    return 'Feature $name metadata has been updated!';
  }

  @override
  String get setFeatureValue => 'Set feature value';

  @override
  String get addRolloutStrategyTargetingRules =>
      'Add rollout strategy targeting rules';

  @override
  String get splitStrategyName => 'Split strategy name';

  @override
  String get splitStrategyNameExample => 'E.g. 20% rollout';

  @override
  String get strategyNameRequired => 'Strategy name required';

  @override
  String get percentageValue => 'Percentage value';

  @override
  String get percentageValueHelperText =>
      'You can enter a value with up to 4 decimal points, e.g. 0.0005 %';

  @override
  String get percentageValueRequired => 'Percentage value required';

  @override
  String get addPercentageRolloutRule => 'Add percentage rollout rule';

  @override
  String get addPercentage => '+ Percentage';

  @override
  String get percentageTotalOver100Error =>
      'Your percentage total across all rollout values cannot be over 100%. Please enter different value.';

  @override
  String get add => 'Add';

  @override
  String get searchFeatures => 'Search by name or key';

  @override
  String get createNewStrategy => 'Create new strategy';

  @override
  String get searchStrategy => 'Search strategy';

  @override
  String get columnStrategyName => 'Name';

  @override
  String get columnDateCreated => 'Date created (UTC)';

  @override
  String get columnDateUpdated => 'Date updated (UTC)';

  @override
  String get columnCreatedBy => 'Created by';

  @override
  String get columnUsedIn => 'Used in';

  @override
  String get cannotCreateStrategyNoApps =>
      'Cannot create application strategy as there are no applications in this portfolio';

  @override
  String get appStrategyDeleteContent =>
      'It will be removed from every feature that uses it. This can\'t be undone.';

  @override
  String appStrategyDeleted(String name) {
    return 'Application strategy \'$name\' deleted!';
  }

  @override
  String get portfolioStrategyDeleteContent =>
      'It will be removed from every feature that uses it. This can\'t be undone.';

  @override
  String portfolioStrategyDeleted(String name) {
    return 'Portfolio strategy \'$name\' deleted!';
  }

  @override
  String strategyUsage(int envCount, int featureCount) {
    return 'environments: $envCount, feature values: $featureCount';
  }

  @override
  String portfolioStrategyUsage(int appCount, int envCount, int featureCount) {
    return 'applications: $appCount, environments: $envCount, feature values: $featureCount';
  }

  @override
  String get addRule => 'Add rule';

  @override
  String get addCustomRule => 'Add custom rule';

  @override
  String get addCustomButton => '+ Custom';

  @override
  String get selectCondition => 'Select condition';

  @override
  String get selectValueType => 'Select value type';

  @override
  String get selectValue => 'Select value';

  @override
  String get selectCountry => 'Select Country';

  @override
  String get selectDevice => 'Select Device';

  @override
  String get selectPlatform => 'Select Platform';

  @override
  String get customKey => 'Custom key';

  @override
  String get customKeyExample => 'e.g. \"warehouse-id\"';

  @override
  String get ruleNameRequired => 'Rule name required';

  @override
  String get deleteRule => 'Delete rule';

  @override
  String get userKeys => 'User key(s)';

  @override
  String get userKeyExample => 'e.g. bob@xyz.com';

  @override
  String get versions => 'Version(s)';

  @override
  String get versionExample => 'e.g. 1.3.4, 7.8.1-SNAPSHOT';

  @override
  String get customValues => 'Custom value(s)';

  @override
  String get customValuesExample => 'e.g. WarehouseA, WarehouseB';

  @override
  String regexValuesExample(String example) {
    return 'Add patterns one at a time, e.g. $example';
  }

  @override
  String get numbers => 'Number(s)';

  @override
  String get numberExample => 'e.g. 6, 7.87543';

  @override
  String get dates => 'Date(s) - YYYY-MM-DD';

  @override
  String get dateExample => 'e.g. 2017-04-16';

  @override
  String get dateTimes => 'Date/Time(s) - UTC/ISO8601 format';

  @override
  String get dateTimeExample => 'e.g. 2007-03-01T13:00:00Z';

  @override
  String get ipAddresses => 'IP Address(es) with or without CIDR';

  @override
  String get ipAddressExample => 'e.g. 168.192.54.3 or 192.168.86.1/8';

  @override
  String get addValue => 'Add value';

  @override
  String get envOrderUpdated => 'Environment order updated!';

  @override
  String envDeleted(String name) {
    return 'Environment \'$name\' deleted!';
  }

  @override
  String envDeleteError(String name) {
    return 'Couldn\'t delete environment $name';
  }

  @override
  String get environmentName => 'Environment name';

  @override
  String get envNameRequired => 'Please enter an environment name';

  @override
  String get envNameTooShort =>
      'Environment name needs to be at least 2 characters long';

  @override
  String envUpdated(String name) {
    return 'Environment $name updated!';
  }

  @override
  String envCreated(String name) {
    return 'Environment $name created!';
  }

  @override
  String envAlreadyExists(String name) {
    return 'Environment with name $name already exists';
  }

  @override
  String get environmentsDocumentation => 'Environments Documentation';

  @override
  String get group => 'Group';

  @override
  String get goToManageGroupMembers => 'Go to manage group members';

  @override
  String get groupPermissionsDocumentation => 'Group Permissions Documentation';

  @override
  String get needToCreateEnvironmentsFirst =>
      'You need to first create some \'Environments\' for this application.';

  @override
  String get permRead => 'Read';

  @override
  String get permLock => 'Lock';

  @override
  String get permUnlock => 'Unlock';

  @override
  String get permSetValue => 'Set value';

  @override
  String get permRetire => 'Retire';

  @override
  String get permReadExtendedData => 'Read Extended Feature Data';

  @override
  String noServiceAccountsInPortfolio(String name) {
    return 'There are no service accounts in the \"$name\" portfolio.';
  }

  @override
  String get goToServiceAccountSettings => 'Go to service accounts settings';

  @override
  String get serviceAccount => 'Service account';

  @override
  String get serviceAccountInfoMessage =>
      'We strongly recommend setting production environments with only \'Read\' permission for service accounts. The \'Lock/Unlock\' and \'Change value\' permissions typically given to service accounts for testing purposes, e.g. changing feature values states through the SDK when running tests.';

  @override
  String serviceAccountUpdated(String name) {
    return 'Service account \'$name\' updated!';
  }

  @override
  String get environmentLabel => 'Environment';

  @override
  String get noEnvironments => 'no environments';

  @override
  String get integrationTypeLabel => 'Integration Type';

  @override
  String get selectWebhookType => 'Select webhook type';

  @override
  String get selectEnvironment => 'Select environment';

  @override
  String get slackChannelSettings => 'Slack Channel Settings (per environment)';

  @override
  String get slackIntegrationDocumentation => 'Slack Integration Documentation';

  @override
  String get enabled => 'Enabled';

  @override
  String get slackChannelId => 'Slack channel ID (leave empty to use default)';

  @override
  String get slackChannelIdExample => 'e.g. C0150T7AF25';

  @override
  String get slackSettingsUpdated => 'Slack settings have been updated';

  @override
  String get messageDeliveryStatus => 'Message delivery status';

  @override
  String get refresh => 'Refresh';

  @override
  String get noActivity => 'There is no activity as yet.';

  @override
  String unacknowledgedRequest(String time) {
    return 'Unacknowledged request sent at $time';
  }

  @override
  String deliveryStatusReceived(String status, String time) {
    return 'Status: $status, received at $time';
  }

  @override
  String deliveryStatusError(String status, String time) {
    return '$status received at $time';
  }

  @override
  String get responseHeaders => 'Response headers:';

  @override
  String get content => 'Content';

  @override
  String get moreRecords => 'More records';

  @override
  String get retry => 'Retry';

  @override
  String get deliveredSuccessfully => 'Successfully delivered';

  @override
  String get undeliverableInfo => 'Undeliverable, some information missing';

  @override
  String get unableToCreateData =>
      'Unable to create the necessary data to send to remote system';

  @override
  String get systemConfigMissing =>
      'Some system configuration is missing to be able to complete';

  @override
  String get remoteSystemError =>
      'Some system error talking to remote system (e.g. system was down)';

  @override
  String get unexpectedResult => 'Unexpected result from remote system';

  @override
  String get networkError => 'Network error, host unknown';

  @override
  String get webhookHistory => 'Webhook History';

  @override
  String get webhookConfiguration => 'Webhook Configuration';

  @override
  String get webhooksDocumentation => 'Webhooks Documentation';

  @override
  String get colType => 'Type';

  @override
  String get colMethod => 'Method';

  @override
  String get colHttpCode => 'HTTP Code';

  @override
  String get colWhenSent => 'When Sent';

  @override
  String get colActions => 'Actions';

  @override
  String get webhookWhenSent => 'When sent';

  @override
  String get webhookCloudEventType => 'Webhook Cloud Event type';

  @override
  String get webhookUrl => 'URL';

  @override
  String get webhookDetailMethod => 'Method';

  @override
  String get webhookHttpStatus => 'HTTP status';

  @override
  String get cloudEventType => 'Cloud Event type';

  @override
  String get incomingHeaders => 'Incoming headers';

  @override
  String get outgoingHeaders => 'Outgoing headers';

  @override
  String get webhookContent => 'Webhook Content';

  @override
  String get copyContent => 'Copy Content';

  @override
  String adminSADeleted(String name) {
    return 'Service account \'$name\' deleted!';
  }

  @override
  String get accessToken => 'Access token';

  @override
  String get copyAccessToken => 'Copy access token to clipboard';

  @override
  String get accessTokenSecurityNote =>
      'For security, you will not be able to view the access token once you close this window.';

  @override
  String get systemConfigurationsTitle => 'System Configurations';

  @override
  String get siteConfigurationTitle => 'Site Configuration';

  @override
  String get siteConfigurationSubtitle => 'Configure your FeatureHub system';

  @override
  String get slackConfigurationTitle => 'Slack Configuration';

  @override
  String get slackConfigurationSubtitle =>
      'Enable FeatureHub to send Slack messages';

  @override
  String get encryptionRequiredForSlack =>
      'You are required to configure encryption key/password in the FeatureHub system properties file to enable Slack integration';

  @override
  String get encryptionDocumentation => 'Encryption documentation';

  @override
  String get siteUrlLabel => 'The URL of your organisation\'s FeatureHub app';

  @override
  String get siteUrlEmptyError => 'You cannot specify an empty url';

  @override
  String get siteUrlInvalidError =>
      'You must specify a valid url for your site';

  @override
  String get enableSlack => 'Enable Slack';

  @override
  String get connectFeatureHubToSlack => 'Connect FeatureHub to Slack';

  @override
  String get installFeatureHubBot =>
      'Install FeatureHub Bot app to your Slack workspace';

  @override
  String get connectToSlack => 'Connect to Slack';

  @override
  String get disconnectSlack => 'Disconnect Slack';

  @override
  String get slackBotTokenLabel => 'Slack Bot User OAuth Token';

  @override
  String get slackBotTokenRequired => 'Please enter Slack Bot User OAuth token';

  @override
  String get defaultSlackChannelIdLabel => 'Default Slack channel ID';

  @override
  String get slackChannelIdRequired => 'Please enter Slack channel ID';

  @override
  String get externalSlackDeliveryMessage =>
      'If your Slack delivery is offloaded to an external application, please specify the details here.';

  @override
  String externalSlackDeliveryUrlLabel(String prefixes) {
    return 'External Slack message delivery service (optional, valid prefixes $prefixes)';
  }

  @override
  String get invalidUrlPrefix => 'You must choose a valid URL prefix';

  @override
  String get clickToEdit => 'Click to edit';

  @override
  String get showAction => 'Show';

  @override
  String get clearAction => 'Clear';

  @override
  String get decryptAction => 'Decrypt';

  @override
  String get encryptAction => 'Encrypt';

  @override
  String addRowButton(String name) {
    return 'Add $name';
  }

  @override
  String get headerColumnLabel => 'Header';

  @override
  String get valueColumnLabel => 'Value';

  @override
  String appThingLabel(String name) {
    return 'application \'$name\'';
  }

  @override
  String appDeleted(String name) {
    return 'Application \'$name\' deleted!';
  }

  @override
  String appDeleteError(String name) {
    return 'Couldn\'t delete application $name';
  }

  @override
  String get undelivered => 'undelivered';

  @override
  String get webhookDetailsTitle => 'Webhook details';

  @override
  String get viewWebhookDetails => 'View webhook details';

  @override
  String get enableJsonValidation => 'Enable JSON validation';

  @override
  String get formatJson => 'Format json';

  @override
  String get jsonValue => 'JSON Value';

  @override
  String get errorNotFound => 'The requested resource was not found';

  @override
  String get errorForbidden =>
      'You do not have permission to access this resource';

  @override
  String get errorInternalServer => 'An internal server error occurred';

  @override
  String get errorLoadingData => 'An error occurred while loading the data';

  @override
  String get yourCurrentPortfolio => 'Your current portfolio';

  @override
  String get selectPortfolio => 'Select portfolio';

  @override
  String get selectApplication => 'Select application';

  @override
  String get featureOn => 'ON';

  @override
  String get featureOff => 'OFF';

  @override
  String get notSet => 'not set';

  @override
  String get retired => 'Retired';

  @override
  String featureThingLabel(String name) {
    return 'feature \'$name\'';
  }

  @override
  String get featureDeleteContent =>
      'You need to make sure all your code is cleaned up and can deal without this feature!\n\nThe feature will be archived. You can restore it later by turning on \'Show archived\' in Filters.';

  @override
  String featureDeleted(String name) {
    return 'Feature \'$name\' deleted!';
  }

  @override
  String get showArchivedFeatures => 'Show archived';

  @override
  String get archivedFeatureBadge => 'Archived';

  @override
  String archivedFeatureTooltip(String date) {
    return 'Archived on $date';
  }

  @override
  String get restore => 'Restore';

  @override
  String featureRestored(String name) {
    return 'Feature \'$name\' restored!';
  }

  @override
  String featureRestoreError(String name) {
    return 'Couldn\'t restore feature $name';
  }

  @override
  String featureRestoreNameCollision(String name) {
    return 'A feature named \'$name\' already exists. Rename or archive it before restoring this one.';
  }

  @override
  String get featureRestoreContent =>
      'This will restore the archived feature and make it active again across all environments.';

  @override
  String featureRestoreTitle(String name) {
    return 'Restore feature \'$name\'?';
  }

  @override
  String get noPermissionsForOperation =>
      'You don\'t have permissions to perform this operation';

  @override
  String featureDeleteError(String name) {
    return 'Couldn\'t delete feature $name';
  }

  @override
  String get featureGroupDeleteContent =>
      'Its strategy is deleted with it. Its features are kept. This can\'t be undone.';

  @override
  String featureGroupDeleted(String name) {
    return 'Feature group \'$name\' deleted!';
  }

  @override
  String featureGroupDeleteError(String name) {
    return 'Couldn\'t delete feature group $name';
  }

  @override
  String get noEnvironmentsAvailable => 'No environments available';

  @override
  String get selectFeatureToAdd => 'Select feature to add';

  @override
  String get setupWelcomeTitle => 'Let\'s get this party started!';

  @override
  String get setupWelcomeMessage =>
      'Well done, FeatureHub is up and running.  You\'ll be the first \'Organization super admin\' of your FeatureHub account.';

  @override
  String get setupOrRegisterBelow =>
      'or register by providing the details below';

  @override
  String get next => 'Next';

  @override
  String get setupOrganizationTitle => 'Set organization and a portfolio';

  @override
  String get setupOrganizationMessage =>
      'Nice work. Next step, before we can add an application we need a \"Portfolio\" to give your applications a home.';

  @override
  String get setupOrganizationNameLabel => 'Organization Name';

  @override
  String get setupOrganizationNameHint => 'The name of your organization';

  @override
  String get setupOrganizationNameRequired =>
      'Please enter your organization\'s name';

  @override
  String get setupPortfolioHint =>
      'The name of your first grouping of applications';

  @override
  String get setupPortfolioRequired =>
      'Please enter the name of your first portfolio';

  @override
  String get back => 'Back';

  @override
  String get submit => 'Submit';

  @override
  String get openQuickSetup => 'Open quick setup';

  @override
  String get setupAllSet => 'All set!';

  @override
  String get setupNextStepsMessage =>
      'Next step is to create your first application and add some features. Your first environment called \"Production\" will be created by default. You can follow the \"Quick Setup\" helper by clicking the \"rocket\" icon on the right of the app bar to see your progress.';

  @override
  String get stepperTitle => 'Application setup progress';

  @override
  String get stepCreateApplication => 'Create application';

  @override
  String get stepSelectApplicationHint =>
      'Select application or create a new one by following the link below';

  @override
  String get goToApplications => 'Go to Applications';

  @override
  String get stepCreateTeamGroup => 'Create team group';

  @override
  String get stepCreateTeamGroupHint =>
      'Groups are portfolio-wide, we recommend creating application specific groups eg \"MyApp developers\"';

  @override
  String get goToGroups => 'Go to Groups';

  @override
  String get stepCreateServiceAccount => 'Create service account';

  @override
  String get stepCreateServiceAccountHint =>
      'Service accounts are portfolio-wide, we recommend creating at least two service accounts specific to an application, e.g. \"SA-MyApp-Prod\" and \"SA-MyApp-Non-Prod\"';

  @override
  String get goToServiceAccounts => 'Go to Service Accounts';

  @override
  String get stepCreateEnvironment => 'Create environment';

  @override
  String get stepCreateEnvironmentHint =>
      'Create an environment for selected application, e.g. \"test\", \"dev\", \"prod\"';

  @override
  String get goToEnvironments => 'Go to Environments';

  @override
  String get stepGiveAccessToGroups => 'Give access to groups';

  @override
  String get stepGiveAccessToGroupsHint =>
      'Assign an application environment level permissions to a group of users';

  @override
  String get goToGroupPermissions => 'Go to Group Permissions';

  @override
  String get stepGiveAccessToServiceAccount => 'Give access to service account';

  @override
  String get stepGiveAccessToServiceAccountHint =>
      'Assign an application environment level permissions to a service account';

  @override
  String get goToSAPermissions => 'Go to SA Permissions';

  @override
  String get stepCreateFeature => 'Create a feature';

  @override
  String get stepCreateFeatureHint => 'Create a feature for an application';

  @override
  String get goToFeatures => 'Go to Features';

  @override
  String get featureHubAdministrators => 'FeatureHub Administrators';

  @override
  String get portfolioLabel => 'Portfolio';

  @override
  String get andOperator => 'AND';

  @override
  String systemConfigUpdated(String section) {
    return '$section was successfully updated';
  }

  @override
  String systemConfigNoUpdates(String section) {
    return 'No updates for $section found';
  }

  @override
  String get unableToSaveUpdates => 'Unable to save updates';

  @override
  String get showValue => 'Show value';

  @override
  String get strategyNameTooLong => 'Strategy name is too long';

  @override
  String get strategyEmptyMatchCriteria =>
      'You have not provided any rules to match against, please add a rule';

  @override
  String get strategyNegativePercentage =>
      'Percentage cannot be a negative number';

  @override
  String get strategyPercentageOver100 =>
      'The total percentage value across all strategies is above 100%, please decrease the percentage rule';

  @override
  String get strategyArrayAttributeNoValues =>
      'Please provide at least one value for this rule';

  @override
  String get strategyAttrInvalidWellKnownEnum =>
      'This rule has a value that isn\'t in its list. Remove it, and select from the list instead.';

  @override
  String get strategyAttrBooleanBothValues =>
      'This rule has both true and false, and can only have one. Remove the one below the list, or select it instead.';

  @override
  String get strategyAttrMissingValue => 'Please provide a value for this rule';

  @override
  String get strategyConditionNeverMatches => 'never matches';

  @override
  String get strategyAttrConditionalNeverMatches =>
      'This condition never matches this type of value, so the rule switches nothing on. Choose another condition.';

  @override
  String get strategyAttrValUnsafeRegex =>
      'This regular expression isn\'t valid JavaScript, which is how FeatureHub reads it (so no (?i) or a++), or could take too long to check, which would slow down every application using the feature (for example a repeated group like (a+)+, or alternatives like (a|aa)+). Simplify it, and keep it under 1000 characters.';

  @override
  String get strategySavedInvalid =>
      'This strategy was saved with rules that are no longer valid (shown below). It can\'t be updated until they are fixed.';

  @override
  String get strategyInvalidCantUpdate =>
      'This strategy has a rule that can never match (a condition that never matches its value type, or an IPv6 address). It can\'t be updated until the rule is fixed.';

  @override
  String get strategyAttrMissingConditional =>
      'Please select a matching condition for this rule';

  @override
  String get strategyAttrMissingFieldName => 'Please enter the rule name';

  @override
  String get strategyAttrMissingFieldType =>
      'Please select a value type for this rule';

  @override
  String get strategyAttrValNotSemanticVersion =>
      'Please provide a valid semantic version';

  @override
  String get strategyAttrValNotNumber => 'Please provide a valid number';

  @override
  String get strategyAttrValNotDate =>
      'Please provide a valid date in YYYY-MM-DD format';

  @override
  String get strategyAttrValNotDateTime =>
      'Please provide a valid date and time in YYYY-MM-DDTHH:MM:SS format';

  @override
  String get strategyAttrValNotCidr =>
      'Please provide a valid IPv4 address or CIDR block (IPv6 addresses never match)';

  @override
  String get strategyAttrUnknownFailure =>
      'There was an unknown strategy validation error';

  @override
  String get strategyDefault => 'default';

  @override
  String get wellKnownCountry => 'Country';

  @override
  String get wellKnownDevice => 'Device';

  @override
  String get wellKnownPlatform => 'Platform';

  @override
  String get wellKnownVersion => 'Version';

  @override
  String get wellKnownUserKey => 'User Key';

  @override
  String get tooltipUserKey => 'User key';

  @override
  String get tooltipCountry => 'Country';

  @override
  String get tooltipPlatform => 'Platform';

  @override
  String get tooltipDevice => 'Device';

  @override
  String get tooltipVersion => 'Version';

  @override
  String get tooltipCustom => 'Custom';

  @override
  String get tooltipFeatureStrategy => 'Inline Strategy';

  @override
  String get tooltipRollout => 'Rollout';

  @override
  String get tooltipPercentageOverridden => 'Overridden for this feature';

  @override
  String get tooltipRulesAllMatch => 'Rules (all must match)';

  @override
  String get tooltipNoRules => 'No targeting rules';

  @override
  String get tooltipRulesUnavailable => 'Rule details unavailable';

  @override
  String get tooltipRulesLoading => 'Loading rule details…';

  @override
  String get unsavedChanges => 'You have unsaved changes, save?';

  @override
  String featureValueUpdated(String feature, String environment) {
    return 'Feature $feature in the environment $environment has been updated!';
  }

  @override
  String get defaultValue => 'Default value';

  @override
  String get percentageOverrideRolloutAt => 'rollout at';

  @override
  String get percentageOverridePercentSign => '%';

  @override
  String get retiredStatus => 'Retired status';

  @override
  String get retiredStatusInfo =>
      'When feature flag is not needed any longer in your application, and ready to be removed, you can first \'retire\' this feature in a given environment to test how your application behaves. This means that the feature won\'t be visible by the SDKs, imitating the \'deleted\' state. You can uncheck the box to \'un-retire\' a feature if you change your mind as this operation is reversible. Both need the \'Retire\' permission in the environment. Once you retire feature values across all the environments and test that your application behaves as expected, you can delete your entire feature.';

  @override
  String get showHistory => 'Show history';

  @override
  String get historyColumnLocked => 'Locked';

  @override
  String get groupStrategyTooltip => 'Group Strategy';

  @override
  String get applicationStrategyTooltip => 'Application Strategy';

  @override
  String get portfolioStrategyTooltip => 'Portfolio Strategy';

  @override
  String get lockedStatus => 'Locked status';

  @override
  String get lockedStatusInfo =>
      'Locking mechanism provides an additional safety for feature changes when deploying incomplete code to production. Locked status prevents any changes to default value, strategies, strategy values and \'retired\' status. Typically, developers keep features locked to indicate they are not ready to be turned on for testers, product owners, customers and other stakeholders.';

  @override
  String get clickToUnlock => 'Click to unlock';

  @override
  String get clickToLock => 'Click to lock';

  @override
  String get featureIsLocked => 'Feature is locked and cannot be changed';

  @override
  String get featureIsUnlocked => 'Feature is unlocked and can be changed';

  @override
  String get featuresColumnHeader => 'Features';

  @override
  String get noFeaturesToDisplay => 'No features to display';

  @override
  String get noEnvironmentsForApp =>
      'Either there are no environments defined for this application or you don\'t have permissions to access any of them';

  @override
  String get goToEnvironmentsSettings => 'Go to environments settings';

  @override
  String get noFeaturesForApp =>
      'There are no features defined for this application';

  @override
  String get setAsOrgSuperAdmin => 'Set this user as organization super admin';

  @override
  String get copyFeatureKeyToClipboard => 'Copy feature key to clipboard';

  @override
  String get editDetails => 'Edit details';

  @override
  String get viewDetails => 'View details';

  @override
  String get editMetadata => 'Edit metadata';

  @override
  String get viewMetadata => 'View metadata';

  @override
  String get manageGroup => 'Manage Group';

  @override
  String get strategy => 'Strategy';

  @override
  String editNamed(String name) {
    return 'Edit $name';
  }

  @override
  String deleteNamed(String name) {
    return 'Delete $name';
  }

  @override
  String removeNamed(String name) {
    return 'Remove $name';
  }

  @override
  String get openMenu => 'Open menu';

  @override
  String get closeMenu => 'Close menu';

  @override
  String get clearSearch => 'Clear search';

  @override
  String get removePercentage => 'Remove percentage';

  @override
  String get adminUiReloadTitle => 'FeatureHub has been upgraded';

  @override
  String get adminUiReloadMessage =>
      'Reload this page to keep working. Anything you haven\'t saved will be lost, so make a note of it first.';

  @override
  String get adminUiReloadButton => 'Reload';

  @override
  String get adminUiStillOldTitle => 'This page is still out of date';

  @override
  String get adminUiStillOldMessage =>
      'The upgrade may still be in progress. Try again in a few minutes. If this keeps happening, ask your administrator to upgrade the FeatureHub Admin UI.';

  @override
  String get accessTokens => 'Access tokens';

  @override
  String get accessTokensDescription =>
      'Personal access tokens let a script, a CLI or another tool use FeatureHub as you, without your password. A token can never do more than you can.';

  @override
  String get accessTokensTurnedOff =>
      'Your organization has turned personal access tokens off, so none can be created and existing ones don\'t work.';

  @override
  String get accessTokensNeedGroup =>
      'You aren\'t in any group, so a token would have no access. Ask an administrator to add you to one.';

  @override
  String get createAccessToken => 'Create access token';

  @override
  String get noAccessTokens => 'You have no access tokens.';

  @override
  String get noAccessTokensForPerson =>
      'This person has no active access tokens.';

  @override
  String get showEndedTokens => 'Show expired and revoked tokens';

  @override
  String get tokenNameLabel => 'Token name';

  @override
  String get tokenNameHelp =>
      'What it is for, such as the tool or machine that will use it';

  @override
  String get tokenNameRequired => 'Give the token a name';

  @override
  String get tokenScopes => 'Scopes';

  @override
  String get tokenCreated => 'Created';

  @override
  String get tokenExpires => 'Expires';

  @override
  String get tokenLastUsed => 'Last used';

  @override
  String get tokenNeverUsed => 'Never';

  @override
  String get tokenExpiresSoon => 'Expires within a week';

  @override
  String tokenExpiredOn(String time) {
    return 'Expired $time';
  }

  @override
  String tokenRevokedOn(String time) {
    return 'Revoked $time';
  }

  @override
  String inDays(int days) {
    return 'In $days days';
  }

  @override
  String get scopePresetReadOnly => 'Read only';

  @override
  String get scopePresetFeatures => 'Features';

  @override
  String get scopePresetLimited => 'Limited';

  @override
  String get scopePresetFull => 'Full';

  @override
  String get scopeNotAllowed =>
      'Your organization doesn\'t allow tokens with this scope.';

  @override
  String get unableToCreateToken =>
      'The token couldn\'t be created. Please try again.';

  @override
  String accessTokenCreated(String name) {
    return 'Access token \'$name\' created';
  }

  @override
  String get accessTokenBaseUrl => 'Use it with this address';

  @override
  String get revoke => 'Revoke';

  @override
  String revokeNamed(String name) {
    return 'Revoke $name';
  }

  @override
  String revokeTokenTitle(String name) {
    return 'Revoke \'$name\'?';
  }

  @override
  String get revokeAllTokens => 'Revoke all';

  @override
  String revokeAllTokensTitle(String name) {
    return 'Revoke all of $name\'s access tokens?';
  }

  @override
  String get revokeTokenWarning =>
      'Anything using it stops working straight away. This can\'t be undone.';

  @override
  String get tokenRevoked => 'Access revoked';

  @override
  String get organizationAccessTokens => 'Organization access tokens';

  @override
  String get organizationAccessTokensDescription =>
      'Everyone\'s active personal access tokens. A token\'s value can\'t be seen here.';

  @override
  String onlyTokensExpiringSoon(int days) {
    return 'Only those expiring within $days days';
  }

  @override
  String get noOrganizationAccessTokens =>
      'There are no active access tokens to show.';

  @override
  String get previousPage => 'Previous page';

  @override
  String get nextPage => 'Next page';

  @override
  String pageOf(int page, int pages) {
    return 'Page $page of $pages';
  }

  @override
  String get mcpConnections => 'AI agents';

  @override
  String get mcpConnectionsDescription =>
      'AI agents, including assistants such as Claude and ChatGPT and coding tools such as Claude Code and Cursor, can connect to FeatureHub through MCP and act as you, with no more access than you have. Add this address to your agent as a connector; it asks you to sign in and approve it. These are your connections: disconnect any you no longer use.';

  @override
  String get mcpAddress => 'Address to connect to:';

  @override
  String get mcpOrganizationConnections => 'AI agent connections';

  @override
  String get mcpOrganizationConnectionsDescription =>
      'Every AI agent connected to FeatureHub at the moment, and whose it is. Disconnecting one ends it straight away; the person can connect again if they still may.';

  @override
  String get mcpNoConnections => 'No AI agents are connected.';

  @override
  String get mcpAgent => 'Agent';

  @override
  String get mcpPerson => 'Person';

  @override
  String get mcpAccess => 'Access';

  @override
  String get mcpConnected => 'Connected';

  @override
  String get mcpEnds => 'Ends';

  @override
  String mcpNameUnverified(String name) {
    return '$name (name not verified)';
  }

  @override
  String get mcpUnverified => '(site not verified)';

  @override
  String get mcpReadOnly => 'Read only';

  @override
  String get mcpReadAndChange => 'Read and change';

  @override
  String mcpEndedOn(String time, String reason) {
    return 'Ended $time: $reason';
  }

  @override
  String get mcpEndDisconnected => 'disconnected';

  @override
  String get mcpEndExpired => 'expired';

  @override
  String get mcpEndPolicy => 'no longer allowed';

  @override
  String get mcpEndUserDisabled => 'person deactivated';

  @override
  String get mcpEndRefreshReused => 'token reused';

  @override
  String get mcpDisconnect => 'Disconnect';

  @override
  String mcpDisconnectNamed(String name) {
    return 'Disconnect $name?';
  }

  @override
  String get mcpDisconnectWarning =>
      'The agent is refused from its next request, and must be connected again to be used.';

  @override
  String get mcpDisconnected => 'Disconnected';

  @override
  String get mcpConfigurationTitle => 'AI agents (MCP)';

  @override
  String get mcpConfigurationSubtitle =>
      'Who may connect AI agents, which ones, and what they may do';

  @override
  String get mcpWhoMayConnect => 'Who may connect an AI agent';

  @override
  String get mcpAccessNone => 'Nobody';

  @override
  String get mcpAccessEveryone => 'Everyone';

  @override
  String get mcpAccessGroups => 'Members of chosen groups';

  @override
  String get mcpSessionLength => 'People sign in again after';

  @override
  String get mcpAccessTokenLength => 'Each access token lasts';

  @override
  String get mcpWhichAgents => 'Which AI agents may connect';

  @override
  String get mcpClientsAny => 'Any';

  @override
  String get mcpClientsAllowlist => 'Only those listed';

  @override
  String get mcpWhoMayConnectTitle => 'Who may connect';

  @override
  String get mcpWhoMayConnectHelp =>
      'An agent acts as the person who connects it, and never with more access than they have.';

  @override
  String get mcpAccessNoneHelp =>
      'AI agents can\'t connect. Choose who may connect to set what agents can do. Any choices you made before are kept.';

  @override
  String get mcpAccessEveryoneHelp =>
      'Anyone who can sign in to FeatureHub may connect an agent.';

  @override
  String get mcpAddAGroup => 'Add a group';

  @override
  String get mcpWhatTheyCanDo => 'What agents can do';

  @override
  String get mcpWhatTheyCanDoHelp =>
      'The most any agent may do. People still need permission themselves, and each environment\'s policy says whether agents can make changes in it. Changes also apply to agents already connected.';

  @override
  String get mcpLookThingsUp => 'Look things up';

  @override
  String get mcpLookThingsUpHelp =>
      'Every agent can do this, and only sees what the person can see in FeatureHub.';

  @override
  String get mcpAlwaysOn => 'Always on';

  @override
  String get mcpLookThingsUpIncludes => 'What this includes';

  @override
  String get mcpReadsStructure =>
      'Portfolios, applications, environments and features';

  @override
  String get mcpReadsValues =>
      'A feature\'s value and strategies in each environment';

  @override
  String get mcpReadsHistory => 'Who changed a feature\'s value, and when';

  @override
  String get mcpReadsPermissions => 'What the person may do in an application';

  @override
  String get mcpMakeChanges => 'Make changes';

  @override
  String get mcpMakeChangesHelp =>
      'Only for people whose agent has read and change access.';

  @override
  String get mcpAllOn => 'All on';

  @override
  String get mcpAllOff => 'All off';

  @override
  String mcpSomeOn(int on, int total) {
    return '$on of $total on';
  }

  @override
  String get mcpNoChanges =>
      'Agents can\'t change anything, even with read and change access.';

  @override
  String get mcpSkillsInEnvironment => 'In one environment';

  @override
  String get mcpSkillsInApplication => 'Across an application';

  @override
  String get mcpSkillFeatureValues => 'Set feature values';

  @override
  String get mcpSkillFeatureValuesHelp =>
      'Turn a feature on or off, or change its value. Locked values can\'t be changed.';

  @override
  String get mcpSkillRetireFeatures => 'Retire features and bring them back';

  @override
  String get mcpSkillRetireFeaturesHelp =>
      'Only in the chosen environment. The feature\'s value stays as it is.';

  @override
  String get mcpSkillCreateFeatures => 'Create features';

  @override
  String get mcpSkillCreateFeaturesHelp =>
      'A new feature gets its starting value in every environment, production included.';

  @override
  String get mcpSkillFeatureDetails => 'Edit feature names and descriptions';

  @override
  String get mcpSkillFeatureDetailsHelp => 'Keys and types can\'t be changed.';

  @override
  String get mcpWhichAgentsTitle => 'Which agents';

  @override
  String get mcpWhichAgentsHelp => 'Allow any agent, or only ones you trust.';

  @override
  String get mcpSigningIn => 'Signing in again';

  @override
  String get mcpSigningInHelp =>
      'A shorter time also applies to agents already connected.';

  @override
  String get mcpSessionLengthInvalid => 'Enter from 5 minutes to 30 days';

  @override
  String get mcpAdvanced => 'Advanced';

  @override
  String get mcpAccessTokenLengthInvalid => 'Enter from 5 minutes to 24 hours';

  @override
  String get mcpAccessTokenHelp => 'Agents renew it by themselves.';

  @override
  String get mcpMinutes => 'minutes';

  @override
  String get mcpHours => 'hours';

  @override
  String get mcpDays => 'days';

  @override
  String get mcpDiscard => 'Discard';

  @override
  String get mcpUnsavedChanges => 'You have unsaved changes';

  @override
  String get mcpNoUnsavedChanges => 'No unsaved changes';

  @override
  String get mcpAllowedClients => 'Allowed agents';

  @override
  String get mcpAllowedClientsHelp =>
      'One per line: the site an agent signs in through (such as claude.ai), or the https address of its metadata document';

  @override
  String get mcpAllowLocalClients =>
      'Also allow agents on people\'s own computers';

  @override
  String get mcpAllowLocalClientsHelp =>
      'Desktop and editor agents that receive access at localhost or a loopback address, such as Claude Code. FeatureHub can\'t confirm which program these are, so they can\'t be listed one by one. App links are trusted below.';

  @override
  String get mcpTrustedAppSchemes => 'Trusted app links';

  @override
  String get mcpTrustedAppSchemesHelp =>
      'One per line: the scheme of an app link that may receive access, such as cursor. FeatureHub can\'t confirm which app opens a link, and a browser\'s own links (such as x-safari-https or googlechromes) pass access on to a website, so only list apps you trust.';

  @override
  String get mcpTrustedAppSchemesInvalid =>
      'Each line must be an app link\'s scheme alone, such as cursor: not http or https';

  @override
  String get mcpSkillStrategyValues => 'Set the value a strategy serves';

  @override
  String get mcpSkillStrategyValuesHelp =>
      'Only for strategies the feature already has, and the application and portfolio strategies linked to it. Their rules, order and percentages stay as they are.';

  @override
  String get mcpAccessGroupsDescription =>
      'Members of these groups may connect AI agents. Someone in several gets the most access any of them gives, and never more than they have themselves.';

  @override
  String get mcpNoAccessGroups =>
      'No groups are chosen, so nobody can connect.';

  @override
  String get mcpRemoveGroup => 'Remove';

  @override
  String get mcpAccessGroupsSaveFailed =>
      'The groups couldn\'t be saved. Try again.';

  @override
  String get mcpAccessGroupsSaved => 'Groups that may connect AI agents saved';

  @override
  String get scimMenu => 'User provisioning';

  @override
  String get scimTitle => 'User provisioning (SCIM)';

  @override
  String get scimDescription =>
      'Let your identity provider (such as Okta or Microsoft Entra ID) add, update and deactivate the people who may sign in, and push its groups, which you map to FeatureHub groups.';

  @override
  String get scimDocumentation => 'SCIM documentation';

  @override
  String get scimSettings => 'Settings';

  @override
  String get scimEnabled => 'SCIM is on';

  @override
  String get scimEnabledHelp =>
      'While off, every SCIM request is refused. Tokens are kept.';

  @override
  String get scimSeatCap => 'Seat cap';

  @override
  String get scimSeatCapHelp =>
      'The most active people and admin service accounts SCIM may bring you to. Empty for no cap.';

  @override
  String get scimSeatCapInvalid => 'A whole number of at least 1, or empty';

  @override
  String get scimAllowSuperuser => 'Allow mapping to the superuser group';

  @override
  String get scimAllowSuperuserHelp =>
      'Your identity provider would decide who is a superuser: anyone who can change its groups could make themselves one.';

  @override
  String get scimAllowPortfolioAdmin =>
      'Allow mapping to portfolio administrator groups';

  @override
  String get scimAllowPortfolioAdminHelp =>
      'Your identity provider would decide who administers each portfolio.';

  @override
  String get scimAllowSuperuserEmail =>
      'Allow changing a superuser\'s email address';

  @override
  String get scimAllowSuperuserEmailHelp =>
      'A superuser signs in with their email address, so anyone who can change it in your identity provider could take over their account. While off, the identity provider\'s change is refused.';

  @override
  String get scimSwitchStillNeeded =>
      'Directory groups are still mapped to administrator groups: remove those mappings before turning this off.';

  @override
  String get scimSettingsChangedElsewhere =>
      'Someone else changed these settings since this page was loaded. Refresh the page and make your change again.';

  @override
  String get scimConnection => 'Connecting your identity provider';

  @override
  String get scimConnectionHelp =>
      'Give your identity provider this address and a token, as a bearer token.';

  @override
  String get scimBaseUrl => 'SCIM base URL';

  @override
  String scimSeats(int active, int cap) {
    String _temp0 = intl.Intl.pluralLogic(
      cap,
      locale: localeName,
      other: '$cap seats',
      one: '1 seat',
    );
    return '$active of $_temp0 in use';
  }

  @override
  String scimSeatsNoCap(int active) {
    String _temp0 = intl.Intl.pluralLogic(
      active,
      locale: localeName,
      other: '$active seats in use, no cap',
      one: '1 seat in use, no cap',
    );
    return '$_temp0';
  }

  @override
  String get scimTokens => 'SCIM tokens';

  @override
  String get scimTokensHelp =>
      'At most two can be active, so you can replace a token without an outage. A token\'s value is shown once, when it is created.';

  @override
  String get scimCreateToken => 'Create SCIM token';

  @override
  String get scimTokenNameHelp =>
      'Which identity provider uses it, such as Okta';

  @override
  String get scimNoTokens => 'No SCIM tokens yet.';

  @override
  String get scimTokenHint => 'Starts with';

  @override
  String get scimTokenCreated => 'Created';

  @override
  String get scimTokenLastUsed => 'Last used';

  @override
  String get scimTokenNeverUsed => 'Never';

  @override
  String get scimDirectoryGroups => 'Directory groups';

  @override
  String get scimDirectoryGroupsHelp =>
      'The groups your identity provider has pushed. A directory group gives no access until you map it: its members are then in the FeatureHub groups it is mapped to, for as long as they are in it.';

  @override
  String get scimDirectoryGroupFilter => 'Find a directory group';

  @override
  String get scimNoDirectoryGroups =>
      'No directory groups. Assign groups to FeatureHub in your identity provider to see them here.';

  @override
  String scimMemberCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count members',
      one: '1 member',
    );
    return '$_temp0';
  }

  @override
  String get scimNotMapped => 'Not mapped: gives no access';

  @override
  String get scimEditMappings => 'Map';

  @override
  String scimMapTitle(String name) {
    return 'Map $name to FeatureHub groups';
  }

  @override
  String get scimMapHelp =>
      'Its members join the groups you tick, and leave the ones you untick unless an admin added them or another directory group puts them there.';

  @override
  String get scimMapFilter => 'Find a group or portfolio';

  @override
  String get scimSuperuserGroupWarning => 'Members become superusers';

  @override
  String get scimPortfolioAdminGroupWarning =>
      'Members administer this portfolio';

  @override
  String get scimMemberManagerGroupWarning =>
      'Members can add anyone to this portfolio\'s admin group';

  @override
  String scimNeedsSwitch(String setting) {
    return 'Needs $setting to be on';
  }

  @override
  String scimMappingsSaved(String name) {
    return 'Mappings for $name saved';
  }

  @override
  String get scimMappingsChangedElsewhere =>
      'Someone else changed this directory group\'s mappings since you opened it. Close this, refresh the page and make your change again.';

  @override
  String get unableToLoadGroups => 'Unable to load the groups';

  @override
  String get legacyToken => 'Legacy';

  @override
  String get legacyTokenTooltip =>
      'Moved from the account\'s token before version 1.12. It expires a year after the upgrade: create a new token, switch whatever uses this one over, then revoke it.';

  @override
  String legacyTokenNotice(String date) {
    return 'This account still has a token from before version 1.12, which expires on $date. Create a new token, switch whatever uses the old one over to it, then revoke the old one.';
  }

  @override
  String get noAccessTokensForAccount =>
      'This account has no active access tokens.';

  @override
  String get adminSaTokensSuperAdminOnly =>
      'Only a Super Admin can manage the tokens of an Admin Service Account in no group, or in a group of a portfolio you don\'t administer.';

  @override
  String get adminSaNeedsGroup =>
      'Add the account to at least one group. Only a Super Admin can create an Admin Service Account in no group.';

  @override
  String accessTokenExpiresOn(String date) {
    return 'This token expires on $date.';
  }

  @override
  String get notifications => 'Notifications';

  @override
  String get noNotifications => 'You have no notifications.';

  @override
  String get notificationsLoadFailed =>
      'Your notifications couldn\'t be loaded. Try again later.';

  @override
  String get notificationView => 'View';

  @override
  String get notificationDismissFailed =>
      'That notification couldn\'t be dismissed. Try again later.';

  @override
  String get notificationDismiss => 'Dismiss';

  @override
  String get notificationUnknown =>
      'A notification this version of FeatureHub can\'t show. Upgrade the Admin UI to see it.';

  @override
  String notificationsTooltip(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Notifications ($count unread)',
      one: 'Notifications (1 unread)',
      zero: 'Notifications',
    );
    return '$_temp0';
  }

  @override
  String notificationTokenExpiring(String name, String hint, String date) {
    return 'Your access token \"$name\" ($hint) expires on $date. Create a new one and replace it before then.';
  }

  @override
  String notificationTokenExpired(String name, String hint, String date) {
    return 'Your access token \"$name\" ($hint) expired on $date. Anything still using it is being refused.';
  }

  @override
  String notificationServiceAccountTokenExpiring(
    String owner,
    String name,
    String hint,
    String date,
  ) {
    return 'The token \"$name\" ($hint) of Admin Service Account $owner expires on $date. Before then, create a new token, switch whatever uses the old one over to it, then revoke the old one.';
  }

  @override
  String notificationServiceAccountTokenExpired(
    String owner,
    String name,
    String hint,
    String date,
  ) {
    return 'The token \"$name\" ($hint) of Admin Service Account $owner expired on $date. Create a new token, switch whatever used the old one over to it, then revoke the old one.';
  }

  @override
  String get notificationViewFailed =>
      'This can\'t be opened. What it is about may have been deleted, or you may no longer have access to it.';

  @override
  String get notificationViewTryAgain =>
      'This couldn\'t be opened just now. Try again.';

  @override
  String notificationRolloutStarted(String name, String environment) {
    return 'Scheduled rollout \"$name\" in $environment has started.';
  }

  @override
  String notificationRolloutCompleted(String name, String environment) {
    return 'Scheduled rollout \"$name\" in $environment has finished.';
  }

  @override
  String notificationRolloutOwnerPermissions(String name, String environment) {
    return 'You were given scheduled rollout \"$name\" in $environment, but you don\'t have every permission it needs. Open it to see what is missing.';
  }

  @override
  String notificationRolloutOwnerPermissionsPause(
    String name,
    String environment,
  ) {
    return 'You were given scheduled rollout \"$name\" in $environment, but you don\'t have every permission it needs, so it will pause. Open it to see what is missing.';
  }

  @override
  String notificationRolloutProblem(
    String name,
    String environment,
    String problem,
  ) {
    return 'Scheduled rollout \"$name\" in $environment: $problem';
  }

  @override
  String notificationRolloutTargetGone(String feature) {
    return 'A strategy or feature group it changes is no longer on $feature, so it isn\'t being changed.';
  }

  @override
  String get copyLink => 'Copy link';

  @override
  String get linkCopied => 'Link copied';

  @override
  String get discardChanges => 'Discard';

  @override
  String get leaveUnsavedTitle => 'Leave without saving?';

  @override
  String leaveUnsavedMessage(String feature, String environment) {
    return 'Your changes to $feature in $environment have not been saved.';
  }

  @override
  String get stayOnPage => 'Keep editing';

  @override
  String get leavePage => 'Leave';

  @override
  String get featureValueNotFound =>
      'This feature value could not be found. The feature, application or environment may have been removed or renamed, or you may not have access to it.';

  @override
  String get savedButNotRead =>
      'Your changes were saved, but the page could not be loaded again.';

  @override
  String get backToFeatures => 'Back to features';

  @override
  String get chooseEnvironment => 'Environment';

  @override
  String get lockedValueBanner =>
      'This value is locked, so it cannot be changed until someone unlocks it.';

  @override
  String get noAccess => 'No access';

  @override
  String get featureRetired => 'Retired';

  @override
  String get featureLocked => 'Locked';

  @override
  String strategyCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count strategies',
      one: '1 strategy',
    );
    return '$_temp0';
  }

  @override
  String get strategyKindCustom => 'Inline';

  @override
  String get strategyKindGroup => 'Feature group';

  @override
  String get strategyKindApplication => 'Application';

  @override
  String get strategyKindPortfolio => 'Portfolio';

  @override
  String showingFeatures(int from, int to, int total) {
    String _temp0 = intl.Intl.pluralLogic(
      total,
      locale: localeName,
      other: '$total features',
      one: '1 feature',
    );
    return 'Showing $from–$to of $_temp0';
  }

  @override
  String get densityLabel => 'Row density';

  @override
  String get densityCompact => 'Compact';

  @override
  String get densityComfortable => 'Comfortable';

  @override
  String filterChipSearch(String term) {
    return 'Search: $term';
  }

  @override
  String filterChipType(String type) {
    return 'Type: $type';
  }

  @override
  String filterChipFilter(String name) {
    return 'Feature filter: $name';
  }

  @override
  String removeFilterNamed(String name) {
    return 'Remove $name';
  }

  @override
  String get clearAllFilters => 'Clear all';

  @override
  String get sortFeaturesDescending => 'Sort by key, Z to A';

  @override
  String get sortFeaturesAscending => 'Sort by key, A to Z';

  @override
  String get hideAction => 'Hide';

  @override
  String get tableNameRequired => 'Enter a name';

  @override
  String get tableNameRepeated => 'This name is already used';

  @override
  String get featureValueNotSet =>
      'This feature has no value in this environment.';

  @override
  String get tooltipValue => 'Value';

  @override
  String get noFeatureFiltersYet =>
      'No feature filters are available in this portfolio yet.';

  @override
  String get setUpFeatureFilters => 'Set up feature filters';

  @override
  String get askForFeatureFilters =>
      'Ask a portfolio administrator to set them up.';

  @override
  String get scheduledRollouts => 'Scheduled Rollouts';

  @override
  String get rolloutIntro =>
      'Change feature values at set times, one step after another.';

  @override
  String get rolloutNew => 'New scheduled rollout';

  @override
  String get rolloutEditTitle => 'Edit scheduled rollout';

  @override
  String get rolloutNone =>
      'There are no scheduled rollouts in this environment.';

  @override
  String get rolloutShowArchived => 'Show archived';

  @override
  String get rolloutStatusDraft => 'Draft';

  @override
  String get rolloutStatusScheduled => 'Scheduled';

  @override
  String get rolloutStatusRunning => 'Running';

  @override
  String get rolloutStatusPaused => 'Paused';

  @override
  String get rolloutStatusSteppingBack => 'Stepping back';

  @override
  String get rolloutStatusStepBackIncomplete => 'Step back incomplete';

  @override
  String get rolloutStatusCompleted => 'Completed';

  @override
  String get rolloutStatusCancelled => 'Cancelled';

  @override
  String get rolloutStatusArchived => 'Archived';

  @override
  String rolloutNextAt(String at) {
    return 'Next change: $at';
  }

  @override
  String rolloutOwnedBy(String name) {
    return 'Owner: $name';
  }

  @override
  String get rolloutTakeOwnership => 'Take ownership';

  @override
  String rolloutTakeOwnershipHelp(String owner) {
    return 'This rollout becomes yours, as $owner is no longer active. You choose who else can edit it. You need the permissions to make its changes. Its editors stay as they are.';
  }

  @override
  String get rolloutTakeOver => 'Take over';

  @override
  String rolloutTakeOverHelp(String enabler) {
    return 'This rollout\'s changes can\'t be made in the name of $enabler any more. They will be made in your name instead, with your permissions. This rollout stays paused until someone resumes it.';
  }

  @override
  String get rolloutTransfer => 'Transfer ownership';

  @override
  String get rolloutTransferHelp =>
      'The new owner can edit this rollout and choose its editors.';

  @override
  String rolloutTransferStaysEnabled(String enabler) {
    return 'It stays enabled, and its changes are still made in the name of $enabler, who enabled it.';
  }

  @override
  String get rolloutTransferLosesEdit =>
      'You won\'t be able to edit it afterwards, unless the new owner adds you as an editor.';

  @override
  String get rolloutNewOwner => 'New owner';

  @override
  String get rolloutChooseAnother => 'Choose someone else';

  @override
  String get rolloutChangePerson => 'Change';

  @override
  String get rolloutCurrentEditors => 'Current editors';

  @override
  String rolloutTransferChecking(String name) {
    return 'Checking $name\'s permissions…';
  }

  @override
  String rolloutTransferReady(String name, String environment) {
    return '$name has every permission this rollout needs in $environment';
  }

  @override
  String rolloutTransferLacks(int count, String name, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$name is missing $count permissions in $environment',
      one: '$name is missing 1 permission in $environment',
    );
    return '$_temp0';
  }

  @override
  String rolloutTransferLacksHelp(int count, String name) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          'You can still transfer this rollout. Until $name has them, $name can\'t enable it, change it while it is enabled, or take it over if it pauses.',
      one:
          'You can still transfer this rollout. Until $name has it, $name can\'t enable it, change it while it is enabled, or take it over if it pauses.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutTransferWillPause =>
      'This rollout will pause at its next change, whoever owns it';

  @override
  String rolloutTransferEnablerLacks(
    int count,
    String enabler,
    String environment,
  ) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$enabler enabled it, and is missing $count permissions in $environment:',
      one: '$enabler enabled it, and is missing a permission in $environment:',
    );
    return '$_temp0';
  }

  @override
  String rolloutTransferEnablerGone(String enabler) {
    return '$enabler, who enabled it, is no longer active.';
  }

  @override
  String rolloutTransferUnchecked(String name) {
    return 'Couldn\'t check $name\'s permissions';
  }

  @override
  String rolloutTransferUncheckedHelp(String name) {
    return 'You can still transfer this rollout. $name is told if any are missing.';
  }

  @override
  String get rolloutTryAgain => 'Try again';

  @override
  String rolloutTransferCannot(String name) {
    return '$name can\'t be the new owner';
  }

  @override
  String get rolloutTransferFailed => 'Ownership wasn\'t transferred';

  @override
  String get rolloutTransferring => 'Transferring…';

  @override
  String rolloutTransferred(String name, String rollout) {
    return '$name now owns $rollout';
  }

  @override
  String get rolloutEditors => 'Editors';

  @override
  String rolloutEditorsHelp(String environment) {
    return 'Editors can change, pause and step back this rollout. They need their own permissions in $environment for its changes.';
  }

  @override
  String rolloutEditorsCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count editors',
      one: '1 editor',
    );
    return '$_temp0';
  }

  @override
  String get rolloutEditorsNone => 'No editors yet';

  @override
  String rolloutEditorsOwnerOnly(String owner) {
    return 'Only $owner, who owns this rollout, can change its editors.';
  }

  @override
  String get rolloutEditorsArchived =>
      'The editors of an archived rollout can\'t be changed.';

  @override
  String get rolloutEditorsNotSaved => 'The editors weren\'t saved';

  @override
  String get rolloutEditorAdd => 'Add an editor';

  @override
  String rolloutEditorRemove(String name) {
    return 'Remove $name';
  }

  @override
  String rolloutEditorsSaved(String name) {
    return 'The editors of $name have been saved';
  }

  @override
  String get rolloutEditorsFailed =>
      'Couldn\'t load its editors. Close this and try again.';

  @override
  String get rolloutPersonSearch => 'Search by name or email';

  @override
  String showAllCount(int count) {
    return 'Show all $count';
  }

  @override
  String rolloutPersonNone(String text) {
    return 'Nobody you can choose matches “$text”';
  }

  @override
  String rolloutPersonNeedsAccess(String environment) {
    return 'They need access to $environment.';
  }

  @override
  String rolloutPersonWho(String environment) {
    return 'You can choose people who share a group with you and have access to $environment, and portfolio admins.';
  }

  @override
  String get rolloutPersonSearchFailed =>
      'Couldn\'t search for people. Try again.';

  @override
  String get rolloutBack => 'Back to scheduled rollouts';

  @override
  String rolloutView(String name) {
    return 'View $name';
  }

  @override
  String get rolloutSortBy => 'Sort by';

  @override
  String get rolloutSortName => 'Name';

  @override
  String get rolloutSortStatus => 'Status';

  @override
  String get rolloutSortUpdated => 'Last updated';

  @override
  String get rolloutSortNext => 'Next change';

  @override
  String get rolloutSortAscending =>
      'Sorted first to last. Choose to reverse it';

  @override
  String get rolloutSortDescending =>
      'Sorted last to first. Choose to reverse it';

  @override
  String rolloutUpdatedAt(String at) {
    return 'Updated: $at';
  }

  @override
  String rolloutPointIsNow(String point) {
    return '$point (now)';
  }

  @override
  String get rolloutBackToNow => 'Back to now';

  @override
  String get rolloutViewDrag =>
      'Drag, or use the arrow keys, to see each point.';

  @override
  String rolloutChecked(int seconds) {
    String _temp0 = intl.Intl.pluralLogic(
      seconds,
      locale: localeName,
      other: 'Checked with the server $seconds seconds ago',
      zero: 'Checked with the server just now',
    );
    return '$_temp0';
  }

  @override
  String rolloutCheckedMinutes(int minutes) {
    String _temp0 = intl.Intl.pluralLogic(
      minutes,
      locale: localeName,
      other: 'Checked with the server $minutes minutes ago',
      one: 'Checked with the server a minute ago',
    );
    return '$_temp0';
  }

  @override
  String rolloutCheckedHours(int hours) {
    String _temp0 = intl.Intl.pluralLogic(
      hours,
      locale: localeName,
      other: 'Checked with the server $hours hours ago',
      one: 'Checked with the server an hour ago',
    );
    return '$_temp0';
  }

  @override
  String rolloutNowIs(String time) {
    return 'Now · $time';
  }

  @override
  String get rolloutDueNow => 'Due now';

  @override
  String rolloutInMinutes(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'In $count minutes',
      one: 'In 1 minute',
    );
    return '$_temp0';
  }

  @override
  String rolloutInHours(int count) {
    return 'In $count hours';
  }

  @override
  String rolloutInDays(int count) {
    return 'In $count days';
  }

  @override
  String rolloutWillServe(String point, String environment) {
    return 'At $point, $environment will serve';
  }

  @override
  String rolloutWasToServe(String point, String environment) {
    return 'At $point, $environment was due to serve';
  }

  @override
  String rolloutServedBefore(String environment) {
    return 'Before it started, $environment served';
  }

  @override
  String rolloutServesNow(String environment) {
    return 'Now, $environment serves';
  }

  @override
  String get rolloutDiffersHelp => 'What differs from now is marked';

  @override
  String get rolloutDiffers => 'Different from now';

  @override
  String get rolloutNotKnown => 'Not known';

  @override
  String rolloutChangedSince(String feature, String what, String value) {
    return '$feature: $what has been changed since this rollout set it to $value.';
  }

  @override
  String get rolloutChangedSinceStays =>
      'No later point changes it, so it stays as it is.';

  @override
  String rolloutChangedSinceAgain(String point) {
    return '$point changes it again.';
  }

  @override
  String rolloutChangedSinceAgainIfResumed(String point) {
    return '$point would change it again if the rollout is resumed.';
  }

  @override
  String get rolloutChangedSinceStopped =>
      'The rollout won\'t change it again, so it stays as it is.';

  @override
  String get rolloutCopy => 'Copy';

  @override
  String get rolloutViewStepBackHelp =>
      'You see what would be undone, and choose, before anything changes.';

  @override
  String get rolloutViewStepBackPauses =>
      'The rollout is paused first. You then see what would be undone, and choose, before anything is.';

  @override
  String get rolloutRefreshFailed =>
      'This may be out of date: it couldn\'t be refreshed. Trying again.';

  @override
  String get rolloutSetChange => 'Set a change';

  @override
  String get rolloutClearValue => 'Clear the value (set it to null)';

  @override
  String rolloutProblemLocked(String feature) {
    return '$feature is locked, so its change was skipped. Unlock it, then choose Retry now.';
  }

  @override
  String rolloutProblemTargetGone(String name, String feature) {
    return '$name is no longer on $feature, so it isn\'t being changed.';
  }

  @override
  String rolloutProblemFeatureArchived(String feature) {
    return '$feature has been archived, so it can\'t be changed.';
  }

  @override
  String get rolloutProblemNoPermission =>
      'Whoever enabled it no longer has a permission it needs.';

  @override
  String get rolloutProblemOwnerArchived =>
      'Its owner is no longer active, so it needs a new one.';

  @override
  String get rolloutProblemEnablerArchived =>
      'Whoever enabled it is no longer active, so it can\'t make its changes.';

  @override
  String get rolloutProblemMissedTicks =>
      'It missed some of its times, so it stopped to be checked.';

  @override
  String get rolloutProblemEndedWhilePaused =>
      'Its last time went by while it was paused.';

  @override
  String get rolloutProblemStepBackIncomplete =>
      'It couldn\'t be stepped back completely.';

  @override
  String rolloutProblemChangeFailed(String feature) {
    return '$feature couldn\'t be changed.';
  }

  @override
  String rolloutProblemRelockFailed(String feature) {
    return '$feature couldn\'t be locked again.';
  }

  @override
  String get rolloutHistory => 'History';

  @override
  String get rolloutHistoryShow => 'Show history';

  @override
  String get rolloutHistoryHide => 'Hide history';

  @override
  String get rolloutHistoryNone => 'Nothing has run yet.';

  @override
  String get rolloutHistoryMore => 'Show more';

  @override
  String rolloutHistoryCatchUp(String point) {
    return 'Catch up to $point';
  }

  @override
  String rolloutHistoryFinish(String point) {
    return 'Finish now, to $point';
  }

  @override
  String rolloutHistoryRetry(String point) {
    return 'Retry of $point';
  }

  @override
  String rolloutHistoryStepBack(String point) {
    return 'Step back to $point';
  }

  @override
  String get rolloutHistoryStepBackStart => 'Step back to before it started';

  @override
  String rolloutHistoryDone(String at) {
    return 'Finished $at';
  }

  @override
  String rolloutHistoryIncomplete(String at) {
    return 'Ended $at, but not everything was undone';
  }

  @override
  String get rolloutHistoryNotDone => 'Not finished yet';

  @override
  String rolloutHistoryBy(String name) {
    return 'By $name';
  }

  @override
  String rolloutHistoryUndone(String at) {
    return 'Undone $at';
  }

  @override
  String get rolloutHistoryNoResults => 'Nothing was recorded for it.';

  @override
  String get rolloutHistoryFeatureGone => 'A feature it no longer covers';

  @override
  String get rolloutHistoryTargetGone => 'Something it no longer changes';

  @override
  String rolloutHistoryPercentageOf(String name) {
    return 'Percentage of $name';
  }

  @override
  String rolloutHistoryValueOf(String name) {
    return 'Value of $name';
  }

  @override
  String get rolloutResultApplied => 'Changed';

  @override
  String get rolloutResultNoChange => 'Already as it should be';

  @override
  String get rolloutResultLocked => 'Skipped, as it was locked';

  @override
  String get rolloutResultGone => 'Skipped, as it was no longer there';

  @override
  String get rolloutResultNotRun => 'Not run.';

  @override
  String get rolloutResultEnablerArchived =>
      'Not run, as whoever enabled it was no longer active';

  @override
  String get rolloutResultNoPermission =>
      'Not run, as whoever enabled it lacked a permission.';

  @override
  String get rolloutResultOrganisationArchived =>
      'Not run, as the organisation was archived';

  @override
  String get rolloutResultFeatureArchived =>
      'Skipped, as the feature was archived';

  @override
  String get rolloutResultSuperseded =>
      'Not done, as the rollout was changed while this ran';

  @override
  String get rolloutResultFailed => 'Failed.';

  @override
  String get rolloutResultUndone => 'Undone';

  @override
  String get rolloutResultKept => 'Kept, as it had been changed since';

  @override
  String get rolloutResultOverwritten =>
      'Undone, overwriting a change made since';

  @override
  String rolloutCopyAction(String name) {
    return 'Copy $name';
  }

  @override
  String rolloutCopyName(String name) {
    return 'Copy of $name';
  }

  @override
  String get rolloutCopyTitle => 'Copy a scheduled rollout';

  @override
  String get rolloutCopyFromAnother => 'Copy from another environment';

  @override
  String get rolloutCopySecond => 'A second one here';

  @override
  String get rolloutCopyMatch => 'Match strategies';

  @override
  String get rolloutCopyReview => 'Review and create';

  @override
  String rolloutCopyToChoose(int count) {
    return '$count to choose';
  }

  @override
  String rolloutCopyMatchHelp(String environment) {
    return 'These strategies are separate in each environment. Say which one in $environment each should change.';
  }

  @override
  String get rolloutCopyUseSame => 'Use all that are the same';

  @override
  String rolloutCopyWhich(String environment) {
    return 'Which one is this in $environment?';
  }

  @override
  String get rolloutCopyChosen => 'Chosen';

  @override
  String get rolloutCopyChoose => 'Choose one';

  @override
  String get rolloutCopySameName => 'Same name';

  @override
  String rolloutCopySameRules(String rules) {
    return 'The same rules: $rules';
  }

  @override
  String rolloutCopyDifferentRules(String rules) {
    return 'Different rules: $rules';
  }

  @override
  String rolloutCopyRulesIn(String environment, String rules) {
    return 'Rules in $environment: $rules';
  }

  @override
  String get rolloutCopyRulesEveryone => 'everyone';

  @override
  String get rolloutCopyRulesOr => ', or ';

  @override
  String get rolloutCopyLeaveOut => 'Leave it out';

  @override
  String get rolloutCopyLeaveOutHelp => 'This change isn\'t copied';

  @override
  String get rolloutCopyMatched => 'Matched for you';

  @override
  String rolloutCopyMatchedHelp(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes need no choice.',
      one: '1 change needs no choice.',
    );
    return 'Default values, and strategies shared by the application or portfolio, are the same in every environment. $_temp0';
  }

  @override
  String rolloutCopyNeedsChoices(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count strategies still need a choice.',
      one: '1 strategy still needs a choice.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyFirst => 'First change';

  @override
  String get rolloutCopyFirstHelp =>
      'In your time zone. The other points stay as far apart as they are.';

  @override
  String rolloutCopyNothing(String environment) {
    return 'Nothing can be copied to $environment';
  }

  @override
  String rolloutCopyLeftOutCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes are left out',
      one: '1 change is left out',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyLeftChosen => 'you chose to leave it out.';

  @override
  String get rolloutCopyLeftArchived => 'the feature is archived.';

  @override
  String rolloutCopyLeftNoValue(String environment) {
    return 'the feature has no value in $environment.';
  }

  @override
  String rolloutCopyLeftShared(String feature, String environment) {
    return 'it isn\'t used on $feature in $environment. Add it there first if you want it in this rollout.';
  }

  @override
  String get rolloutCopyLeftGone => 'it isn\'t there any more.';

  @override
  String rolloutCopyLeftNoGroup(String feature, String environment) {
    return '$feature isn\'t in a feature group in $environment.';
  }

  @override
  String rolloutCopyLeftNoStrategy(String feature, String environment) {
    return '$feature has no strategies of its own in $environment.';
  }

  @override
  String get rolloutCopyNext => 'What happens next';

  @override
  String get rolloutCopyIsDraft =>
      'It is saved as a draft that you own, and nothing changes until someone enables it.';

  @override
  String rolloutCopyEditors(String people) {
    return '$people can edit it too, as they can the original.';
  }

  @override
  String rolloutCopyLocked(int count, String features, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$features are locked in $environment. Before it is enabled, edit the draft to choose whether to unlock them.',
      one:
          '$features is locked in $environment. Before it is enabled, edit the draft to choose whether to unlock it.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyCreate => 'Create draft';

  @override
  String get rolloutCopyChanged => 'The original has changed';

  @override
  String get rolloutCopyChangedHelp =>
      'Someone changed it while you were copying it, so nothing was created. This is how it is now: check it, and create the draft again.';

  @override
  String rolloutCopiedFrom(String name) {
    return 'Copied from $name';
  }

  @override
  String get rolloutCopiedFromElsewhere => 'Copied from another environment';

  @override
  String rolloutCopyPickTitle(String environment) {
    return 'Copy a scheduled rollout to $environment';
  }

  @override
  String rolloutCopyPickHelp(String environment) {
    return 'Choose the one to copy. It becomes a new draft in $environment, and you own it.';
  }

  @override
  String get rolloutCopyPickFind => 'Find a scheduled rollout';

  @override
  String get rolloutCopyPickFindHelp =>
      'Searches names and feature keys, in every other environment of this application you can see';

  @override
  String get rolloutCopyPickNone =>
      'There are no scheduled rollouts in the other environments you can see.';

  @override
  String get rolloutCopyPickNoMatch => 'None match.';

  @override
  String rolloutCopyPickMore(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count more match. Type more to narrow it down.',
      one: '1 more matches. Type more to narrow it down.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyContinue => 'Continue';

  @override
  String rolloutCopyStaysLinked(String environment) {
    return 'It stays linked to the one in $environment. If that changes, this rollout\'s page and the list say so, and you choose whether to pull the changes.';
  }

  @override
  String get rolloutPullTag => 'Changes to pull';

  @override
  String get rolloutPullUpToDate => 'Up to date';

  @override
  String rolloutPullChanged(String environment) {
    return 'The original in $environment has changed';
  }

  @override
  String rolloutPullUpdated(String name, String at) {
    return 'Last updated by $name, $at.';
  }

  @override
  String rolloutPullDiffers(String changes) {
    return 'What differs: $changes.';
  }

  @override
  String get rolloutPullNotYet => 'Nothing changes here unless you pull it.';

  @override
  String get rolloutPullOnlyEditors =>
      'Someone who can edit this rollout decides whether to pull it.';

  @override
  String get rolloutPullReview => 'Review changes';

  @override
  String get rolloutPullSkip => 'Skip this change';

  @override
  String rolloutPullPercentages(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count percentages',
      one: '1 percentage',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullValues(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count values',
      one: '1 value',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullNewPoints(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count new points',
      one: '1 new point',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullNewTargets(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count new strategies',
      one: '1 new strategy',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullFewerPoints(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count points removed',
      one: '1 point removed',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullFewerTargets(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count strategies removed',
      one: '1 strategy removed',
    );
    return '$_temp0';
  }

  @override
  String get rolloutPullOtherTimes => 'the times of its points';

  @override
  String get rolloutLinked => 'Linked rollouts';

  @override
  String get rolloutLinkedOriginal => 'Copied from';

  @override
  String get rolloutLinkedOriginalHelp =>
      'A copy can pull changes from the rollout it was copied from.';

  @override
  String get rolloutLinkedUnseen =>
      'It was copied from a rollout in an environment you can\'t see, so you can\'t pull changes from it.';

  @override
  String rolloutLinkedCopies(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$count copies were made from this one. When you change it, each copy\'s editors decide whether to pull the change.',
      one: '1 copy was made from this one. When you change it, the copy\'s editors decide whether to pull the change.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutLinkedFailed =>
      'What this rollout is linked to couldn\'t be loaded.';

  @override
  String get rolloutUnlink => 'Unlink';

  @override
  String rolloutUnlinkTitle(String environment) {
    return 'Unlink from $environment?';
  }

  @override
  String get rolloutUnlinkTitleUnseen => 'Unlink from the original?';

  @override
  String rolloutUnlinkHelp(String name, String environment) {
    return 'This rollout carries on as it is, but you can\'t pull changes from $name in $environment any more.';
  }

  @override
  String get rolloutUnlinkHelpUnseen =>
      'This rollout carries on as it is, but nobody can pull changes from the original any more.';

  @override
  String get rolloutUnlinkForGood =>
      'You can\'t link them again. You would need to make a new copy.';

  @override
  String get rolloutUnlinkKeep => 'Keep the link';

  @override
  String get rolloutPullSkipTitle => 'Skip this change?';

  @override
  String rolloutPullSkipHelp(String environment) {
    return '$environment keeps its own version. If the original changes again, you can pull then, and that includes what you skip now.';
  }

  @override
  String rolloutPullTitle(String environment) {
    return 'Pull changes from $environment';
  }

  @override
  String rolloutPullMatchHelp(String from, String to) {
    return 'This is new in $from, and strategies are separate in each environment. Say which one in $to it is.';
  }

  @override
  String rolloutPullChosenTwice(String other) {
    return 'This one is chosen for $other as well. Choose a different one, or leave one of them out.';
  }

  @override
  String get rolloutPullLeaveOutHelp => 'This change isn\'t pulled';

  @override
  String rolloutPullCant(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes can\'t be pulled as they are',
      one: '1 change can\'t be pulled as it is',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullApplied(
    String what,
    int number,
    String done,
    String environment,
    String wanted,
  ) {
    return '$what: point $number has already been applied here, with $done. In $environment it now has $wanted. To use that, step back to before point $number, then pull.';
  }

  @override
  String rolloutPullAppliedWithout(
    String what,
    int number,
    String environment,
    String wanted,
  ) {
    return '$what: point $number has already been applied here. In $environment it now also has $wanted. To use that, step back to before point $number, then pull.';
  }

  @override
  String rolloutPullTooLate(String what, String environment, String wanted) {
    return '$what: $environment has $wanted at a new point, and a later point has already been applied here. To use it, step back to before that point, then pull.';
  }

  @override
  String rolloutPullAfter(String environment) {
    return 'After pulling, $environment will do this';
  }

  @override
  String get rolloutPullMarked => 'What changes is marked';

  @override
  String rolloutPullPointApplied(int number) {
    return 'Point $number, already applied';
  }

  @override
  String rolloutPullPointWas(int number, int was) {
    return 'Point $number, was point $was';
  }

  @override
  String rolloutPullPointRemoved(int was) {
    return 'Removed, was point $was';
  }

  @override
  String get rolloutPullNewPoint => 'New point';

  @override
  String get rolloutPullMovePoint => 'Change time';

  @override
  String rolloutPullMovePointOf(int number) {
    return 'Change the time of point $number';
  }

  @override
  String get rolloutPullSameTime => 'Another point is at this time';

  @override
  String get rolloutPullTooEarly =>
      'This is before a point that has been applied';

  @override
  String get rolloutPullGone => 'This time has gone by';

  @override
  String get rolloutPullNewRow => 'New in this rollout';

  @override
  String get rolloutPullRemovedRow => 'No longer changed';

  @override
  String rolloutPullWasNow(String now, String was) {
    return '$now, was $was';
  }

  @override
  String rolloutPullWas(String was) {
    return 'Removed, was $was';
  }

  @override
  String rolloutPullIsNew(String now) {
    return 'New: $now';
  }

  @override
  String get rolloutPullTimes => 'Times';

  @override
  String rolloutPullKeepTimes(String environment) {
    return 'Keep $environment\'s times';
  }

  @override
  String rolloutPullKeepTimesHelp(String environment) {
    return 'Only a new point gets a time, spaced as it is in $environment';
  }

  @override
  String rolloutPullSpace(String environment) {
    return 'Space the points as $environment does';
  }

  @override
  String get rolloutPullSpaceHelp =>
      'The first point still to come stays where it is, and the others move';

  @override
  String get rolloutPullLocked => 'Locked features';

  @override
  String rolloutPullLockedHelp(String environment) {
    return 'These are locked in $environment, so this rollout can\'t change them unless it unlocks them.';
  }

  @override
  String get rolloutPullNoChange => 'Nothing this rollout does would change';

  @override
  String get rolloutPullStays =>
      'Its name, owner, editors and lock choices stay as they are.';

  @override
  String get rolloutPullStaysPaused =>
      'It stays paused until someone resumes it.';

  @override
  String get rolloutPullStaysScheduled => 'It stays scheduled.';

  @override
  String get rolloutPullStaysDraft => 'It stays a draft.';

  @override
  String get rolloutPullStaysCancelled => 'It stays cancelled.';

  @override
  String get rolloutPullPausesFirst => 'It is running, so it is paused first.';

  @override
  String get rolloutPullNotNow =>
      'It can\'t be changed now, so nothing can be pulled.';

  @override
  String get rolloutPull => 'Pull changes';

  @override
  String get rolloutPullPause => 'Pause and pull';

  @override
  String get rolloutPullPauseTitle => 'Pause and pull changes?';

  @override
  String rolloutPullPauseHelp(String at) {
    return 'This rollout is running, and its next change is at $at. It is paused before the changes are pulled.';
  }

  @override
  String get rolloutPullPauseHelpNoNext =>
      'This rollout is running. It is paused before the changes are pulled.';

  @override
  String get rolloutPullMoved => 'Something has changed';

  @override
  String get rolloutPullMovedHelp =>
      'This rollout or its original changed while you were looking, so nothing was pulled. This is how it is now: check it, and pull again.';

  @override
  String get rolloutSaveEnable => 'Save and enable';

  @override
  String get rolloutDraftHelp =>
      'A draft does nothing until it is enabled. Once enabled, it runs at its times, and its changes are made in your name.';

  @override
  String get rolloutSavedNotEnabled =>
      'It was saved as a draft, but it couldn\'t be enabled:';

  @override
  String rolloutNamedNotEnabled(String name) {
    return '“$name” was saved as a draft, but it couldn\'t be enabled:';
  }

  @override
  String get rolloutNow => 'Now';

  @override
  String rolloutPointOf(int index, int count, String at) {
    return 'Point $index of $count: $at';
  }

  @override
  String get rolloutPlay => 'Play';

  @override
  String get rolloutPausePlaying => 'Stop playing';

  @override
  String get rolloutPreviousPoint => 'Previous point';

  @override
  String get rolloutNextPoint => 'Next point';

  @override
  String get rolloutChangedHere => 'Changed at this point';

  @override
  String get rolloutDefaultValue => 'Default value';

  @override
  String get rolloutNoValue => 'Not set (null)';

  @override
  String get rolloutEmptyText => '(empty)';

  @override
  String get rolloutOwnPercentage => 'Strategy\'s own percentage';

  @override
  String rolloutTargetStrategy(String name) {
    return 'Strategy $name';
  }

  @override
  String rolloutTargetApplicationStrategy(String name) {
    return 'Application strategy $name';
  }

  @override
  String rolloutTargetPortfolioStrategy(String name) {
    return 'Portfolio strategy $name';
  }

  @override
  String rolloutTargetGroup(String name) {
    return 'Feature group $name';
  }

  @override
  String rolloutTargetMissing(String name) {
    return '$name (no longer there)';
  }

  @override
  String get rolloutName => 'Name';

  @override
  String get rolloutDescription => 'Description';

  @override
  String get rolloutAddFeature => 'Add a feature';

  @override
  String get rolloutNoMoreFeatures => 'No more features to add';

  @override
  String rolloutRemoveFeature(String name) {
    return 'Remove $name';
  }

  @override
  String get rolloutWhatChanges => 'What changes';

  @override
  String get rolloutGridHelp =>
      'Choose a cell to set what changes at that time. An empty cell leaves things as they are.';

  @override
  String get rolloutAddPoint => 'Add a point';

  @override
  String get rolloutMovePoint => 'Change the time';

  @override
  String rolloutRemovePoint(String at) {
    return 'Remove $at';
  }

  @override
  String get rolloutApplied => 'Already applied';

  @override
  String get rolloutTime => 'Date and time';

  @override
  String get rolloutTimeHelp =>
      'In your time zone, for example 2027-01-31 09:00';

  @override
  String get rolloutTimeInvalid =>
      'Enter a date and time like 2027-01-31 09:00';

  @override
  String get rolloutTimeTaken =>
      'There is already a point then, or it is before a point that has been applied';

  @override
  String get rolloutSetPercentage => 'Change the percentage';

  @override
  String get rolloutRemoveOverride =>
      'Go back to the strategy\'s own percentage';

  @override
  String get rolloutPercentage => 'Percentage (0 to 100)';

  @override
  String get rolloutNotAPercentage => 'Enter percentages from 0 to 100';

  @override
  String get rolloutSetValue => 'Change the value';

  @override
  String get rolloutValue => 'Value';

  @override
  String get rolloutNotANumber => 'Enter a number';

  @override
  String get rolloutNotJson => 'Enter valid JSON';

  @override
  String get rolloutFillRamp => 'Fill in a ramp';

  @override
  String get rolloutFill => 'Fill in ramp';

  @override
  String get rolloutSetChangeConfirm => 'Set change';

  @override
  String get rolloutShiftConfirm => 'Move points';

  @override
  String get rolloutStrategy => 'Strategy';

  @override
  String get rolloutRampFrom => 'From (%)';

  @override
  String get rolloutRampTo => 'To (%)';

  @override
  String get rolloutRampCount => 'Number of points';

  @override
  String get rolloutRampGap => 'Hours between points';

  @override
  String get rolloutRampCountInvalid => 'A ramp has 1 to 100 points';

  @override
  String get rolloutRampGapInvalid =>
      'Points have to be at least a minute apart';

  @override
  String get rolloutShift => 'Move all points';

  @override
  String get rolloutShiftHours => 'Hours later';

  @override
  String get rolloutShiftHelp =>
      'Points already applied stay where they are. Use a negative number to move them earlier.';

  @override
  String get rolloutShiftTooFar =>
      'That would move a point to before one that has been applied';

  @override
  String rolloutUnlock(String name) {
    return 'Unlock $name when this starts';
  }

  @override
  String get rolloutRelock => 'Lock it again when this ends';

  @override
  String get rolloutPreview => 'Preview';

  @override
  String get rolloutPreviewHelp =>
      'Press play, or drag the slider, to see what each feature will serve after each point.';

  @override
  String get rolloutPreviewFailed =>
      'The preview couldn\'t be worked out. Try again later.';

  @override
  String get rolloutSaveFailed => 'It couldn\'t be saved. Try again later.';

  @override
  String get rolloutActionFailed => 'That didn\'t work. Try again later.';

  @override
  String get rolloutNeedsName => 'Give it a name.';

  @override
  String get rolloutNeedsFeature => 'Add at least one feature.';

  @override
  String get rolloutFeatureUnchanged =>
      'A feature has nothing to change. Set a change, or remove the feature.';

  @override
  String get rolloutPointEmpty =>
      'A point has nothing to change. Set a change, or remove the point.';

  @override
  String get rolloutSaveDraft => 'Save as a draft';

  @override
  String get rolloutSave => 'Save';

  @override
  String get rolloutEnable => 'Enable';

  @override
  String get rolloutEnableHelp =>
      'This rollout will run at its times, and its changes will be made in your name.';

  @override
  String get rolloutDisable => 'Disable';

  @override
  String get rolloutDisableHelp =>
      'This rollout goes back to being a draft. It hasn\'t changed anything yet.';

  @override
  String get rolloutPause => 'Pause';

  @override
  String get rolloutPauseHelp =>
      'This rollout changes nothing more until someone resumes it. What it has changed stays.';

  @override
  String get rolloutResume => 'Resume';

  @override
  String rolloutResumeHelp(String enabler) {
    return 'This rollout carries on at its next point, in the name of $enabler.';
  }

  @override
  String get rolloutResumeOverdue =>
      'Points have passed while this rollout was stopped. Resume applies all of them now, then carries on. To run them later instead, edit the rollout and move them first.';

  @override
  String get rolloutResumeSteppedBack =>
      'This rollout was stepped back, so its points in the past have to be moved before it can resume. Edit the rollout first.';

  @override
  String get rolloutRetry => 'Retry now';

  @override
  String get rolloutRetryHelp =>
      'Applies the changes that this rollout skipped.';

  @override
  String get rolloutFinishNow => 'Finish now';

  @override
  String rolloutFinishNowHelp(String enabler) {
    return 'Applies every remaining point of this rollout at once, in the name of $enabler.';
  }

  @override
  String get rolloutCancel => 'Cancel rollout';

  @override
  String get rolloutKeep => 'Keep rollout';

  @override
  String get rolloutActionRefused => 'This couldn\'t be done';

  @override
  String get rolloutItsEnabler => 'whoever enabled it';

  @override
  String get rolloutItsOwner => 'its owner';

  @override
  String get rolloutCancelHelp =>
      'This rollout stops for good unless someone resumes it. What it has changed stays.';

  @override
  String get rolloutArchive => 'Archive';

  @override
  String get rolloutArchiveHelp =>
      'This rollout is hidden from the list unless archived ones are shown.';

  @override
  String get rolloutUnarchive => 'Unarchive';

  @override
  String get rolloutUnarchiveHelp =>
      'This rollout goes back to how it was, and you become its owner.';

  @override
  String rolloutEditAction(String name) {
    return 'Edit $name';
  }

  @override
  String rolloutActionsFor(String name) {
    return 'Actions for $name';
  }

  @override
  String get rolloutOn => 'On';

  @override
  String get rolloutOff => 'Off';

  @override
  String get rolloutStepBack => 'Step back';

  @override
  String get rolloutPauseStepBack => 'Pause and step back';

  @override
  String get rolloutPauseStepBackHelp =>
      'This rollout is paused as soon as you confirm, so that nothing more changes while you choose what to undo. Nothing is undone until you confirm it on the next screen.';

  @override
  String get rolloutPausedToStepBack => 'Paused for stepping back';

  @override
  String get rolloutStopSteppingBack => 'Stop stepping back';

  @override
  String get rolloutStopSteppingBackHelp =>
      'If you stop, nothing is undone and it stays paused.';

  @override
  String get rolloutStepBackDrag =>
      'Drag back to the point to return to, or use the arrow keys.';

  @override
  String get rolloutBeforeStart => 'Before it started';

  @override
  String rolloutPointNumber(int number) {
    return 'Point $number';
  }

  @override
  String get rolloutNotReached => 'Not reached';

  @override
  String get rolloutPassedOver => 'Passed over';

  @override
  String get rolloutStepBackToHere => 'Step back to here';

  @override
  String rolloutViewCannotStepBackTo(String point) {
    return 'It can\'t be stepped back to $point. Choose another point, or before it started.';
  }

  @override
  String rolloutStepBackHandle(String stop) {
    return 'Step back to $stop';
  }

  @override
  String rolloutStepBackChanges(String point) {
    return 'Stepping back to $point changes';
  }

  @override
  String get rolloutStepBackStartChanges =>
      'Stepping back to the start changes';

  @override
  String rolloutStepBackSummary(int features, int values) {
    String _temp0 = intl.Intl.pluralLogic(
      features,
      locale: localeName,
      other: '$features features',
      one: '1 feature',
    );
    String _temp1 = intl.Intl.pluralLogic(
      values,
      locale: localeName,
      other: '$values values',
      one: '1 value',
    );
    return '$_temp0 · $_temp1';
  }

  @override
  String rolloutStepBackSince(int count) {
    return '$count changed by someone since';
  }

  @override
  String get rolloutColumnFeature => 'Feature';

  @override
  String get rolloutColumnWhat => 'What';

  @override
  String rolloutColumnAt(String point) {
    return 'At $point';
  }

  @override
  String get rolloutColumnResult => 'Result';

  @override
  String rolloutStepBackGoesBack(String value) {
    return 'Goes back to $value';
  }

  @override
  String get rolloutStepBackNoChange => 'No change';

  @override
  String get rolloutStepBackIsArchived => 'Archived, so it stays as it is';

  @override
  String get rolloutStepBackIsLocked => 'Not changed, as it is locked';

  @override
  String rolloutStepBackKeep(String value) {
    return 'Keep $value';
  }

  @override
  String rolloutStepBackPutBack(String value) {
    return 'Go back to $value';
  }

  @override
  String rolloutStepBackOverwriteWith(String value) {
    return 'Overwrite with $value';
  }

  @override
  String rolloutStepBackChoiceOf(String what, String feature) {
    return '$what of $feature';
  }

  @override
  String rolloutStepBackChangedAfter(String name, String at, String value) {
    return 'Changed by $name at $at, after this rollout set $value';
  }

  @override
  String rolloutStepBackChangedBetween(String name, String at) {
    return 'Changed by $name at $at, between two points';
  }

  @override
  String rolloutStepBackChangedSince(String value) {
    return 'Changed since this rollout set $value';
  }

  @override
  String get rolloutStepBackNeedsUnlock =>
      'It is locked: overwriting it also needs it unlocked, below';

  @override
  String get rolloutStepBackOverwriteAll => 'Overwrite all changes';

  @override
  String get rolloutStepBackThenCancel => 'Then cancel the rollout';

  @override
  String rolloutStepBackFooterPoint(String environment, String point) {
    return '$environment serves these values as soon as you step back. The rollout stays paused at $point until you resume it, and points that have passed have to be moved first.';
  }

  @override
  String rolloutStepBackFooterStart(String environment) {
    return '$environment serves these values as soon as you step back. The rollout stays paused, as it was before it started, until you resume it, and points that have passed have to be moved first.';
  }

  @override
  String rolloutStepBackFooterCancels(String environment) {
    return '$environment serves these values as soon as you step back. The rollout is then cancelled, unless something could not be undone.';
  }

  @override
  String rolloutStepBackFooterCancelled(String environment) {
    return '$environment serves these values as soon as you step back. The rollout stays cancelled.';
  }

  @override
  String rolloutStepBackDo(String point, int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes',
      one: '1 change',
      zero: 'no changes',
    );
    return 'Step back to $point · $_temp0';
  }

  @override
  String rolloutStepBackDoStart(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes',
      one: '1 change',
      zero: 'no changes',
    );
    return 'Step back to the start · $_temp0';
  }

  @override
  String get rolloutStepBackNothing => 'No feature value would change.';

  @override
  String get rolloutStepBackCheckFailed =>
      'What it would change couldn\'t be worked out. Try again later.';

  @override
  String get rolloutStepBackCheckAgain => 'Check again';

  @override
  String get rolloutStepBackStrategyGone =>
      'No longer there, so it can\'t be put back';

  @override
  String rolloutStepBackArchived(String name) {
    return '$name is archived, so it stays as it is. If it is restored, step back again to undo it.';
  }

  @override
  String rolloutStepBackUnlock(String name) {
    return 'Unlock $name to step it back, and lock it again after';
  }

  @override
  String get rolloutStepBackUnlockHelp =>
      'If you don\'t unlock it, it isn\'t changed, and the step back is left incomplete.';

  @override
  String get rolloutStepBackLock => 'Lock';

  @override
  String get rolloutLocked => 'Locked';

  @override
  String get rolloutUnlocked => 'Unlocked';

  @override
  String rolloutNotSteppedBack(String name) {
    return '“$name” couldn\'t be stepped back:';
  }

  @override
  String rolloutSteppedBackNotCancelled(String name) {
    return '“$name” was stepped back, but it couldn\'t be cancelled:';
  }

  @override
  String rolloutImpactTitle(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Saving affects $count scheduled rollouts',
      one: 'Saving affects 1 scheduled rollout',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactHelp(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'They change something you are removing. After you save, they will skip those changes and carry on with the rest.',
      one: 'It changes something you are removing. After you save, it will skip that and carry on with the rest.',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactTarget(String feature, String what) {
    return '$feature: $what';
  }

  @override
  String get rolloutImpactUnknownTitle => 'Couldn\'t check scheduled rollouts';

  @override
  String get rolloutImpactUnknown =>
      'A scheduled rollout may change something you are removing. If one does, it will skip that after you save.';

  @override
  String get rolloutImpactSave => 'Save anyway';

  @override
  String get rolloutImpactKeepEditing => 'Keep editing';

  @override
  String rolloutImpactDeleteTitle(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'This affects $count scheduled rollouts',
      one: 'This affects 1 scheduled rollout',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactDeleteStrategy(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'They will skip the changes that use this strategy and carry on with the rest.',
      one: 'It will skip the changes that use this strategy and carry on with the rest.',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactDeleteGroup(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'They will skip the changes that use this feature group and carry on with the rest.',
      one: 'It will skip the changes that use this feature group and carry on with the rest.',
    );
    return '$_temp0';
  }

  @override
  String get rolloutImpactDeleteHiddenTitle =>
      'This affects scheduled rollouts you can\'t see';

  @override
  String get rolloutImpactDeleteHidden =>
      'They are in environments you don\'t have access to. They will skip the changes that use this strategy and carry on with the rest.';

  @override
  String get rolloutImpactDeleteHiddenToo =>
      'Others, in environments you don\'t have access to, are affected too.';

  @override
  String get rolloutImpactDeleteStrategyUnknown =>
      'If one uses this strategy, it will skip those changes.';

  @override
  String get rolloutImpactDeleteGroupUnknown =>
      'If one uses this feature group, it will skip those changes.';

  @override
  String get environmentPolicies => 'Environment policies';

  @override
  String get envPoliciesInfo =>
      'A policy sets defaults for feature values in an environment and controls whether AI agents can make changes. Environment policies are optional. By default, the \"No policy\" settings apply when you create a new environment.';

  @override
  String get envPoliciesLoadFailed =>
      'The portfolio\'s environment policies couldn\'t be read.';

  @override
  String get envPolicyNone => 'No policy';

  @override
  String get envPolicyNoneDefault => 'No policy (default)';

  @override
  String envPolicyNamed(String name) {
    return 'Policy: $name';
  }

  @override
  String get envPolicyNew => 'New policy';

  @override
  String get envPolicyEdit => 'Edit policy';

  @override
  String envPolicyEditNamed(String name) {
    return 'Edit policy $name';
  }

  @override
  String get envPolicyName => 'Policy name';

  @override
  String get envPolicyNameHint => 'For example, customer demo';

  @override
  String get envPolicyNameRequired => 'Enter a policy name.';

  @override
  String envPolicyNameTaken(String name) {
    return 'This portfolio already has a policy called $name.';
  }

  @override
  String get envPolicyPicker => 'Policy';

  @override
  String get envPolicyOriginal => 'Original production policy';

  @override
  String get envPolicyApplication => 'Application';

  @override
  String get envPolicyUnused => 'Not used by any environment yet.';

  @override
  String envPolicyImpact(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count environments',
      one: '1 environment',
    );
    return 'Used by $_temp0 in this portfolio.';
  }

  @override
  String envPolicyColourHeading(String colour) {
    return 'Colour: $colour';
  }

  @override
  String envPolicyColourUsedBy(String colour, String name) {
    return '$colour, used by $name';
  }

  @override
  String get envPolicyColourSlate => 'Slate';

  @override
  String get envPolicyColourRed => 'Red';

  @override
  String get envPolicyColourOrange => 'Orange';

  @override
  String get envPolicyColourAmber => 'Amber';

  @override
  String get envPolicyColourGreen => 'Green';

  @override
  String get envPolicyColourTeal => 'Teal';

  @override
  String get envPolicyColourBlue => 'Blue';

  @override
  String get envPolicyColourViolet => 'Violet';

  @override
  String get envPolicyColourPink => 'Pink';

  @override
  String get envPolicyColourBrown => 'Brown';

  @override
  String get envPolicyDefaultsTitle => 'Feature defaults';

  @override
  String get envPolicyLockHelp => 'Applies when a feature is created.';

  @override
  String get envPolicyUnlocked => 'Unlocked';

  @override
  String get envPolicyLocked => 'Locked';

  @override
  String get envPolicyRetireHelp =>
      'Available features are sent to your SDKs. Retired ones aren\'t, until someone un-retires them.';

  @override
  String get envPolicyAvailable => 'Available';

  @override
  String get envPolicyRetired => 'Retired';

  @override
  String get envPolicyAiTitle => 'AI agents';

  @override
  String get envPolicyAiYes => 'Can make changes';

  @override
  String get envPolicyAiNo => 'Can\'t make changes';

  @override
  String get envPolicyDeleteWarning => 'Show delete warning';

  @override
  String get envPolicyDeleteWarningHelp =>
      'Deleting one of these environments shows the stronger warning.';

  @override
  String get envPolicyLegacyProduction =>
      'Set legacy \"production\" field to true';

  @override
  String get envPolicyLegacyProductionHelp =>
      'The \"production\" field has been deprecated since version 1.12. Only use this setting for scripts or integrations written for FeatureHub 1.11 or earlier that read an environment\'s \"production\" field. It doesn\'t affect features, or the SDKs in your applications.';

  @override
  String get envPolicyFeatureDefaults => 'Feature defaults:';

  @override
  String get envPolicyEnvironmentSettings => 'Environment settings:';

  @override
  String get envPolicyFactLocked => 'Locked when created';

  @override
  String get envPolicyFactUnlocked => 'Unlocked when created';

  @override
  String get envPolicyFactRetired => 'Retired when created';

  @override
  String get envPolicyFactAvailable => 'Available (un-retired) when created';

  @override
  String get envPolicyFactAi => 'AI agents can make changes';

  @override
  String get envPolicyFactNoAi => 'AI agents can\'t make changes';

  @override
  String get envPolicySave => 'Save policy';

  @override
  String get envPolicyCreate => 'Create policy';

  @override
  String get envPolicyCreateAndUse => 'Create and use policy';

  @override
  String get envPolicyBack => 'Back to policies';

  @override
  String envPolicyCreated(String name) {
    return 'Policy $name created';
  }

  @override
  String envPolicyUpdated(String name) {
    return 'Policy $name updated';
  }

  @override
  String envPolicyDeleted(String name) {
    return 'Policy $name deleted';
  }

  @override
  String get envPolicyDelete => 'Delete policy';

  @override
  String envPolicyDeleteTitle(String name) {
    return 'Delete the policy $name?';
  }

  @override
  String envPolicyDeleteMove(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count environments',
      one: '1 environment',
    );
    return 'Move its $_temp0 to';
  }

  @override
  String envPolicyDeleteConflict(String name) {
    return 'The policy $name wasn\'t deleted: someone else changed it, or the policy chosen in its place. Check them and try again.';
  }

  @override
  String get envPolicyKeep => 'Keep it';

  @override
  String envPolicyChangedElsewhere(String name) {
    return 'The policy $name wasn\'t saved: someone else changed or deleted it. Close it and open it again to see it as it is now.';
  }

  @override
  String envPolicyConflict(String name) {
    return 'The policy $name wasn\'t saved: the portfolio already has a policy with this name, or someone else changed it.';
  }

  @override
  String get envPolicyFinishFirst => 'Finish or cancel the policy first.';

  @override
  String get envPolicyChoose => 'Choose a policy';

  @override
  String envPolicyAssigned(String environment, String policy) {
    return '$environment now has the policy $policy';
  }

  @override
  String envPolicyRemovedMeanwhile(String name) {
    return 'The environment wasn\'t saved: someone deleted the policy $name. Choose another and save again.';
  }

  @override
  String envChangedElsewhere(String name) {
    return 'The environment $name wasn\'t saved: someone else changed it. Check it and save again.';
  }

  @override
  String get envOrderHelp =>
      'In promotion order, first to last. Drag to reorder.';

  @override
  String get envOrderHelpReadOnly => 'In promotion order, first to last.';

  @override
  String get envNew => 'New environment';

  @override
  String get envNameHint => 'For example, Staging';

  @override
  String get envPanelIdleTitle => 'Pick an environment to edit';

  @override
  String get envPanelIdle =>
      'Its name and policy open here, so you can work down the list without leaving the page.';

  @override
  String get envNone => 'This application has no environments yet.';

  @override
  String get envCreateButton => 'Create environment';

  @override
  String get envSaveButton => 'Save environment';

  @override
  String get envDeleteButton => 'Delete environment';

  @override
  String envDeleteTitle(String name) {
    return 'Delete the environment $name?';
  }

  @override
  String get envDeleteStrong =>
      'Applications using its API keys will stop getting features. This can\'t be undone.';

  @override
  String get envDeleteOrdinary => 'This can\'t be undone.';

  @override
  String envSaveFirst(String name) {
    return 'Save or cancel your changes to $name first.';
  }

  @override
  String get envSaveFirstUnnamed => 'Save or cancel the new environment first.';

  @override
  String envMoveUp(String name) {
    return 'Move $name up';
  }

  @override
  String envMoveDown(String name) {
    return 'Move $name down';
  }

  @override
  String get filtersButton => 'Filters';

  @override
  String filtersButtonActive(int count) {
    return 'Filters $count';
  }

  @override
  String environmentsShownButton(int shown, int total) {
    return 'Environments $shown of $total';
  }

  @override
  String get filterSectionType => 'Type';

  @override
  String get filterSectionFeatureFilters => 'Feature filters';

  @override
  String get findFeatureFilter => 'Find a filter';

  @override
  String get noFeatureFilterMatches =>
      'No feature filter has this in its name.';

  @override
  String get environmentsToShow => 'Environments to show';

  @override
  String get showAllEnvironments => 'Show all';

  @override
  String get filterChipArchived => 'Including archived';

  @override
  String get navPortfolio => 'Portfolio';

  @override
  String get navApplication => 'Application';

  @override
  String get navChooseApplication => 'Choose an application';

  @override
  String navSwitchPortfolio(String name) {
    return 'Switch portfolio: $name';
  }

  @override
  String navSwitchApplication(String name) {
    return 'Switch application: $name';
  }

  @override
  String get navFindPortfolio => 'Find a portfolio';

  @override
  String get navFindApplication => 'Find an application';

  @override
  String navShownOf(String shown, String total) {
    return '$shown of $total';
  }

  @override
  String get navNoMatch => 'Nothing matches';

  @override
  String get navNoApplications =>
      'This portfolio has no applications you can see.';

  @override
  String get navCurrent => 'Current';

  @override
  String get navManagePortfolios => 'Manage portfolios';

  @override
  String get navAllApplications => 'All applications';

  @override
  String get menuApplicationHeading => 'Application';

  @override
  String get menuPortfolioHeading => 'Portfolio';

  @override
  String get menuOrganizationHeading => 'Organization';

  @override
  String menuVersion(String version) {
    return 'v$version';
  }

  @override
  String newVersionAvailable(String version) {
    return 'New version available v$version';
  }

  @override
  String get searchButton => 'Search features, apps, people';

  @override
  String get searchShortcut => 'Search (Ctrl+K)';

  @override
  String get searchHint =>
      'Search features, applications, strategies, groups, rollouts, people and pages';

  @override
  String get searchScopePortfolio => 'This portfolio';

  @override
  String get searchScopeEverywhere => 'Everywhere';

  @override
  String get searchResultsFeatures => 'Features';

  @override
  String get searchApplications => 'Applications';

  @override
  String get searchPeople => 'People';

  @override
  String get searchPages => 'Pages';

  @override
  String get searchMore => 'There are more: type more to narrow the search.';

  @override
  String get searchTooShort =>
      'Type at least 2 characters to search features, applications and people.';

  @override
  String searchNothing(String query) {
    return 'Nothing found for “$query”.';
  }

  @override
  String get searchFailed => 'The search failed. Try again.';

  @override
  String searchInPortfolio(String application, String portfolio) {
    return '$application in $portfolio';
  }

  @override
  String get searchClose => 'Close search';

  @override
  String get searchKeys => 'Enter opens the first result, Esc closes';

  @override
  String get helpMenu => 'Help and documentation';

  @override
  String userMenu(String name) {
    return 'Your account: $name';
  }

  @override
  String get userRoleSuperuser => 'Superuser';

  @override
  String get userRolePortfolioAdmin => 'Portfolio admin';

  @override
  String get userRoleMember => 'Member';

  @override
  String get userLanguage => 'Language';

  @override
  String get searchResultsServiceAccounts => 'Service accounts';

  @override
  String get searchApplicationStrategies => 'Application strategies';

  @override
  String get searchPortfolioStrategies => 'Portfolio strategies';

  @override
  String get searchFeatureGroups => 'Feature groups';

  @override
  String get searchScheduledRollouts => 'Scheduled rollouts';

  @override
  String searchInEnvironment(String application, String environment) {
    return '$application · $environment';
  }

  @override
  String get searchCannotOpenTitle => 'Can\'t open that result';

  @override
  String get searchCannotOpen =>
      'Its portfolio can\'t be opened: it may have been deleted, or you may no longer have access to it. Search again to see what you can open now.';

  @override
  String get searchCannotOpenApplication =>
      'Its application didn\'t open: it may have been deleted, or it is slow to load. Try the result again, or search again to see what you can open now.';

  @override
  String get copyStrategies => 'Copy strategies';

  @override
  String get copyIntro =>
      'Copy strategies from one environment to others. Who each strategy is for is copied exactly as it is, and you choose what it gives people in each environment.';

  @override
  String copyNameOfCopy(String name, String environment) {
    return '$name (from $environment)';
  }

  @override
  String copyListAnd(String first, String last) {
    return '$first and $last';
  }

  @override
  String get copyListSeparator => ', ';

  @override
  String copyValueAt(String value, String percentage) {
    return '$value at $percentage';
  }

  @override
  String get copyKindGroup => 'Group';

  @override
  String get copyAboutFeatureStrategy =>
      'Set on one feature. Each environment gets its own copy.';

  @override
  String get copyAboutApplicationStrategy =>
      'Shared by the features of this application.';

  @override
  String get copyAboutPortfolioStrategy =>
      'Shared by the applications of this portfolio.';

  @override
  String get copyAboutGroupStrategy =>
      'Shared by the features in a feature group. Copied with its group.';

  @override
  String get copyFrom => 'Copy from';

  @override
  String get copyTo => 'Copy to';

  @override
  String copyViewOnly(String policy) {
    return '$policy, view only';
  }

  @override
  String get copyNeedsTwoEnvironments =>
      'There is nowhere to copy to: you can see only one environment of this application.';

  @override
  String get copyStepChoose => 'Choose features';

  @override
  String get copyStepValues => 'Set values';

  @override
  String get copyStepReview => 'Review and copy';

  @override
  String copyStepNote(String step, String note) {
    return '$step ($note)';
  }

  @override
  String copyChosenCount(int count) {
    return '$count chosen';
  }

  @override
  String copyToDo(int count) {
    return '$count to sort out';
  }

  @override
  String get copyBack => 'Back';

  @override
  String get copyReview => 'Review';

  @override
  String copyDo(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Copy to $count environments',
      one: 'Copy to 1 environment',
    );
    return '$_temp0';
  }

  @override
  String get copyCopying => 'Copying...';

  @override
  String copyFind(String environment) {
    return 'Add features or feature groups from $environment';
  }

  @override
  String get copyFindHelp =>
      'Searches names, keys, strategies and feature groups';

  @override
  String copyFeaturesFound(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count features',
      one: '1 feature',
    );
    return '$_temp0';
  }

  @override
  String get copyNoFeatures => 'No features match.';

  @override
  String copyAddAll(int count) {
    return 'Add all $count';
  }

  @override
  String get copyAdd => 'Add';

  @override
  String copyAddFeature(String feature) {
    return 'Add $feature';
  }

  @override
  String get copyAdded => 'Added';

  @override
  String copyAddedFeature(String feature) {
    return '$feature is added. Remove it';
  }

  @override
  String get copyRemoveAll => 'Remove all';

  @override
  String copyNothingFrom(int count, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$count more have no strategies in $environment, so there is nothing to copy.',
      one:
          '1 more has no strategies in $environment, so there is nothing to copy.',
    );
    return '$_temp0';
  }

  @override
  String get copyCloseFound => 'Close the results';

  @override
  String copyShowMore(int count) {
    return 'Show $count more';
  }

  @override
  String copyGivesFeature(String feature, String value) {
    return '$feature: $value';
  }

  @override
  String copyGroupAddAll(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Add all $count features',
      one: 'Add its feature',
    );
    return '$_temp0';
  }

  @override
  String copyGroupAddRest(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Add the other $count',
      one: 'Add the last one',
    );
    return '$_temp0';
  }

  @override
  String copyNoStrategies(String environment) {
    return 'There are no strategies in $environment to copy.';
  }

  @override
  String copyShowDetails(String strategy) {
    return 'Show details of $strategy';
  }

  @override
  String copyHideDetails(String strategy) {
    return 'Hide details of $strategy';
  }

  @override
  String copyStrategyOn(String strategy, String feature) {
    return '$strategy on $feature';
  }

  @override
  String copyEveryoneElse(String environment, String value) {
    return 'Everyone else in $environment gets $value';
  }

  @override
  String copyThereAlready(String environment, String value) {
    return 'Already in $environment: $value';
  }

  @override
  String copyThereDifferent(String environment) {
    return '$environment has another of the same name, with different rules';
  }

  @override
  String copyNotThere(String environment) {
    return 'Not in $environment yet';
  }

  @override
  String copyLockedIn(String environment) {
    return 'Locked in $environment';
  }

  @override
  String copySomeLockedIn(int locked, int count, String environment) {
    return '$locked of $count locked in $environment';
  }

  @override
  String copyUnlockedIn(String environment) {
    return 'Unlocked in $environment for this copy, then locked again';
  }

  @override
  String copyChosen(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count features to copy',
      one: '1 feature to copy',
      zero: 'Nothing chosen yet',
    );
    return '$_temp0';
  }

  @override
  String get copyChosenHelp =>
      'Search above to add the features that work together. You can come back and change them at any step.';

  @override
  String copyRemove(String feature) {
    return 'Remove $feature';
  }

  @override
  String copyGroupIncomplete(String features) {
    return 'A feature group is copied whole, so its strategy is left out unless you add $features.';
  }

  @override
  String get copyGroupAsk =>
      'You have all of its features. Create this group in the other environments too?';

  @override
  String get copyGroupCreate => 'Create the group';

  @override
  String get copyGroupLeave => 'Leave its strategy out';

  @override
  String copyGroupIn(String environment) {
    return 'in $environment';
  }

  @override
  String copyGroupLockedIn(String environments) {
    return 'Some of its features are locked in $environments. You can unlock them for this copy in Set values.';
  }

  @override
  String get copyGroupWhole => 'Feature group, copied with all of its features';

  @override
  String get copyValuesIntro =>
      'Set what each strategy gives people in each environment. Who each is for is copied exactly as it is.';

  @override
  String copyRefilled(String environment) {
    return 'New strategies in $environment filled in again.';
  }

  @override
  String get copyUndo => 'Undo';

  @override
  String get copyFillWith => 'Fill new strategies with';

  @override
  String get copyFillEveryoneGets => 'What everyone gets now, 0%';

  @override
  String get copyFillEmpty => 'Off or empty, 0%';

  @override
  String copyFillSame(String environment) {
    return 'Same as $environment';
  }

  @override
  String copyLockedCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count features are locked, so they\'re left out.',
      one: '1 feature is locked, so it\'s left out.',
    );
    return '$_temp0';
  }

  @override
  String copyLockedNoPermission(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$count features are locked, and you don\'t have permission to unlock them, so they\'re left out.',
      one: '1 feature is locked, and you don\'t have permission to unlock it, so it\'s left out.',
    );
    return '$_temp0';
  }

  @override
  String copyUnlockedCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count are unlocked for this copy, then locked again.',
      one: '1 is unlocked for this copy, then locked again.',
    );
    return '$_temp0';
  }

  @override
  String copyUnlockCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Unlock $count for this copy',
      one: 'Unlock it for this copy',
    );
    return '$_temp0';
  }

  @override
  String get copyKeepLocked => 'Keep locked and leave out';

  @override
  String copyUnlock(String environment) {
    return 'Unlock in $environment for this copy';
  }

  @override
  String copyInSource(String environment, String value) {
    return '$environment: $value';
  }

  @override
  String copyClashStrategy(String environment, String name) {
    return '$environment has another strategy called $name, with different rules.';
  }

  @override
  String copyClashGroup(String environment, String name) {
    return '$environment has another feature group called $name.';
  }

  @override
  String copyClashGroupAlike(String environment, String name) {
    return '$environment already has a feature group called $name, with the same rules and features.';
  }

  @override
  String get copyClashKeep => 'Keep the one there';

  @override
  String copyClashAdd(String environment) {
    return 'Add the one from $environment as well';
  }

  @override
  String get copySkip => 'Leave out';

  @override
  String get copyUnskip => 'Copy it after all';

  @override
  String get copyValue => 'Value';

  @override
  String copyCellOf(String feature, String strategy, String environment) {
    return '$feature, $strategy, $environment';
  }

  @override
  String copyValueFor(String what) {
    return 'Value for $what';
  }

  @override
  String copyPercentageFor(String what) {
    return 'Percentage for $what';
  }

  @override
  String get copyOver100 =>
      'The percentages of this feature\'s strategies add up to more than 100% here.';

  @override
  String copyNoteUnchanged(String environment) {
    return 'Already in $environment. Nothing changes unless you edit it.';
  }

  @override
  String copyNoteRetired(String environment) {
    return 'The feature is retired in $environment, so nobody sees this.';
  }

  @override
  String copyNoteWas(String value) {
    return 'Already there. Changes from $value.';
  }

  @override
  String get copyNoteNobody => 'Nobody gets this yet.';

  @override
  String get copyNoteSame => 'Same as everyone else gets, so nothing changes.';

  @override
  String copyNoteCheckedBefore(String strategy, String value) {
    return 'Checked before $strategy, so anyone who matches both gets $value instead.';
  }

  @override
  String copyNoteNoLimit(String value, String default_) {
    return '0% means no limit here, so everyone who matches gets $value. To hold it back, set the value to $default_.';
  }

  @override
  String copyNoteSomeMatching(String percentage, String value) {
    return '$percentage of people who match get $value.';
  }

  @override
  String copyNoteMatching(String value) {
    return 'Everyone who matches gets $value.';
  }

  @override
  String copyNoteSome(String percentage, String value) {
    return '$percentage of everyone gets $value.';
  }

  @override
  String copyNoteEveryone(String value) {
    return 'Everyone gets $value.';
  }

  @override
  String copyLeftLocked(String environment) {
    return 'Locked in $environment, so it\'s left out.';
  }

  @override
  String copyLeftClash(String environment) {
    return '$environment has another of the same name. Choose what to do in Set values.';
  }

  @override
  String copyLeftKept(String environment) {
    return 'You kept the one of the same name in $environment.';
  }

  @override
  String get copyLeftSkipped => 'You left it out.';

  @override
  String copyLeftUnchanged(String environment) {
    return 'Already in $environment, and unchanged.';
  }

  @override
  String copyLeftNoValue(String environment) {
    return 'The feature has no value in $environment to add it to.';
  }

  @override
  String get copyLeftGroupIncomplete => 'Not all of its features are chosen.';

  @override
  String get copyLeftGroupLeft => 'You left it out.';

  @override
  String copyLeftGroupLocked(String environment) {
    return 'Not created, as some of its features are locked in $environment.';
  }

  @override
  String copyToNobody(String value) {
    return '$value, to nobody yet (0%)';
  }

  @override
  String copyToAllMatching(String value) {
    return '$value, to all who match (0% is no limit)';
  }

  @override
  String copyEveryoneElseGets(String value) {
    return 'Everyone else gets $value';
  }

  @override
  String get copyNotCopied => 'Not copied';

  @override
  String get copyNothing => 'Nothing to copy';

  @override
  String get copyNothingWhy =>
      'Everything chosen is locked, left out or already there.';

  @override
  String get copyPeopleSee => 'People will see a change';

  @override
  String copyPeopleSeeDetail(int values, int features) {
    String _temp0 = intl.Intl.pluralLogic(
      values,
      locale: localeName,
      other: '$values values are copied.',
      one: '1 value is copied.',
    );
    String _temp1 = intl.Intl.pluralLogic(
      features,
      locale: localeName,
      other: 'What people get changes for $features features, shown in bold.',
      one: 'What people get changes for 1 feature, shown in bold.',
    );
    return '$_temp0 $_temp1';
  }

  @override
  String get copyNobodySees => 'Nobody will see a change';

  @override
  String copyNobodySeesDetail(int values) {
    String _temp0 = intl.Intl.pluralLogic(
      values,
      locale: localeName,
      other: '$values values are copied, ready for you to turn on later.',
      one: '1 value is copied, ready for you to turn on later.',
    );
    return '$_temp0';
  }

  @override
  String get copyNeedsTarget => 'Choose at least one environment to copy to.';

  @override
  String get copyNeedsFeature => 'Choose at least one feature.';

  @override
  String copyNeedsGroupChoice(String group) {
    return 'Decide whether to create the $group group.';
  }

  @override
  String copyNeedsAnswers(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$count names are there already: choose what to do about them in Set values.',
      one: '1 name is there already: choose what to do about it in Set values.',
    );
    return '$_temp0';
  }

  @override
  String copyNeedsFixing(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count values need fixing in Set values.',
      one: '1 value needs fixing in Set values.',
    );
    return '$_temp0';
  }

  @override
  String get copyNeedsSomething => 'There is nothing to copy.';

  @override
  String get copyAllOrNothing =>
      'Each environment is copied to completely, or not at all.';

  @override
  String copyIncompleteGroups(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other:
          '$count feature groups are left out, as not all of their features are chosen.',
      one:
          '1 feature group is left out, as not all of its features are chosen.',
    );
    return '$_temp0';
  }

  @override
  String get copyFailed => 'Nothing was copied';

  @override
  String get copyUncertain => 'This may have been copied';

  @override
  String get copyUncertainWhy =>
      'The server didn\'t say whether it was copied. Review it again to see what is there now.';

  @override
  String get copyNothingWas => 'There was nothing to copy';

  @override
  String get copyDoneSeen => 'Copied, and people now see a change';

  @override
  String get copyDoneUnseen => 'Copied, and nobody sees a change';

  @override
  String copyGroupsCreated(String groups) {
    return 'Feature groups created: $groups';
  }

  @override
  String get copyRelocked =>
      'Features you unlocked for the copy are locked again.';

  @override
  String get copyRolloutHint =>
      'To raise the percentages over time, start a scheduled rollout with these features.';

  @override
  String get copyRollout => 'Create scheduled rollout';

  @override
  String get copyTryAgain => 'Review those not copied';

  @override
  String get copyAnother => 'Start another copy';

  @override
  String get copyFailedUnknown =>
      'Something went wrong. Check that the server can be reached and that you can still change values there, then review it again.';

  @override
  String copyFailedChanged(String name) {
    return '$name was changed by someone else.';
  }

  @override
  String get copyFailedChangedSomething =>
      'Someone else was changing one of the features.';

  @override
  String copyFailedLocked(String name) {
    return '$name was locked by someone else.';
  }

  @override
  String copyFailedMissing(String name) {
    return '$name, or one of its strategies, is no longer there.';
  }

  @override
  String rolloutChangeTo(String what, String value) {
    return '$what to $value';
  }

  @override
  String featureRolloutTitle(String name) {
    return 'Scheduled rollout \"$name\" changes this value';
  }

  @override
  String featureRolloutEnabledBy(String name) {
    return 'Enabled by $name';
  }

  @override
  String featureRolloutNext(String at, String changes) {
    return 'Next change, $at: $changes';
  }

  @override
  String featureRolloutNextStopped(String at, String changes) {
    return 'Its next change, once it is resumed, is the one for $at: $changes';
  }

  @override
  String get featureRolloutNothingLeft => 'It has nothing left to change here.';

  @override
  String get featureRolloutOverwrites =>
      'If you change what it sets, its next change replaces yours.';

  @override
  String get featureRolloutChangedSince =>
      'A scheduled rollout has changed this value since you opened it. Reloading shows it as it is now, without any changes you haven\'t saved.';

  @override
  String get featureRolloutReload => 'Reload the value';

  @override
  String get featureRolloutOpen => 'View scheduled rollout';

  @override
  String featureRolloutBadgeNext(String at) {
    return 'Changes $at';
  }

  @override
  String get featureRolloutBadge => 'Scheduled rollout';

  @override
  String get featureRolloutBadgeProblem => 'Rollout needs attention';

  @override
  String get featureRolloutBadgePaused => 'Rollout paused';

  @override
  String get undo => 'Undo';

  @override
  String get saving => 'Saving';

  @override
  String get accessGroupsIntro =>
      'What each group can do in each environment. Pick one to change it, or pick a group to see everything it can do.';

  @override
  String get accessServiceAccountsIntro =>
      'What each service account can do in each environment. Pick one to change it, or pick a service account to see everything it can do.';

  @override
  String get accessLevelNone => 'No access';

  @override
  String get accessLevelView => 'View';

  @override
  String get accessLevelChange => 'Change';

  @override
  String get accessLevelManage => 'Manage';

  @override
  String get accessLevelCustom => 'Custom';

  @override
  String get accessLevelNoneHelp => 'Can\'t see this environment';

  @override
  String get accessLevelViewHelp => 'Sees values, changes nothing';

  @override
  String get accessLevelChangeHelp => 'Changes and retires values';

  @override
  String get accessLevelManageHelp =>
      'Changes, retires, locks and unlocks values';

  @override
  String get accessLevelCustomHelp => 'A mix of single permissions';

  @override
  String accessWithExtendedData(String access) {
    return '$access, and reads extended data';
  }

  @override
  String accessInEnvironment(String environment) {
    return 'in $environment';
  }

  @override
  String accessCell(String name, String environment, String level) {
    return '$name in $environment: $level';
  }

  @override
  String accessTo(String environment) {
    return 'Access to $environment';
  }

  @override
  String get accessNotSaved => 'Not saved';

  @override
  String accessSinglePermissions(String environment) {
    return 'Single permissions for $environment';
  }

  @override
  String get accessReadComesWith => 'Read comes with every other permission.';

  @override
  String get accessWholeApplication => 'Across the whole application';

  @override
  String get accessFeatures => 'Features';

  @override
  String get accessStrategies => 'Application strategies';

  @override
  String get accessApplicationNone => 'None';

  @override
  String get accessApplicationCreate => 'Create';

  @override
  String get accessApplicationAll => 'Create, edit, delete';

  @override
  String get accessAdministrators => 'Always full access';

  @override
  String get accessAdministratorsHelp =>
      'This portfolio\'s administrators can always do everything in every application, so there is nothing to set.';

  @override
  String get accessMemberManagers => 'Manages group members only';

  @override
  String get accessMemberManagersHelp =>
      'A group with the Group Member Manager role can\'t be given permissions. Take that role away on the Groups page first.';

  @override
  String accessProductionGroup(String name) {
    return 'This is production. Everyone in $name would be able to make live changes.';
  }

  @override
  String accessProductionServiceAccount(String name) {
    return 'This is production. Anything using $name\'s keys would be able to make live changes.';
  }

  @override
  String get accessAllGroups => 'All groups';

  @override
  String get accessAllServiceAccounts => 'All service accounts';

  @override
  String accessEverything(String name) {
    return 'Everything $name can do';
  }

  @override
  String get accessFindGroup => 'Find a group';

  @override
  String get accessFindServiceAccount => 'Find a service account';

  @override
  String accessNoMatches(String query) {
    return 'Nothing matches \"$query\".';
  }

  @override
  String accessNotSavedFor(String names) {
    return 'Permissions not saved for $names';
  }

  @override
  String get accessLoadFailed => 'The permissions couldn\'t be read.';

  @override
  String get tryAgain => 'Try again';

  @override
  String get membersFindOrAdd => 'Find or add someone by name or email';

  @override
  String membersCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count members',
      one: '1 member',
      zero: 'No members yet',
    );
    return '$_temp0';
  }

  @override
  String get membersAdd => 'Add';

  @override
  String membersAddNamed(String name) {
    return 'Add $name';
  }

  @override
  String membersRemoveNamed(String name) {
    return 'Remove $name';
  }

  @override
  String membersAdded(String name, String group) {
    return '$name added to $group';
  }

  @override
  String membersRemoved(String name, String group) {
    return '$name removed from $group';
  }

  @override
  String membersStay(String name, String group) {
    return '$name stays in $group, as your identity provider puts them there';
  }

  @override
  String get membersMachine => 'Machine';

  @override
  String membersNoOneElse(String query) {
    return 'No one else matches \"$query\". A person has to be created in Users before they can be added.';
  }

  @override
  String membersNoneMatch(String query) {
    return 'Nobody in this group matches \"$query\".';
  }

  @override
  String get membersMorePeople =>
      'More people match. Type more of the name or email to narrow it down.';

  @override
  String get membersShowMore => 'Show more';

  @override
  String get membersSuperuser => 'Superuser';

  @override
  String get membersAdministrators => 'Portfolio administrators';

  @override
  String get membersSearchFailed => 'People couldn\'t be searched. Try again.';

  @override
  String accessChanges(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes',
      one: '1 change',
    );
    return '$_temp0';
  }

  @override
  String accessSavedSeveral(String names) {
    return 'Permissions saved for $names';
  }

  @override
  String saNoneFound(String find) {
    return 'No service account matches \"$find\"';
  }

  @override
  String get saResetKeys => 'Reset keys';

  @override
  String get saResetQuestion => 'Everything using the old keys stops working';

  @override
  String get saResetClientKeys => 'Reset client keys';

  @override
  String get saResetServerKeys => 'Reset server keys';

  @override
  String get saKeepKeys => 'Keep them';

  @override
  String get saDeleteQuestion =>
      'Delete it? Everything using its keys stops working, and this can\'t be undone';

  @override
  String get saDeleteForGood => 'Delete for good';

  @override
  String get saKeepIt => 'Keep it';

  @override
  String saAffects(String places) {
    return 'Affects $places.';
  }

  @override
  String get saAffectsNothing =>
      'It has no access to any environment, so nothing should be using it.';

  @override
  String saReaches(String application, String environments) {
    return '$application ($environments)';
  }

  @override
  String get saNoAccessYet => 'No access yet. Add some';

  @override
  String saNewClientKeys(String name) {
    return '$name has new client keys';
  }

  @override
  String saNewServerKeys(String name) {
    return '$name has new server keys';
  }

  @override
  String get saSeeKeys => 'See API keys';

  @override
  String portfolioNoneFound(String find) {
    return 'No portfolio matches \"$find\"';
  }

  @override
  String get portfolioDeleteQuestion => 'Delete it and everything in it?';

  @override
  String portfolioDeleteDetail(String applications, String groups) {
    return '$applications and $groups go too, with their environments and features. So do its service accounts, so everything using their keys stops working. This can\'t be undone.';
  }

  @override
  String get portfolioTypeName => 'Type the portfolio\'s name to confirm';

  @override
  String get portfolioDeleteForGood => 'Delete for good';

  @override
  String get portfolioKeepIt => 'Keep it';

  @override
  String portfolioApplicationCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count applications',
      one: '1 application',
    );
    return '$_temp0';
  }

  @override
  String portfolioGroupCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count groups',
      one: '1 group',
    );
    return '$_temp0';
  }

  @override
  String get adminSaNoGroups => 'In no groups, so it can\'t do anything.';

  @override
  String get adminSaAddToGroup => 'Add it to a group';

  @override
  String get adminSaResetToken => 'Reset token';

  @override
  String get adminSaResetQuestion => 'Replace every token it has?';

  @override
  String get adminSaResetDetail =>
      'Everything using any of them stops working until it has the new one. To change over without stopping anything, edit the account and create another token instead.';

  @override
  String get adminSaResetConfirm => 'Replace them';

  @override
  String get adminSaKeepTokens => 'Keep them';

  @override
  String get adminSaDeleteQuestion => 'Delete this account?';

  @override
  String get adminSaDeleteDetail =>
      'It is removed from its groups, and everything using its tokens stops working. This can\'t be undone.';

  @override
  String get adminSaKeepIt => 'Keep it';

  @override
  String get adminSaTokenCopied => 'I\'ve copied it';

  @override
  String get adminSaTokenOnce => 'Copy it now. It won\'t be shown again.';

  @override
  String get peopleSearch => 'Search by name or email';

  @override
  String get peopleShow => 'Show';

  @override
  String get peopleEveryone => 'Everyone';

  @override
  String get peopleActive => 'Active';

  @override
  String get peopleWaiting => 'Waiting to register';

  @override
  String get peopleNotSignedIn => 'Not signed in yet';

  @override
  String get peopleDeactivated => 'Deactivated';

  @override
  String get peopleInvited => 'Invited';

  @override
  String get peopleLinkExpired => 'Link expired';

  @override
  String get peopleLastSignIn => 'Last sign in';

  @override
  String get peopleNever => 'Never';

  @override
  String get peopleToday => 'Today';

  @override
  String get peopleYesterday => 'Yesterday';

  @override
  String peopleDaysAgo(String days) {
    return '$days days ago';
  }

  @override
  String get peopleNoneMatch => 'No one matches';

  @override
  String get peopleClear => 'Clear search and filter';

  @override
  String peopleDetailsOf(String name) {
    return 'Details of $name';
  }

  @override
  String get peopleNotRegistered => 'They haven\'t registered yet';

  @override
  String get peopleCopyLinkHelp =>
      'Send them their registration link again if they lost it.';

  @override
  String get peopleLinkHasExpired => 'Their registration link has expired';

  @override
  String get peopleRenewLinkHelp => 'Make a new one, and send it to them.';

  @override
  String get peopleCopyLink => 'Copy link';

  @override
  String get peopleRenewLink => 'Renew and copy link';

  @override
  String get peopleLinkCopied => 'Registration link copied';

  @override
  String get peopleLinkRenewed => 'New registration link copied';

  @override
  String get peopleInNoGroups => 'They aren\'t in any groups.';

  @override
  String peopleStaysInGroup(String name, String group) {
    return '$name stays in $group, as your identity provider puts them there';
  }

  @override
  String get peopleAddToGroup => 'Add to a group';

  @override
  String peopleRemoveFrom(String group) {
    return 'Remove from $group';
  }

  @override
  String get peopleSuperAdmin => 'Organization super admin';

  @override
  String get peopleFindGroup => 'Find a group or portfolio';

  @override
  String peopleNoGroupFound(String text) {
    return 'No group matches \"$text\"';
  }

  @override
  String get peopleNoGroupsToPick =>
      'There are no other groups to add them to.';

  @override
  String get peopleDeactivate => 'Deactivate';

  @override
  String peopleDeactivateQuestion(String name) {
    return 'Deactivate $name?';
  }

  @override
  String get peopleDeactivateDetail =>
      'They can\'t sign in any more, and are removed from all of their groups. You can activate them again later, but have to put them back in their groups.';

  @override
  String get peopleKeepActive => 'Keep them active';

  @override
  String get addPeople => 'Add people';

  @override
  String get addPeopleWho => 'Who?';

  @override
  String get addPeopleWhoHelp =>
      'Type an email address and press Enter, or paste several.';

  @override
  String get addPeopleEmails => 'Email addresses';

  @override
  String get addPeopleNotAnEmail => 'That doesn\'t look like an email address';

  @override
  String get addPeopleGroups => 'Which groups?';

  @override
  String get addPeopleGroupsHelp => 'You can do this later too.';

  @override
  String get addPeopleSuperAdminOn =>
      'They will control every portfolio, person and setting.';

  @override
  String get addPeopleSuperAdminOff =>
      'Off. They only get what their groups allow.';

  @override
  String addPeopleProgress(String done, String total) {
    return '$done of $total added';
  }

  @override
  String get addPeopleSendLinks =>
      'Send each person their own link. It lets them set up their account, and works for 7 days. You can copy it again on the Users page.';

  @override
  String get addPeopleCanSignIn => 'They can sign in now.';

  @override
  String get addPeopleAlready => 'They are already a user.';

  @override
  String get addPeopleSomeGroups =>
      'They are a user now, but not in all of the groups you chose. Check on the Users page.';

  @override
  String get addPeopleNotAdded => 'They couldn\'t be added.';

  @override
  String addPeopleNotAddedWhy(String reason) {
    return 'They couldn\'t be added: $reason';
  }

  @override
  String get addPeopleCopied => 'Copied';

  @override
  String get addPeopleMore => 'Add more people';

  @override
  String get addPeopleFinish => 'Done';

  @override
  String addPeopleCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Add $count people',
      one: 'Add 1 person',
    );
    return '$_temp0';
  }

  @override
  String addPeopleDone(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count people added',
      one: '1 person added',
      zero: 'No one was added',
    );
    return '$_temp0';
  }

  @override
  String addPeopleRetry(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: 'Try the $count that failed again',
      one: 'Try the one that failed again',
    );
    return '$_temp0';
  }

  @override
  String get valuesTab => 'Values';

  @override
  String get historyTab => 'History';

  @override
  String whoGetsWhat(String environment) {
    return 'Who gets what in $environment';
  }

  @override
  String get whoGetsWhatOrder =>
      'Evaluated from the top. The first match decides.';

  @override
  String updatedByWhen(String name, String when) {
    return 'Updated by $name, $when';
  }

  @override
  String get ownStrategies => 'Inline strategies';

  @override
  String get applicationStrategiesUsed => 'Application strategies';

  @override
  String get portfolioStrategiesUsed => 'Portfolio strategies';

  @override
  String get featureGroupStrategiesUsed => 'Feature group strategies';

  @override
  String get everyoneElse => 'Everyone else';

  @override
  String get everyone => 'Everyone';

  @override
  String get theDefaultValue => 'The default value';

  @override
  String get goToGroupSettings => 'Go to group settings';

  @override
  String get dragToReorder => 'Drag to change the order';

  @override
  String get addStrategy => 'Add strategy';

  @override
  String get createStrategyHere => 'Create a new strategy';

  @override
  String get thisFeatureOnly => 'Only this feature, in this environment';

  @override
  String get searchSharedStrategies => 'Search shared strategies';

  @override
  String get strategyAlreadyUsed => 'Already used';

  @override
  String noSharedStrategyMatches(String search) {
    return 'No shared strategy matches “$search”';
  }

  @override
  String get noSharedStrategies =>
      'There are no application or portfolio strategies yet.';

  @override
  String get sharedStrategiesNotLoaded =>
      'Some shared strategies could not be loaded.';

  @override
  String get groupStrategiesSetElsewhere =>
      'Feature group strategies are set in Feature Groups';

  @override
  String rulePercentage(String percentage) {
    return '$percentage% of people';
  }

  @override
  String ruleCondition(String field, String condition, String values) {
    return '$field $condition $values';
  }

  @override
  String ruleAnd(String first, String second) {
    return '$first and $second';
  }

  @override
  String ruleWithPercentage(String rules, String percentage) {
    return '$rules, $percentage';
  }

  @override
  String ruleOr(String first, String second) {
    return '$first or $second';
  }

  @override
  String ruleMoreValues(int count) {
    return '$count more';
  }

  @override
  String get ruleIs => 'is';

  @override
  String get ruleIsNot => 'is not';

  @override
  String get ruleEndsWith => 'ends with';

  @override
  String get ruleStartsWith => 'starts with';

  @override
  String get ruleMoreThan => 'is more than';

  @override
  String get ruleAtLeast => 'is at least';

  @override
  String get ruleLessThan => 'is less than';

  @override
  String get ruleAtMost => 'is at most';

  @override
  String get ruleContains => 'contains';

  @override
  String get ruleDoesNotContain => 'does not contain';

  @override
  String get ruleMatches => 'matches';

  @override
  String historyChangesIn(String environment) {
    return 'Changes in $environment';
  }

  @override
  String get historyChangesInAll => 'Changes in all environments';

  @override
  String get historyChangesInAllSeen =>
      'Changes in all environments you can see';

  @override
  String historyChangeCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count changes',
      one: '1 change',
    );
    return '$_temp0';
  }

  @override
  String get historyShowFrom => 'Show changes from';

  @override
  String get historyAllEnvironments => 'All environments';

  @override
  String get historyWhatChanged => 'What changed';

  @override
  String get historyWho => 'Who';

  @override
  String get historyEnvironment => 'Environment';

  @override
  String historyToday(String date) {
    return 'Today, $date';
  }

  @override
  String historyYesterday(String date) {
    return 'Yesterday, $date';
  }

  @override
  String get historyShowDetails => 'Show details';

  @override
  String get historyHideDetails => 'Hide details';

  @override
  String get historyShowOlder => 'Show older changes';

  @override
  String get historyEmpty => 'Nothing has been recorded yet.';

  @override
  String historyByRollout(String name) {
    return 'Scheduled rollout: $name';
  }

  @override
  String historyByRolloutStepBack(String name) {
    return 'Scheduled rollout stepped back: $name';
  }

  @override
  String get historyYes => 'Yes';

  @override
  String get historyNo => 'No';

  @override
  String get historyNoStrategies => 'No strategies';

  @override
  String changeCreated(String value) {
    return 'Created: $value';
  }

  @override
  String changeFirstRecorded(String value) {
    return 'First recorded: $value';
  }

  @override
  String get changeLocked => 'Locked';

  @override
  String get changeUnlocked => 'Unlocked';

  @override
  String get changeRetired => 'Retired';

  @override
  String get changeNotRetired => 'No longer retired';

  @override
  String changeDefault(String before, String after) {
    return 'Default value: $before → $after';
  }

  @override
  String get changeDefaultLong => 'Default value changed';

  @override
  String changeType(String before, String after) {
    return 'Type: $before → $after';
  }

  @override
  String changeKey(String before, String after) {
    return 'Key: $before → $after';
  }

  @override
  String changeAdded(String name, String value) {
    return 'Added $name, serving $value';
  }

  @override
  String changeAddedAt(String name, String percentage, String value) {
    return 'Added $name at $percentage, serving $value';
  }

  @override
  String changeRemoved(String name) {
    return 'Removed $name';
  }

  @override
  String changeRenamed(String before, String after) {
    return 'Renamed $before to $after';
  }

  @override
  String changeStrategy(String name, String before, String after) {
    return '$name: $before → $after';
  }

  @override
  String changeStrategyValueLong(String name) {
    return '$name: value changed';
  }

  @override
  String changeStrategyRules(String name) {
    return '$name: rules changed';
  }

  @override
  String get changeNoPercentage => 'no percentage';

  @override
  String get changeOrder => 'Changed the order of the strategies';

  @override
  String get changeNone => 'Saved without changes';

  @override
  String get changeMaybeShared =>
      'No change on this feature. A shared strategy it uses may have been edited.';
}
