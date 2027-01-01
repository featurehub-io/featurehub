import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:material_ui/material_ui.dart' show GlobalMaterialLocalizations;
import 'package:intl/intl.dart' as intl;

import 'app_localizations_en.dart';
import 'app_localizations_zh.dart';

// ignore_for_file: type=lint

/// Callers can lookup localized strings with an instance of AppLocalizations
/// returned by `AppLocalizations.of(context)`.
///
/// Applications need to include `AppLocalizations.delegate()` in their app's
/// `localizationDelegates` list, and the locales they support in the app's
/// `supportedLocales` list. For example:
///
/// ```dart
/// import 'l10n/app_localizations.dart';
///
/// return MaterialApp(
///   localizationsDelegates: AppLocalizations.localizationsDelegates,
///   supportedLocales: AppLocalizations.supportedLocales,
///   home: MyApplicationHome(),
/// );
/// ```
///
/// ## Update pubspec.yaml
///
/// Please make sure to update your pubspec.yaml to include the following
/// packages:
///
/// ```yaml
/// dependencies:
///   # Internationalization support.
///   flutter_localizations:
///     sdk: flutter
///   intl: any # Use the pinned version from flutter_localizations
///
///   # Rest of dependencies
/// ```
///
/// ## iOS Applications
///
/// iOS applications define key application metadata, including supported
/// locales, in an Info.plist file that is built into the application bundle.
/// To configure the locales supported by your app, you’ll need to edit this
/// file.
///
/// First, open your project’s ios/Runner.xcworkspace Xcode workspace file.
/// Then, in the Project Navigator, open the Info.plist file under the Runner
/// project’s Runner folder.
///
/// Next, select the Information Property List item, select Add Item from the
/// Editor menu, then select Localizations from the pop-up menu.
///
/// Select and expand the newly-created Localizations item then, for each
/// locale your application supports, add a new item and select the locale
/// you wish to add from the pop-up menu in the Value field. This list should
/// be consistent with the languages listed in the AppLocalizations.supportedLocales
/// property.
abstract class AppLocalizations {
  AppLocalizations(String locale)
    : localeName = intl.Intl.canonicalizedLocale(locale.toString());

  final String localeName;

  static AppLocalizations? of(BuildContext context) {
    return Localizations.of<AppLocalizations>(context, AppLocalizations);
  }

  static const LocalizationsDelegate<AppLocalizations> delegate =
      _AppLocalizationsDelegate();

  /// A list of this localizations delegate along with the default localizations
  /// delegates.
  ///
  /// Returns a list of localizations delegates containing this delegate along with
  /// GlobalMaterialLocalizations.delegates.
  ///
  /// Additional delegates can be added by appending to this list in
  /// MaterialApp. This list does not have to be used at all if a custom list
  /// of delegates is preferred or required.
  static const List<LocalizationsDelegate<dynamic>> localizationsDelegates =
      <LocalizationsDelegate<dynamic>>[
        delegate,
        ...GlobalMaterialLocalizations.delegates,
      ];

  /// A list of this localizations delegate's supported locales.
  static const List<Locale> supportedLocales = <Locale>[
    Locale('en'),
    Locale('zh'),
  ];

  /// Description in the RefreshCacheSystemConfigWidget widget
  ///
  /// In en, this message translates to:
  /// **'Publish the entire feature, environment and service account cache to Dacha'**
  String get refreshCacheDescription;

  /// Title used in SystemConfigPanel
  ///
  /// In en, this message translates to:
  /// **'Publish all data to cache'**
  String get refreshCacheTitle;

  /// Subtitle used in SystemConfigPanel
  ///
  /// In en, this message translates to:
  /// **'Publishes all feature and related data to the cache. Used for system updates.'**
  String get refreshConfigurationSubtitle;

  /// Button text shown when inviting the user to refresh the cache
  ///
  /// In en, this message translates to:
  /// **'Start refresh now'**
  String get refreshCacheAction;

  /// Title on the sign-in screen
  ///
  /// In en, this message translates to:
  /// **'Sign in to FeatureHub'**
  String get signInTitle;

  /// Divider text between SSO and local sign-in
  ///
  /// In en, this message translates to:
  /// **'or sign in with a username and password'**
  String get signInWithCredentials;

  /// Label for the email input field
  ///
  /// In en, this message translates to:
  /// **'Email address'**
  String get emailLabel;

  /// Validation message when email is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter your email'**
  String get emailRequired;

  /// Label for the password input field
  ///
  /// In en, this message translates to:
  /// **'Password'**
  String get passwordLabel;

  /// Validation message when password is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter your password'**
  String get passwordRequired;

  /// Error shown when credentials are wrong
  ///
  /// In en, this message translates to:
  /// **'Incorrect email address or password'**
  String get incorrectCredentials;

  /// Sign-in submit button label
  ///
  /// In en, this message translates to:
  /// **'Sign in'**
  String get signInButton;

  /// Link on the sign-in page to the page about a forgotten password
  ///
  /// In en, this message translates to:
  /// **'Forgot password?'**
  String get forgotPassword;

  /// Title of the page about a forgotten password
  ///
  /// In en, this message translates to:
  /// **'Forgot your password?'**
  String get forgotPasswordTitle;

  /// What to do about a forgotten password. Users is the page in the menu, see 'users'
  ///
  /// In en, this message translates to:
  /// **'Ask a FeatureHub administrator to reset it for you: an administrator can reset it from Users, and give you a new password to sign in with. FeatureHub doesn\'t send an email.'**
  String get forgotPasswordHelp;

  /// Button from the page about a forgotten password to the sign-in page
  ///
  /// In en, this message translates to:
  /// **'Back to sign in'**
  String get backToSignIn;

  /// In the profile menu, above the choice of themeLight, themeDark and themeSystem
  ///
  /// In en, this message translates to:
  /// **'Theme'**
  String get theme;

  /// Always use the light theme
  ///
  /// In en, this message translates to:
  /// **'Light'**
  String get themeLight;

  /// Always use the dark theme
  ///
  /// In en, this message translates to:
  /// **'Dark'**
  String get themeDark;

  /// Use the light or dark theme as the computer or phone is set to
  ///
  /// In en, this message translates to:
  /// **'System'**
  String get themeSystem;

  /// Button on the sign-in page and in the profile menu, while the Admin UI isn't described to screen readers
  ///
  /// In en, this message translates to:
  /// **'Turn on screen reader support'**
  String get screenReaderSupportOn;

  /// Button on the sign-in page and in the profile menu, while the Admin UI is described to screen readers
  ///
  /// In en, this message translates to:
  /// **'Turn off screen reader support'**
  String get screenReaderSupportOff;

  /// Tooltip for the sign-out button
  ///
  /// In en, this message translates to:
  /// **'Sign out'**
  String get signOut;

  /// Drawer section heading for application settings
  ///
  /// In en, this message translates to:
  /// **'Application Settings'**
  String get applicationSettings;

  /// Drawer section heading for portfolio settings
  ///
  /// In en, this message translates to:
  /// **'Portfolio Settings'**
  String get portfolioSettings;

  /// Drawer section heading for organization settings
  ///
  /// In en, this message translates to:
  /// **'Organization Settings'**
  String get organizationSettings;

  /// Navigation menu item for portfolios
  ///
  /// In en, this message translates to:
  /// **'Portfolios'**
  String get portfolios;

  /// Navigation menu item for users
  ///
  /// In en, this message translates to:
  /// **'Users'**
  String get users;

  /// Navigation menu item for admin service accounts
  ///
  /// In en, this message translates to:
  /// **'Admin Service Accounts'**
  String get adminServiceAccounts;

  /// Navigation menu item for system configuration
  ///
  /// In en, this message translates to:
  /// **'System Config'**
  String get systemConfig;

  /// Navigation menu item for groups
  ///
  /// In en, this message translates to:
  /// **'Groups'**
  String get groups;

  /// Navigation menu item for service accounts
  ///
  /// In en, this message translates to:
  /// **'Service Accounts'**
  String get serviceAccounts;

  /// Navigation menu item for environments
  ///
  /// In en, this message translates to:
  /// **'Environments'**
  String get environments;

  /// Navigation menu item for group permissions
  ///
  /// In en, this message translates to:
  /// **'Group permissions'**
  String get groupPermissions;

  /// Navigation menu item for service account permissions
  ///
  /// In en, this message translates to:
  /// **'Service account permissions'**
  String get serviceAccountPermissions;

  /// Navigation menu item for integrations
  ///
  /// In en, this message translates to:
  /// **'Integrations'**
  String get integrations;

  /// Navigation menu item for applications
  ///
  /// In en, this message translates to:
  /// **'Applications'**
  String get applications;

  /// Navigation menu item for features
  ///
  /// In en, this message translates to:
  /// **'Features'**
  String get features;

  /// Navigation menu item for feature groups
  ///
  /// In en, this message translates to:
  /// **'Feature Groups'**
  String get featureGroups;

  /// Navigation menu item for application strategies
  ///
  /// In en, this message translates to:
  /// **'Application Strategies'**
  String get applicationStrategies;

  /// Navigation menu item for portfolio strategies
  ///
  /// In en, this message translates to:
  /// **'Portfolio Strategies'**
  String get portfolioStrategies;

  /// Navigation menu item for API keys
  ///
  /// In en, this message translates to:
  /// **'API Keys'**
  String get apiKeys;

  /// Title of the dialog that asks before something is deleted, such as: Delete application 'Shop'?
  ///
  /// In en, this message translates to:
  /// **'Delete {thing}?'**
  String deleteConfirmTitle(String thing);

  /// The 'thing' label for the delete dialog for an application strategy
  ///
  /// In en, this message translates to:
  /// **'application strategy \'{name}\''**
  String applicationStrategyThingLabel(String name);

  /// The 'thing' label for the delete dialog for a portfolio strategy
  ///
  /// In en, this message translates to:
  /// **'portfolio strategy \'{name}\''**
  String portfolioStrategyThingLabel(String name);

  /// The 'thing' label for the delete dialog for a feature group
  ///
  /// In en, this message translates to:
  /// **'feature group \'{name}\''**
  String featureGroupThingLabel(String name);

  /// Warning content in delete confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'This cannot be undone!'**
  String get cannotBeUndone;

  /// Cancel button label
  ///
  /// In en, this message translates to:
  /// **'Cancel'**
  String get cancel;

  /// Delete button label
  ///
  /// In en, this message translates to:
  /// **'Delete'**
  String get delete;

  /// Reset button label
  ///
  /// In en, this message translates to:
  /// **'Reset'**
  String get reset;

  /// OK button label
  ///
  /// In en, this message translates to:
  /// **'OK'**
  String get ok;

  /// Edit action label
  ///
  /// In en, this message translates to:
  /// **'Edit'**
  String get edit;

  /// Tooltip for documentation links
  ///
  /// In en, this message translates to:
  /// **'View documentation'**
  String get viewDocumentation;

  /// Button to create a new application
  ///
  /// In en, this message translates to:
  /// **'Create new application'**
  String get createNewApplication;

  /// Label for applications docs link
  ///
  /// In en, this message translates to:
  /// **'Applications Documentation'**
  String get applicationsDocumentation;

  /// Button to republish portfolio cache
  ///
  /// In en, this message translates to:
  /// **'Republish portfolio cache'**
  String get republishPortfolioCache;

  /// Title of republish cache confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Warning: Intensive system operation'**
  String get republishPortfolioCacheWarningTitle;

  /// Body of republish cache confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Are you sure you want to republish this entire portfolio\'s cache?'**
  String get republishPortfolioCacheWarningContent;

  /// Tooltip label for feature flags count
  ///
  /// In en, this message translates to:
  /// **'Feature flags'**
  String get featureFlags;

  /// Read out by a screen reader for the number of environments on an application's tile
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 environment} other{{count} environments}}'**
  String environmentCount(int count);

  /// Read out by a screen reader for the number of features on an application's tile
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 feature} other{{count} features}}'**
  String featureCount(int count);

  /// Tooltip for the app card popup menu
  ///
  /// In en, this message translates to:
  /// **'Show more'**
  String get showMore;

  /// Popup menu item to republish cache for a single app
  ///
  /// In en, this message translates to:
  /// **'Republish cache for this app'**
  String get republishCacheForApp;

  /// Page header for the manage users screen
  ///
  /// In en, this message translates to:
  /// **'Manage users'**
  String get manageUsers;

  /// Label for manage users docs link
  ///
  /// In en, this message translates to:
  /// **'Manage Users Documentation'**
  String get manageUsersDocumentation;

  /// Table column header: name
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get columnName;

  /// Table column header: status
  ///
  /// In en, this message translates to:
  /// **'Status'**
  String get columnStatus;

  /// Table column header: actions
  ///
  /// In en, this message translates to:
  /// **'Actions'**
  String get columnActions;

  /// Shown in the name cell when a user hasn't completed registration
  ///
  /// In en, this message translates to:
  /// **'Not yet registered'**
  String get notYetRegistered;

  /// User status: active
  ///
  /// In en, this message translates to:
  /// **'active'**
  String get statusActive;

  /// Activate button label
  ///
  /// In en, this message translates to:
  /// **'Activate'**
  String get activate;

  /// Snackbar message after activating a user
  ///
  /// In en, this message translates to:
  /// **'User \'{name}\' activated!'**
  String userActivated(String name);

  /// Snackbar message after deactivating a user
  ///
  /// In en, this message translates to:
  /// **'User \'{name}\' deactivated!'**
  String userDeactivated(String name);

  /// Tooltip for the copy-registration-URL button
  ///
  /// In en, this message translates to:
  /// **'Copy URL to Clipboard'**
  String get copyUrlToClipboard;

  /// Page header for the portfolios screen
  ///
  /// In en, this message translates to:
  /// **'Manage portfolios'**
  String get managePortfolios;

  /// Label for portfolios docs link
  ///
  /// In en, this message translates to:
  /// **'Manage Portfolios Documentation'**
  String get managePortfoliosDocumentation;

  /// Navigation menu item for feature filters
  ///
  /// In en, this message translates to:
  /// **'Feature Filters'**
  String get featureFilters;

  /// Page header for the manage feature filters screen
  ///
  /// In en, this message translates to:
  /// **'Manage feature filters'**
  String get manageFeatureFilters;

  /// Label for feature filters docs link
  ///
  /// In en, this message translates to:
  /// **'Feature Filters Documentation'**
  String get featureFiltersDocumentation;

  /// Button to create a new feature filter
  ///
  /// In en, this message translates to:
  /// **'Create New Feature Filter'**
  String get createNewFeatureFilter;

  /// Dialog title when editing a feature filter
  ///
  /// In en, this message translates to:
  /// **'Edit Feature Filter'**
  String get editFeatureFilter;

  /// Used to show a message when there are not any feature filters
  ///
  /// In en, this message translates to:
  /// **'No filters were found in the portfolio.'**
  String get noFeatureFiltersFound;

  /// Label for the filter name field
  ///
  /// In en, this message translates to:
  /// **'Filter name'**
  String get filterNameLabel;

  /// Label for the filter description field
  ///
  /// In en, this message translates to:
  /// **'Filter description'**
  String get filterDescriptionLabel;

  /// Label for the filter description field
  ///
  /// In en, this message translates to:
  /// **'Description'**
  String get filterTableDescriptionLabel;

  /// Validation: filter name empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a filter name'**
  String get filterNameRequired;

  /// Validation: filter name too short
  ///
  /// In en, this message translates to:
  /// **'Filter name needs to be at least 4 characters long'**
  String get filterNameTooShort;

  /// Validation: filter description empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a filter description'**
  String get filterDescriptionRequired;

  /// Validation: filter description too short
  ///
  /// In en, this message translates to:
  /// **'Filter description needs to be at least 4 characters long'**
  String get filterDescriptionTooShort;

  /// Snackbar after creating a feature filter
  ///
  /// In en, this message translates to:
  /// **'Feature filter \'{name}\' created!'**
  String filterCreated(String name);

  /// Snackbar after updating a feature filter
  ///
  /// In en, this message translates to:
  /// **'Feature filter \'{name}\' updated!'**
  String filterUpdated(String name);

  /// Snackbar after deleting a feature filter
  ///
  /// In en, this message translates to:
  /// **'Feature filter \'{name}\' deleted!'**
  String filterDeleted(String name);

  /// showing applications using feature filters and how many features they have using those filters. this is singular
  ///
  /// In en, this message translates to:
  /// **'{appName} ({count} feature)'**
  String appPlusFeatureCountSingular(String appName, int count);

  /// showing applications using feature filters and how many features they have using those filters. this is plural
  ///
  /// In en, this message translates to:
  /// **'{appName} ({count} features)'**
  String appPlusFeatureCountPlural(String appName, int count);

  /// Body of delete feature filter confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Deleting this filter will remove it from all features and service accounts.\n\nThis cannot be undone!'**
  String get filterDeleteContent;

  /// Label for applications and their filters
  ///
  /// In en, this message translates to:
  /// **'Applications/Features'**
  String get appsUsingFilter;

  /// Label for service accounts using the feature
  ///
  /// In en, this message translates to:
  /// **'Service Accounts'**
  String get saUsingFilter;

  /// Label for filter selection dropdown
  ///
  /// In en, this message translates to:
  /// **'Select feature filters to apply'**
  String get selectFiltersToApply;

  /// Label for matching service accounts list
  ///
  /// In en, this message translates to:
  /// **'Service Accounts using filter'**
  String get matchingServiceAccounts;

  /// Label for matching applications list
  ///
  /// In en, this message translates to:
  /// **'Applications using filter'**
  String get matchingFeatures;

  /// Button to create a new portfolio
  ///
  /// In en, this message translates to:
  /// **'Create new portfolio'**
  String get createNewPortfolio;

  /// Title of the dialog to edit a portfolio
  ///
  /// In en, this message translates to:
  /// **'Edit portfolio'**
  String get editPortfolio;

  /// Label of the portfolio name field
  ///
  /// In en, this message translates to:
  /// **'Portfolio name'**
  String get portfolioNameLabel;

  /// Validation message when the portfolio name is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a portfolio name'**
  String get portfolioNameRequired;

  /// Validation message when the portfolio name is too short
  ///
  /// In en, this message translates to:
  /// **'Portfolio name needs to be at least 4 characters long'**
  String get portfolioNameTooShort;

  /// Label of the portfolio description field
  ///
  /// In en, this message translates to:
  /// **'Portfolio description'**
  String get portfolioDescriptionLabel;

  /// Validation message when the portfolio description is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a portfolio description'**
  String get portfolioDescriptionRequired;

  /// Validation message when the portfolio description is too short
  ///
  /// In en, this message translates to:
  /// **'Portfolio description needs to be at least 4 characters long'**
  String get portfolioDescriptionTooShort;

  /// Validation message when the portfolio description is too long
  ///
  /// In en, this message translates to:
  /// **'Portfolio description can\'t be longer than {max} characters'**
  String portfolioDescriptionTooLong(int max);

  /// Snackbar after creating a portfolio
  ///
  /// In en, this message translates to:
  /// **'Portfolio \'{name}\' created!'**
  String portfolioCreated(String name);

  /// Snackbar after changing a portfolio
  ///
  /// In en, this message translates to:
  /// **'Portfolio \'{name}\' updated!'**
  String portfolioUpdated(String name);

  /// Snackbar after deleting a portfolio
  ///
  /// In en, this message translates to:
  /// **'Portfolio \'{name}\' deleted!'**
  String portfolioDeleted(String name);

  /// Error when a portfolio is given a name another one has
  ///
  /// In en, this message translates to:
  /// **'Portfolio \'{name}\' already exists'**
  String portfolioAlreadyExists(String name);

  /// Hint text in the portfolio search field
  ///
  /// In en, this message translates to:
  /// **'Search portfolios'**
  String get searchPortfolios;

  /// Button to republish the entire system cache
  ///
  /// In en, this message translates to:
  /// **'Republish system cache'**
  String get republishSystemCache;

  /// Body of republish entire cache confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Are you sure you want to republish the entire cache?'**
  String get republishEntireCacheWarningContent;

  /// Page header for the group members screen
  ///
  /// In en, this message translates to:
  /// **'Manage group members'**
  String get manageGroupMembers;

  /// Label for user groups docs link
  ///
  /// In en, this message translates to:
  /// **'User Groups Documentation'**
  String get userGroupsDocumentation;

  /// Loading text while groups are being fetched
  ///
  /// In en, this message translates to:
  /// **'Fetching Groups...'**
  String get fetchingGroups;

  /// Button to create a new group
  ///
  /// In en, this message translates to:
  /// **'Create new group'**
  String get createNewGroup;

  /// Tooltip on the remove-member icon button
  ///
  /// In en, this message translates to:
  /// **'Remove from group'**
  String get removeFromGroup;

  /// Empty state when no groups exist in the portfolio
  ///
  /// In en, this message translates to:
  /// **'No groups found in the portfolio'**
  String get noGroupsFound;

  /// Label above the group dropdown
  ///
  /// In en, this message translates to:
  /// **'Portfolio groups'**
  String get portfolioGroups;

  /// Hint text in the group dropdown
  ///
  /// In en, this message translates to:
  /// **'Select group'**
  String get selectGroup;

  /// Submit button in the add-members dialog
  ///
  /// In en, this message translates to:
  /// **'Add to group'**
  String get addToGroup;

  /// Snackbar after a group is updated
  ///
  /// In en, this message translates to:
  /// **'Group \'{name}\' updated!'**
  String groupUpdated(String name);

  /// Page header for the service accounts screen
  ///
  /// In en, this message translates to:
  /// **'Manage service accounts'**
  String get manageServiceAccounts;

  /// Label for service accounts docs link
  ///
  /// In en, this message translates to:
  /// **'Service Accounts Documentation'**
  String get serviceAccountsDocumentation;

  /// Button to create a new service account
  ///
  /// In en, this message translates to:
  /// **'Create new service account'**
  String get createNewServiceAccount;

  /// Error title when deleting a service account fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t delete service account {name}'**
  String saDeleteError(String name);

  /// Snackbar after a service account is deleted
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' deleted!'**
  String saDeleted(String name);

  /// Dialog title when editing a service account
  ///
  /// In en, this message translates to:
  /// **'Edit service account'**
  String get editServiceAccount;

  /// Label for the service account name field
  ///
  /// In en, this message translates to:
  /// **'Service account name'**
  String get saNameLabel;

  /// Validation: name field empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a service account name'**
  String get saNameRequired;

  /// Validation: name too short
  ///
  /// In en, this message translates to:
  /// **'Service account name needs to be at least 4 characters long'**
  String get saNameTooShort;

  /// Label for the service account description field
  ///
  /// In en, this message translates to:
  /// **'Service account description'**
  String get saDescriptionLabel;

  /// Validation: description field empty
  ///
  /// In en, this message translates to:
  /// **'Please enter service account description'**
  String get saDescriptionRequired;

  /// Validation: description too short
  ///
  /// In en, this message translates to:
  /// **'Service account description needs to be at least 4 characters long'**
  String get saDescriptionTooShort;

  /// Update button label
  ///
  /// In en, this message translates to:
  /// **'Update'**
  String get update;

  /// Create button label
  ///
  /// In en, this message translates to:
  /// **'Create'**
  String get create;

  /// Snackbar after a service account is updated
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' updated!'**
  String saUpdated(String name);

  /// Snackbar after a service account is created
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' created!'**
  String saCreated(String name);

  /// Error when creating a service account that already exists
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' already exists'**
  String saAlreadyExists(String name);

  /// Page header for the features dashboard
  ///
  /// In en, this message translates to:
  /// **'Features console'**
  String get featuresConsole;

  /// Label for features docs link
  ///
  /// In en, this message translates to:
  /// **'Features Documentation'**
  String get featuresDocumentation;

  /// Button to create a new feature flag
  ///
  /// In en, this message translates to:
  /// **'Create New Feature'**
  String get createNewFeature;

  /// Empty state when no applications exist in the portfolio
  ///
  /// In en, this message translates to:
  /// **'There are no applications in this portfolio'**
  String get noApplicationsInPortfolio;

  /// Message shown when user has no access to any applications
  ///
  /// In en, this message translates to:
  /// **'Either there are no applications in this portfolio or you don\'t have access to any of the applications.\nPlease contact your administrator.'**
  String get noApplicationsAccessMessage;

  /// Label for API keys docs link
  ///
  /// In en, this message translates to:
  /// **'API Keys Documentation'**
  String get apiKeysDocumentation;

  /// Link to navigate to service accounts settings
  ///
  /// In en, this message translates to:
  /// **'Go to service accounts settings'**
  String get goToServiceAccountsSettings;

  /// Empty state when no service accounts exist
  ///
  /// In en, this message translates to:
  /// **'No service accounts available'**
  String get noServiceAccountsAvailable;

  /// Column header for permissions
  ///
  /// In en, this message translates to:
  /// **'Permissions'**
  String get permissions;

  /// Tooltip of the button that expands an environment's row on the API Keys page
  ///
  /// In en, this message translates to:
  /// **'Show details for {environment}'**
  String apiKeysShowDetails(String environment);

  /// Tooltip of the button that collapses an environment's row on the API Keys page
  ///
  /// In en, this message translates to:
  /// **'Hide details for {environment}'**
  String apiKeysHideDetails(String environment);

  /// Column header for client and server API keys
  ///
  /// In en, this message translates to:
  /// **'Client & Server API Keys'**
  String get clientServerApiKeys;

  /// Label for the client evaluation API key
  ///
  /// In en, this message translates to:
  /// **'Client eval API Key'**
  String get clientEvalApiKey;

  /// Label for the server evaluation API key
  ///
  /// In en, this message translates to:
  /// **'Server eval API Key'**
  String get serverEvalApiKey;

  /// Shown when a service account has no permissions for an environment
  ///
  /// In en, this message translates to:
  /// **'No permissions defined'**
  String get noPermissionsDefined;

  /// Tooltip on the error icon when an API key is unavailable
  ///
  /// In en, this message translates to:
  /// **'API Key is unavailable because your current permissions for this environment are lower level'**
  String get apiKeyUnavailable;

  /// Page header for admin SDK service accounts
  ///
  /// In en, this message translates to:
  /// **'Manage admin SDK service accounts'**
  String get manageAdminSdkServiceAccounts;

  /// Label for admin service accounts docs link
  ///
  /// In en, this message translates to:
  /// **'Admin Service Accounts Documentation'**
  String get adminServiceAccountsDocumentation;

  /// Button to create an admin service account
  ///
  /// In en, this message translates to:
  /// **'Create Admin Service Account'**
  String get createAdminServiceAccount;

  /// Validation message for invalid email
  ///
  /// In en, this message translates to:
  /// **'Please enter a valid email address'**
  String get invalidEmailAddress;

  /// Close button label
  ///
  /// In en, this message translates to:
  /// **'Close'**
  String get close;

  /// Page header for the application settings screen
  ///
  /// In en, this message translates to:
  /// **'Application settings'**
  String get appSettingsTitle;

  /// Tab label for environments
  ///
  /// In en, this message translates to:
  /// **'Environments'**
  String get tabEnvironments;

  /// Tab label for group permissions
  ///
  /// In en, this message translates to:
  /// **'Group Permissions'**
  String get tabGroupPermissions;

  /// Tab label for service account permissions
  ///
  /// In en, this message translates to:
  /// **'Service Account Permissions'**
  String get tabServiceAccountPermissions;

  /// Tab label for integrations
  ///
  /// In en, this message translates to:
  /// **'Integrations'**
  String get tabIntegrations;

  /// OAuth2 failure screen: unauthorised heading
  ///
  /// In en, this message translates to:
  /// **'You are not authorised to access FeatureHub'**
  String get oauth2NotAuthorized;

  /// OAuth2 failure screen: instructions
  ///
  /// In en, this message translates to:
  /// **'Please contact your administrator and ask them nicely to add your email to your organization\'s user list'**
  String get oauth2ContactAdmin;

  /// OAuth2 failure screen: heading when the identity provider didn't sign the person in
  ///
  /// In en, this message translates to:
  /// **'You weren\'t signed in'**
  String get oauth2ProviderRefusedTitle;

  /// OAuth2 failure screen: the identity provider didn't sign the person in
  ///
  /// In en, this message translates to:
  /// **'Your identity provider didn\'t sign you in. If you cancelled, you can try again. If it refused you, please contact your FeatureHub administrator.'**
  String get oauth2ProviderRefused;

  /// OAuth2 failure screen: heading when FeatureHub's sign-in settings are wrong
  ///
  /// In en, this message translates to:
  /// **'Signing in isn\'t set up correctly'**
  String get oauth2ConfigurationTitle;

  /// OAuth2 failure screen: FeatureHub's sign-in settings are wrong
  ///
  /// In en, this message translates to:
  /// **'FeatureHub\'s settings for this identity provider don\'t match the provider\'s, so no one can sign in with it yet. Please contact your FeatureHub administrator: the server\'s log says which setting to fix.'**
  String get oauth2Configuration;

  /// OAuth2 failure screen: heading when the provider refused the sign-in's code
  ///
  /// In en, this message translates to:
  /// **'Your sign-in couldn\'t be finished'**
  String get oauth2CodeRefusedTitle;

  /// OAuth2 failure screen: the provider refused the sign-in's code
  ///
  /// In en, this message translates to:
  /// **'Your identity provider refused the sign-in when FeatureHub checked it. That happens when signing in takes too long or the page is reloaded, so please try again. If it keeps happening, contact your FeatureHub administrator: the server\'s log says why.'**
  String get oauth2CodeRefused;

  /// OAuth2 failure screen: heading when the provider can't be reached
  ///
  /// In en, this message translates to:
  /// **'FeatureHub couldn\'t reach your identity provider'**
  String get oauth2UnreachableTitle;

  /// OAuth2 failure screen: the provider can't be reached
  ///
  /// In en, this message translates to:
  /// **'Please try again in a few minutes. If it keeps happening, contact your FeatureHub administrator: the server\'s log says why.'**
  String get oauth2Unreachable;

  /// OAuth2 failure screen: heading when the provider didn't give an email address
  ///
  /// In en, this message translates to:
  /// **'Your identity provider didn\'t say who you are'**
  String get oauth2NoIdentityTitle;

  /// OAuth2 failure screen: the provider didn't give an email address
  ///
  /// In en, this message translates to:
  /// **'It signed you in, but didn\'t give FeatureHub your email address and name. Please contact your FeatureHub administrator, who needs to let FeatureHub ask for them.'**
  String get oauth2NoIdentity;

  /// OAuth2 failure screen: heading when the sign-in expired
  ///
  /// In en, this message translates to:
  /// **'Your sign-in expired'**
  String get oauth2ExpiredTitle;

  /// OAuth2 failure screen: the sign-in expired
  ///
  /// In en, this message translates to:
  /// **'It took too long, or was finished in a different browser from the one it started in. Please sign in again.'**
  String get oauth2Expired;

  /// OAuth2 failure screen: heading when FeatureHub hasn't been set up
  ///
  /// In en, this message translates to:
  /// **'FeatureHub isn\'t set up yet'**
  String get oauth2NotSetUpTitle;

  /// OAuth2 failure screen: FeatureHub hasn't been set up
  ///
  /// In en, this message translates to:
  /// **'FeatureHub needs to be set up before anyone can sign in with an identity provider.'**
  String get oauth2NotSetUp;

  /// OAuth2 failure screen: heading for an unexpected error
  ///
  /// In en, this message translates to:
  /// **'Something went wrong signing you in'**
  String get oauth2ErrorTitle;

  /// OAuth2 failure screen: an unexpected error
  ///
  /// In en, this message translates to:
  /// **'Please try again. If it keeps happening, contact your FeatureHub administrator: the server\'s log says what went wrong.'**
  String get oauth2Error;

  /// OAuth2 failure screen: button to start signing in again
  ///
  /// In en, this message translates to:
  /// **'Sign in again'**
  String get oauth2SignInAgain;

  /// OAuth2 and SAML failure screen: the error code (the identity provider's, or FeatureHub's for a refused SAML response)
  ///
  /// In en, this message translates to:
  /// **'Error code to give your administrator: {code}'**
  String oauth2ProviderErrorCode(String code);

  /// Register URL screen: unexpected server error
  ///
  /// In en, this message translates to:
  /// **'Unexpected error occured\n.Please contact your FeatureHub administrator.'**
  String get registerUrlUnexpectedError;

  /// Register URL screen: link is expired or invalid
  ///
  /// In en, this message translates to:
  /// **'This Register URL is either expired or invalid.\n\nCheck your URL is correct or contact your FeatureHub administrator.'**
  String get registerUrlExpiredOrInvalid;

  /// Register URL screen: loading state while validating token
  ///
  /// In en, this message translates to:
  /// **'Validating your invitation URL'**
  String get validatingInvitationUrl;

  /// Register URL screen: welcome heading
  ///
  /// In en, this message translates to:
  /// **'Welcome to FeatureHub'**
  String get welcomeToFeatureHub;

  /// Register URL screen: sub-heading
  ///
  /// In en, this message translates to:
  /// **'To register please complete the following details'**
  String get registerCompleteDetails;

  /// Label for the name input field
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get nameLabel;

  /// Validation message when name field is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter your name'**
  String get nameRequired;

  /// Validation message when password is too short
  ///
  /// In en, this message translates to:
  /// **'Password must be at least 7 characters!'**
  String get passwordMustBe7Chars;

  /// Validation message when passwords don't match
  ///
  /// In en, this message translates to:
  /// **'Passwords don\'t match'**
  String get passwordsDoNotMatch;

  /// Label for the confirm password field
  ///
  /// In en, this message translates to:
  /// **'Confirm Password'**
  String get confirmPasswordLabel;

  /// Validation message when confirm password is empty
  ///
  /// In en, this message translates to:
  /// **'Please confirm your password'**
  String get confirmPasswordRequired;

  /// Register form submit button
  ///
  /// In en, this message translates to:
  /// **'Register'**
  String get registerButton;

  /// Password strength indicator: weak
  ///
  /// In en, this message translates to:
  /// **'Weak'**
  String get passwordStrengthWeak;

  /// Password strength indicator: below average
  ///
  /// In en, this message translates to:
  /// **'Below average'**
  String get passwordStrengthBelowAverage;

  /// Password strength indicator: good
  ///
  /// In en, this message translates to:
  /// **'Good'**
  String get passwordStrengthGood;

  /// Password strength indicator: strong
  ///
  /// In en, this message translates to:
  /// **'Strong'**
  String get passwordStrengthStrong;

  /// 404 page message
  ///
  /// In en, this message translates to:
  /// **'Sorry, we couldn\'t find the page!'**
  String get notFoundMessage;

  /// Page-not-found fallback header
  ///
  /// In en, this message translates to:
  /// **'Looks like we couldn\'t find any relevant information to display!'**
  String get pageNotFoundMessage;

  /// Label for feature groups docs link
  ///
  /// In en, this message translates to:
  /// **'Feature Groups Documentation'**
  String get featureGroupsDocumentation;

  /// Button to create a new feature group
  ///
  /// In en, this message translates to:
  /// **'Create feature group'**
  String get createFeatureGroup;

  /// Label for application strategies docs link
  ///
  /// In en, this message translates to:
  /// **'Application Strategies Documentation'**
  String get applicationStrategiesDocumentation;

  /// Label for portfolio strategies docs link
  ///
  /// In en, this message translates to:
  /// **'Portfolio Strategies Documentation'**
  String get portfolioStrategiesDocumentation;

  /// Page header for the edit user screen
  ///
  /// In en, this message translates to:
  /// **'Edit user'**
  String get editUser;

  /// Button and dialog title for resetting a password
  ///
  /// In en, this message translates to:
  /// **'Reset password'**
  String get resetPassword;

  /// Validation message when email field is empty on edit user form
  ///
  /// In en, this message translates to:
  /// **'Edit email address'**
  String get editEmailAddress;

  /// Validation message when name field is empty on edit user form
  ///
  /// In en, this message translates to:
  /// **'Edit names'**
  String get editNames;

  /// Hint text above the group selector on edit user form
  ///
  /// In en, this message translates to:
  /// **'Remove user from a group or add a new one'**
  String get removeOrAddUserToGroup;

  /// Save and close button label
  ///
  /// In en, this message translates to:
  /// **'Save and close'**
  String get saveAndClose;

  /// Snackbar after updating a user
  ///
  /// In en, this message translates to:
  /// **'User {name} has been updated'**
  String userUpdated(String name);

  /// Instructions in the reset password dialog
  ///
  /// In en, this message translates to:
  /// **'After you reset the password below, make sure you email the new password to the user.'**
  String get resetPasswordInstructions;

  /// Label for the new password field
  ///
  /// In en, this message translates to:
  /// **'New password'**
  String get newPasswordLabel;

  /// Validation when new password is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter new password'**
  String get newPasswordRequired;

  /// Label for the confirm new password field
  ///
  /// In en, this message translates to:
  /// **'Confirm new password'**
  String get confirmNewPasswordLabel;

  /// Validation when confirm new password is empty
  ///
  /// In en, this message translates to:
  /// **'Please confirm new password'**
  String get confirmNewPasswordRequired;

  /// Save button label
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get save;

  /// Label prefix before a group name
  ///
  /// In en, this message translates to:
  /// **'Group: '**
  String get groupPrefix;

  /// Label prefix before an application name
  ///
  /// In en, this message translates to:
  /// **'Application: '**
  String get applicationPrefix;

  /// Label prefix before an environment name
  ///
  /// In en, this message translates to:
  /// **'Environment: '**
  String get environmentPrefix;

  /// Button to save all pending changes in the feature group settings
  ///
  /// In en, this message translates to:
  /// **'Apply all changes'**
  String get applyAllChanges;

  /// Title of the error when saving a feature group would change the value of a locked feature
  ///
  /// In en, this message translates to:
  /// **'Nothing was saved'**
  String get featureGroupLockedTitle;

  /// Why saving a feature group was refused. 'locked' is the server's list of the features that are locked
  ///
  /// In en, this message translates to:
  /// **'The value of a locked feature can\'t be changed. Unlock it from the main Features dashboard first.\n\n{locked}'**
  String featureGroupLockedMessage(String locked);

  /// Snackbar after saving feature group settings
  ///
  /// In en, this message translates to:
  /// **'Settings for group \'{name}\' have been updated'**
  String featureGroupSettingsUpdated(String name);

  /// Shown when user has no permissions for an environment in feature group settings
  ///
  /// In en, this message translates to:
  /// **'No permissions'**
  String get noPermissions;

  /// Dialog title when editing a rollout strategy
  ///
  /// In en, this message translates to:
  /// **'Edit split targeting rules'**
  String get editSplitTargetingRules;

  /// Dialog title when viewing (read-only) a rollout strategy
  ///
  /// In en, this message translates to:
  /// **'View split targeting rules'**
  String get viewSplitTargetingRules;

  /// Button to remove the current rollout strategy
  ///
  /// In en, this message translates to:
  /// **'Remove strategy'**
  String get removeStrategy;

  /// Button to add a new rollout strategy
  ///
  /// In en, this message translates to:
  /// **'Add rollout strategy'**
  String get addRolloutStrategy;

  /// Section heading for the features list in feature group settings
  ///
  /// In en, this message translates to:
  /// **'Features List'**
  String get featuresList;

  /// Button to add a feature to a feature group
  ///
  /// In en, this message translates to:
  /// **'Add Feature'**
  String get addFeature;

  /// Tooltip on the lock icon when a feature value is locked
  ///
  /// In en, this message translates to:
  /// **'Feature value is locked. Unlock from the main Features dashboard to enable editing'**
  String get featureValueLocked;

  /// Validation when admin SA name field is empty
  ///
  /// In en, this message translates to:
  /// **'Please provide a name for the Admin Service Account'**
  String get adminSaNameRequired;

  /// Hint text for the group selector on create admin SA form
  ///
  /// In en, this message translates to:
  /// **'Assign to some portfolio groups or leave it blank to add them later'**
  String get adminSaGroupsHint;

  /// Success heading after creating an admin service account
  ///
  /// In en, this message translates to:
  /// **'Admin Service Account \'{name}\' created!'**
  String adminSaCreated(String name);

  /// Button to go back and create another admin SA
  ///
  /// In en, this message translates to:
  /// **'Create another Service Account'**
  String get createAnotherServiceAccount;

  /// Error when creating an admin SA whose name already exists
  ///
  /// In en, this message translates to:
  /// **'Service Account with name \'{name}\' already exists'**
  String adminSaAlreadyExists(String name);

  /// Page header for the edit admin SDK SA screen
  ///
  /// In en, this message translates to:
  /// **'Edit admin SDK service account'**
  String get editAdminSdkServiceAccount;

  /// Validation message when name field is empty on edit admin SA form
  ///
  /// In en, this message translates to:
  /// **'Edit name'**
  String get editName;

  /// Hint text above the group selector on edit admin SA form
  ///
  /// In en, this message translates to:
  /// **'Remove Admin Service Account from a group or add a new one'**
  String get removeOrAddAdminSaToGroup;

  /// Snackbar after updating an admin service account
  ///
  /// In en, this message translates to:
  /// **'Admin Service Account {name} has been updated'**
  String adminSaUpdated(String name);

  /// Page header when creating an application strategy
  ///
  /// In en, this message translates to:
  /// **'Create Application Strategy for {name}'**
  String createApplicationStrategyTitle(String name);

  /// Page header when editing an application strategy
  ///
  /// In en, this message translates to:
  /// **'Edit Application Strategy for {name}'**
  String editApplicationStrategyTitle(String name);

  /// Page header when creating a portfolio strategy
  ///
  /// In en, this message translates to:
  /// **'Create Portfolio Strategy for {name}'**
  String createPortfolioStrategyTitle(String name);

  /// Page header when editing a portfolio strategy
  ///
  /// In en, this message translates to:
  /// **'Edit Portfolio Strategy for {name}'**
  String editPortfolioStrategyTitle(String name);

  /// Dialog title when editing an application
  ///
  /// In en, this message translates to:
  /// **'Edit application'**
  String get editApplication;

  /// Label for the application name field
  ///
  /// In en, this message translates to:
  /// **'Application name'**
  String get appNameLabel;

  /// Validation: app name empty
  ///
  /// In en, this message translates to:
  /// **'Please enter an application name'**
  String get appNameRequired;

  /// Validation: app name too short
  ///
  /// In en, this message translates to:
  /// **'Application name needs to be at least 4 characters long'**
  String get appNameTooShort;

  /// Label for the application description field
  ///
  /// In en, this message translates to:
  /// **'Application description'**
  String get appDescriptionLabel;

  /// Validation: app description empty
  ///
  /// In en, this message translates to:
  /// **'Please enter app description'**
  String get appDescriptionRequired;

  /// Validation: app description too short
  ///
  /// In en, this message translates to:
  /// **'Application description needs to be at least 4 characters long'**
  String get appDescriptionTooShort;

  /// Snackbar after updating an application
  ///
  /// In en, this message translates to:
  /// **'Application {name} updated!'**
  String appUpdated(String name);

  /// Snackbar after creating an application
  ///
  /// In en, this message translates to:
  /// **'Application {name} created!'**
  String appCreated(String name);

  /// Error when creating an application that already exists
  ///
  /// In en, this message translates to:
  /// **'Application \'{name}\' already exists'**
  String appAlreadyExists(String name);

  /// Dialog title when creating a feature group
  ///
  /// In en, this message translates to:
  /// **'Create new Feature Group'**
  String get createNewFeatureGroup;

  /// Dialog title when editing a feature group
  ///
  /// In en, this message translates to:
  /// **'Edit Feature Group'**
  String get editFeatureGroup;

  /// Label for the feature group name field
  ///
  /// In en, this message translates to:
  /// **'Feature group name'**
  String get featureGroupNameLabel;

  /// Validation: feature group name empty
  ///
  /// In en, this message translates to:
  /// **'Please enter feature group name'**
  String get featureGroupNameRequired;

  /// Validation: feature group name too short
  ///
  /// In en, this message translates to:
  /// **'Group name needs to be at least 4 characters long'**
  String get featureGroupNameTooShort;

  /// Label for the feature group description field
  ///
  /// In en, this message translates to:
  /// **'Feature group description'**
  String get featureGroupDescriptionLabel;

  /// Validation: feature group description empty
  ///
  /// In en, this message translates to:
  /// **'Please enter feature group description'**
  String get featureGroupDescriptionRequired;

  /// Validation: feature group description too short
  ///
  /// In en, this message translates to:
  /// **'Description needs to be at least 4 characters long'**
  String get featureGroupDescriptionTooShort;

  /// Snackbar after updating a feature group
  ///
  /// In en, this message translates to:
  /// **'Feature group {name} updated!'**
  String featureGroupUpdated(String name);

  /// Snackbar after creating a feature group
  ///
  /// In en, this message translates to:
  /// **'Feature group {name} created!'**
  String featureGroupCreated(String name);

  /// Error when creating a feature group that already exists
  ///
  /// In en, this message translates to:
  /// **'Feature group \'{name}\' already exists'**
  String featureGroupAlreadyExists(String name);

  /// Dialog title when editing a group
  ///
  /// In en, this message translates to:
  /// **'Edit group'**
  String get editGroup;

  /// Label for the group name field
  ///
  /// In en, this message translates to:
  /// **'Group name'**
  String get groupNameLabel;

  /// Validation: group name empty
  ///
  /// In en, this message translates to:
  /// **'Please enter a group name'**
  String get groupNameRequired;

  /// Validation: group name too short
  ///
  /// In en, this message translates to:
  /// **'Group name needs to be at least 4 characters long'**
  String get groupNameTooShort;

  /// Snackbar after creating a group
  ///
  /// In en, this message translates to:
  /// **'Group \'{name}\' created!'**
  String groupCreated(String name);

  /// Error when creating a group that already exists
  ///
  /// In en, this message translates to:
  /// **'Group \'{name}\' already exists'**
  String groupAlreadyExists(String name);

  /// Title of the dialog that asks before a group is deleted
  ///
  /// In en, this message translates to:
  /// **'Delete group \'{name}\'?'**
  String groupDeleteTitle(String name);

  /// Body of delete group confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'All permissions belonging to this group will be deleted \n\nThis cannot be undone!'**
  String get groupDeleteContent;

  /// Snackbar after deleting a group
  ///
  /// In en, this message translates to:
  /// **'Group \'{name}\' deleted!'**
  String groupDeleted(String name);

  /// Error when deleting a group fails
  ///
  /// In en, this message translates to:
  /// **'Could not delete group {name}'**
  String couldNotDeleteGroup(String name);

  /// Label for the portfolio role dropdown on the group dialog
  ///
  /// In en, this message translates to:
  /// **'Portfolio role'**
  String get portfolioRoleLabel;

  /// Portfolio role dropdown option meaning the group has no special portfolio-wide role
  ///
  /// In en, this message translates to:
  /// **'No portfolio role'**
  String get portfolioRoleNone;

  /// Portfolio role dropdown option: can edit members of groups across the portfolio
  ///
  /// In en, this message translates to:
  /// **'Group Member Manager'**
  String get portfolioRoleGroupMemberManager;

  /// Portfolio role dropdown option: can create and edit portfolio strategies
  ///
  /// In en, this message translates to:
  /// **'Portfolio Strategy Editor'**
  String get portfolioRolePortfolioStrategyEdit;

  /// Portfolio role dropdown option: can create, edit and delete portfolio strategies
  ///
  /// In en, this message translates to:
  /// **'Portfolio Strategy Editor & Deleter'**
  String get portfolioRolePortfolioStrategyEditAndDelete;

  /// Dialog title when viewing a feature (read-only)
  ///
  /// In en, this message translates to:
  /// **'View feature'**
  String get viewFeature;

  /// Dialog title when editing a feature
  ///
  /// In en, this message translates to:
  /// **'Edit feature'**
  String get editFeature;

  /// Label for the feature name field
  ///
  /// In en, this message translates to:
  /// **'Feature name'**
  String get featureNameLabel;

  /// Validation: feature name empty
  ///
  /// In en, this message translates to:
  /// **'Please enter feature name'**
  String get featureNameRequired;

  /// Validation: feature name too short
  ///
  /// In en, this message translates to:
  /// **'Feature name needs to be at least 4 characters long'**
  String get featureNameTooShort;

  /// Label for the feature key field
  ///
  /// In en, this message translates to:
  /// **'Feature key'**
  String get featureKeyLabel;

  /// Hint text for the feature key field
  ///
  /// In en, this message translates to:
  /// **'To be used in the code with FeatureHub SDK'**
  String get featureKeyHint;

  /// Validation: feature key empty
  ///
  /// In en, this message translates to:
  /// **'Please enter feature key'**
  String get featureKeyRequired;

  /// Validation: feature key contains whitespace
  ///
  /// In en, this message translates to:
  /// **'Cannot contain whitespace'**
  String get featureKeyNoWhitespace;

  /// Label for the feature description field
  ///
  /// In en, this message translates to:
  /// **'Description (optional)'**
  String get featureDescriptionLabel;

  /// Hint text for the feature description field
  ///
  /// In en, this message translates to:
  /// **'Some information about feature'**
  String get featureDescriptionHint;

  /// Label for the feature reference link field
  ///
  /// In en, this message translates to:
  /// **'Reference link (optional)'**
  String get featureLinkLabel;

  /// Hint text for the feature reference link field
  ///
  /// In en, this message translates to:
  /// **'Optional link to external tracking system, e.g. Jira'**
  String get featureLinkHint;

  /// Hint and error text for the feature type dropdown
  ///
  /// In en, this message translates to:
  /// **'Select feature type'**
  String get selectFeatureType;

  /// Snackbar after updating a feature
  ///
  /// In en, this message translates to:
  /// **'Feature {name} updated!'**
  String featureUpdated(String name);

  /// Snackbar after creating a feature
  ///
  /// In en, this message translates to:
  /// **'Feature {name} created!'**
  String featureCreated(String name);

  /// Error when creating a feature whose key already exists
  ///
  /// In en, this message translates to:
  /// **'Feature with key \'{key}\' already exists'**
  String featureKeyAlreadyExists(String key);

  /// Feature type dropdown option: string
  ///
  /// In en, this message translates to:
  /// **'String'**
  String get featureTypeString;

  /// Feature type dropdown option: number
  ///
  /// In en, this message translates to:
  /// **'Number'**
  String get featureTypeNumber;

  /// Feature type dropdown option: boolean
  ///
  /// In en, this message translates to:
  /// **'Standard flag (boolean)'**
  String get featureTypeBoolean;

  /// Feature type dropdown option: JSON
  ///
  /// In en, this message translates to:
  /// **'Remote configuration (JSON)'**
  String get featureTypeJson;

  /// Error when resetting an admin SA token fails
  ///
  /// In en, this message translates to:
  /// **'Unable to reset access token'**
  String get unableToResetToken;

  /// Error when resetting an API key fails
  ///
  /// In en, this message translates to:
  /// **'Unable to reset API Key'**
  String get unableToResetApiKey;

  /// Dialog title when viewing feature metadata (read-only)
  ///
  /// In en, this message translates to:
  /// **'View metadata for \'{name}\''**
  String viewMetadataFor(String name);

  /// Dialog title when editing feature metadata
  ///
  /// In en, this message translates to:
  /// **'Edit metadata for \'{name}\''**
  String editMetadataFor(String name);

  /// Button to confirm setting a value in a dialog
  ///
  /// In en, this message translates to:
  /// **'Set value'**
  String get setValue;

  /// Snackbar after updating feature metadata
  ///
  /// In en, this message translates to:
  /// **'Feature {name} metadata has been updated!'**
  String featureMetadataUpdated(String name);

  /// Dialog title for the JSON value editor
  ///
  /// In en, this message translates to:
  /// **'Set feature value'**
  String get setFeatureValue;

  /// Dialog title when adding a new rollout strategy
  ///
  /// In en, this message translates to:
  /// **'Add rollout strategy targeting rules'**
  String get addRolloutStrategyTargetingRules;

  /// Label for the strategy name field in the strategy editor
  ///
  /// In en, this message translates to:
  /// **'Split strategy name'**
  String get splitStrategyName;

  /// Helper text for the strategy name field
  ///
  /// In en, this message translates to:
  /// **'E.g. 20% rollout'**
  String get splitStrategyNameExample;

  /// Validation: strategy name is empty
  ///
  /// In en, this message translates to:
  /// **'Strategy name required'**
  String get strategyNameRequired;

  /// Label for the percentage value field
  ///
  /// In en, this message translates to:
  /// **'Percentage value'**
  String get percentageValue;

  /// Helper text for the percentage value field
  ///
  /// In en, this message translates to:
  /// **'You can enter a value with up to 4 decimal points, e.g. 0.0005 %'**
  String get percentageValueHelperText;

  /// Validation: percentage value is empty
  ///
  /// In en, this message translates to:
  /// **'Percentage value required'**
  String get percentageValueRequired;

  /// Label next to the add-percentage button
  ///
  /// In en, this message translates to:
  /// **'Add percentage rollout rule'**
  String get addPercentageRolloutRule;

  /// Button to add a percentage rollout rule
  ///
  /// In en, this message translates to:
  /// **'+ Percentage'**
  String get addPercentage;

  /// Error when percentage totals exceed 100%
  ///
  /// In en, this message translates to:
  /// **'Your percentage total across all rollout values cannot be over 100%. Please enter different value.'**
  String get percentageTotalOver100Error;

  /// Button label to add/save a new strategy
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get add;

  /// Hint text in the features search field in the features dashboard
  ///
  /// In en, this message translates to:
  /// **'Search by name or key'**
  String get searchFeatures;

  /// Button to create a new application strategy
  ///
  /// In en, this message translates to:
  /// **'Create new strategy'**
  String get createNewStrategy;

  /// Hint text in the application strategies search field
  ///
  /// In en, this message translates to:
  /// **'Search strategy'**
  String get searchStrategy;

  /// Table column header: strategy name
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get columnStrategyName;

  /// Table column header: creation date
  ///
  /// In en, this message translates to:
  /// **'Date created (UTC)'**
  String get columnDateCreated;

  /// Table column header: last updated date
  ///
  /// In en, this message translates to:
  /// **'Date updated (UTC)'**
  String get columnDateUpdated;

  /// Table column header: creator
  ///
  /// In en, this message translates to:
  /// **'Created by'**
  String get columnCreatedBy;

  /// Table column header: usage summary
  ///
  /// In en, this message translates to:
  /// **'Used in'**
  String get columnUsedIn;

  /// Empty state when portfolio has no applications for strategy creation
  ///
  /// In en, this message translates to:
  /// **'Cannot create application strategy as there are no applications in this portfolio'**
  String get cannotCreateStrategyNoApps;

  /// Body of the delete application strategy confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'It will be removed from every feature that uses it. This can\'t be undone.'**
  String get appStrategyDeleteContent;

  /// Snackbar after deleting an application strategy
  ///
  /// In en, this message translates to:
  /// **'Application strategy \'{name}\' deleted!'**
  String appStrategyDeleted(String name);

  /// Body of the delete portfolio strategy confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'It will be removed from every feature that uses it. This can\'t be undone.'**
  String get portfolioStrategyDeleteContent;

  /// Snackbar after deleting a portfolio strategy
  ///
  /// In en, this message translates to:
  /// **'Portfolio strategy \'{name}\' deleted!'**
  String portfolioStrategyDeleted(String name);

  /// Strategy usage cell: how many environments and feature values use this strategy
  ///
  /// In en, this message translates to:
  /// **'environments: {envCount}, feature values: {featureCount}'**
  String strategyUsage(int envCount, int featureCount);

  /// Portfolio strategy usage cell: how many applications, environments and feature values use this strategy
  ///
  /// In en, this message translates to:
  /// **'applications: {appCount}, environments: {envCount}, feature values: {featureCount}'**
  String portfolioStrategyUsage(int appCount, int envCount, int featureCount);

  /// Label before the well-known rule type buttons in the strategy editor
  ///
  /// In en, this message translates to:
  /// **'Add rule'**
  String get addRule;

  /// Label before the custom rule button in the strategy editor
  ///
  /// In en, this message translates to:
  /// **'Add custom rule'**
  String get addCustomRule;

  /// Button to add a custom attribute rule in the strategy editor
  ///
  /// In en, this message translates to:
  /// **'+ Custom'**
  String get addCustomButton;

  /// Hint on the condition/matcher dropdown in the strategy rule editor
  ///
  /// In en, this message translates to:
  /// **'Select condition'**
  String get selectCondition;

  /// Hint on the value-type dropdown for custom attribute rules
  ///
  /// In en, this message translates to:
  /// **'Select value type'**
  String get selectValueType;

  /// Hint on the boolean value dropdown in the strategy rule editor
  ///
  /// In en, this message translates to:
  /// **'Select value'**
  String get selectValue;

  /// Hint on the country multiselect dropdown
  ///
  /// In en, this message translates to:
  /// **'Select Country'**
  String get selectCountry;

  /// Hint on the device multiselect dropdown
  ///
  /// In en, this message translates to:
  /// **'Select Device'**
  String get selectDevice;

  /// Hint on the platform multiselect dropdown
  ///
  /// In en, this message translates to:
  /// **'Select Platform'**
  String get selectPlatform;

  /// Label for the custom attribute key field
  ///
  /// In en, this message translates to:
  /// **'Custom key'**
  String get customKey;

  /// Helper text example for the custom attribute key field
  ///
  /// In en, this message translates to:
  /// **'e.g. \"warehouse-id\"'**
  String get customKeyExample;

  /// Validation message when the custom rule key is empty
  ///
  /// In en, this message translates to:
  /// **'Rule name required'**
  String get ruleNameRequired;

  /// Tooltip on the delete-rule icon button
  ///
  /// In en, this message translates to:
  /// **'Delete rule'**
  String get deleteRule;

  /// Label for the user-key value input field
  ///
  /// In en, this message translates to:
  /// **'User key(s)'**
  String get userKeys;

  /// Helper text example for user key values
  ///
  /// In en, this message translates to:
  /// **'e.g. bob@xyz.com'**
  String get userKeyExample;

  /// Label for the version value input field
  ///
  /// In en, this message translates to:
  /// **'Version(s)'**
  String get versions;

  /// Helper text example for version values
  ///
  /// In en, this message translates to:
  /// **'e.g. 1.3.4, 7.8.1-SNAPSHOT'**
  String get versionExample;

  /// Label for the custom attribute value input field
  ///
  /// In en, this message translates to:
  /// **'Custom value(s)'**
  String get customValues;

  /// Helper text example for custom attribute values
  ///
  /// In en, this message translates to:
  /// **'e.g. WarehouseA, WarehouseB'**
  String get customValuesExample;

  /// Helper text for the values of a rule whose condition is regex: what is typed is one regular expression, commas and all
  ///
  /// In en, this message translates to:
  /// **'Add patterns one at a time, e.g. {example}'**
  String regexValuesExample(String example);

  /// Label for the number value input field
  ///
  /// In en, this message translates to:
  /// **'Number(s)'**
  String get numbers;

  /// Helper text example for number values
  ///
  /// In en, this message translates to:
  /// **'e.g. 6, 7.87543'**
  String get numberExample;

  /// Label for the date value input field
  ///
  /// In en, this message translates to:
  /// **'Date(s) - YYYY-MM-DD'**
  String get dates;

  /// Helper text example for date values
  ///
  /// In en, this message translates to:
  /// **'e.g. 2017-04-16'**
  String get dateExample;

  /// Label for the datetime value input field
  ///
  /// In en, this message translates to:
  /// **'Date/Time(s) - UTC/ISO8601 format'**
  String get dateTimes;

  /// Helper text example for datetime values
  ///
  /// In en, this message translates to:
  /// **'e.g. 2007-03-01T13:00:00Z'**
  String get dateTimeExample;

  /// Label for the IP address value input field
  ///
  /// In en, this message translates to:
  /// **'IP Address(es) with or without CIDR'**
  String get ipAddresses;

  /// Helper text example for IP address values
  ///
  /// In en, this message translates to:
  /// **'e.g. 168.192.54.3 or 192.168.86.1/8'**
  String get ipAddressExample;

  /// Tooltip and label on the add-value button in the strategy rule editor
  ///
  /// In en, this message translates to:
  /// **'Add value'**
  String get addValue;

  /// Snackbar after drag-reorder of environments
  ///
  /// In en, this message translates to:
  /// **'Environment order updated!'**
  String get envOrderUpdated;

  /// Snackbar after deleting an environment
  ///
  /// In en, this message translates to:
  /// **'Environment \'{name}\' deleted!'**
  String envDeleted(String name);

  /// Error when environment deletion fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t delete environment {name}'**
  String envDeleteError(String name);

  /// Label for the environment name field
  ///
  /// In en, this message translates to:
  /// **'Environment name'**
  String get environmentName;

  /// Validation message when environment name is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter an environment name'**
  String get envNameRequired;

  /// Validation message when environment name is too short
  ///
  /// In en, this message translates to:
  /// **'Environment name needs to be at least 2 characters long'**
  String get envNameTooShort;

  /// Snackbar after updating an environment
  ///
  /// In en, this message translates to:
  /// **'Environment {name} updated!'**
  String envUpdated(String name);

  /// Snackbar after creating an environment
  ///
  /// In en, this message translates to:
  /// **'Environment {name} created!'**
  String envCreated(String name);

  /// Error when environment name is already taken
  ///
  /// In en, this message translates to:
  /// **'Environment with name {name} already exists'**
  String envAlreadyExists(String name);

  /// External link label for environments documentation
  ///
  /// In en, this message translates to:
  /// **'Environments Documentation'**
  String get environmentsDocumentation;

  /// Label above the group selector dropdown
  ///
  /// In en, this message translates to:
  /// **'Group'**
  String get group;

  /// Link button to navigate to group members management
  ///
  /// In en, this message translates to:
  /// **'Go to manage group members'**
  String get goToManageGroupMembers;

  /// External link label for group permissions documentation
  ///
  /// In en, this message translates to:
  /// **'Group Permissions Documentation'**
  String get groupPermissionsDocumentation;

  /// Message when no environments exist yet
  ///
  /// In en, this message translates to:
  /// **'You need to first create some \'Environments\' for this application.'**
  String get needToCreateEnvironmentsFirst;

  /// Table column header for Read permission
  ///
  /// In en, this message translates to:
  /// **'Read'**
  String get permRead;

  /// Table column header for Lock permission
  ///
  /// In en, this message translates to:
  /// **'Lock'**
  String get permLock;

  /// Table column header for Unlock permission
  ///
  /// In en, this message translates to:
  /// **'Unlock'**
  String get permUnlock;

  /// Table column header for the permission to set feature values and strategies, but not retire them
  ///
  /// In en, this message translates to:
  /// **'Set value'**
  String get permSetValue;

  /// Table column header for the permission to retire feature values and bring them back, but not set them
  ///
  /// In en, this message translates to:
  /// **'Retire'**
  String get permRetire;

  /// Table column header for extended data read permission
  ///
  /// In en, this message translates to:
  /// **'Read Extended Feature Data'**
  String get permReadExtendedData;

  /// Message when a portfolio has no service accounts
  ///
  /// In en, this message translates to:
  /// **'There are no service accounts in the \"{name}\" portfolio.'**
  String noServiceAccountsInPortfolio(String name);

  /// Link button to navigate to service accounts page
  ///
  /// In en, this message translates to:
  /// **'Go to service accounts settings'**
  String get goToServiceAccountSettings;

  /// Label above the service account selector dropdown
  ///
  /// In en, this message translates to:
  /// **'Service account'**
  String get serviceAccount;

  /// Info card on the Service Account Permissions tab
  ///
  /// In en, this message translates to:
  /// **'We strongly recommend setting production environments with only \'Read\' permission for service accounts. The \'Lock/Unlock\' and \'Change value\' permissions typically given to service accounts for testing purposes, e.g. changing feature values states through the SDK when running tests.'**
  String get serviceAccountInfoMessage;

  /// Snackbar after updating service account permissions
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' updated!'**
  String serviceAccountUpdated(String name);

  /// Label above the environment selector on the Integrations tab
  ///
  /// In en, this message translates to:
  /// **'Environment'**
  String get environmentLabel;

  /// Shown when no environments are available on the Integrations tab
  ///
  /// In en, this message translates to:
  /// **'no environments'**
  String get noEnvironments;

  /// Label above the integration type selector on the Integrations tab
  ///
  /// In en, this message translates to:
  /// **'Integration Type'**
  String get integrationTypeLabel;

  /// Hint text for the webhook type dropdown
  ///
  /// In en, this message translates to:
  /// **'Select webhook type'**
  String get selectWebhookType;

  /// Hint text for the environment dropdown on the Integrations tab
  ///
  /// In en, this message translates to:
  /// **'Select environment'**
  String get selectEnvironment;

  /// Title for the Slack channel settings panel
  ///
  /// In en, this message translates to:
  /// **'Slack Channel Settings (per environment)'**
  String get slackChannelSettings;

  /// External link label for Slack integration documentation
  ///
  /// In en, this message translates to:
  /// **'Slack Integration Documentation'**
  String get slackIntegrationDocumentation;

  /// Checkbox label for enabling an integration
  ///
  /// In en, this message translates to:
  /// **'Enabled'**
  String get enabled;

  /// Label for the Slack channel ID field
  ///
  /// In en, this message translates to:
  /// **'Slack channel ID (leave empty to use default)'**
  String get slackChannelId;

  /// Hint text for the Slack channel ID field
  ///
  /// In en, this message translates to:
  /// **'e.g. C0150T7AF25'**
  String get slackChannelIdExample;

  /// Snackbar after saving Slack settings
  ///
  /// In en, this message translates to:
  /// **'Slack settings have been updated'**
  String get slackSettingsUpdated;

  /// Header for the message delivery status panel
  ///
  /// In en, this message translates to:
  /// **'Message delivery status'**
  String get messageDeliveryStatus;

  /// Button label for refreshing data
  ///
  /// In en, this message translates to:
  /// **'Refresh'**
  String get refresh;

  /// Empty state for the delivery status list
  ///
  /// In en, this message translates to:
  /// **'There is no activity as yet.'**
  String get noActivity;

  /// Status for a sent but unacknowledged webhook request
  ///
  /// In en, this message translates to:
  /// **'Unacknowledged request sent at {time}'**
  String unacknowledgedRequest(String time);

  /// Status line for a successfully received webhook
  ///
  /// In en, this message translates to:
  /// **'Status: {status}, received at {time}'**
  String deliveryStatusReceived(String status, String time);

  /// Status line for a failed webhook delivery
  ///
  /// In en, this message translates to:
  /// **'{status} received at {time}'**
  String deliveryStatusError(String status, String time);

  /// Label for response headers section in delivery status
  ///
  /// In en, this message translates to:
  /// **'Response headers:'**
  String get responseHeaders;

  /// Label for the content section in delivery status
  ///
  /// In en, this message translates to:
  /// **'Content'**
  String get content;

  /// Button to load more records in the delivery status list
  ///
  /// In en, this message translates to:
  /// **'More records'**
  String get moreRecords;

  /// Button to retry loading records after an error
  ///
  /// In en, this message translates to:
  /// **'Retry'**
  String get retry;

  /// Delivery status: HTTP 2xx
  ///
  /// In en, this message translates to:
  /// **'Successfully delivered'**
  String get deliveredSuccessfully;

  /// Delivery status: HTTP 400
  ///
  /// In en, this message translates to:
  /// **'Undeliverable, some information missing'**
  String get undeliverableInfo;

  /// Delivery status: HTTP 418
  ///
  /// In en, this message translates to:
  /// **'Unable to create the necessary data to send to remote system'**
  String get unableToCreateData;

  /// Delivery status: HTTP 422
  ///
  /// In en, this message translates to:
  /// **'Some system configuration is missing to be able to complete'**
  String get systemConfigMissing;

  /// Delivery status: HTTP 424
  ///
  /// In en, this message translates to:
  /// **'Some system error talking to remote system (e.g. system was down)'**
  String get remoteSystemError;

  /// Delivery status: HTTP 500
  ///
  /// In en, this message translates to:
  /// **'Unexpected result from remote system'**
  String get unexpectedResult;

  /// Delivery status: HTTP 503
  ///
  /// In en, this message translates to:
  /// **'Network error, host unknown'**
  String get networkError;

  /// Tooltip for the webhook history tab button
  ///
  /// In en, this message translates to:
  /// **'Webhook History'**
  String get webhookHistory;

  /// Tooltip for the webhook configuration tab button
  ///
  /// In en, this message translates to:
  /// **'Webhook Configuration'**
  String get webhookConfiguration;

  /// External link label for webhooks documentation
  ///
  /// In en, this message translates to:
  /// **'Webhooks Documentation'**
  String get webhooksDocumentation;

  /// Table column header: event type
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get colType;

  /// Table column header: HTTP method
  ///
  /// In en, this message translates to:
  /// **'Method'**
  String get colMethod;

  /// Table column header: HTTP status code
  ///
  /// In en, this message translates to:
  /// **'HTTP Code'**
  String get colHttpCode;

  /// Table column header: send timestamp
  ///
  /// In en, this message translates to:
  /// **'When Sent'**
  String get colWhenSent;

  /// Table column header: row actions
  ///
  /// In en, this message translates to:
  /// **'Actions'**
  String get colActions;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'When sent'**
  String get webhookWhenSent;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Webhook Cloud Event type'**
  String get webhookCloudEventType;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'URL'**
  String get webhookUrl;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Method'**
  String get webhookDetailMethod;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'HTTP status'**
  String get webhookHttpStatus;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Cloud Event type'**
  String get cloudEventType;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Incoming headers'**
  String get incomingHeaders;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Outgoing headers'**
  String get outgoingHeaders;

  /// Row label in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Webhook Content'**
  String get webhookContent;

  /// Tooltip on the copy button in the webhook detail view
  ///
  /// In en, this message translates to:
  /// **'Copy Content'**
  String get copyContent;

  /// Snackbar after deleting an admin service account
  ///
  /// In en, this message translates to:
  /// **'Service account \'{name}\' deleted!'**
  String adminSADeleted(String name);

  /// Label above the access token value
  ///
  /// In en, this message translates to:
  /// **'Access token'**
  String get accessToken;

  /// Caption on the copy-to-clipboard button for access tokens
  ///
  /// In en, this message translates to:
  /// **'Copy access token to clipboard'**
  String get copyAccessToken;

  /// Security notice shown when displaying an access token
  ///
  /// In en, this message translates to:
  /// **'For security, you will not be able to view the access token once you close this window.'**
  String get accessTokenSecurityNote;

  /// Page header for the system configurations screen
  ///
  /// In en, this message translates to:
  /// **'System Configurations'**
  String get systemConfigurationsTitle;

  /// Expansion tile title for site configuration section
  ///
  /// In en, this message translates to:
  /// **'Site Configuration'**
  String get siteConfigurationTitle;

  /// Expansion tile subtitle for site configuration section
  ///
  /// In en, this message translates to:
  /// **'Configure your FeatureHub system'**
  String get siteConfigurationSubtitle;

  /// Expansion tile title for Slack configuration section
  ///
  /// In en, this message translates to:
  /// **'Slack Configuration'**
  String get slackConfigurationTitle;

  /// Expansion tile subtitle for Slack configuration section
  ///
  /// In en, this message translates to:
  /// **'Enable FeatureHub to send Slack messages'**
  String get slackConfigurationSubtitle;

  /// Warning shown when encryption is not configured and Slack cannot be enabled
  ///
  /// In en, this message translates to:
  /// **'You are required to configure encryption key/password in the FeatureHub system properties file to enable Slack integration'**
  String get encryptionRequiredForSlack;

  /// Label for the encryption documentation external link
  ///
  /// In en, this message translates to:
  /// **'Encryption documentation'**
  String get encryptionDocumentation;

  /// Label for the site URL input field
  ///
  /// In en, this message translates to:
  /// **'The URL of your organisation\'s FeatureHub app'**
  String get siteUrlLabel;

  /// Validation error when site URL is empty
  ///
  /// In en, this message translates to:
  /// **'You cannot specify an empty url'**
  String get siteUrlEmptyError;

  /// Validation error when site URL does not start with http:// or https://
  ///
  /// In en, this message translates to:
  /// **'You must specify a valid url for your site'**
  String get siteUrlInvalidError;

  /// Checkbox label to enable Slack integration
  ///
  /// In en, this message translates to:
  /// **'Enable Slack'**
  String get enableSlack;

  /// Label on the outlined button to connect FeatureHub to Slack workspace
  ///
  /// In en, this message translates to:
  /// **'Connect FeatureHub to Slack'**
  String get connectFeatureHubToSlack;

  /// Tooltip for the connect-to-Slack outlined button
  ///
  /// In en, this message translates to:
  /// **'Install FeatureHub Bot app to your Slack workspace'**
  String get installFeatureHubBot;

  /// Label on the filled button to initiate Slack OAuth connection
  ///
  /// In en, this message translates to:
  /// **'Connect to Slack'**
  String get connectToSlack;

  /// Label on the button that removes the Slack token obtained through the Connect to Slack flow, so Slack can be connected again
  ///
  /// In en, this message translates to:
  /// **'Disconnect Slack'**
  String get disconnectSlack;

  /// Label for the Slack bot token input field
  ///
  /// In en, this message translates to:
  /// **'Slack Bot User OAuth Token'**
  String get slackBotTokenLabel;

  /// Validation error when Slack bot token is empty and Slack is enabled
  ///
  /// In en, this message translates to:
  /// **'Please enter Slack Bot User OAuth token'**
  String get slackBotTokenRequired;

  /// Label for the default Slack channel ID input field
  ///
  /// In en, this message translates to:
  /// **'Default Slack channel ID'**
  String get defaultSlackChannelIdLabel;

  /// Validation error when Slack channel ID is empty
  ///
  /// In en, this message translates to:
  /// **'Please enter Slack channel ID'**
  String get slackChannelIdRequired;

  /// Explanatory text above the external Slack delivery URL field
  ///
  /// In en, this message translates to:
  /// **'If your Slack delivery is offloaded to an external application, please specify the details here.'**
  String get externalSlackDeliveryMessage;

  /// Label for the external Slack delivery URL field, showing valid URL prefixes
  ///
  /// In en, this message translates to:
  /// **'External Slack message delivery service (optional, valid prefixes {prefixes})'**
  String externalSlackDeliveryUrlLabel(String prefixes);

  /// Validation error when the external delivery URL does not match an allowed prefix
  ///
  /// In en, this message translates to:
  /// **'You must choose a valid URL prefix'**
  String get invalidUrlPrefix;

  /// Tooltip on editable cells in the delivery headers table
  ///
  /// In en, this message translates to:
  /// **'Click to edit'**
  String get clickToEdit;

  /// Action button to reveal an encrypted value in the table
  ///
  /// In en, this message translates to:
  /// **'Show'**
  String get showAction;

  /// Action button to clear a value in the table (removes encryption flag)
  ///
  /// In en, this message translates to:
  /// **'Clear'**
  String get clearAction;

  /// Action button to decrypt an encrypted value in the table
  ///
  /// In en, this message translates to:
  /// **'Decrypt'**
  String get decryptAction;

  /// Action button to mark a value as encrypted in the table
  ///
  /// In en, this message translates to:
  /// **'Encrypt'**
  String get encryptAction;

  /// Button above the table to add a new row, where name is the key column header
  ///
  /// In en, this message translates to:
  /// **'Add {name}'**
  String addRowButton(String name);

  /// Column header label for the key column in the delivery headers table
  ///
  /// In en, this message translates to:
  /// **'Header'**
  String get headerColumnLabel;

  /// Column header label for the value column in the delivery headers table
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get valueColumnLabel;

  /// The 'thing' label for the delete dialog for an application
  ///
  /// In en, this message translates to:
  /// **'application \'{name}\''**
  String appThingLabel(String name);

  /// Snackbar after deleting an application
  ///
  /// In en, this message translates to:
  /// **'Application \'{name}\' deleted!'**
  String appDeleted(String name);

  /// Error when deleting an application fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t delete application {name}'**
  String appDeleteError(String name);

  /// Status text for an undelivered webhook
  ///
  /// In en, this message translates to:
  /// **'undelivered'**
  String get undelivered;

  /// Title of the webhook detail dialog
  ///
  /// In en, this message translates to:
  /// **'Webhook details'**
  String get webhookDetailsTitle;

  /// Tooltip on the info icon in the webhook table
  ///
  /// In en, this message translates to:
  /// **'View webhook details'**
  String get viewWebhookDetails;

  /// Checkbox label to enable JSON validation in the JSON editor
  ///
  /// In en, this message translates to:
  /// **'Enable JSON validation'**
  String get enableJsonValidation;

  /// Button to pretty-print JSON in the JSON editor
  ///
  /// In en, this message translates to:
  /// **'Format json'**
  String get formatJson;

  /// Label above the JSON text editor area
  ///
  /// In en, this message translates to:
  /// **'JSON Value'**
  String get jsonValue;

  /// Error message for HTTP 404
  ///
  /// In en, this message translates to:
  /// **'The requested resource was not found'**
  String get errorNotFound;

  /// Error message for HTTP 403
  ///
  /// In en, this message translates to:
  /// **'You do not have permission to access this resource'**
  String get errorForbidden;

  /// Error message for HTTP 500
  ///
  /// In en, this message translates to:
  /// **'An internal server error occurred'**
  String get errorInternalServer;

  /// Generic error message when data fails to load
  ///
  /// In en, this message translates to:
  /// **'An error occurred while loading the data'**
  String get errorLoadingData;

  /// Label above the portfolio selector in the drawer
  ///
  /// In en, this message translates to:
  /// **'Your current portfolio'**
  String get yourCurrentPortfolio;

  /// Hint text for the portfolio selector dropdown
  ///
  /// In en, this message translates to:
  /// **'Select portfolio'**
  String get selectPortfolio;

  /// Hint text for the application selector dropdown
  ///
  /// In en, this message translates to:
  /// **'Select application'**
  String get selectApplication;

  /// Label when a boolean feature flag is enabled
  ///
  /// In en, this message translates to:
  /// **'ON'**
  String get featureOn;

  /// Label when a boolean feature flag is disabled
  ///
  /// In en, this message translates to:
  /// **'OFF'**
  String get featureOff;

  /// Placeholder when a feature value has not been set
  ///
  /// In en, this message translates to:
  /// **'not set'**
  String get notSet;

  /// Checkbox label for retiring a feature value
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get retired;

  /// The 'thing' label for the delete dialog for a feature
  ///
  /// In en, this message translates to:
  /// **'feature \'{name}\''**
  String featureThingLabel(String name);

  /// Body text of the delete-feature confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'You need to make sure all your code is cleaned up and can deal without this feature!\n\nThe feature will be archived. You can restore it later by turning on \'Show archived\' in Filters.'**
  String get featureDeleteContent;

  /// Snackbar after deleting a feature
  ///
  /// In en, this message translates to:
  /// **'Feature \'{name}\' deleted!'**
  String featureDeleted(String name);

  /// Toolbar toggle to include archived features in the features table
  ///
  /// In en, this message translates to:
  /// **'Show archived'**
  String get showArchivedFeatures;

  /// Badge shown next to a feature that has been archived
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get archivedFeatureBadge;

  /// Tooltip on the archived badge showing when the feature was archived
  ///
  /// In en, this message translates to:
  /// **'Archived on {date}'**
  String archivedFeatureTooltip(String date);

  /// Menu action to restore (unarchive) a feature
  ///
  /// In en, this message translates to:
  /// **'Restore'**
  String get restore;

  /// Snackbar after restoring an archived feature
  ///
  /// In en, this message translates to:
  /// **'Feature \'{name}\' restored!'**
  String featureRestored(String name);

  /// Error when restoring a feature fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t restore feature {name}'**
  String featureRestoreError(String name);

  /// Error when restoring a feature fails because a live feature with the same name exists
  ///
  /// In en, this message translates to:
  /// **'A feature named \'{name}\' already exists. Rename or archive it before restoring this one.'**
  String featureRestoreNameCollision(String name);

  /// Body text of the restore-feature confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'This will restore the archived feature and make it active again across all environments.'**
  String get featureRestoreContent;

  /// Title of the restore-feature confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Restore feature \'{name}\'?'**
  String featureRestoreTitle(String name);

  /// Error when the user lacks permission for an operation
  ///
  /// In en, this message translates to:
  /// **'You don\'t have permissions to perform this operation'**
  String get noPermissionsForOperation;

  /// Error when deleting a feature fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t delete feature {name}'**
  String featureDeleteError(String name);

  /// Body text of the delete-feature-group confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Its strategy is deleted with it. Its features are kept. This can\'t be undone.'**
  String get featureGroupDeleteContent;

  /// Snackbar after deleting a feature group
  ///
  /// In en, this message translates to:
  /// **'Feature group \'{name}\' deleted!'**
  String featureGroupDeleted(String name);

  /// Error when deleting a feature group fails
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t delete feature group {name}'**
  String featureGroupDeleteError(String name);

  /// Message in the environment dropdown when none exist
  ///
  /// In en, this message translates to:
  /// **'No environments available'**
  String get noEnvironmentsAvailable;

  /// Hint text for the features dropdown in the feature groups editor
  ///
  /// In en, this message translates to:
  /// **'Select feature to add'**
  String get selectFeatureToAdd;

  /// Heading on setup page 1
  ///
  /// In en, this message translates to:
  /// **'Let\'s get this party started!'**
  String get setupWelcomeTitle;

  /// Subtitle on setup page 1 explaining the super admin role
  ///
  /// In en, this message translates to:
  /// **'Well done, FeatureHub is up and running.  You\'ll be the first \'Organization super admin\' of your FeatureHub account.'**
  String get setupWelcomeMessage;

  /// Divider label between SSO and local registration on setup page 1
  ///
  /// In en, this message translates to:
  /// **'or register by providing the details below'**
  String get setupOrRegisterBelow;

  /// Button label to advance to the next step
  ///
  /// In en, this message translates to:
  /// **'Next'**
  String get next;

  /// Heading on setup page 2
  ///
  /// In en, this message translates to:
  /// **'Set organization and a portfolio'**
  String get setupOrganizationTitle;

  /// Subtitle on setup page 2, explaining what a portfolio is for
  ///
  /// In en, this message translates to:
  /// **'Nice work. Next step, before we can add an application we need a \"Portfolio\" to give your applications a home.'**
  String get setupOrganizationMessage;

  /// Label of the organization name field on setup page 2
  ///
  /// In en, this message translates to:
  /// **'Organization Name'**
  String get setupOrganizationNameLabel;

  /// Hint in the organization name field on setup page 2
  ///
  /// In en, this message translates to:
  /// **'The name of your organization'**
  String get setupOrganizationNameHint;

  /// Validation message when the organization name is empty on setup page 2
  ///
  /// In en, this message translates to:
  /// **'Please enter your organization\'s name'**
  String get setupOrganizationNameRequired;

  /// Hint in the portfolio field on setup page 2
  ///
  /// In en, this message translates to:
  /// **'The name of your first grouping of applications'**
  String get setupPortfolioHint;

  /// Validation message when the portfolio is empty on setup page 2
  ///
  /// In en, this message translates to:
  /// **'Please enter the name of your first portfolio'**
  String get setupPortfolioRequired;

  /// Button label to go back to the previous step
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get back;

  /// Button label to send what has been entered
  ///
  /// In en, this message translates to:
  /// **'Submit'**
  String get submit;

  /// Tooltip of the rocket button in the app bar, which shows the application setup progress
  ///
  /// In en, this message translates to:
  /// **'Open quick setup'**
  String get openQuickSetup;

  /// Title of the final setup confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'All set!'**
  String get setupAllSet;

  /// Body of the final setup confirmation dialog
  ///
  /// In en, this message translates to:
  /// **'Next step is to create your first application and add some features. Your first environment called \"Production\" will be created by default. You can follow the \"Quick Setup\" helper by clicking the \"rocket\" icon on the right of the app bar to see your progress.'**
  String get setupNextStepsMessage;

  /// Title of the quick-setup progress stepper panel
  ///
  /// In en, this message translates to:
  /// **'Application setup progress'**
  String get stepperTitle;

  /// Step 1 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Create application'**
  String get stepCreateApplication;

  /// Helper text under the application dropdown in step 1
  ///
  /// In en, this message translates to:
  /// **'Select application or create a new one by following the link below'**
  String get stepSelectApplicationHint;

  /// Link button in stepper step 1
  ///
  /// In en, this message translates to:
  /// **'Go to Applications'**
  String get goToApplications;

  /// Step 2 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Create team group'**
  String get stepCreateTeamGroup;

  /// Helper text in stepper step 2
  ///
  /// In en, this message translates to:
  /// **'Groups are portfolio-wide, we recommend creating application specific groups eg \"MyApp developers\"'**
  String get stepCreateTeamGroupHint;

  /// Link button in stepper step 2
  ///
  /// In en, this message translates to:
  /// **'Go to Groups'**
  String get goToGroups;

  /// Step 3 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Create service account'**
  String get stepCreateServiceAccount;

  /// Helper text in stepper step 3
  ///
  /// In en, this message translates to:
  /// **'Service accounts are portfolio-wide, we recommend creating at least two service accounts specific to an application, e.g. \"SA-MyApp-Prod\" and \"SA-MyApp-Non-Prod\"'**
  String get stepCreateServiceAccountHint;

  /// Link button in stepper step 3
  ///
  /// In en, this message translates to:
  /// **'Go to Service Accounts'**
  String get goToServiceAccounts;

  /// Step 4 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Create environment'**
  String get stepCreateEnvironment;

  /// Helper text in stepper step 4
  ///
  /// In en, this message translates to:
  /// **'Create an environment for selected application, e.g. \"test\", \"dev\", \"prod\"'**
  String get stepCreateEnvironmentHint;

  /// Link button in stepper step 4
  ///
  /// In en, this message translates to:
  /// **'Go to Environments'**
  String get goToEnvironments;

  /// Step 5 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Give access to groups'**
  String get stepGiveAccessToGroups;

  /// Helper text in stepper step 5
  ///
  /// In en, this message translates to:
  /// **'Assign an application environment level permissions to a group of users'**
  String get stepGiveAccessToGroupsHint;

  /// Link button in stepper step 5
  ///
  /// In en, this message translates to:
  /// **'Go to Group Permissions'**
  String get goToGroupPermissions;

  /// Step 6 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Give access to service account'**
  String get stepGiveAccessToServiceAccount;

  /// Helper text in stepper step 6
  ///
  /// In en, this message translates to:
  /// **'Assign an application environment level permissions to a service account'**
  String get stepGiveAccessToServiceAccountHint;

  /// Link button in stepper step 6
  ///
  /// In en, this message translates to:
  /// **'Go to SA Permissions'**
  String get goToSAPermissions;

  /// Step 7 title in the setup stepper
  ///
  /// In en, this message translates to:
  /// **'Create a feature'**
  String get stepCreateFeature;

  /// Helper text in stepper step 7
  ///
  /// In en, this message translates to:
  /// **'Create a feature for an application'**
  String get stepCreateFeatureHint;

  /// Link button in stepper step 7
  ///
  /// In en, this message translates to:
  /// **'Go to Features'**
  String get goToFeatures;

  /// Chip label for the site-wide admin group in the portfolio group selector
  ///
  /// In en, this message translates to:
  /// **'FeatureHub Administrators'**
  String get featureHubAdministrators;

  /// Label on the portfolio dropdown in the portfolio group selector
  ///
  /// In en, this message translates to:
  /// **'Portfolio'**
  String get portfolioLabel;

  /// Badge between strategy attribute rules indicating logical AND
  ///
  /// In en, this message translates to:
  /// **'AND'**
  String get andOperator;

  /// Snackbar after a system config section is saved
  ///
  /// In en, this message translates to:
  /// **'{section} was successfully updated'**
  String systemConfigUpdated(String section);

  /// Snackbar when saving system config with no changes
  ///
  /// In en, this message translates to:
  /// **'No updates for {section} found'**
  String systemConfigNoUpdates(String section);

  /// Error message when saving system config fails
  ///
  /// In en, this message translates to:
  /// **'Unable to save updates'**
  String get unableToSaveUpdates;

  /// Button to reveal an encrypted text field value
  ///
  /// In en, this message translates to:
  /// **'Show value'**
  String get showValue;

  /// Validation: strategy name exceeds max length
  ///
  /// In en, this message translates to:
  /// **'Strategy name is too long'**
  String get strategyNameTooLong;

  /// Validation: strategy has no attribute rules
  ///
  /// In en, this message translates to:
  /// **'You have not provided any rules to match against, please add a rule'**
  String get strategyEmptyMatchCriteria;

  /// Validation: strategy percentage is negative
  ///
  /// In en, this message translates to:
  /// **'Percentage cannot be a negative number'**
  String get strategyNegativePercentage;

  /// Validation: total strategy percentage exceeds 100%
  ///
  /// In en, this message translates to:
  /// **'The total percentage value across all strategies is above 100%, please decrease the percentage rule'**
  String get strategyPercentageOver100;

  /// Validation: array attribute rule has no values
  ///
  /// In en, this message translates to:
  /// **'Please provide at least one value for this rule'**
  String get strategyArrayAttributeNoValues;

  /// Validation: a country, device, platform or boolean rule has a value that isn't one of the choices, typed while it was another kind of rule
  ///
  /// In en, this message translates to:
  /// **'This rule has a value that isn\'t in its list. Remove it, and select from the list instead.'**
  String get strategyAttrInvalidWellKnownEnum;

  /// Validation: a boolean rule has both values. One is selected in the list, and the other is shown below it with a button to remove it
  ///
  /// In en, this message translates to:
  /// **'This rule has both true and false, and can only have one. Remove the one below the list, or select it instead.'**
  String get strategyAttrBooleanBothValues;

  /// Validation: attribute rule is missing a value
  ///
  /// In en, this message translates to:
  /// **'Please provide a value for this rule'**
  String get strategyAttrMissingValue;

  /// Suffix on a condition in the strategy rule editor that can never match the rule's value type (shown only for a rule saved with one)
  ///
  /// In en, this message translates to:
  /// **'never matches'**
  String get strategyConditionNeverMatches;

  /// Validation: the rule's condition can never match its value type (rollout strategy specification 2.0.0)
  ///
  /// In en, this message translates to:
  /// **'This condition never matches this type of value, so the rule switches nothing on. Choose another condition.'**
  String get strategyAttrConditionalNeverMatches;

  /// Validation: a regular expression in a rule is invalid, too long, or could take exponential time
  ///
  /// In en, this message translates to:
  /// **'This regular expression isn\'t valid JavaScript, which is how FeatureHub reads it (so no (?i) or a++), or could take too long to check, which would slow down every application using the feature (for example a repeated group like (a+)+, or alternatives like (a|aa)+). Simplify it, and keep it under 1000 characters.'**
  String get strategyAttrValUnsafeRegex;

  /// Banner in the strategy editor when a saved strategy no longer passes validation
  ///
  /// In en, this message translates to:
  /// **'This strategy was saved with rules that are no longer valid (shown below). It can\'t be updated until they are fixed.'**
  String get strategySavedInvalid;

  /// Tooltip on the warning icon shown beside a saved strategy that no longer passes validation
  ///
  /// In en, this message translates to:
  /// **'This strategy has a rule that can never match (a condition that never matches its value type, or an IPv6 address). It can\'t be updated until the rule is fixed.'**
  String get strategyInvalidCantUpdate;

  /// Validation: attribute rule has no condition selected
  ///
  /// In en, this message translates to:
  /// **'Please select a matching condition for this rule'**
  String get strategyAttrMissingConditional;

  /// Validation: custom attribute rule has no field name
  ///
  /// In en, this message translates to:
  /// **'Please enter the rule name'**
  String get strategyAttrMissingFieldName;

  /// Validation: attribute rule has no field type selected
  ///
  /// In en, this message translates to:
  /// **'Please select a value type for this rule'**
  String get strategyAttrMissingFieldType;

  /// Validation: attribute value is not a valid semantic version
  ///
  /// In en, this message translates to:
  /// **'Please provide a valid semantic version'**
  String get strategyAttrValNotSemanticVersion;

  /// Validation: attribute value is not a valid number
  ///
  /// In en, this message translates to:
  /// **'Please provide a valid number'**
  String get strategyAttrValNotNumber;

  /// Validation: attribute value is not a valid date
  ///
  /// In en, this message translates to:
  /// **'Please provide a valid date in YYYY-MM-DD format'**
  String get strategyAttrValNotDate;

  /// Validation: attribute value is not a valid datetime
  ///
  /// In en, this message translates to:
  /// **'Please provide a valid date and time in YYYY-MM-DDTHH:MM:SS format'**
  String get strategyAttrValNotDateTime;

  /// Validation: attribute value is not a valid IP/CIDR
  ///
  /// In en, this message translates to:
  /// **'Please provide a valid IPv4 address or CIDR block (IPv6 addresses never match)'**
  String get strategyAttrValNotCidr;

  /// Validation: unknown strategy error
  ///
  /// In en, this message translates to:
  /// **'There was an unknown strategy validation error'**
  String get strategyAttrUnknownFailure;

  /// Label for the default (no-name) strategy card
  ///
  /// In en, this message translates to:
  /// **'default'**
  String get strategyDefault;

  /// Display label for the Country well-known attribute in strategy editor
  ///
  /// In en, this message translates to:
  /// **'Country'**
  String get wellKnownCountry;

  /// Display label for the Device well-known attribute in strategy editor
  ///
  /// In en, this message translates to:
  /// **'Device'**
  String get wellKnownDevice;

  /// Display label for the Platform well-known attribute in strategy editor
  ///
  /// In en, this message translates to:
  /// **'Platform'**
  String get wellKnownPlatform;

  /// Display label for the Version well-known attribute in strategy editor
  ///
  /// In en, this message translates to:
  /// **'Version'**
  String get wellKnownVersion;

  /// Display label for the User Key well-known attribute in strategy editor
  ///
  /// In en, this message translates to:
  /// **'User Key'**
  String get wellKnownUserKey;

  /// Tooltip line indicating a user-key rule is applied
  ///
  /// In en, this message translates to:
  /// **'User key'**
  String get tooltipUserKey;

  /// Tooltip line indicating a country rule is applied
  ///
  /// In en, this message translates to:
  /// **'Country'**
  String get tooltipCountry;

  /// Tooltip line indicating a platform rule is applied
  ///
  /// In en, this message translates to:
  /// **'Platform'**
  String get tooltipPlatform;

  /// Tooltip line indicating a device rule is applied
  ///
  /// In en, this message translates to:
  /// **'Device'**
  String get tooltipDevice;

  /// Tooltip line indicating a version rule is applied
  ///
  /// In en, this message translates to:
  /// **'Version'**
  String get tooltipVersion;

  /// Tooltip line indicating a custom attribute rule is applied
  ///
  /// In en, this message translates to:
  /// **'Custom'**
  String get tooltipCustom;

  /// Badge in the strategy hover card for a strategy defined on the feature value itself
  ///
  /// In en, this message translates to:
  /// **'Inline Strategy'**
  String get tooltipFeatureStrategy;

  /// Label for the percentage rollout section in the strategy hover card
  ///
  /// In en, this message translates to:
  /// **'Rollout'**
  String get tooltipRollout;

  /// Note in the strategy hover card when a shared strategy's percentage is overridden for this feature value
  ///
  /// In en, this message translates to:
  /// **'Overridden for this feature'**
  String get tooltipPercentageOverridden;

  /// Header for the list of targeting rules in the strategy hover card
  ///
  /// In en, this message translates to:
  /// **'Rules (all must match)'**
  String get tooltipRulesAllMatch;

  /// Shown in the strategy hover card when a strategy has no percentage and no rules
  ///
  /// In en, this message translates to:
  /// **'No targeting rules'**
  String get tooltipNoRules;

  /// Shown in the strategy hover card when the shared strategy definition could not be loaded
  ///
  /// In en, this message translates to:
  /// **'Rule details unavailable'**
  String get tooltipRulesUnavailable;

  /// Shown in the strategy hover card while the strategy definition is still being fetched
  ///
  /// In en, this message translates to:
  /// **'Loading rule details…'**
  String get tooltipRulesLoading;

  /// Banner shown in the feature value side sheet when there are unsaved changes
  ///
  /// In en, this message translates to:
  /// **'You have unsaved changes, save?'**
  String get unsavedChanges;

  /// Snackbar after saving a feature value
  ///
  /// In en, this message translates to:
  /// **'Feature {feature} in the environment {environment} has been updated!'**
  String featureValueUpdated(String feature, String environment);

  /// Section label above the default strategy card in the feature value editor
  ///
  /// In en, this message translates to:
  /// **'Default value'**
  String get defaultValue;

  /// Label preceding the inline percentage-override input field on a shared-strategy card, e.g. 'rollout at [ 50 ] %'
  ///
  /// In en, this message translates to:
  /// **'rollout at'**
  String get percentageOverrideRolloutAt;

  /// Percent sign shown after the inline percentage-override input field on a shared-strategy card
  ///
  /// In en, this message translates to:
  /// **'%'**
  String get percentageOverridePercentSign;

  /// Section label for the retire feature value checkbox
  ///
  /// In en, this message translates to:
  /// **'Retired status'**
  String get retiredStatus;

  /// Info tooltip explaining the retired feature status
  ///
  /// In en, this message translates to:
  /// **'When feature flag is not needed any longer in your application, and ready to be removed, you can first \'retire\' this feature in a given environment to test how your application behaves. This means that the feature won\'t be visible by the SDKs, imitating the \'deleted\' state. You can uncheck the box to \'un-retire\' a feature if you change your mind as this operation is reversible. Both need the \'Retire\' permission in the environment. Once you retire feature values across all the environments and test that your application behaves as expected, you can delete your entire feature.'**
  String get retiredStatusInfo;

  /// Button to expand the feature value change history
  ///
  /// In en, this message translates to:
  /// **'Show history'**
  String get showHistory;

  /// Column header for the locked column in the feature value history table
  ///
  /// In en, this message translates to:
  /// **'Locked'**
  String get historyColumnLocked;

  /// Tooltip label on group strategy cells in the feature value table
  ///
  /// In en, this message translates to:
  /// **'Group Strategy'**
  String get groupStrategyTooltip;

  /// Tooltip label on application strategy cells in the feature value table
  ///
  /// In en, this message translates to:
  /// **'Application Strategy'**
  String get applicationStrategyTooltip;

  /// Tooltip label on portfolio strategy cells in the feature value table
  ///
  /// In en, this message translates to:
  /// **'Portfolio Strategy'**
  String get portfolioStrategyTooltip;

  /// Section label for the lock/unlock switch in the feature value side sheet
  ///
  /// In en, this message translates to:
  /// **'Locked status'**
  String get lockedStatus;

  /// Info tooltip explaining the locked status feature
  ///
  /// In en, this message translates to:
  /// **'Locking mechanism provides an additional safety for feature changes when deploying incomplete code to production. Locked status prevents any changes to default value, strategies, strategy values and \'retired\' status. Typically, developers keep features locked to indicate they are not ready to be turned on for testers, product owners, customers and other stakeholders.'**
  String get lockedStatusInfo;

  /// Tooltip on the lock button when feature is currently locked
  ///
  /// In en, this message translates to:
  /// **'Click to unlock'**
  String get clickToUnlock;

  /// Tooltip on the lock button when feature is currently unlocked
  ///
  /// In en, this message translates to:
  /// **'Click to lock'**
  String get clickToLock;

  /// Status label shown when a feature value is locked
  ///
  /// In en, this message translates to:
  /// **'Feature is locked and cannot be changed'**
  String get featureIsLocked;

  /// Status label shown when a feature value is unlocked
  ///
  /// In en, this message translates to:
  /// **'Feature is unlocked and can be changed'**
  String get featureIsUnlocked;

  /// Column header for the features name column in the dashboard table
  ///
  /// In en, this message translates to:
  /// **'Features'**
  String get featuresColumnHeader;

  /// Placeholder shown when no features match the current filter
  ///
  /// In en, this message translates to:
  /// **'No features to display'**
  String get noFeaturesToDisplay;

  /// Message shown when the feature table has no environment columns
  ///
  /// In en, this message translates to:
  /// **'Either there are no environments defined for this application or you don\'t have permissions to access any of them'**
  String get noEnvironmentsForApp;

  /// Link button to navigate to the app environments settings tab
  ///
  /// In en, this message translates to:
  /// **'Go to environments settings'**
  String get goToEnvironmentsSettings;

  /// Message shown when the selected application has no features
  ///
  /// In en, this message translates to:
  /// **'There are no features defined for this application'**
  String get noFeaturesForApp;

  /// Checkbox label to grant a user organisation-wide super admin rights
  ///
  /// In en, this message translates to:
  /// **'Set this user as organization super admin'**
  String get setAsOrgSuperAdmin;

  /// Tooltip on the copy-to-clipboard icon in the feature name cell
  ///
  /// In en, this message translates to:
  /// **'Copy feature key to clipboard'**
  String get copyFeatureKeyToClipboard;

  /// Popup menu item to edit a feature's details
  ///
  /// In en, this message translates to:
  /// **'Edit details'**
  String get editDetails;

  /// Popup menu item to view a feature's details (read-only)
  ///
  /// In en, this message translates to:
  /// **'View details'**
  String get viewDetails;

  /// Popup menu item to edit a feature's metadata
  ///
  /// In en, this message translates to:
  /// **'Edit metadata'**
  String get editMetadata;

  /// Popup menu item to view a feature's metadata (read-only)
  ///
  /// In en, this message translates to:
  /// **'View metadata'**
  String get viewMetadata;

  /// Popup menu item to navigate to the feature group management page
  ///
  /// In en, this message translates to:
  /// **'Manage Group'**
  String get manageGroup;

  /// Label for the strategy status in the feature group card
  ///
  /// In en, this message translates to:
  /// **'Strategy'**
  String get strategy;

  /// Accessible name and tooltip of an edit icon button in a list row; name is what the row is
  ///
  /// In en, this message translates to:
  /// **'Edit {name}'**
  String editNamed(String name);

  /// Accessible name and tooltip of a delete icon button in a list row
  ///
  /// In en, this message translates to:
  /// **'Delete {name}'**
  String deleteNamed(String name);

  /// Accessible name and tooltip of an icon button that removes something from a list, without deleting it
  ///
  /// In en, this message translates to:
  /// **'Remove {name}'**
  String removeNamed(String name);

  /// Accessible name and tooltip of the button that opens the side menu
  ///
  /// In en, this message translates to:
  /// **'Open menu'**
  String get openMenu;

  /// Accessible name and tooltip of the button that closes the side menu
  ///
  /// In en, this message translates to:
  /// **'Close menu'**
  String get closeMenu;

  /// Accessible name and tooltip of the button that clears a search field
  ///
  /// In en, this message translates to:
  /// **'Clear search'**
  String get clearSearch;

  /// Accessible name and tooltip of the button that removes the percentage from a strategy
  ///
  /// In en, this message translates to:
  /// **'Remove percentage'**
  String get removePercentage;

  /// Title of the message that covers the page when it is too old for the upgraded server
  ///
  /// In en, this message translates to:
  /// **'FeatureHub has been upgraded'**
  String get adminUiReloadTitle;

  /// No description provided for @adminUiReloadMessage.
  ///
  /// In en, this message translates to:
  /// **'Reload this page to keep working. Anything you haven\'t saved will be lost, so make a note of it first.'**
  String get adminUiReloadMessage;

  /// No description provided for @adminUiReloadButton.
  ///
  /// In en, this message translates to:
  /// **'Reload'**
  String get adminUiReloadButton;

  /// Title of the same message when the page has been reloaded and is still too old
  ///
  /// In en, this message translates to:
  /// **'This page is still out of date'**
  String get adminUiStillOldTitle;

  /// No description provided for @adminUiStillOldMessage.
  ///
  /// In en, this message translates to:
  /// **'The upgrade may still be in progress. Try again in a few minutes. If this keeps happening, ask your administrator to upgrade the FeatureHub Admin UI.'**
  String get adminUiStillOldMessage;

  /// Name of the pages listing personal access tokens
  ///
  /// In en, this message translates to:
  /// **'Access tokens'**
  String get accessTokens;

  /// Introduction of the page of the signed-in person's own tokens
  ///
  /// In en, this message translates to:
  /// **'Personal access tokens let a script, a CLI or another tool use FeatureHub as you, without your password. A token can never do more than you can.'**
  String get accessTokensDescription;

  /// Shown in place of the create button
  ///
  /// In en, this message translates to:
  /// **'Your organization has turned personal access tokens off, so none can be created and existing ones don\'t work.'**
  String get accessTokensTurnedOff;

  /// Shown in place of the create button
  ///
  /// In en, this message translates to:
  /// **'You aren\'t in any group, so a token would have no access. Ask an administrator to add you to one.'**
  String get accessTokensNeedGroup;

  /// Button and dialog title
  ///
  /// In en, this message translates to:
  /// **'Create access token'**
  String get createAccessToken;

  /// Shown in place of an empty table
  ///
  /// In en, this message translates to:
  /// **'You have no access tokens.'**
  String get noAccessTokens;

  /// Shown in place of an empty table
  ///
  /// In en, this message translates to:
  /// **'This person has no active access tokens.'**
  String get noAccessTokensForPerson;

  /// Checkbox label
  ///
  /// In en, this message translates to:
  /// **'Show expired and revoked tokens'**
  String get showEndedTokens;

  /// Field label and column header
  ///
  /// In en, this message translates to:
  /// **'Token name'**
  String get tokenNameLabel;

  /// Help under the name field
  ///
  /// In en, this message translates to:
  /// **'What it is for, such as the tool or machine that will use it'**
  String get tokenNameHelp;

  /// Validation message
  ///
  /// In en, this message translates to:
  /// **'Give the token a name'**
  String get tokenNameRequired;

  /// What a token may do: column header and section title
  ///
  /// In en, this message translates to:
  /// **'Scopes'**
  String get tokenScopes;

  /// Column header
  ///
  /// In en, this message translates to:
  /// **'Created'**
  String get tokenCreated;

  /// Column header and field label
  ///
  /// In en, this message translates to:
  /// **'Expires'**
  String get tokenExpires;

  /// Column header
  ///
  /// In en, this message translates to:
  /// **'Last used'**
  String get tokenLastUsed;

  /// In the last used column
  ///
  /// In en, this message translates to:
  /// **'Never'**
  String get tokenNeverUsed;

  /// Tooltip of the warning icon
  ///
  /// In en, this message translates to:
  /// **'Expires within a week'**
  String get tokenExpiresSoon;

  /// In the expires column
  ///
  /// In en, this message translates to:
  /// **'Expired {time}'**
  String tokenExpiredOn(String time);

  /// In the expires column
  ///
  /// In en, this message translates to:
  /// **'Revoked {time}'**
  String tokenRevokedOn(String time);

  /// How long until a new token expires
  ///
  /// In en, this message translates to:
  /// **'In {days} days'**
  String inDays(int days);

  /// A ready-made choice of scopes
  ///
  /// In en, this message translates to:
  /// **'Read only'**
  String get scopePresetReadOnly;

  /// A ready-made choice of scopes: change features and their values
  ///
  /// In en, this message translates to:
  /// **'Features'**
  String get scopePresetFeatures;

  /// Any other choice of scopes: the ones ticked
  ///
  /// In en, this message translates to:
  /// **'Limited'**
  String get scopePresetLimited;

  /// A ready-made choice of scopes: everything the person may do
  ///
  /// In en, this message translates to:
  /// **'Full'**
  String get scopePresetFull;

  /// Shown in place of a scope's description
  ///
  /// In en, this message translates to:
  /// **'Your organization doesn\'t allow tokens with this scope.'**
  String get scopeNotAllowed;

  /// Error in the create dialog
  ///
  /// In en, this message translates to:
  /// **'The token couldn\'t be created. Please try again.'**
  String get unableToCreateToken;

  /// Title of the dialog showing a new token
  ///
  /// In en, this message translates to:
  /// **'Access token \'{name}\' created'**
  String accessTokenCreated(String name);

  /// Label above the server address a tool needs
  ///
  /// In en, this message translates to:
  /// **'Use it with this address'**
  String get accessTokenBaseUrl;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Revoke'**
  String get revoke;

  /// Accessible name and tooltip of a row's revoke button
  ///
  /// In en, this message translates to:
  /// **'Revoke {name}'**
  String revokeNamed(String name);

  /// Title of the confirmation
  ///
  /// In en, this message translates to:
  /// **'Revoke \'{name}\'?'**
  String revokeTokenTitle(String name);

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Revoke all'**
  String get revokeAllTokens;

  /// Title of the confirmation
  ///
  /// In en, this message translates to:
  /// **'Revoke all of {name}\'s access tokens?'**
  String revokeAllTokensTitle(String name);

  /// Content of the confirmation
  ///
  /// In en, this message translates to:
  /// **'Anything using it stops working straight away. This can\'t be undone.'**
  String get revokeTokenWarning;

  /// Message after revoking one or all tokens
  ///
  /// In en, this message translates to:
  /// **'Access revoked'**
  String get tokenRevoked;

  /// Title of the superusers' page
  ///
  /// In en, this message translates to:
  /// **'Organization access tokens'**
  String get organizationAccessTokens;

  /// Introduction of the superusers' page
  ///
  /// In en, this message translates to:
  /// **'Everyone\'s active personal access tokens. A token\'s value can\'t be seen here.'**
  String get organizationAccessTokensDescription;

  /// Checkbox label
  ///
  /// In en, this message translates to:
  /// **'Only those expiring within {days} days'**
  String onlyTokensExpiringSoon(int days);

  /// Shown in place of an empty list
  ///
  /// In en, this message translates to:
  /// **'There are no active access tokens to show.'**
  String get noOrganizationAccessTokens;

  /// Tooltip
  ///
  /// In en, this message translates to:
  /// **'Previous page'**
  String get previousPage;

  /// Tooltip
  ///
  /// In en, this message translates to:
  /// **'Next page'**
  String get nextPage;

  /// Between the previous and next page buttons
  ///
  /// In en, this message translates to:
  /// **'Page {page} of {pages}'**
  String pageOf(int page, int pages);

  /// Name of the page of the signed-in person's own AI agent (MCP) connections
  ///
  /// In en, this message translates to:
  /// **'AI agents'**
  String get mcpConnections;

  /// Introduction of the person's own connections page
  ///
  /// In en, this message translates to:
  /// **'AI agents, including assistants such as Claude and ChatGPT and coding tools such as Claude Code and Cursor, can connect to FeatureHub through MCP and act as you, with no more access than you have. Add this address to your agent as a connector; it asks you to sign in and approve it. These are your connections: disconnect any you no longer use.'**
  String get mcpConnectionsDescription;

  /// Before the MCP address
  ///
  /// In en, this message translates to:
  /// **'Address to connect to:'**
  String get mcpAddress;

  /// Name of the superuser page listing everyone's live AI agent connections
  ///
  /// In en, this message translates to:
  /// **'AI agent connections'**
  String get mcpOrganizationConnections;

  /// Introduction of the superuser page
  ///
  /// In en, this message translates to:
  /// **'Every AI agent connected to FeatureHub at the moment, and whose it is. Disconnecting one ends it straight away; the person can connect again if they still may.'**
  String get mcpOrganizationConnectionsDescription;

  /// Shown instead of an empty table
  ///
  /// In en, this message translates to:
  /// **'No AI agents are connected.'**
  String get mcpNoConnections;

  /// Column: the agent's name and where it sends its sign-in
  ///
  /// In en, this message translates to:
  /// **'Agent'**
  String get mcpAgent;

  /// Column: whose connection it is
  ///
  /// In en, this message translates to:
  /// **'Person'**
  String get mcpPerson;

  /// Column: read only, or read and change
  ///
  /// In en, this message translates to:
  /// **'Access'**
  String get mcpAccess;

  /// Column: when it connected
  ///
  /// In en, this message translates to:
  /// **'Connected'**
  String get mcpConnected;

  /// Column: when the person must sign in again, or when it ended
  ///
  /// In en, this message translates to:
  /// **'Ends'**
  String get mcpEnds;

  /// An agent's name when it is only what the agent calls itself
  ///
  /// In en, this message translates to:
  /// **'{name} (name not verified)'**
  String mcpNameUnverified(String name);

  /// Under an agent's name when its sign-in doesn't go back to a verified https site
  ///
  /// In en, this message translates to:
  /// **'(site not verified)'**
  String get mcpUnverified;

  /// An access level
  ///
  /// In en, this message translates to:
  /// **'Read only'**
  String get mcpReadOnly;

  /// An access level
  ///
  /// In en, this message translates to:
  /// **'Read and change'**
  String get mcpReadAndChange;

  /// In the ends column
  ///
  /// In en, this message translates to:
  /// **'Ended {time}: {reason}'**
  String mcpEndedOn(String time, String reason);

  /// Why a connection ended
  ///
  /// In en, this message translates to:
  /// **'disconnected'**
  String get mcpEndDisconnected;

  /// Why a connection ended
  ///
  /// In en, this message translates to:
  /// **'expired'**
  String get mcpEndExpired;

  /// Why a connection ended: settings or groups changed
  ///
  /// In en, this message translates to:
  /// **'no longer allowed'**
  String get mcpEndPolicy;

  /// Why a connection ended
  ///
  /// In en, this message translates to:
  /// **'person deactivated'**
  String get mcpEndUserDisabled;

  /// Why a connection ended: an old refresh token was used, so it may have been stolen
  ///
  /// In en, this message translates to:
  /// **'token reused'**
  String get mcpEndRefreshReused;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Disconnect'**
  String get mcpDisconnect;

  /// Tooltip of a row's button and title of the confirmation
  ///
  /// In en, this message translates to:
  /// **'Disconnect {name}?'**
  String mcpDisconnectNamed(String name);

  /// Confirmation text
  ///
  /// In en, this message translates to:
  /// **'The agent is refused from its next request, and must be connected again to be used.'**
  String get mcpDisconnectWarning;

  /// Snackbar
  ///
  /// In en, this message translates to:
  /// **'Disconnected'**
  String get mcpDisconnected;

  /// System configuration section
  ///
  /// In en, this message translates to:
  /// **'AI agents (MCP)'**
  String get mcpConfigurationTitle;

  /// System configuration section subtitle
  ///
  /// In en, this message translates to:
  /// **'Who may connect AI agents, which ones, and what they may do'**
  String get mcpConfigurationSubtitle;

  /// Setting
  ///
  /// In en, this message translates to:
  /// **'Who may connect an AI agent'**
  String get mcpWhoMayConnect;

  /// A choice of who may connect
  ///
  /// In en, this message translates to:
  /// **'Nobody'**
  String get mcpAccessNone;

  /// A choice of who may connect
  ///
  /// In en, this message translates to:
  /// **'Everyone'**
  String get mcpAccessEveryone;

  /// A choice of who may connect
  ///
  /// In en, this message translates to:
  /// **'Members of chosen groups'**
  String get mcpAccessGroups;

  /// Setting: an ISO-8601 duration
  ///
  /// In en, this message translates to:
  /// **'People sign in again after'**
  String get mcpSessionLength;

  /// Setting: an ISO-8601 duration
  ///
  /// In en, this message translates to:
  /// **'Each access token lasts'**
  String get mcpAccessTokenLength;

  /// Setting
  ///
  /// In en, this message translates to:
  /// **'Which AI agents may connect'**
  String get mcpWhichAgents;

  /// A choice of which agents
  ///
  /// In en, this message translates to:
  /// **'Any'**
  String get mcpClientsAny;

  /// A choice of which agents
  ///
  /// In en, this message translates to:
  /// **'Only those listed'**
  String get mcpClientsAllowlist;

  /// Heading of the section on who may connect an AI agent
  ///
  /// In en, this message translates to:
  /// **'Who may connect'**
  String get mcpWhoMayConnectTitle;

  /// Explains whose access an AI agent has
  ///
  /// In en, this message translates to:
  /// **'An agent acts as the person who connects it, and never with more access than they have.'**
  String get mcpWhoMayConnectHelp;

  /// Shown while nobody may connect an AI agent
  ///
  /// In en, this message translates to:
  /// **'AI agents can\'t connect. Choose who may connect to set what agents can do. Any choices you made before are kept.'**
  String get mcpAccessNoneHelp;

  /// Shown while everyone may connect an AI agent
  ///
  /// In en, this message translates to:
  /// **'Anyone who can sign in to FeatureHub may connect an agent.'**
  String get mcpAccessEveryoneHelp;

  /// Hint of the list that adds a group whose members may connect
  ///
  /// In en, this message translates to:
  /// **'Add a group'**
  String get mcpAddAGroup;

  /// Heading of the section on what AI agents can do
  ///
  /// In en, this message translates to:
  /// **'What agents can do'**
  String get mcpWhatTheyCanDo;

  /// Explains what AI agents can do
  ///
  /// In en, this message translates to:
  /// **'The most any agent may do. People still need permission themselves, and each environment\'s policy says whether agents can make changes in it. Changes also apply to agents already connected.'**
  String get mcpWhatTheyCanDoHelp;

  /// What every connected AI agent can do: read
  ///
  /// In en, this message translates to:
  /// **'Look things up'**
  String get mcpLookThingsUp;

  /// Help under looking things up
  ///
  /// In en, this message translates to:
  /// **'Every agent can do this, and only sees what the person can see in FeatureHub.'**
  String get mcpLookThingsUpHelp;

  /// Beside something AI agents can always do
  ///
  /// In en, this message translates to:
  /// **'Always on'**
  String get mcpAlwaysOn;

  /// Opens the list of what AI agents can read
  ///
  /// In en, this message translates to:
  /// **'What this includes'**
  String get mcpLookThingsUpIncludes;

  /// One of the things AI agents can read
  ///
  /// In en, this message translates to:
  /// **'Portfolios, applications, environments and features'**
  String get mcpReadsStructure;

  /// One of the things AI agents can read
  ///
  /// In en, this message translates to:
  /// **'A feature\'s value and strategies in each environment'**
  String get mcpReadsValues;

  /// One of the things AI agents can read
  ///
  /// In en, this message translates to:
  /// **'Who changed a feature\'s value, and when'**
  String get mcpReadsHistory;

  /// One of the things AI agents can read
  ///
  /// In en, this message translates to:
  /// **'What the person may do in an application'**
  String get mcpReadsPermissions;

  /// Turns every kind of change AI agents can make on or off
  ///
  /// In en, this message translates to:
  /// **'Make changes'**
  String get mcpMakeChanges;

  /// Help under making changes
  ///
  /// In en, this message translates to:
  /// **'Only for people whose agent has read and change access.'**
  String get mcpMakeChangesHelp;

  /// Every kind of change is on
  ///
  /// In en, this message translates to:
  /// **'All on'**
  String get mcpAllOn;

  /// No kind of change is on
  ///
  /// In en, this message translates to:
  /// **'All off'**
  String get mcpAllOff;

  /// How many kinds of change are on
  ///
  /// In en, this message translates to:
  /// **'{on} of {total} on'**
  String mcpSomeOn(int on, int total);

  /// Shown when every kind of change is off
  ///
  /// In en, this message translates to:
  /// **'Agents can\'t change anything, even with read and change access.'**
  String get mcpNoChanges;

  /// Heading for skills that change a feature in one environment
  ///
  /// In en, this message translates to:
  /// **'In one environment'**
  String get mcpSkillsInEnvironment;

  /// Heading for skills that change a feature everywhere in its application
  ///
  /// In en, this message translates to:
  /// **'Across an application'**
  String get mcpSkillsInApplication;

  /// A skill: setting a feature's value
  ///
  /// In en, this message translates to:
  /// **'Set feature values'**
  String get mcpSkillFeatureValues;

  /// Help under the feature values skill
  ///
  /// In en, this message translates to:
  /// **'Turn a feature on or off, or change its value. Locked values can\'t be changed.'**
  String get mcpSkillFeatureValuesHelp;

  /// A skill: retiring a feature
  ///
  /// In en, this message translates to:
  /// **'Retire features and bring them back'**
  String get mcpSkillRetireFeatures;

  /// Help under the retire features skill
  ///
  /// In en, this message translates to:
  /// **'Only in the chosen environment. The feature\'s value stays as it is.'**
  String get mcpSkillRetireFeaturesHelp;

  /// A skill: creating a feature
  ///
  /// In en, this message translates to:
  /// **'Create features'**
  String get mcpSkillCreateFeatures;

  /// Help under the create features skill
  ///
  /// In en, this message translates to:
  /// **'A new feature gets its starting value in every environment, production included.'**
  String get mcpSkillCreateFeaturesHelp;

  /// A skill: changing a feature's name or description
  ///
  /// In en, this message translates to:
  /// **'Edit feature names and descriptions'**
  String get mcpSkillFeatureDetails;

  /// Help under the feature details skill
  ///
  /// In en, this message translates to:
  /// **'Keys and types can\'t be changed.'**
  String get mcpSkillFeatureDetailsHelp;

  /// Heading of the section on which AI agents may connect
  ///
  /// In en, this message translates to:
  /// **'Which agents'**
  String get mcpWhichAgentsTitle;

  /// Explains which AI agents may connect
  ///
  /// In en, this message translates to:
  /// **'Allow any agent, or only ones you trust.'**
  String get mcpWhichAgentsHelp;

  /// Heading of the section on how long connections last
  ///
  /// In en, this message translates to:
  /// **'Signing in again'**
  String get mcpSigningIn;

  /// Explains how long connections last
  ///
  /// In en, this message translates to:
  /// **'A shorter time also applies to agents already connected.'**
  String get mcpSigningInHelp;

  /// The length of time a connection lasts can't be saved
  ///
  /// In en, this message translates to:
  /// **'Enter from 5 minutes to 30 days'**
  String get mcpSessionLengthInvalid;

  /// Opens settings few people need
  ///
  /// In en, this message translates to:
  /// **'Advanced'**
  String get mcpAdvanced;

  /// The length of time an access token lasts can't be saved
  ///
  /// In en, this message translates to:
  /// **'Enter from 5 minutes to 24 hours'**
  String get mcpAccessTokenLengthInvalid;

  /// Help under how long an access token lasts
  ///
  /// In en, this message translates to:
  /// **'Agents renew it by themselves.'**
  String get mcpAccessTokenHelp;

  /// A unit of time
  ///
  /// In en, this message translates to:
  /// **'minutes'**
  String get mcpMinutes;

  /// A unit of time
  ///
  /// In en, this message translates to:
  /// **'hours'**
  String get mcpHours;

  /// A unit of time
  ///
  /// In en, this message translates to:
  /// **'days'**
  String get mcpDays;

  /// Undoes changes that haven't been saved
  ///
  /// In en, this message translates to:
  /// **'Discard'**
  String get mcpDiscard;

  /// Beside the save button
  ///
  /// In en, this message translates to:
  /// **'You have unsaved changes'**
  String get mcpUnsavedChanges;

  /// Beside the save button
  ///
  /// In en, this message translates to:
  /// **'No unsaved changes'**
  String get mcpNoUnsavedChanges;

  /// Setting
  ///
  /// In en, this message translates to:
  /// **'Allowed agents'**
  String get mcpAllowedClients;

  /// Help under the allowed agents
  ///
  /// In en, this message translates to:
  /// **'One per line: the site an agent signs in through (such as claude.ai), or the https address of its metadata document'**
  String get mcpAllowedClientsHelp;

  /// Setting: a switch shown with the allowed agents
  ///
  /// In en, this message translates to:
  /// **'Also allow agents on people\'s own computers'**
  String get mcpAllowLocalClients;

  /// Help under the switch
  ///
  /// In en, this message translates to:
  /// **'Desktop and editor agents that receive access at localhost or a loopback address, such as Claude Code. FeatureHub can\'t confirm which program these are, so they can\'t be listed one by one. App links are trusted below.'**
  String get mcpAllowLocalClientsHelp;

  /// Setting: the app-link schemes (such as cursor) whose links may receive access
  ///
  /// In en, this message translates to:
  /// **'Trusted app links'**
  String get mcpTrustedAppSchemes;

  /// Help under the trusted app links
  ///
  /// In en, this message translates to:
  /// **'One per line: the scheme of an app link that may receive access, such as cursor. FeatureHub can\'t confirm which app opens a link, and a browser\'s own links (such as x-safari-https or googlechromes) pass access on to a website, so only list apps you trust.'**
  String get mcpTrustedAppSchemesHelp;

  /// Shown when a trusted app link isn't a scheme
  ///
  /// In en, this message translates to:
  /// **'Each line must be an app link\'s scheme alone, such as cursor: not http or https'**
  String get mcpTrustedAppSchemesInvalid;

  /// A skill: setting the value a strategy serves
  ///
  /// In en, this message translates to:
  /// **'Set the value a strategy serves'**
  String get mcpSkillStrategyValues;

  /// Help under the strategy values skill
  ///
  /// In en, this message translates to:
  /// **'Only for strategies the feature already has, and the application and portfolio strategies linked to it. Their rules, order and percentages stay as they are.'**
  String get mcpSkillStrategyValuesHelp;

  /// Explains the access groups
  ///
  /// In en, this message translates to:
  /// **'Members of these groups may connect AI agents. Someone in several gets the most access any of them gives, and never more than they have themselves.'**
  String get mcpAccessGroupsDescription;

  /// Shown instead of the list
  ///
  /// In en, this message translates to:
  /// **'No groups are chosen, so nobody can connect.'**
  String get mcpNoAccessGroups;

  /// Tooltip
  ///
  /// In en, this message translates to:
  /// **'Remove'**
  String get mcpRemoveGroup;

  /// Under Save groups, when saving failed
  ///
  /// In en, this message translates to:
  /// **'The groups couldn\'t be saved. Try again.'**
  String get mcpAccessGroupsSaveFailed;

  /// Snackbar
  ///
  /// In en, this message translates to:
  /// **'Groups that may connect AI agents saved'**
  String get mcpAccessGroupsSaved;

  /// Menu item for the SCIM page
  ///
  /// In en, this message translates to:
  /// **'User provisioning'**
  String get scimMenu;

  /// Title of the SCIM page
  ///
  /// In en, this message translates to:
  /// **'User provisioning (SCIM)'**
  String get scimTitle;

  /// Introduction of the SCIM page
  ///
  /// In en, this message translates to:
  /// **'Let your identity provider (such as Okta or Microsoft Entra ID) add, update and deactivate the people who may sign in, and push its groups, which you map to FeatureHub groups.'**
  String get scimDescription;

  /// Link to the docs
  ///
  /// In en, this message translates to:
  /// **'SCIM documentation'**
  String get scimDocumentation;

  /// Heading
  ///
  /// In en, this message translates to:
  /// **'Settings'**
  String get scimSettings;

  /// Switch
  ///
  /// In en, this message translates to:
  /// **'SCIM is on'**
  String get scimEnabled;

  /// Under the switch
  ///
  /// In en, this message translates to:
  /// **'While off, every SCIM request is refused. Tokens are kept.'**
  String get scimEnabledHelp;

  /// Field label
  ///
  /// In en, this message translates to:
  /// **'Seat cap'**
  String get scimSeatCap;

  /// Under the field
  ///
  /// In en, this message translates to:
  /// **'The most active people and admin service accounts SCIM may bring you to. Empty for no cap.'**
  String get scimSeatCapHelp;

  /// Validation error
  ///
  /// In en, this message translates to:
  /// **'A whole number of at least 1, or empty'**
  String get scimSeatCapInvalid;

  /// Switch
  ///
  /// In en, this message translates to:
  /// **'Allow mapping to the superuser group'**
  String get scimAllowSuperuser;

  /// Under the switch
  ///
  /// In en, this message translates to:
  /// **'Your identity provider would decide who is a superuser: anyone who can change its groups could make themselves one.'**
  String get scimAllowSuperuserHelp;

  /// Switch
  ///
  /// In en, this message translates to:
  /// **'Allow mapping to portfolio administrator groups'**
  String get scimAllowPortfolioAdmin;

  /// Under the switch
  ///
  /// In en, this message translates to:
  /// **'Your identity provider would decide who administers each portfolio.'**
  String get scimAllowPortfolioAdminHelp;

  /// Switch: whether SCIM may change a superuser's email address
  ///
  /// In en, this message translates to:
  /// **'Allow changing a superuser\'s email address'**
  String get scimAllowSuperuserEmail;

  /// Under the switch
  ///
  /// In en, this message translates to:
  /// **'A superuser signs in with their email address, so anyone who can change it in your identity provider could take over their account. While off, the identity provider\'s change is refused.'**
  String get scimAllowSuperuserEmailHelp;

  /// Error when saving
  ///
  /// In en, this message translates to:
  /// **'Directory groups are still mapped to administrator groups: remove those mappings before turning this off.'**
  String get scimSwitchStillNeeded;

  /// Error when saving settings another superuser changed meanwhile
  ///
  /// In en, this message translates to:
  /// **'Someone else changed these settings since this page was loaded. Refresh the page and make your change again.'**
  String get scimSettingsChangedElsewhere;

  /// Heading
  ///
  /// In en, this message translates to:
  /// **'Connecting your identity provider'**
  String get scimConnection;

  /// Under the heading
  ///
  /// In en, this message translates to:
  /// **'Give your identity provider this address and a token, as a bearer token.'**
  String get scimConnectionHelp;

  /// Label
  ///
  /// In en, this message translates to:
  /// **'SCIM base URL'**
  String get scimBaseUrl;

  /// Seat usage
  ///
  /// In en, this message translates to:
  /// **'{active} of {cap, plural, =1{1 seat} other{{cap} seats}} in use'**
  String scimSeats(int active, int cap);

  /// Seat usage
  ///
  /// In en, this message translates to:
  /// **'{active, plural, =1{1 seat in use, no cap} other{{active} seats in use, no cap}}'**
  String scimSeatsNoCap(int active);

  /// Heading
  ///
  /// In en, this message translates to:
  /// **'SCIM tokens'**
  String get scimTokens;

  /// Under the heading
  ///
  /// In en, this message translates to:
  /// **'At most two can be active, so you can replace a token without an outage. A token\'s value is shown once, when it is created.'**
  String get scimTokensHelp;

  /// Button and dialog title
  ///
  /// In en, this message translates to:
  /// **'Create SCIM token'**
  String get scimCreateToken;

  /// Under the field
  ///
  /// In en, this message translates to:
  /// **'Which identity provider uses it, such as Okta'**
  String get scimTokenNameHelp;

  /// Empty list
  ///
  /// In en, this message translates to:
  /// **'No SCIM tokens yet.'**
  String get scimNoTokens;

  /// Column
  ///
  /// In en, this message translates to:
  /// **'Starts with'**
  String get scimTokenHint;

  /// Column
  ///
  /// In en, this message translates to:
  /// **'Created'**
  String get scimTokenCreated;

  /// Column
  ///
  /// In en, this message translates to:
  /// **'Last used'**
  String get scimTokenLastUsed;

  /// Cell
  ///
  /// In en, this message translates to:
  /// **'Never'**
  String get scimTokenNeverUsed;

  /// Heading
  ///
  /// In en, this message translates to:
  /// **'Directory groups'**
  String get scimDirectoryGroups;

  /// Under the heading
  ///
  /// In en, this message translates to:
  /// **'The groups your identity provider has pushed. A directory group gives no access until you map it: its members are then in the FeatureHub groups it is mapped to, for as long as they are in it.'**
  String get scimDirectoryGroupsHelp;

  /// Search field
  ///
  /// In en, this message translates to:
  /// **'Find a directory group'**
  String get scimDirectoryGroupFilter;

  /// Empty list
  ///
  /// In en, this message translates to:
  /// **'No directory groups. Assign groups to FeatureHub in your identity provider to see them here.'**
  String get scimNoDirectoryGroups;

  /// Members of a directory group
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 member} other{{count} members}}'**
  String scimMemberCount(int count);

  /// Under a directory group
  ///
  /// In en, this message translates to:
  /// **'Not mapped: gives no access'**
  String get scimNotMapped;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Map'**
  String get scimEditMappings;

  /// Dialog title
  ///
  /// In en, this message translates to:
  /// **'Map {name} to FeatureHub groups'**
  String scimMapTitle(String name);

  /// Dialog text
  ///
  /// In en, this message translates to:
  /// **'Its members join the groups you tick, and leave the ones you untick unless an admin added them or another directory group puts them there.'**
  String get scimMapHelp;

  /// Search field
  ///
  /// In en, this message translates to:
  /// **'Find a group or portfolio'**
  String get scimMapFilter;

  /// Under the superuser group
  ///
  /// In en, this message translates to:
  /// **'Members become superusers'**
  String get scimSuperuserGroupWarning;

  /// Under a portfolio admin group
  ///
  /// In en, this message translates to:
  /// **'Members administer this portfolio'**
  String get scimPortfolioAdminGroupWarning;

  /// Under a group whose members manage the portfolio's group members
  ///
  /// In en, this message translates to:
  /// **'Members can add anyone to this portfolio\'s admin group'**
  String get scimMemberManagerGroupWarning;

  /// Under an admin group that can't be ticked
  ///
  /// In en, this message translates to:
  /// **'Needs {setting} to be on'**
  String scimNeedsSwitch(String setting);

  /// Snackbar
  ///
  /// In en, this message translates to:
  /// **'Mappings for {name} saved'**
  String scimMappingsSaved(String name);

  /// Error when saving a directory group's mappings another superuser changed meanwhile
  ///
  /// In en, this message translates to:
  /// **'Someone else changed this directory group\'s mappings since you opened it. Close this, refresh the page and make your change again.'**
  String get scimMappingsChangedElsewhere;

  /// Error
  ///
  /// In en, this message translates to:
  /// **'Unable to load the groups'**
  String get unableToLoadGroups;

  /// Label beside a token moved from before admin service account tokens were personal access tokens
  ///
  /// In en, this message translates to:
  /// **'Legacy'**
  String get legacyToken;

  /// Tooltip on the legacy label
  ///
  /// In en, this message translates to:
  /// **'Moved from the account\'s token before version 1.12. It expires a year after the upgrade: create a new token, switch whatever uses this one over, then revoke it.'**
  String get legacyTokenTooltip;

  /// Shown above an admin service account's tokens while one is a legacy token
  ///
  /// In en, this message translates to:
  /// **'This account still has a token from before version 1.12, which expires on {date}. Create a new token, switch whatever uses the old one over to it, then revoke the old one.'**
  String legacyTokenNotice(String date);

  /// An admin service account has no tokens
  ///
  /// In en, this message translates to:
  /// **'This account has no active access tokens.'**
  String get noAccessTokensForAccount;

  /// Instead of an admin service account's tokens, when the server refuses to show them
  ///
  /// In en, this message translates to:
  /// **'Only a Super Admin can manage the tokens of an Admin Service Account in no group, or in a group of a portfolio you don\'t administer.'**
  String get adminSaTokensSuperAdminOnly;

  /// Error when a portfolio admin creates an admin service account without a group
  ///
  /// In en, this message translates to:
  /// **'Add the account to at least one group. Only a Super Admin can create an Admin Service Account in no group.'**
  String get adminSaNeedsGroup;

  /// Under a new admin service account token
  ///
  /// In en, this message translates to:
  /// **'This token expires on {date}.'**
  String accessTokenExpiresOn(String date);

  /// Title of the notifications list
  ///
  /// In en, this message translates to:
  /// **'Notifications'**
  String get notifications;

  /// The notifications list is empty
  ///
  /// In en, this message translates to:
  /// **'You have no notifications.'**
  String get noNotifications;

  /// The notifications list failed to load
  ///
  /// In en, this message translates to:
  /// **'Your notifications couldn\'t be loaded. Try again later.'**
  String get notificationsLoadFailed;

  /// Button: go to the page a notification is about
  ///
  /// In en, this message translates to:
  /// **'View'**
  String get notificationView;

  /// Shown in the notifications list when dismissing one failed
  ///
  /// In en, this message translates to:
  /// **'That notification couldn\'t be dismissed. Try again later.'**
  String get notificationDismissFailed;

  /// Tooltip: dismiss a notification for yourself
  ///
  /// In en, this message translates to:
  /// **'Dismiss'**
  String get notificationDismiss;

  /// A notification with a code the Admin UI doesn't know
  ///
  /// In en, this message translates to:
  /// **'A notification this version of FeatureHub can\'t show. Upgrade the Admin UI to see it.'**
  String get notificationUnknown;

  /// Tooltip of the notification bell
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =0{Notifications} =1{Notifications (1 unread)} other{Notifications ({count} unread)}}'**
  String notificationsTooltip(int count);

  /// A person's own token is about to expire
  ///
  /// In en, this message translates to:
  /// **'Your access token \"{name}\" ({hint}) expires on {date}. Create a new one and replace it before then.'**
  String notificationTokenExpiring(String name, String hint, String date);

  /// A person's own token has expired
  ///
  /// In en, this message translates to:
  /// **'Your access token \"{name}\" ({hint}) expired on {date}. Anything still using it is being refused.'**
  String notificationTokenExpired(String name, String hint, String date);

  /// An admin service account's token is about to expire
  ///
  /// In en, this message translates to:
  /// **'The token \"{name}\" ({hint}) of Admin Service Account {owner} expires on {date}. Before then, create a new token, switch whatever uses the old one over to it, then revoke the old one.'**
  String notificationServiceAccountTokenExpiring(
    String owner,
    String name,
    String hint,
    String date,
  );

  /// An admin service account's token has expired
  ///
  /// In en, this message translates to:
  /// **'The token \"{name}\" ({hint}) of Admin Service Account {owner} expired on {date}. Create a new token, switch whatever used the old one over to it, then revoke the old one.'**
  String notificationServiceAccountTokenExpired(
    String owner,
    String name,
    String hint,
    String date,
  );

  /// Shown in the notifications list when View has nothing to go to
  ///
  /// In en, this message translates to:
  /// **'This can\'t be opened. What it is about may have been deleted, or you may no longer have access to it.'**
  String get notificationViewFailed;

  /// Shown in the notifications list when what View goes to couldn't be loaded, such as when the server didn't answer
  ///
  /// In en, this message translates to:
  /// **'This couldn\'t be opened just now. Try again.'**
  String get notificationViewTryAgain;

  /// A scheduled rollout made its first change
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout \"{name}\" in {environment} has started.'**
  String notificationRolloutStarted(String name, String environment);

  /// A scheduled rollout made its last change
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout \"{name}\" in {environment} has finished.'**
  String notificationRolloutCompleted(String name, String environment);

  /// The person given a scheduled rollout lacks a permission it needs
  ///
  /// In en, this message translates to:
  /// **'You were given scheduled rollout \"{name}\" in {environment}, but you don\'t have every permission it needs. Open it to see what is missing.'**
  String notificationRolloutOwnerPermissions(String name, String environment);

  /// The person given a scheduled rollout lacks a permission it needs, and it will pause
  ///
  /// In en, this message translates to:
  /// **'You were given scheduled rollout \"{name}\" in {environment}, but you don\'t have every permission it needs, so it will pause. Open it to see what is missing.'**
  String notificationRolloutOwnerPermissionsPause(
    String name,
    String environment,
  );

  /// A problem with a scheduled rollout: problem is one of the rollout problem messages
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout \"{name}\" in {environment}: {problem}'**
  String notificationRolloutProblem(
    String name,
    String environment,
    String problem,
  );

  /// A problem with a scheduled rollout, said without the strategy's name
  ///
  /// In en, this message translates to:
  /// **'A strategy or feature group it changes is no longer on {feature}, so it isn\'t being changed.'**
  String notificationRolloutTargetGone(String feature);

  /// Button that copies the address of the page showing a feature value
  ///
  /// In en, this message translates to:
  /// **'Copy link'**
  String get copyLink;

  /// Shown beside the copy link button once the link has been copied
  ///
  /// In en, this message translates to:
  /// **'Link copied'**
  String get linkCopied;

  /// Button that puts a feature value back to what is saved
  ///
  /// In en, this message translates to:
  /// **'Discard'**
  String get discardChanges;

  /// Title of the question asked when leaving a page with unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Leave without saving?'**
  String get leaveUnsavedTitle;

  /// Asked when leaving the feature value page with unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Your changes to {feature} in {environment} have not been saved.'**
  String leaveUnsavedMessage(String feature, String environment);

  /// Button that stays on the page with unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Keep editing'**
  String get stayOnPage;

  /// Button that leaves the page and loses the unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Leave'**
  String get leavePage;

  /// Shown when the link to a feature value leads nowhere
  ///
  /// In en, this message translates to:
  /// **'This feature value could not be found. The feature, application or environment may have been removed or renamed, or you may not have access to it.'**
  String get featureValueNotFound;

  /// Shown in place of a feature value when it could not be read after it was saved, with a button to try again
  ///
  /// In en, this message translates to:
  /// **'Your changes were saved, but the page could not be loaded again.'**
  String get savedButNotRead;

  /// Link from the feature value page to the features page
  ///
  /// In en, this message translates to:
  /// **'Back to features'**
  String get backToFeatures;

  /// Label of the group of buttons that choose which environment a feature value is shown for
  ///
  /// In en, this message translates to:
  /// **'Environment'**
  String get chooseEnvironment;

  /// Banner on the feature value page when the value is locked
  ///
  /// In en, this message translates to:
  /// **'This value is locked, so it cannot be changed until someone unlocks it.'**
  String get lockedValueBanner;

  /// Shown in the features table for an environment the person has no access to
  ///
  /// In en, this message translates to:
  /// **'No access'**
  String get noAccess;

  /// Tag on a retired feature value in the features table
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get featureRetired;

  /// Tooltip of the lock on a locked feature value in the features table
  ///
  /// In en, this message translates to:
  /// **'Locked'**
  String get featureLocked;

  /// Button in the features table that shows or hides the strategies of a value
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 strategy} other{{count} strategies}}'**
  String strategyCount(int count);

  /// A kind of strategy: a strategy of the feature value itself
  ///
  /// In en, this message translates to:
  /// **'Inline'**
  String get strategyKindCustom;

  /// A kind of strategy: a feature group strategy
  ///
  /// In en, this message translates to:
  /// **'Feature group'**
  String get strategyKindGroup;

  /// A kind of strategy: an application strategy
  ///
  /// In en, this message translates to:
  /// **'Application'**
  String get strategyKindApplication;

  /// A kind of strategy: a portfolio strategy
  ///
  /// In en, this message translates to:
  /// **'Portfolio'**
  String get strategyKindPortfolio;

  /// Which of the features the table is showing
  ///
  /// In en, this message translates to:
  /// **'Showing {from}–{to} of {total, plural, =1{1 feature} other{{total} features}}'**
  String showingFeatures(int from, int to, int total);

  /// Label of the switch between compact and comfortable rows
  ///
  /// In en, this message translates to:
  /// **'Row density'**
  String get densityLabel;

  /// Rows of the features table that count strategies rather than list them
  ///
  /// In en, this message translates to:
  /// **'Compact'**
  String get densityCompact;

  /// Rows of the features table that list every strategy
  ///
  /// In en, this message translates to:
  /// **'Comfortable'**
  String get densityComfortable;

  /// Removable chip for the search the features table is narrowed to
  ///
  /// In en, this message translates to:
  /// **'Search: {term}'**
  String filterChipSearch(String term);

  /// Removable chip for a feature type the features table is narrowed to
  ///
  /// In en, this message translates to:
  /// **'Type: {type}'**
  String filterChipType(String type);

  /// Removable chip for a feature filter the features table is narrowed to
  ///
  /// In en, this message translates to:
  /// **'Feature filter: {name}'**
  String filterChipFilter(String name);

  /// Button on a chip that removes that filter
  ///
  /// In en, this message translates to:
  /// **'Remove {name}'**
  String removeFilterNamed(String name);

  /// Button that removes the search and every filter from the features table
  ///
  /// In en, this message translates to:
  /// **'Clear all'**
  String get clearAllFilters;

  /// Button on the header of the feature column
  ///
  /// In en, this message translates to:
  /// **'Sort by key, Z to A'**
  String get sortFeaturesDescending;

  /// Button on the header of the feature column
  ///
  /// In en, this message translates to:
  /// **'Sort by key, A to Z'**
  String get sortFeaturesAscending;

  /// Action button to hide an encrypted value that is shown in the table
  ///
  /// In en, this message translates to:
  /// **'Hide'**
  String get hideAction;

  /// Error on an empty name in a table of names and values
  ///
  /// In en, this message translates to:
  /// **'Enter a name'**
  String get tableNameRequired;

  /// Error on a name in a table that is the same as another
  ///
  /// In en, this message translates to:
  /// **'This name is already used'**
  String get tableNameRepeated;

  /// Shown when the link to a feature value is for an environment the feature has no value in
  ///
  /// In en, this message translates to:
  /// **'This feature has no value in this environment.'**
  String get featureValueNotSet;

  /// Label of the value a strategy serves, in its hover card
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get tooltipValue;

  /// In the feature filter list of the features table, when there are none
  ///
  /// In en, this message translates to:
  /// **'No feature filters are available in this portfolio yet.'**
  String get noFeatureFiltersYet;

  /// Link to the page where feature filters are created
  ///
  /// In en, this message translates to:
  /// **'Set up feature filters'**
  String get setUpFeatureFilters;

  /// Shown when there are no feature filters, to someone who can not create them
  ///
  /// In en, this message translates to:
  /// **'Ask a portfolio administrator to set them up.'**
  String get askForFeatureFilters;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Scheduled Rollouts'**
  String get scheduledRollouts;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Change feature values at set times, one step after another.'**
  String get rolloutIntro;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'New scheduled rollout'**
  String get rolloutNew;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Edit scheduled rollout'**
  String get rolloutEditTitle;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'There are no scheduled rollouts in this environment.'**
  String get rolloutNone;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Show archived'**
  String get rolloutShowArchived;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Draft'**
  String get rolloutStatusDraft;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Scheduled'**
  String get rolloutStatusScheduled;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Running'**
  String get rolloutStatusRunning;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Paused'**
  String get rolloutStatusPaused;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Stepping back'**
  String get rolloutStatusSteppingBack;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Step back incomplete'**
  String get rolloutStatusStepBackIncomplete;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Completed'**
  String get rolloutStatusCompleted;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Cancelled'**
  String get rolloutStatusCancelled;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Archived'**
  String get rolloutStatusArchived;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Next change: {at}'**
  String rolloutNextAt(String at);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Owner: {name}'**
  String rolloutOwnedBy(String name);

  /// Button that makes someone the owner of a scheduled rollout whose owner is no longer active
  ///
  /// In en, this message translates to:
  /// **'Take ownership'**
  String get rolloutTakeOwnership;

  /// What taking ownership of a scheduled rollout does. The owner is a name, or “its owner”
  ///
  /// In en, this message translates to:
  /// **'This rollout becomes yours, as {owner} is no longer active. You choose who else can edit it. You need the permissions to make its changes. Its editors stay as they are.'**
  String rolloutTakeOwnershipHelp(String owner);

  /// Button that makes a scheduled rollout's changes be made in the name of the person pressing it, instead of whoever enabled it
  ///
  /// In en, this message translates to:
  /// **'Take over'**
  String get rolloutTakeOver;

  /// What taking over a scheduled rollout from whoever enabled it does. The enabler is a name, or “whoever enabled it”
  ///
  /// In en, this message translates to:
  /// **'This rollout\'s changes can\'t be made in the name of {enabler} any more. They will be made in your name instead, with your permissions. This rollout stays paused until someone resumes it.'**
  String rolloutTakeOverHelp(String enabler);

  /// Menu entry, title and button that give a scheduled rollout to another person
  ///
  /// In en, this message translates to:
  /// **'Transfer ownership'**
  String get rolloutTransfer;

  /// What transferring a scheduled rollout does
  ///
  /// In en, this message translates to:
  /// **'The new owner can edit this rollout and choose its editors.'**
  String get rolloutTransferHelp;

  /// Follows what transferring a scheduled rollout does, when it is enabled
  ///
  /// In en, this message translates to:
  /// **'It stays enabled, and its changes are still made in the name of {enabler}, who enabled it.'**
  String rolloutTransferStaysEnabled(String enabler);

  /// Shown to the owner of a scheduled rollout who is about to give it away
  ///
  /// In en, this message translates to:
  /// **'You won\'t be able to edit it afterwards, unless the new owner adds you as an editor.'**
  String get rolloutTransferLosesEdit;

  /// Label of who a scheduled rollout is given to, and of the field that finds them
  ///
  /// In en, this message translates to:
  /// **'New owner'**
  String get rolloutNewOwner;

  /// What screen readers say for the Change button beside the person chosen as the new owner
  ///
  /// In en, this message translates to:
  /// **'Choose someone else'**
  String get rolloutChooseAnother;

  /// Button that takes away the person chosen as the new owner, to choose another
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get rolloutChangePerson;

  /// Heading of the editors that a scheduled rollout can be given to, under a field that finds others
  ///
  /// In en, this message translates to:
  /// **'Current editors'**
  String get rolloutCurrentEditors;

  /// Shown while the server says what the chosen new owner lacks
  ///
  /// In en, this message translates to:
  /// **'Checking {name}\'s permissions…'**
  String rolloutTransferChecking(String name);

  /// Shown before a scheduled rollout is given to someone
  ///
  /// In en, this message translates to:
  /// **'{name} has every permission this rollout needs in {environment}'**
  String rolloutTransferReady(String name, String environment);

  /// Title of a warning before a scheduled rollout is given to someone. The permissions follow
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{{name} is missing 1 permission in {environment}} other{{name} is missing {count} permissions in {environment}}}'**
  String rolloutTransferLacks(int count, String name, String environment);

  /// Follows the permissions that the chosen new owner lacks
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{You can still transfer this rollout. Until {name} has it, {name} can\'t enable it, change it while it is enabled, or take it over if it pauses.} other{You can still transfer this rollout. Until {name} has them, {name} can\'t enable it, change it while it is enabled, or take it over if it pauses.}}'**
  String rolloutTransferLacksHelp(int count, String name);

  /// Title of a warning before a scheduled rollout is given to someone. The reason follows
  ///
  /// In en, this message translates to:
  /// **'This rollout will pause at its next change, whoever owns it'**
  String get rolloutTransferWillPause;

  /// Why a scheduled rollout is going to pause. The permissions follow
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{{enabler} enabled it, and is missing a permission in {environment}:} other{{enabler} enabled it, and is missing {count} permissions in {environment}:}}'**
  String rolloutTransferEnablerLacks(
    int count,
    String enabler,
    String environment,
  );

  /// Why a scheduled rollout is going to pause
  ///
  /// In en, this message translates to:
  /// **'{enabler}, who enabled it, is no longer active.'**
  String rolloutTransferEnablerGone(String enabler);

  /// Title: it is not known what the chosen new owner lacks
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t check {name}\'s permissions'**
  String rolloutTransferUnchecked(String name);

  /// It is not known what the chosen new owner lacks
  ///
  /// In en, this message translates to:
  /// **'You can still transfer this rollout. {name} is told if any are missing.'**
  String rolloutTransferUncheckedHelp(String name);

  /// Button that checks the permissions of the chosen new owner again
  ///
  /// In en, this message translates to:
  /// **'Try again'**
  String get rolloutTryAgain;

  /// Title: the reason, in the words of the server, follows
  ///
  /// In en, this message translates to:
  /// **'{name} can\'t be the new owner'**
  String rolloutTransferCannot(String name);

  /// Title: the reason, in the words of the server, follows
  ///
  /// In en, this message translates to:
  /// **'Ownership wasn\'t transferred'**
  String get rolloutTransferFailed;

  /// The Transfer ownership button while it is being done
  ///
  /// In en, this message translates to:
  /// **'Transferring…'**
  String get rolloutTransferring;

  /// A scheduled rollout has been given to someone
  ///
  /// In en, this message translates to:
  /// **'{name} now owns {rollout}'**
  String rolloutTransferred(String name, String rollout);

  /// Menu entry and title of the people who may edit a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Editors'**
  String get rolloutEditors;

  /// Explains what an editor of a scheduled rollout can do
  ///
  /// In en, this message translates to:
  /// **'Editors can change, pause and step back this rollout. They need their own permissions in {environment} for its changes.'**
  String rolloutEditorsHelp(String environment);

  /// Heading of the list of the editors of a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 editor} other{{count} editors}}'**
  String rolloutEditorsCount(int count);

  /// A scheduled rollout has no editors
  ///
  /// In en, this message translates to:
  /// **'No editors yet'**
  String get rolloutEditorsNone;

  /// Shown to those who can look at the editors of a scheduled rollout but not change them
  ///
  /// In en, this message translates to:
  /// **'Only {owner}, who owns this rollout, can change its editors.'**
  String rolloutEditorsOwnerOnly(String owner);

  /// Shown instead of what editors can do
  ///
  /// In en, this message translates to:
  /// **'The editors of an archived rollout can\'t be changed.'**
  String get rolloutEditorsArchived;

  /// Title: the reason, in the words of the server, follows
  ///
  /// In en, this message translates to:
  /// **'The editors weren\'t saved'**
  String get rolloutEditorsNotSaved;

  /// Label of the field that finds people to add to a scheduled rollout's editors
  ///
  /// In en, this message translates to:
  /// **'Add an editor'**
  String get rolloutEditorAdd;

  /// Tooltip of the button that takes someone out of a scheduled rollout's editors
  ///
  /// In en, this message translates to:
  /// **'Remove {name}'**
  String rolloutEditorRemove(String name);

  /// The name is a scheduled rollout's
  ///
  /// In en, this message translates to:
  /// **'The editors of {name} have been saved'**
  String rolloutEditorsSaved(String name);

  /// The editors of a scheduled rollout couldn't be read
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t load its editors. Close this and try again.'**
  String get rolloutEditorsFailed;

  /// Shown in the empty field that finds a person
  ///
  /// In en, this message translates to:
  /// **'Search by name or email'**
  String get rolloutPersonSearch;

  /// Button at the end of a long list that shows the rest of it
  ///
  /// In en, this message translates to:
  /// **'Show all {count}'**
  String showAllCount(int count);

  /// A search for a person to give a scheduled rollout to, or to make its editor, found nobody that can be chosen
  ///
  /// In en, this message translates to:
  /// **'Nobody you can choose matches “{text}”'**
  String rolloutPersonNone(String text);

  /// Shown when a search for a new owner or editor finds nobody, to someone who can search for anyone
  ///
  /// In en, this message translates to:
  /// **'They need access to {environment}.'**
  String rolloutPersonNeedsAccess(String environment);

  /// Shown when a search for a new owner or editor finds nobody, to someone who can't search for everyone
  ///
  /// In en, this message translates to:
  /// **'You can choose people who share a group with you and have access to {environment}, and portfolio admins.'**
  String rolloutPersonWho(String environment);

  /// A search for a person failed
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t search for people. Try again.'**
  String get rolloutPersonSearchFailed;

  /// Tooltip of the button that leaves a scheduled rollout for the list, without saving
  ///
  /// In en, this message translates to:
  /// **'Back to scheduled rollouts'**
  String get rolloutBack;

  /// Tooltip of the button that opens a scheduled rollout to look at
  ///
  /// In en, this message translates to:
  /// **'View {name}'**
  String rolloutView(String name);

  /// Label of what the list of scheduled rollouts is sorted by
  ///
  /// In en, this message translates to:
  /// **'Sort by'**
  String get rolloutSortBy;

  /// Sorts scheduled rollouts by name
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get rolloutSortName;

  /// Sorts scheduled rollouts by status
  ///
  /// In en, this message translates to:
  /// **'Status'**
  String get rolloutSortStatus;

  /// Sorts scheduled rollouts by when they last changed
  ///
  /// In en, this message translates to:
  /// **'Last updated'**
  String get rolloutSortUpdated;

  /// Sorts scheduled rollouts by when they next change something
  ///
  /// In en, this message translates to:
  /// **'Next change'**
  String get rolloutSortNext;

  /// Tooltip of the button that reverses the order
  ///
  /// In en, this message translates to:
  /// **'Sorted first to last. Choose to reverse it'**
  String get rolloutSortAscending;

  /// Tooltip of the button that reverses the order
  ///
  /// In en, this message translates to:
  /// **'Sorted last to first. Choose to reverse it'**
  String get rolloutSortDescending;

  /// When a scheduled rollout last changed
  ///
  /// In en, this message translates to:
  /// **'Updated: {at}'**
  String rolloutUpdatedAt(String at);

  /// The point a scheduled rollout is at
  ///
  /// In en, this message translates to:
  /// **'{point} (now)'**
  String rolloutPointIsNow(String point);

  /// Button that moves the handle back to where the scheduled rollout is
  ///
  /// In en, this message translates to:
  /// **'Back to now'**
  String get rolloutBackToNow;

  /// Help above the timeline when viewing a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Drag, or use the arrow keys, to see each point.'**
  String get rolloutViewDrag;

  /// When what is shown was last checked
  ///
  /// In en, this message translates to:
  /// **'{seconds, plural, =0{Checked with the server just now} other{Checked with the server {seconds} seconds ago}}'**
  String rolloutChecked(int seconds);

  /// How long ago the rollout was read from the server, from a minute up to an hour
  ///
  /// In en, this message translates to:
  /// **'{minutes, plural, =1{Checked with the server a minute ago} other{Checked with the server {minutes} minutes ago}}'**
  String rolloutCheckedMinutes(int minutes);

  /// How long ago the rollout was read from the server, from an hour
  ///
  /// In en, this message translates to:
  /// **'{hours, plural, =1{Checked with the server an hour ago} other{Checked with the server {hours} hours ago}}'**
  String rolloutCheckedHours(int hours);

  /// Marks where a scheduled rollout is on its timeline, with the time of day
  ///
  /// In en, this message translates to:
  /// **'Now · {time}'**
  String rolloutNowIs(String time);

  /// Under the next point, once its time has come
  ///
  /// In en, this message translates to:
  /// **'Due now'**
  String get rolloutDueNow;

  /// Under the next point
  ///
  /// In en, this message translates to:
  /// **'{count, plural, one{In 1 minute} other{In {count} minutes}}'**
  String rolloutInMinutes(int count);

  /// Under the next point, 2 hours or more away
  ///
  /// In en, this message translates to:
  /// **'In {count} hours'**
  String rolloutInHours(int count);

  /// Under the next point, 2 days or more away
  ///
  /// In en, this message translates to:
  /// **'In {count} days'**
  String rolloutInDays(int count);

  /// Title of the table for a point to come
  ///
  /// In en, this message translates to:
  /// **'At {point}, {environment} will serve'**
  String rolloutWillServe(String point, String environment);

  /// Title of the table for a point that has been applied. It is what was scheduled, which can have been changed or skipped
  ///
  /// In en, this message translates to:
  /// **'At {point}, {environment} was due to serve'**
  String rolloutWasToServe(String point, String environment);

  /// Title of the table for before the first point
  ///
  /// In en, this message translates to:
  /// **'Before it started, {environment} served'**
  String rolloutServedBefore(String environment);

  /// Title of the table when nothing has been applied yet
  ///
  /// In en, this message translates to:
  /// **'Now, {environment} serves'**
  String rolloutServesNow(String environment);

  /// Beside the title of the table
  ///
  /// In en, this message translates to:
  /// **'What differs from now is marked'**
  String get rolloutDiffersHelp;

  /// What a screen reader says for the mark
  ///
  /// In en, this message translates to:
  /// **'Different from now'**
  String get rolloutDiffers;

  /// In place of a value that could not be worked out
  ///
  /// In en, this message translates to:
  /// **'Not known'**
  String get rolloutNotKnown;

  /// Something else has changed what a scheduled rollout set
  ///
  /// In en, this message translates to:
  /// **'{feature}: {what} has been changed since this rollout set it to {value}.'**
  String rolloutChangedSince(String feature, String what, String value);

  /// Follows rolloutChangedSince
  ///
  /// In en, this message translates to:
  /// **'No later point changes it, so it stays as it is.'**
  String get rolloutChangedSinceStays;

  /// Follows rolloutChangedSince
  ///
  /// In en, this message translates to:
  /// **'{point} changes it again.'**
  String rolloutChangedSinceAgain(String point);

  /// Follows rolloutChangedSince, for a paused or cancelled rollout
  ///
  /// In en, this message translates to:
  /// **'{point} would change it again if the rollout is resumed.'**
  String rolloutChangedSinceAgainIfResumed(String point);

  /// Follows rolloutChangedSince, for a rollout that has stopped for good, such as an archived one
  ///
  /// In en, this message translates to:
  /// **'The rollout won\'t change it again, so it stays as it is.'**
  String get rolloutChangedSinceStopped;

  /// Menu item that starts a new scheduled rollout from this one
  ///
  /// In en, this message translates to:
  /// **'Copy'**
  String get rolloutCopy;

  /// Beside the button that starts stepping back
  ///
  /// In en, this message translates to:
  /// **'You see what would be undone, and choose, before anything changes.'**
  String get rolloutViewStepBackHelp;

  /// Beside the button that starts stepping back one that is running
  ///
  /// In en, this message translates to:
  /// **'The rollout is paused first. You then see what would be undone, and choose, before anything is.'**
  String get rolloutViewStepBackPauses;

  /// Shown when a scheduled rollout being viewed can't be refreshed
  ///
  /// In en, this message translates to:
  /// **'This may be out of date: it couldn\'t be refreshed. Trying again.'**
  String get rolloutRefreshFailed;

  /// Tooltip of an empty cell of the grid
  ///
  /// In en, this message translates to:
  /// **'Set a change'**
  String get rolloutSetChange;

  /// Sets a feature's value to null at a point. Not offered for a boolean
  ///
  /// In en, this message translates to:
  /// **'Clear the value (set it to null)'**
  String get rolloutClearValue;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{feature} is locked, so its change was skipped. Unlock it, then choose Retry now.'**
  String rolloutProblemLocked(String feature);

  /// A problem with a scheduled rollout: name is a strategy or feature group
  ///
  /// In en, this message translates to:
  /// **'{name} is no longer on {feature}, so it isn\'t being changed.'**
  String rolloutProblemTargetGone(String name, String feature);

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{feature} has been archived, so it can\'t be changed.'**
  String rolloutProblemFeatureArchived(String feature);

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Whoever enabled it no longer has a permission it needs.'**
  String get rolloutProblemNoPermission;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Its owner is no longer active, so it needs a new one.'**
  String get rolloutProblemOwnerArchived;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Whoever enabled it is no longer active, so it can\'t make its changes.'**
  String get rolloutProblemEnablerArchived;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'It missed some of its times, so it stopped to be checked.'**
  String get rolloutProblemMissedTicks;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Its last time went by while it was paused.'**
  String get rolloutProblemEndedWhilePaused;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'It couldn\'t be stepped back completely.'**
  String get rolloutProblemStepBackIncomplete;

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{feature} couldn\'t be changed.'**
  String rolloutProblemChangeFailed(String feature);

  /// A problem with a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{feature} couldn\'t be locked again.'**
  String rolloutProblemRelockFailed(String feature);

  /// Title of what a scheduled rollout did at each point
  ///
  /// In en, this message translates to:
  /// **'History'**
  String get rolloutHistory;

  /// Button that opens what a scheduled rollout did at each point
  ///
  /// In en, this message translates to:
  /// **'Show history'**
  String get rolloutHistoryShow;

  /// Button that closes what a scheduled rollout did at each point
  ///
  /// In en, this message translates to:
  /// **'Hide history'**
  String get rolloutHistoryHide;

  /// A scheduled rollout's history is empty
  ///
  /// In en, this message translates to:
  /// **'Nothing has run yet.'**
  String get rolloutHistoryNone;

  /// Button that shows older entries of a scheduled rollout's history
  ///
  /// In en, this message translates to:
  /// **'Show more'**
  String get rolloutHistoryMore;

  /// A history entry: overdue points were applied together. The point has its number and time
  ///
  /// In en, this message translates to:
  /// **'Catch up to {point}'**
  String rolloutHistoryCatchUp(String point);

  /// A history entry: every remaining point was applied at once
  ///
  /// In en, this message translates to:
  /// **'Finish now, to {point}'**
  String rolloutHistoryFinish(String point);

  /// A history entry: changes that were skipped were tried again
  ///
  /// In en, this message translates to:
  /// **'Retry of {point}'**
  String rolloutHistoryRetry(String point);

  /// A history entry: it was stepped back to a point
  ///
  /// In en, this message translates to:
  /// **'Step back to {point}'**
  String rolloutHistoryStepBack(String point);

  /// A history entry: it was stepped back completely
  ///
  /// In en, this message translates to:
  /// **'Step back to before it started'**
  String get rolloutHistoryStepBackStart;

  /// When a history entry finished
  ///
  /// In en, this message translates to:
  /// **'Finished {at}'**
  String rolloutHistoryDone(String at);

  /// When a step back in the history ended, having failed or been stopped part of the way
  ///
  /// In en, this message translates to:
  /// **'Ended {at}, but not everything was undone'**
  String rolloutHistoryIncomplete(String at);

  /// A history entry that is still being done
  ///
  /// In en, this message translates to:
  /// **'Not finished yet'**
  String get rolloutHistoryNotDone;

  /// Who stepped a scheduled rollout back
  ///
  /// In en, this message translates to:
  /// **'By {name}'**
  String rolloutHistoryBy(String name);

  /// When a point was undone by stepping back
  ///
  /// In en, this message translates to:
  /// **'Undone {at}'**
  String rolloutHistoryUndone(String at);

  /// A history entry that finished without changing or skipping anything
  ///
  /// In en, this message translates to:
  /// **'Nothing was recorded for it.'**
  String get rolloutHistoryNoResults;

  /// In place of a feature's key, in a scheduled rollout's history
  ///
  /// In en, this message translates to:
  /// **'A feature it no longer covers'**
  String get rolloutHistoryFeatureGone;

  /// In place of a strategy's name, in a scheduled rollout's history
  ///
  /// In en, this message translates to:
  /// **'Something it no longer changes'**
  String get rolloutHistoryTargetGone;

  /// The part of a feature value that was undone. The name is a strategy's
  ///
  /// In en, this message translates to:
  /// **'Percentage of {name}'**
  String rolloutHistoryPercentageOf(String name);

  /// The part of a feature value that was undone. The name is a strategy's or a feature group's
  ///
  /// In en, this message translates to:
  /// **'Value of {name}'**
  String rolloutHistoryValueOf(String name);

  /// What happened at a point: the change was made
  ///
  /// In en, this message translates to:
  /// **'Changed'**
  String get rolloutResultApplied;

  /// What happened at a point, or when stepping back: nothing needed changing
  ///
  /// In en, this message translates to:
  /// **'Already as it should be'**
  String get rolloutResultNoChange;

  /// What happened at a point
  ///
  /// In en, this message translates to:
  /// **'Skipped, as it was locked'**
  String get rolloutResultLocked;

  /// What happened at a point, or when stepping back: the strategy or group had gone
  ///
  /// In en, this message translates to:
  /// **'Skipped, as it was no longer there'**
  String get rolloutResultGone;

  /// What happened at a point. The server's reason can follow
  ///
  /// In en, this message translates to:
  /// **'Not run.'**
  String get rolloutResultNotRun;

  /// What happened at a point
  ///
  /// In en, this message translates to:
  /// **'Not run, as whoever enabled it was no longer active'**
  String get rolloutResultEnablerArchived;

  /// What happened at a point. The server says which permission after it
  ///
  /// In en, this message translates to:
  /// **'Not run, as whoever enabled it lacked a permission.'**
  String get rolloutResultNoPermission;

  /// What happened at a point
  ///
  /// In en, this message translates to:
  /// **'Not run, as the organisation was archived'**
  String get rolloutResultOrganisationArchived;

  /// What happened at a point, or when stepping back
  ///
  /// In en, this message translates to:
  /// **'Skipped, as the feature was archived'**
  String get rolloutResultFeatureArchived;

  /// What happened at a point
  ///
  /// In en, this message translates to:
  /// **'Not done, as the rollout was changed while this ran'**
  String get rolloutResultSuperseded;

  /// What happened at a point, or when stepping back. The server's reason can follow
  ///
  /// In en, this message translates to:
  /// **'Failed.'**
  String get rolloutResultFailed;

  /// What happened when stepping back
  ///
  /// In en, this message translates to:
  /// **'Undone'**
  String get rolloutResultUndone;

  /// What happened when stepping back: someone's change was left alone
  ///
  /// In en, this message translates to:
  /// **'Kept, as it had been changed since'**
  String get rolloutResultKept;

  /// What happened when stepping back
  ///
  /// In en, this message translates to:
  /// **'Undone, overwriting a change made since'**
  String get rolloutResultOverwritten;

  /// Tooltip of the button that starts a new scheduled rollout from another
  ///
  /// In en, this message translates to:
  /// **'Copy {name}'**
  String rolloutCopyAction(String name);

  /// The name a copy of a scheduled rollout starts with
  ///
  /// In en, this message translates to:
  /// **'Copy of {name}'**
  String rolloutCopyName(String name);

  /// Title of the page that copies a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Copy a scheduled rollout'**
  String get rolloutCopyTitle;

  /// Button that chooses a scheduled rollout in another environment to copy to this one
  ///
  /// In en, this message translates to:
  /// **'Copy from another environment'**
  String get rolloutCopyFromAnother;

  /// Beside the environment that the scheduled rollout being copied is in
  ///
  /// In en, this message translates to:
  /// **'A second one here'**
  String get rolloutCopySecond;

  /// The first step of copying a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Match strategies'**
  String get rolloutCopyMatch;

  /// The last step of copying a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Review and create'**
  String get rolloutCopyReview;

  /// How many strategies are still to be matched, beside the name of the step
  ///
  /// In en, this message translates to:
  /// **'{count} to choose'**
  String rolloutCopyToChoose(int count);

  /// Comes before strategies to match
  ///
  /// In en, this message translates to:
  /// **'These strategies are separate in each environment. Say which one in {environment} each should change.'**
  String rolloutCopyMatchHelp(String environment);

  /// Button that matches every strategy that has the same name and the same rules in the other environment
  ///
  /// In en, this message translates to:
  /// **'Use all that are the same'**
  String get rolloutCopyUseSame;

  /// Asks which strategy or feature group in another environment is the same one
  ///
  /// In en, this message translates to:
  /// **'Which one is this in {environment}?'**
  String rolloutCopyWhich(String environment);

  /// A strategy has been matched
  ///
  /// In en, this message translates to:
  /// **'Chosen'**
  String get rolloutCopyChosen;

  /// A strategy still has to be matched
  ///
  /// In en, this message translates to:
  /// **'Choose one'**
  String get rolloutCopyChoose;

  /// Beside a strategy that has the same name as the one being matched
  ///
  /// In en, this message translates to:
  /// **'Same name'**
  String get rolloutCopySameName;

  /// A strategy is for the same people as the one being matched
  ///
  /// In en, this message translates to:
  /// **'The same rules: {rules}'**
  String rolloutCopySameRules(String rules);

  /// A strategy with the same name isn't for the same people as the one being matched
  ///
  /// In en, this message translates to:
  /// **'Different rules: {rules}'**
  String rolloutCopyDifferentRules(String rules);

  /// Who the strategy being matched is for
  ///
  /// In en, this message translates to:
  /// **'Rules in {environment}: {rules}'**
  String rolloutCopyRulesIn(String environment, String rules);

  /// A strategy has no rules
  ///
  /// In en, this message translates to:
  /// **'everyone'**
  String get rolloutCopyRulesEveryone;

  /// Comes between who each strategy of a feature group is for
  ///
  /// In en, this message translates to:
  /// **', or '**
  String get rolloutCopyRulesOr;

  /// The choice not to copy a change
  ///
  /// In en, this message translates to:
  /// **'Leave it out'**
  String get rolloutCopyLeaveOut;

  /// Explains the choice to leave a change out
  ///
  /// In en, this message translates to:
  /// **'This change isn\'t copied'**
  String get rolloutCopyLeaveOutHelp;

  /// Title above what needs no choice
  ///
  /// In en, this message translates to:
  /// **'Matched for you'**
  String get rolloutCopyMatched;

  /// Explains what needs no choice
  ///
  /// In en, this message translates to:
  /// **'Default values, and strategies shared by the application or portfolio, are the same in every environment. {count, plural, =1{1 change needs no choice.} other{{count} changes need no choice.}}'**
  String rolloutCopyMatchedHelp(int count);

  /// Beside the button that is off until every strategy is matched
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 strategy still needs a choice.} other{{count} strategies still need a choice.}}'**
  String rolloutCopyNeedsChoices(int count);

  /// When the first point of a copy is
  ///
  /// In en, this message translates to:
  /// **'First change'**
  String get rolloutCopyFirst;

  /// Explains when the first point of a copy is
  ///
  /// In en, this message translates to:
  /// **'In your time zone. The other points stay as far apart as they are.'**
  String get rolloutCopyFirstHelp;

  /// Title above why nothing can be copied
  ///
  /// In en, this message translates to:
  /// **'Nothing can be copied to {environment}'**
  String rolloutCopyNothing(String environment);

  /// Title above what a copy will not have
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 change is left out} other{{count} changes are left out}}'**
  String rolloutCopyLeftOutCount(int count);

  /// Why a change isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'you chose to leave it out.'**
  String get rolloutCopyLeftChosen;

  /// Why a change isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'the feature is archived.'**
  String get rolloutCopyLeftArchived;

  /// Why a change isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'the feature has no value in {environment}.'**
  String rolloutCopyLeftNoValue(String environment);

  /// Why a change to a shared strategy isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'it isn\'t used on {feature} in {environment}. Add it there first if you want it in this rollout.'**
  String rolloutCopyLeftShared(String feature, String environment);

  /// Why a change isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'it isn\'t there any more.'**
  String get rolloutCopyLeftGone;

  /// Why a change to a feature group isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'{feature} isn\'t in a feature group in {environment}.'**
  String rolloutCopyLeftNoGroup(String feature, String environment);

  /// Why a change to a feature's own strategy isn't copied, after what it is
  ///
  /// In en, this message translates to:
  /// **'{feature} has no strategies of its own in {environment}.'**
  String rolloutCopyLeftNoStrategy(String feature, String environment);

  /// Title above what creating a copy means
  ///
  /// In en, this message translates to:
  /// **'What happens next'**
  String get rolloutCopyNext;

  /// What creating a copy means
  ///
  /// In en, this message translates to:
  /// **'It is saved as a draft that you own, and nothing changes until someone enables it.'**
  String get rolloutCopyIsDraft;

  /// Who else can edit a copy: one name, or a list of them
  ///
  /// In en, this message translates to:
  /// **'{people} can edit it too, as they can the original.'**
  String rolloutCopyEditors(String people);

  /// Features that a copy would change are locked
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{{features} is locked in {environment}. Before it is enabled, edit the draft to choose whether to unlock it.} other{{features} are locked in {environment}. Before it is enabled, edit the draft to choose whether to unlock them.}}'**
  String rolloutCopyLocked(int count, String features, String environment);

  /// Button that makes a copy of a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Create draft'**
  String get rolloutCopyCreate;

  /// Title of a message shown instead of making a copy
  ///
  /// In en, this message translates to:
  /// **'The original has changed'**
  String get rolloutCopyChanged;

  /// Explains that a copy was not made as the original has changed
  ///
  /// In en, this message translates to:
  /// **'Someone changed it while you were copying it, so nothing was created. This is how it is now: check it, and create the draft again.'**
  String get rolloutCopyChangedHelp;

  /// What a scheduled rollout was copied from: an environment, or another in the same environment
  ///
  /// In en, this message translates to:
  /// **'Copied from {name}'**
  String rolloutCopiedFrom(String name);

  /// A scheduled rollout was copied from an environment that the person can't see
  ///
  /// In en, this message translates to:
  /// **'Copied from another environment'**
  String get rolloutCopiedFromElsewhere;

  /// Title of the dialog that chooses what to copy
  ///
  /// In en, this message translates to:
  /// **'Copy a scheduled rollout to {environment}'**
  String rolloutCopyPickTitle(String environment);

  /// Explains the dialog that chooses what to copy
  ///
  /// In en, this message translates to:
  /// **'Choose the one to copy. It becomes a new draft in {environment}, and you own it.'**
  String rolloutCopyPickHelp(String environment);

  /// Label of the field that searches for one to copy
  ///
  /// In en, this message translates to:
  /// **'Find a scheduled rollout'**
  String get rolloutCopyPickFind;

  /// Explains what is searched
  ///
  /// In en, this message translates to:
  /// **'Searches names and feature keys, in every other environment of this application you can see'**
  String get rolloutCopyPickFindHelp;

  /// There is nothing to copy
  ///
  /// In en, this message translates to:
  /// **'There are no scheduled rollouts in the other environments you can see.'**
  String get rolloutCopyPickNone;

  /// The search for a scheduled rollout found nothing
  ///
  /// In en, this message translates to:
  /// **'None match.'**
  String get rolloutCopyPickNoMatch;

  /// Not every scheduled rollout found is shown
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 more matches. Type more to narrow it down.} other{{count} more match. Type more to narrow it down.}}'**
  String rolloutCopyPickMore(int count);

  /// Button that starts copying what was chosen
  ///
  /// In en, this message translates to:
  /// **'Continue'**
  String get rolloutCopyContinue;

  /// What happens after a scheduled rollout is copied
  ///
  /// In en, this message translates to:
  /// **'It stays linked to the one in {environment}. If that changes, this rollout\'s page and the list say so, and you choose whether to pull the changes.'**
  String rolloutCopyStaysLinked(String environment);

  /// Label of a copy whose original has changed since
  ///
  /// In en, this message translates to:
  /// **'Changes to pull'**
  String get rolloutPullTag;

  /// Label of a copy whose original has not changed since
  ///
  /// In en, this message translates to:
  /// **'Up to date'**
  String get rolloutPullUpToDate;

  /// Title on the page of a copy
  ///
  /// In en, this message translates to:
  /// **'The original in {environment} has changed'**
  String rolloutPullChanged(String environment);

  /// Who last updated the original, and when
  ///
  /// In en, this message translates to:
  /// **'Last updated by {name}, {at}.'**
  String rolloutPullUpdated(String name, String at);

  /// How the original differs from its copy, such as: 2 percentages and 1 new point
  ///
  /// In en, this message translates to:
  /// **'What differs: {changes}.'**
  String rolloutPullDiffers(String changes);

  /// On the page of a copy whose original has changed
  ///
  /// In en, this message translates to:
  /// **'Nothing changes here unless you pull it.'**
  String get rolloutPullNotYet;

  /// On the page of a copy whose original has changed, for someone who can only look
  ///
  /// In en, this message translates to:
  /// **'Someone who can edit this rollout decides whether to pull it.'**
  String get rolloutPullOnlyEditors;

  /// Button that shows what pulling changes from the original would do
  ///
  /// In en, this message translates to:
  /// **'Review changes'**
  String get rolloutPullReview;

  /// Button that leaves the changes made to the original
  ///
  /// In en, this message translates to:
  /// **'Skip this change'**
  String get rolloutPullSkip;

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 percentage} other{{count} percentages}}'**
  String rolloutPullPercentages(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 value} other{{count} values}}'**
  String rolloutPullValues(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 new point} other{{count} new points}}'**
  String rolloutPullNewPoints(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 new strategy} other{{count} new strategies}}'**
  String rolloutPullNewTargets(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 point removed} other{{count} points removed}}'**
  String rolloutPullFewerPoints(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 strategy removed} other{{count} strategies removed}}'**
  String rolloutPullFewerTargets(int count);

  /// One of the ways an original differs from its copy
  ///
  /// In en, this message translates to:
  /// **'the times of its points'**
  String get rolloutPullOtherTimes;

  /// Title of what a scheduled rollout was copied from, and its copies
  ///
  /// In en, this message translates to:
  /// **'Linked rollouts'**
  String get rolloutLinked;

  /// Comes before the name of the scheduled rollout that one was copied from
  ///
  /// In en, this message translates to:
  /// **'Copied from'**
  String get rolloutLinkedOriginal;

  /// Explains what a copy was copied from
  ///
  /// In en, this message translates to:
  /// **'A copy can pull changes from the rollout it was copied from.'**
  String get rolloutLinkedOriginalHelp;

  /// On the page of a copy
  ///
  /// In en, this message translates to:
  /// **'It was copied from a rollout in an environment you can\'t see, so you can\'t pull changes from it.'**
  String get rolloutLinkedUnseen;

  /// Explains the copies of a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 copy was made from this one. When you change it, the copy\'s editors decide whether to pull the change.} other{{count} copies were made from this one. When you change it, each copy\'s editors decide whether to pull the change.}}'**
  String rolloutLinkedCopies(int count);

  /// On the page of a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'What this rollout is linked to couldn\'t be loaded.'**
  String get rolloutLinkedFailed;

  /// Button that ends the link between a copy and its original
  ///
  /// In en, this message translates to:
  /// **'Unlink'**
  String get rolloutUnlink;

  /// Title of the dialog that ends the link
  ///
  /// In en, this message translates to:
  /// **'Unlink from {environment}?'**
  String rolloutUnlinkTitle(String environment);

  /// Title of the dialog that ends the link to one they cannot see
  ///
  /// In en, this message translates to:
  /// **'Unlink from the original?'**
  String get rolloutUnlinkTitleUnseen;

  /// Explains ending the link
  ///
  /// In en, this message translates to:
  /// **'This rollout carries on as it is, but you can\'t pull changes from {name} in {environment} any more.'**
  String rolloutUnlinkHelp(String name, String environment);

  /// Explains ending the link to one they cannot see
  ///
  /// In en, this message translates to:
  /// **'This rollout carries on as it is, but nobody can pull changes from the original any more.'**
  String get rolloutUnlinkHelpUnseen;

  /// Explains ending the link
  ///
  /// In en, this message translates to:
  /// **'You can\'t link them again. You would need to make a new copy.'**
  String get rolloutUnlinkForGood;

  /// Button that closes the dialog without ending the link
  ///
  /// In en, this message translates to:
  /// **'Keep the link'**
  String get rolloutUnlinkKeep;

  /// Title of a dialog
  ///
  /// In en, this message translates to:
  /// **'Skip this change?'**
  String get rolloutPullSkipTitle;

  /// Explains skipping the changes made to the original
  ///
  /// In en, this message translates to:
  /// **'{environment} keeps its own version. If the original changes again, you can pull then, and that includes what you skip now.'**
  String rolloutPullSkipHelp(String environment);

  /// Title of the page that pulls changes
  ///
  /// In en, this message translates to:
  /// **'Pull changes from {environment}'**
  String rolloutPullTitle(String environment);

  /// Comes before new strategies to match
  ///
  /// In en, this message translates to:
  /// **'This is new in {from}, and strategies are separate in each environment. Say which one in {to} it is.'**
  String rolloutPullMatchHelp(String from, String to);

  /// Error when two new strategies are matched to the same one
  ///
  /// In en, this message translates to:
  /// **'This one is chosen for {other} as well. Choose a different one, or leave one of them out.'**
  String rolloutPullChosenTwice(String other);

  /// Explains the choice to leave a change out
  ///
  /// In en, this message translates to:
  /// **'This change isn\'t pulled'**
  String get rolloutPullLeaveOutHelp;

  /// Title above why changes can not be pulled
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 change can\'t be pulled as it is} other{{count} changes can\'t be pulled as they are}}'**
  String rolloutPullCant(int count);

  /// Why a change can not be pulled
  ///
  /// In en, this message translates to:
  /// **'{what}: point {number} has already been applied here, with {done}. In {environment} it now has {wanted}. To use that, step back to before point {number}, then pull.'**
  String rolloutPullApplied(
    String what,
    int number,
    String done,
    String environment,
    String wanted,
  );

  /// Why a change can not be pulled
  ///
  /// In en, this message translates to:
  /// **'{what}: point {number} has already been applied here. In {environment} it now also has {wanted}. To use that, step back to before point {number}, then pull.'**
  String rolloutPullAppliedWithout(
    String what,
    int number,
    String environment,
    String wanted,
  );

  /// Why a change can not be pulled
  ///
  /// In en, this message translates to:
  /// **'{what}: {environment} has {wanted} at a new point, and a later point has already been applied here. To use it, step back to before that point, then pull.'**
  String rolloutPullTooLate(String what, String environment, String wanted);

  /// Title of the table of what a scheduled rollout does at each point
  ///
  /// In en, this message translates to:
  /// **'After pulling, {environment} will do this'**
  String rolloutPullAfter(String environment);

  /// Beside the title of the table
  ///
  /// In en, this message translates to:
  /// **'What changes is marked'**
  String get rolloutPullMarked;

  /// Heads a column
  ///
  /// In en, this message translates to:
  /// **'Point {number}, already applied'**
  String rolloutPullPointApplied(int number);

  /// Heads a column: a new point has come before it, or one has gone
  ///
  /// In en, this message translates to:
  /// **'Point {number}, was point {was}'**
  String rolloutPullPointWas(int number, int was);

  /// Heads a column
  ///
  /// In en, this message translates to:
  /// **'Removed, was point {was}'**
  String rolloutPullPointRemoved(int was);

  /// Label of a point
  ///
  /// In en, this message translates to:
  /// **'New point'**
  String get rolloutPullNewPoint;

  /// Button that changes when a point is
  ///
  /// In en, this message translates to:
  /// **'Change time'**
  String get rolloutPullMovePoint;

  /// Title of the dialog that changes when a point is
  ///
  /// In en, this message translates to:
  /// **'Change the time of point {number}'**
  String rolloutPullMovePointOf(int number);

  /// Error on a point that is at the same time as another
  ///
  /// In en, this message translates to:
  /// **'Another point is at this time'**
  String get rolloutPullSameTime;

  /// Error on a point whose time is before that of one that has been applied
  ///
  /// In en, this message translates to:
  /// **'This is before a point that has been applied'**
  String get rolloutPullTooEarly;

  /// Under the time of a point that has not been applied
  ///
  /// In en, this message translates to:
  /// **'This time has gone by'**
  String get rolloutPullGone;

  /// Under a strategy that the copy does not have yet
  ///
  /// In en, this message translates to:
  /// **'New in this rollout'**
  String get rolloutPullNewRow;

  /// Under a strategy that the original does not have any more
  ///
  /// In en, this message translates to:
  /// **'No longer changed'**
  String get rolloutPullRemovedRow;

  /// Read out for something that changes
  ///
  /// In en, this message translates to:
  /// **'{now}, was {was}'**
  String rolloutPullWasNow(String now, String was);

  /// Read out for something that goes
  ///
  /// In en, this message translates to:
  /// **'Removed, was {was}'**
  String rolloutPullWas(String was);

  /// Read out for something new
  ///
  /// In en, this message translates to:
  /// **'New: {now}'**
  String rolloutPullIsNew(String now);

  /// Title above the choice of when points are
  ///
  /// In en, this message translates to:
  /// **'Times'**
  String get rolloutPullTimes;

  /// A choice of when points are
  ///
  /// In en, this message translates to:
  /// **'Keep {environment}\'s times'**
  String rolloutPullKeepTimes(String environment);

  /// Explains a choice of when points are
  ///
  /// In en, this message translates to:
  /// **'Only a new point gets a time, spaced as it is in {environment}'**
  String rolloutPullKeepTimesHelp(String environment);

  /// A choice of when points are
  ///
  /// In en, this message translates to:
  /// **'Space the points as {environment} does'**
  String rolloutPullSpace(String environment);

  /// Explains a choice of when points are
  ///
  /// In en, this message translates to:
  /// **'The first point still to come stays where it is, and the others move'**
  String get rolloutPullSpaceHelp;

  /// Title above whether to unlock features
  ///
  /// In en, this message translates to:
  /// **'Locked features'**
  String get rolloutPullLocked;

  /// Comes before whether to unlock features
  ///
  /// In en, this message translates to:
  /// **'These are locked in {environment}, so this rollout can\'t change them unless it unlocks them.'**
  String rolloutPullLockedHelp(String environment);

  /// Title when what changed in the original makes no difference to its copy
  ///
  /// In en, this message translates to:
  /// **'Nothing this rollout does would change'**
  String get rolloutPullNoChange;

  /// What pulling changes leaves alone
  ///
  /// In en, this message translates to:
  /// **'Its name, owner, editors and lock choices stay as they are.'**
  String get rolloutPullStays;

  /// What pulling changes leaves alone
  ///
  /// In en, this message translates to:
  /// **'It stays paused until someone resumes it.'**
  String get rolloutPullStaysPaused;

  /// What pulling changes leaves alone
  ///
  /// In en, this message translates to:
  /// **'It stays scheduled.'**
  String get rolloutPullStaysScheduled;

  /// What pulling changes leaves alone
  ///
  /// In en, this message translates to:
  /// **'It stays a draft.'**
  String get rolloutPullStaysDraft;

  /// What pulling changes leaves alone
  ///
  /// In en, this message translates to:
  /// **'It stays cancelled.'**
  String get rolloutPullStaysCancelled;

  /// What pulling changes does to one that is running
  ///
  /// In en, this message translates to:
  /// **'It is running, so it is paused first.'**
  String get rolloutPullPausesFirst;

  /// Why nothing can be pulled
  ///
  /// In en, this message translates to:
  /// **'It can\'t be changed now, so nothing can be pulled.'**
  String get rolloutPullNotNow;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Pull changes'**
  String get rolloutPull;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Pause and pull'**
  String get rolloutPullPause;

  /// Title of a dialog
  ///
  /// In en, this message translates to:
  /// **'Pause and pull changes?'**
  String get rolloutPullPauseTitle;

  /// Explains pausing it
  ///
  /// In en, this message translates to:
  /// **'This rollout is running, and its next change is at {at}. It is paused before the changes are pulled.'**
  String rolloutPullPauseHelp(String at);

  /// Explains pausing it when it has no more changes to make
  ///
  /// In en, this message translates to:
  /// **'This rollout is running. It is paused before the changes are pulled.'**
  String get rolloutPullPauseHelpNoNext;

  /// Title when nothing was pulled
  ///
  /// In en, this message translates to:
  /// **'Something has changed'**
  String get rolloutPullMoved;

  /// Explains why nothing was pulled
  ///
  /// In en, this message translates to:
  /// **'This rollout or its original changed while you were looking, so nothing was pulled. This is how it is now: check it, and pull again.'**
  String get rolloutPullMovedHelp;

  /// Button that saves a scheduled rollout and lets it run
  ///
  /// In en, this message translates to:
  /// **'Save and enable'**
  String get rolloutSaveEnable;

  /// Explains the buttons that save a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'A draft does nothing until it is enabled. Once enabled, it runs at its times, and its changes are made in your name.'**
  String get rolloutDraftHelp;

  /// Comes before the reasons
  ///
  /// In en, this message translates to:
  /// **'It was saved as a draft, but it couldn\'t be enabled:'**
  String get rolloutSavedNotEnabled;

  /// Comes before the reasons, once the scheduled rollout is no longer on screen
  ///
  /// In en, this message translates to:
  /// **'“{name}” was saved as a draft, but it couldn\'t be enabled:'**
  String rolloutNamedNotEnabled(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Now'**
  String get rolloutNow;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Point {index} of {count}: {at}'**
  String rolloutPointOf(int index, int count, String at);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Play'**
  String get rolloutPlay;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Stop playing'**
  String get rolloutPausePlaying;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Previous point'**
  String get rolloutPreviousPoint;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Next point'**
  String get rolloutNextPoint;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Changed at this point'**
  String get rolloutChangedHere;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Default value'**
  String get rolloutDefaultValue;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Not set (null)'**
  String get rolloutNoValue;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'(empty)'**
  String get rolloutEmptyText;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Strategy\'s own percentage'**
  String get rolloutOwnPercentage;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Strategy {name}'**
  String rolloutTargetStrategy(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Application strategy {name}'**
  String rolloutTargetApplicationStrategy(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Portfolio strategy {name}'**
  String rolloutTargetPortfolioStrategy(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Feature group {name}'**
  String rolloutTargetGroup(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'{name} (no longer there)'**
  String rolloutTargetMissing(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Name'**
  String get rolloutName;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Description'**
  String get rolloutDescription;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Add a feature'**
  String get rolloutAddFeature;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'No more features to add'**
  String get rolloutNoMoreFeatures;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Remove {name}'**
  String rolloutRemoveFeature(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'What changes'**
  String get rolloutWhatChanges;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Choose a cell to set what changes at that time. An empty cell leaves things as they are.'**
  String get rolloutGridHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Add a point'**
  String get rolloutAddPoint;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Change the time'**
  String get rolloutMovePoint;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Remove {at}'**
  String rolloutRemovePoint(String at);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Already applied'**
  String get rolloutApplied;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Date and time'**
  String get rolloutTime;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'In your time zone, for example 2027-01-31 09:00'**
  String get rolloutTimeHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Enter a date and time like 2027-01-31 09:00'**
  String get rolloutTimeInvalid;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'There is already a point then, or it is before a point that has been applied'**
  String get rolloutTimeTaken;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Change the percentage'**
  String get rolloutSetPercentage;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Go back to the strategy\'s own percentage'**
  String get rolloutRemoveOverride;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Percentage (0 to 100)'**
  String get rolloutPercentage;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Enter percentages from 0 to 100'**
  String get rolloutNotAPercentage;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Change the value'**
  String get rolloutSetValue;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get rolloutValue;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Enter a number'**
  String get rolloutNotANumber;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Enter valid JSON'**
  String get rolloutNotJson;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Fill in a ramp'**
  String get rolloutFillRamp;

  /// Button that fills in a ramp's points
  ///
  /// In en, this message translates to:
  /// **'Fill in ramp'**
  String get rolloutFill;

  /// Button that sets what a scheduled rollout changes at a point
  ///
  /// In en, this message translates to:
  /// **'Set change'**
  String get rolloutSetChangeConfirm;

  /// Button that moves every point not yet applied
  ///
  /// In en, this message translates to:
  /// **'Move points'**
  String get rolloutShiftConfirm;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Strategy'**
  String get rolloutStrategy;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'From (%)'**
  String get rolloutRampFrom;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'To (%)'**
  String get rolloutRampTo;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Number of points'**
  String get rolloutRampCount;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Hours between points'**
  String get rolloutRampGap;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'A ramp has 1 to 100 points'**
  String get rolloutRampCountInvalid;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Points have to be at least a minute apart'**
  String get rolloutRampGapInvalid;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Move all points'**
  String get rolloutShift;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Hours later'**
  String get rolloutShiftHours;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Points already applied stay where they are. Use a negative number to move them earlier.'**
  String get rolloutShiftHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'That would move a point to before one that has been applied'**
  String get rolloutShiftTooFar;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Unlock {name} when this starts'**
  String rolloutUnlock(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Lock it again when this ends'**
  String get rolloutRelock;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Preview'**
  String get rolloutPreview;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Press play, or drag the slider, to see what each feature will serve after each point.'**
  String get rolloutPreviewHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'The preview couldn\'t be worked out. Try again later.'**
  String get rolloutPreviewFailed;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'It couldn\'t be saved. Try again later.'**
  String get rolloutSaveFailed;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'That didn\'t work. Try again later.'**
  String get rolloutActionFailed;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Give it a name.'**
  String get rolloutNeedsName;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Add at least one feature.'**
  String get rolloutNeedsFeature;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'A feature has nothing to change. Set a change, or remove the feature.'**
  String get rolloutFeatureUnchanged;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'A point has nothing to change. Set a change, or remove the point.'**
  String get rolloutPointEmpty;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Save as a draft'**
  String get rolloutSaveDraft;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Save'**
  String get rolloutSave;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Enable'**
  String get rolloutEnable;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout will run at its times, and its changes will be made in your name.'**
  String get rolloutEnableHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Disable'**
  String get rolloutDisable;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout goes back to being a draft. It hasn\'t changed anything yet.'**
  String get rolloutDisableHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Pause'**
  String get rolloutPause;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout changes nothing more until someone resumes it. What it has changed stays.'**
  String get rolloutPauseHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Resume'**
  String get rolloutResume;

  /// What resuming a scheduled rollout does. The enabler is a name, or “whoever enabled it”
  ///
  /// In en, this message translates to:
  /// **'This rollout carries on at its next point, in the name of {enabler}.'**
  String rolloutResumeHelp(String enabler);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Points have passed while this rollout was stopped. Resume applies all of them now, then carries on. To run them later instead, edit the rollout and move them first.'**
  String get rolloutResumeOverdue;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout was stepped back, so its points in the past have to be moved before it can resume. Edit the rollout first.'**
  String get rolloutResumeSteppedBack;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Retry now'**
  String get rolloutRetry;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Applies the changes that this rollout skipped.'**
  String get rolloutRetryHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Finish now'**
  String get rolloutFinishNow;

  /// What finishing a scheduled rollout now does. The enabler is a name, or “whoever enabled it”
  ///
  /// In en, this message translates to:
  /// **'Applies every remaining point of this rollout at once, in the name of {enabler}.'**
  String rolloutFinishNowHelp(String enabler);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Cancel rollout'**
  String get rolloutCancel;

  /// Button that closes the question of whether to cancel a scheduled rollout, without cancelling it
  ///
  /// In en, this message translates to:
  /// **'Keep rollout'**
  String get rolloutKeep;

  /// Title above the reasons the server gave for refusing to pause, resume or otherwise change a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'This couldn\'t be done'**
  String get rolloutActionRefused;

  /// In place of the name of whoever enabled a scheduled rollout, if it isn't known. It is part of a sentence
  ///
  /// In en, this message translates to:
  /// **'whoever enabled it'**
  String get rolloutItsEnabler;

  /// In place of the name of a scheduled rollout's owner, if it isn't known. It is part of a sentence
  ///
  /// In en, this message translates to:
  /// **'its owner'**
  String get rolloutItsOwner;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout stops for good unless someone resumes it. What it has changed stays.'**
  String get rolloutCancelHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Archive'**
  String get rolloutArchive;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout is hidden from the list unless archived ones are shown.'**
  String get rolloutArchiveHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Unarchive'**
  String get rolloutUnarchive;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'This rollout goes back to how it was, and you become its owner.'**
  String get rolloutUnarchiveHelp;

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Edit {name}'**
  String rolloutEditAction(String name);

  /// Scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'Actions for {name}'**
  String rolloutActionsFor(String name);

  /// Scheduled rollouts: a boolean value
  ///
  /// In en, this message translates to:
  /// **'On'**
  String get rolloutOn;

  /// Scheduled rollouts: a boolean value
  ///
  /// In en, this message translates to:
  /// **'Off'**
  String get rolloutOff;

  /// Action that undoes what a scheduled rollout changed after a point
  ///
  /// In en, this message translates to:
  /// **'Step back'**
  String get rolloutStepBack;

  /// Action for a running scheduled rollout: pause it, then choose where to step back to
  ///
  /// In en, this message translates to:
  /// **'Pause and step back'**
  String get rolloutPauseStepBack;

  /// Explains Pause and step back
  ///
  /// In en, this message translates to:
  /// **'This rollout is paused as soon as you confirm, so that nothing more changes while you choose what to undo. Nothing is undone until you confirm it on the next screen.'**
  String get rolloutPauseStepBackHelp;

  /// Status of a paused scheduled rollout on the step back screen
  ///
  /// In en, this message translates to:
  /// **'Paused for stepping back'**
  String get rolloutPausedToStepBack;

  /// Button that leaves the step back screen
  ///
  /// In en, this message translates to:
  /// **'Stop stepping back'**
  String get rolloutStopSteppingBack;

  /// Beside the button that leaves the step back screen
  ///
  /// In en, this message translates to:
  /// **'If you stop, nothing is undone and it stays paused.'**
  String get rolloutStopSteppingBackHelp;

  /// Help above the step back timeline
  ///
  /// In en, this message translates to:
  /// **'Drag back to the point to return to, or use the arrow keys.'**
  String get rolloutStepBackDrag;

  /// The first stop of the timeline
  ///
  /// In en, this message translates to:
  /// **'Before it started'**
  String get rolloutBeforeStart;

  /// A stop of the timeline
  ///
  /// In en, this message translates to:
  /// **'Point {number}'**
  String rolloutPointNumber(int number);

  /// Under a stop of the timeline
  ///
  /// In en, this message translates to:
  /// **'Not reached'**
  String get rolloutNotReached;

  /// Under a stop of the timeline that was caught up on, so was never stopped at
  ///
  /// In en, this message translates to:
  /// **'Passed over'**
  String get rolloutPassedOver;

  /// Under the handle of the step back timeline
  ///
  /// In en, this message translates to:
  /// **'Step back to here'**
  String get rolloutStepBackToHere;

  /// Shown when the point being looked at is not one the rollout can be stepped back to
  ///
  /// In en, this message translates to:
  /// **'It can\'t be stepped back to {point}. Choose another point, or before it started.'**
  String rolloutViewCannotStepBackTo(String point);

  /// What a screen reader says of the handle of the step back timeline
  ///
  /// In en, this message translates to:
  /// **'Step back to {stop}'**
  String rolloutStepBackHandle(String stop);

  /// Title of the table of what a step back changes
  ///
  /// In en, this message translates to:
  /// **'Stepping back to {point} changes'**
  String rolloutStepBackChanges(String point);

  /// Title of the table of what a step back to the start changes
  ///
  /// In en, this message translates to:
  /// **'Stepping back to the start changes'**
  String get rolloutStepBackStartChanges;

  /// Beside the title of the table
  ///
  /// In en, this message translates to:
  /// **'{features, plural, one{1 feature} other{{features} features}} · {values, plural, one{1 value} other{{values} values}}'**
  String rolloutStepBackSummary(int features, int values);

  /// Follows the summary beside the title of the table
  ///
  /// In en, this message translates to:
  /// **'{count} changed by someone since'**
  String rolloutStepBackSince(int count);

  /// Table heading
  ///
  /// In en, this message translates to:
  /// **'Feature'**
  String get rolloutColumnFeature;

  /// Table heading: the part of the feature
  ///
  /// In en, this message translates to:
  /// **'What'**
  String get rolloutColumnWhat;

  /// Table heading: what it was at a point
  ///
  /// In en, this message translates to:
  /// **'At {point}'**
  String rolloutColumnAt(String point);

  /// Table heading: what a step back does
  ///
  /// In en, this message translates to:
  /// **'Result'**
  String get rolloutColumnResult;

  /// What a step back does to a value
  ///
  /// In en, this message translates to:
  /// **'Goes back to {value}'**
  String rolloutStepBackGoesBack(String value);

  /// What a step back does to a value
  ///
  /// In en, this message translates to:
  /// **'No change'**
  String get rolloutStepBackNoChange;

  /// What a step back does to a value
  ///
  /// In en, this message translates to:
  /// **'Archived, so it stays as it is'**
  String get rolloutStepBackIsArchived;

  /// What a step back does to a value
  ///
  /// In en, this message translates to:
  /// **'Not changed, as it is locked'**
  String get rolloutStepBackIsLocked;

  /// Choice about a value that someone has changed
  ///
  /// In en, this message translates to:
  /// **'Keep {value}'**
  String rolloutStepBackKeep(String value);

  /// Choice about a value that someone changed before the scheduled rollout last did
  ///
  /// In en, this message translates to:
  /// **'Go back to {value}'**
  String rolloutStepBackPutBack(String value);

  /// Choice about a value that someone has changed
  ///
  /// In en, this message translates to:
  /// **'Overwrite with {value}'**
  String rolloutStepBackOverwriteWith(String value);

  /// Name of the choice about one value
  ///
  /// In en, this message translates to:
  /// **'{what} of {feature}'**
  String rolloutStepBackChoiceOf(String what, String feature);

  /// Under a value that someone changed after the scheduled rollout did
  ///
  /// In en, this message translates to:
  /// **'Changed by {name} at {at}, after this rollout set {value}'**
  String rolloutStepBackChangedAfter(String name, String at, String value);

  /// Under a value that someone changed between two points
  ///
  /// In en, this message translates to:
  /// **'Changed by {name} at {at}, between two points'**
  String rolloutStepBackChangedBetween(String name, String at);

  /// Under a value that has been changed, when nothing says by whom
  ///
  /// In en, this message translates to:
  /// **'Changed since this rollout set {value}'**
  String rolloutStepBackChangedSince(String value);

  /// Under the choice to overwrite a value of a locked feature
  ///
  /// In en, this message translates to:
  /// **'It is locked: overwriting it also needs it unlocked, below'**
  String get rolloutStepBackNeedsUnlock;

  /// Button that chooses to overwrite everything that was changed
  ///
  /// In en, this message translates to:
  /// **'Overwrite all changes'**
  String get rolloutStepBackOverwriteAll;

  /// Tick box beside the button that steps back to the start
  ///
  /// In en, this message translates to:
  /// **'Then cancel the rollout'**
  String get rolloutStepBackThenCancel;

  /// What happens on stepping back to a point
  ///
  /// In en, this message translates to:
  /// **'{environment} serves these values as soon as you step back. The rollout stays paused at {point} until you resume it, and points that have passed have to be moved first.'**
  String rolloutStepBackFooterPoint(String environment, String point);

  /// What happens on stepping back to the start
  ///
  /// In en, this message translates to:
  /// **'{environment} serves these values as soon as you step back. The rollout stays paused, as it was before it started, until you resume it, and points that have passed have to be moved first.'**
  String rolloutStepBackFooterStart(String environment);

  /// What happens on stepping back to the start and cancelling
  ///
  /// In en, this message translates to:
  /// **'{environment} serves these values as soon as you step back. The rollout is then cancelled, unless something could not be undone.'**
  String rolloutStepBackFooterCancels(String environment);

  /// What happens on stepping back a cancelled scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'{environment} serves these values as soon as you step back. The rollout stays cancelled.'**
  String rolloutStepBackFooterCancelled(String environment);

  /// Button that steps back to a point
  ///
  /// In en, this message translates to:
  /// **'Step back to {point} · {count, plural, =0{no changes} one{1 change} other{{count} changes}}'**
  String rolloutStepBackDo(String point, int count);

  /// Button that steps back to the start
  ///
  /// In en, this message translates to:
  /// **'Step back to the start · {count, plural, =0{no changes} one{1 change} other{{count} changes}}'**
  String rolloutStepBackDoStart(int count);

  /// The step back preview is empty
  ///
  /// In en, this message translates to:
  /// **'No feature value would change.'**
  String get rolloutStepBackNothing;

  /// The step back preview failed
  ///
  /// In en, this message translates to:
  /// **'What it would change couldn\'t be worked out. Try again later.'**
  String get rolloutStepBackCheckFailed;

  /// Button that asks for the step back preview again
  ///
  /// In en, this message translates to:
  /// **'Check again'**
  String get rolloutStepBackCheckAgain;

  /// A strategy that has been removed
  ///
  /// In en, this message translates to:
  /// **'No longer there, so it can\'t be put back'**
  String get rolloutStepBackStrategyGone;

  /// A feature that is archived
  ///
  /// In en, this message translates to:
  /// **'{name} is archived, so it stays as it is. If it is restored, step back again to undo it.'**
  String rolloutStepBackArchived(String name);

  /// Tick box to change a feature that is locked
  ///
  /// In en, this message translates to:
  /// **'Unlock {name} to step it back, and lock it again after'**
  String rolloutStepBackUnlock(String name);

  /// Explains the tick box to unlock a feature
  ///
  /// In en, this message translates to:
  /// **'If you don\'t unlock it, it isn\'t changed, and the step back is left incomplete.'**
  String get rolloutStepBackUnlockHelp;

  /// The part of a feature that is its lock
  ///
  /// In en, this message translates to:
  /// **'Lock'**
  String get rolloutStepBackLock;

  /// A feature is locked
  ///
  /// In en, this message translates to:
  /// **'Locked'**
  String get rolloutLocked;

  /// A feature is unlocked
  ///
  /// In en, this message translates to:
  /// **'Unlocked'**
  String get rolloutUnlocked;

  /// A step back failed, told to someone who has left its screen. The reasons follow
  ///
  /// In en, this message translates to:
  /// **'“{name}” couldn\'t be stepped back:'**
  String rolloutNotSteppedBack(String name);

  /// The reasons follow
  ///
  /// In en, this message translates to:
  /// **'“{name}” was stepped back, but it couldn\'t be cancelled:'**
  String rolloutSteppedBackNotCancelled(String name);

  /// Title of the question asked before a save that takes something away from scheduled rollouts
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Saving affects 1 scheduled rollout} other{Saving affects {count} scheduled rollouts}}'**
  String rolloutImpactTitle(int count);

  /// The scheduled rollouts, and what each would no longer change, follow
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{It changes something you are removing. After you save, it will skip that and carry on with the rest.} other{They change something you are removing. After you save, they will skip those changes and carry on with the rest.}}'**
  String rolloutImpactHelp(int count);

  /// What a scheduled rollout would no longer change, under its name, such as: checkout: Strategy beta
  ///
  /// In en, this message translates to:
  /// **'{feature}: {what}'**
  String rolloutImpactTarget(String feature, String what);

  /// Title when the server couldn't say whether a scheduled rollout is affected
  ///
  /// In en, this message translates to:
  /// **'Couldn\'t check scheduled rollouts'**
  String get rolloutImpactUnknownTitle;

  /// The server couldn't say whether a scheduled rollout is affected by a save
  ///
  /// In en, this message translates to:
  /// **'A scheduled rollout may change something you are removing. If one does, it will skip that after you save.'**
  String get rolloutImpactUnknown;

  /// Button that saves a change that takes something away from a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Save anyway'**
  String get rolloutImpactSave;

  /// Button that goes back to the changes without saving them
  ///
  /// In en, this message translates to:
  /// **'Keep editing'**
  String get rolloutImpactKeepEditing;

  /// Title of a warning before something that scheduled rollouts change is deleted. They follow
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{This affects 1 scheduled rollout} other{This affects {count} scheduled rollouts}}'**
  String rolloutImpactDeleteTitle(int count);

  /// What happens to scheduled rollouts when a shared strategy is deleted
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{It will skip the changes that use this strategy and carry on with the rest.} other{They will skip the changes that use this strategy and carry on with the rest.}}'**
  String rolloutImpactDeleteStrategy(int count);

  /// What happens to scheduled rollouts when a feature group is deleted
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{It will skip the changes that use this feature group and carry on with the rest.} other{They will skip the changes that use this feature group and carry on with the rest.}}'**
  String rolloutImpactDeleteGroup(int count);

  /// Title of the warning before deleting a strategy that only scheduled rollouts in environments they have no access to use
  ///
  /// In en, this message translates to:
  /// **'This affects scheduled rollouts you can\'t see'**
  String get rolloutImpactDeleteHiddenTitle;

  /// Under the title that says the scheduled rollouts affected can't be seen
  ///
  /// In en, this message translates to:
  /// **'They are in environments you don\'t have access to. They will skip the changes that use this strategy and carry on with the rest.'**
  String get rolloutImpactDeleteHidden;

  /// After the list of the scheduled rollouts that deleting a strategy affects
  ///
  /// In en, this message translates to:
  /// **'Others, in environments you don\'t have access to, are affected too.'**
  String get rolloutImpactDeleteHiddenToo;

  /// The server couldn't say whether a scheduled rollout uses the strategy being deleted
  ///
  /// In en, this message translates to:
  /// **'If one uses this strategy, it will skip those changes.'**
  String get rolloutImpactDeleteStrategyUnknown;

  /// The server couldn't say whether a scheduled rollout uses the feature group being deleted
  ///
  /// In en, this message translates to:
  /// **'If one uses this feature group, it will skip those changes.'**
  String get rolloutImpactDeleteGroupUnknown;

  /// Menu option and page title for a portfolio's environment policies
  ///
  /// In en, this message translates to:
  /// **'Environment policies'**
  String get environmentPolicies;

  /// Under the title of the environment policies page
  ///
  /// In en, this message translates to:
  /// **'A policy sets defaults for feature values in an environment and controls whether AI agents can make changes. Environment policies are optional. By default, the \"No policy\" settings apply when you create a new environment.'**
  String get envPoliciesInfo;

  /// Shown in place of the policies when reading them failed, with a Retry button
  ///
  /// In en, this message translates to:
  /// **'The portfolio\'s environment policies couldn\'t be read.'**
  String get envPoliciesLoadFailed;

  /// Shown where an environment has no policy, and as the choice that gives it none
  ///
  /// In en, this message translates to:
  /// **'No policy'**
  String get envPolicyNone;

  /// Title of the group of environments with no policy, on the environment policies page
  ///
  /// In en, this message translates to:
  /// **'No policy (default)'**
  String get envPolicyNoneDefault;

  /// Tooltip of the mark in the colour of an environment's policy
  ///
  /// In en, this message translates to:
  /// **'Policy: {name}'**
  String envPolicyNamed(String name);

  /// Button that opens the editor for a new policy, and its heading
  ///
  /// In en, this message translates to:
  /// **'New policy'**
  String get envPolicyNew;

  /// Heading of the policy editor
  ///
  /// In en, this message translates to:
  /// **'Edit policy'**
  String get envPolicyEdit;

  /// Read out for the Edit button of a policy
  ///
  /// In en, this message translates to:
  /// **'Edit policy {name}'**
  String envPolicyEditNamed(String name);

  /// Field
  ///
  /// In en, this message translates to:
  /// **'Policy name'**
  String get envPolicyName;

  /// Hint in the policy name field
  ///
  /// In en, this message translates to:
  /// **'For example, customer demo'**
  String get envPolicyNameHint;

  /// Error under the policy editor
  ///
  /// In en, this message translates to:
  /// **'Enter a policy name.'**
  String get envPolicyNameRequired;

  /// Error under the policy editor
  ///
  /// In en, this message translates to:
  /// **'This portfolio already has a policy called {name}.'**
  String envPolicyNameTaken(String name);

  /// Heading above the policies an environment can be given
  ///
  /// In en, this message translates to:
  /// **'Policy'**
  String get envPolicyPicker;

  /// Beside the name of the policy that can't be deleted
  ///
  /// In en, this message translates to:
  /// **'Original production policy'**
  String get envPolicyOriginal;

  /// Heading above the applications whose environments have a policy
  ///
  /// In en, this message translates to:
  /// **'Application'**
  String get envPolicyApplication;

  /// Shown for a policy no environment has
  ///
  /// In en, this message translates to:
  /// **'Not used by any environment yet.'**
  String get envPolicyUnused;

  /// In the policy editor
  ///
  /// In en, this message translates to:
  /// **'Used by {count, plural, =1{1 environment} other{{count} environments}} in this portfolio.'**
  String envPolicyImpact(int count);

  /// Heading above the colours a policy can have, with the chosen one
  ///
  /// In en, this message translates to:
  /// **'Colour: {colour}'**
  String envPolicyColourHeading(String colour);

  /// Tooltip of a colour another policy has
  ///
  /// In en, this message translates to:
  /// **'{colour}, used by {name}'**
  String envPolicyColourUsedBy(String colour, String name);

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Slate'**
  String get envPolicyColourSlate;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Red'**
  String get envPolicyColourRed;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Orange'**
  String get envPolicyColourOrange;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Amber'**
  String get envPolicyColourAmber;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Green'**
  String get envPolicyColourGreen;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Teal'**
  String get envPolicyColourTeal;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Blue'**
  String get envPolicyColourBlue;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Violet'**
  String get envPolicyColourViolet;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Pink'**
  String get envPolicyColourPink;

  /// A policy's colour
  ///
  /// In en, this message translates to:
  /// **'Brown'**
  String get envPolicyColourBrown;

  /// Heading in the policy editor above the choices a new feature starts with: Unlocked or Locked, and Available or Retired
  ///
  /// In en, this message translates to:
  /// **'Feature defaults'**
  String get envPolicyDefaultsTitle;

  /// Under the choice of Unlocked or Locked
  ///
  /// In en, this message translates to:
  /// **'Applies when a feature is created.'**
  String get envPolicyLockHelp;

  /// A choice: a new feature starts unlocked
  ///
  /// In en, this message translates to:
  /// **'Unlocked'**
  String get envPolicyUnlocked;

  /// A choice: a new feature starts locked
  ///
  /// In en, this message translates to:
  /// **'Locked'**
  String get envPolicyLocked;

  /// Under the choice of Available or Retired
  ///
  /// In en, this message translates to:
  /// **'Available features are sent to your SDKs. Retired ones aren\'t, until someone un-retires them.'**
  String get envPolicyRetireHelp;

  /// A choice: a new feature starts available, so it is sent to SDKs. The opposite of Retired
  ///
  /// In en, this message translates to:
  /// **'Available'**
  String get envPolicyAvailable;

  /// A choice: a new feature starts retired
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get envPolicyRetired;

  /// Heading above the choice of Can make changes or Can't make changes
  ///
  /// In en, this message translates to:
  /// **'AI agents'**
  String get envPolicyAiTitle;

  /// A choice: AI agents can make changes in the environments
  ///
  /// In en, this message translates to:
  /// **'Can make changes'**
  String get envPolicyAiYes;

  /// A choice: AI agents can't make changes in the environments
  ///
  /// In en, this message translates to:
  /// **'Can\'t make changes'**
  String get envPolicyAiNo;

  /// Checkbox
  ///
  /// In en, this message translates to:
  /// **'Show delete warning'**
  String get envPolicyDeleteWarning;

  /// Under the Show delete warning checkbox
  ///
  /// In en, this message translates to:
  /// **'Deleting one of these environments shows the stronger warning.'**
  String get envPolicyDeleteWarningHelp;

  /// Checkbox
  ///
  /// In en, this message translates to:
  /// **'Set legacy \"production\" field to true'**
  String get envPolicyLegacyProduction;

  /// Under the checkbox that sets the legacy production field
  ///
  /// In en, this message translates to:
  /// **'The \"production\" field has been deprecated since version 1.12. Only use this setting for scripts or integrations written for FeatureHub 1.11 or earlier that read an environment\'s \"production\" field. It doesn\'t affect features, or the SDKs in your applications.'**
  String get envPolicyLegacyProductionHelp;

  /// Label before what a policy means for a new feature, such as Locked when created
  ///
  /// In en, this message translates to:
  /// **'Feature defaults:'**
  String get envPolicyFeatureDefaults;

  /// Label before what a policy means for the environment itself, such as AI agents can make changes
  ///
  /// In en, this message translates to:
  /// **'Environment settings:'**
  String get envPolicyEnvironmentSettings;

  /// What a policy means for a new feature
  ///
  /// In en, this message translates to:
  /// **'Locked when created'**
  String get envPolicyFactLocked;

  /// What a policy means for a new feature
  ///
  /// In en, this message translates to:
  /// **'Unlocked when created'**
  String get envPolicyFactUnlocked;

  /// What a policy means for a new feature
  ///
  /// In en, this message translates to:
  /// **'Retired when created'**
  String get envPolicyFactRetired;

  /// What a policy means for a new feature
  ///
  /// In en, this message translates to:
  /// **'Available (un-retired) when created'**
  String get envPolicyFactAvailable;

  /// What a policy means for an environment
  ///
  /// In en, this message translates to:
  /// **'AI agents can make changes'**
  String get envPolicyFactAi;

  /// What a policy means for an environment
  ///
  /// In en, this message translates to:
  /// **'AI agents can\'t make changes'**
  String get envPolicyFactNoAi;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Save policy'**
  String get envPolicySave;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Create policy'**
  String get envPolicyCreate;

  /// Button: creates the policy and chooses it for the environment being edited
  ///
  /// In en, this message translates to:
  /// **'Create and use policy'**
  String get envPolicyCreateAndUse;

  /// Button that closes the policy editor within an environment's panel
  ///
  /// In en, this message translates to:
  /// **'Back to policies'**
  String get envPolicyBack;

  /// Notice
  ///
  /// In en, this message translates to:
  /// **'Policy {name} created'**
  String envPolicyCreated(String name);

  /// Notice
  ///
  /// In en, this message translates to:
  /// **'Policy {name} updated'**
  String envPolicyUpdated(String name);

  /// Notice
  ///
  /// In en, this message translates to:
  /// **'Policy {name} deleted'**
  String envPolicyDeleted(String name);

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Delete policy'**
  String get envPolicyDelete;

  /// Heading of the confirmation in the policy editor
  ///
  /// In en, this message translates to:
  /// **'Delete the policy {name}?'**
  String envPolicyDeleteTitle(String name);

  /// Label of the choice of another policy for the environments that have the one being deleted
  ///
  /// In en, this message translates to:
  /// **'Move its {count, plural, =1{1 environment} other{{count} environments}} to'**
  String envPolicyDeleteMove(int count);

  /// Error
  ///
  /// In en, this message translates to:
  /// **'The policy {name} wasn\'t deleted: someone else changed it, or the policy chosen in its place. Check them and try again.'**
  String envPolicyDeleteConflict(String name);

  /// Button that closes the confirmation of a delete
  ///
  /// In en, this message translates to:
  /// **'Keep it'**
  String get envPolicyKeep;

  /// Error under the policy editor
  ///
  /// In en, this message translates to:
  /// **'The policy {name} wasn\'t saved: someone else changed or deleted it. Close it and open it again to see it as it is now.'**
  String envPolicyChangedElsewhere(String name);

  /// Error under the policy editor
  ///
  /// In en, this message translates to:
  /// **'The policy {name} wasn\'t saved: the portfolio already has a policy with this name, or someone else changed it.'**
  String envPolicyConflict(String name);

  /// Error when something else is opened while a policy has unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Finish or cancel the policy first.'**
  String get envPolicyFinishFirst;

  /// Hint in the list of policies for an environment that has none
  ///
  /// In en, this message translates to:
  /// **'Choose a policy'**
  String get envPolicyChoose;

  /// Notice
  ///
  /// In en, this message translates to:
  /// **'{environment} now has the policy {policy}'**
  String envPolicyAssigned(String environment, String policy);

  /// Error in an environment's panel
  ///
  /// In en, this message translates to:
  /// **'The environment wasn\'t saved: someone deleted the policy {name}. Choose another and save again.'**
  String envPolicyRemovedMeanwhile(String name);

  /// Error in an environment's panel, which now shows it as it is
  ///
  /// In en, this message translates to:
  /// **'The environment {name} wasn\'t saved: someone else changed it. Check it and save again.'**
  String envChangedElsewhere(String name);

  /// Above the list of environments
  ///
  /// In en, this message translates to:
  /// **'In promotion order, first to last. Drag to reorder.'**
  String get envOrderHelp;

  /// Above the list of environments, for someone who can't change them
  ///
  /// In en, this message translates to:
  /// **'In promotion order, first to last.'**
  String get envOrderHelpReadOnly;

  /// Button that opens the panel for a new environment, and its heading
  ///
  /// In en, this message translates to:
  /// **'New environment'**
  String get envNew;

  /// Hint in the environment name field
  ///
  /// In en, this message translates to:
  /// **'For example, Staging'**
  String get envNameHint;

  /// Heading of the panel when no environment is open
  ///
  /// In en, this message translates to:
  /// **'Pick an environment to edit'**
  String get envPanelIdleTitle;

  /// In the panel when no environment is open
  ///
  /// In en, this message translates to:
  /// **'Its name and policy open here, so you can work down the list without leaving the page.'**
  String get envPanelIdle;

  /// In place of the list of environments
  ///
  /// In en, this message translates to:
  /// **'This application has no environments yet.'**
  String get envNone;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Create environment'**
  String get envCreateButton;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Save environment'**
  String get envSaveButton;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Delete environment'**
  String get envDeleteButton;

  /// Heading of the confirmation in the environment's panel
  ///
  /// In en, this message translates to:
  /// **'Delete the environment {name}?'**
  String envDeleteTitle(String name);

  /// In the confirmation, for an environment whose policy asks for the stronger warning
  ///
  /// In en, this message translates to:
  /// **'Applications using its API keys will stop getting features. This can\'t be undone.'**
  String get envDeleteStrong;

  /// In the confirmation of deleting an environment
  ///
  /// In en, this message translates to:
  /// **'This can\'t be undone.'**
  String get envDeleteOrdinary;

  /// Error when another environment is opened while one has unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Save or cancel your changes to {name} first.'**
  String envSaveFirst(String name);

  /// Error when another environment is opened while a new one with no name has unsaved changes
  ///
  /// In en, this message translates to:
  /// **'Save or cancel the new environment first.'**
  String get envSaveFirstUnnamed;

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Move {name} up'**
  String envMoveUp(String name);

  /// Button
  ///
  /// In en, this message translates to:
  /// **'Move {name} down'**
  String envMoveDown(String name);

  /// Button that opens what the features table can be narrowed by
  ///
  /// In en, this message translates to:
  /// **'Filters'**
  String get filtersButton;

  /// Button that opens what the features table can be narrowed by, when some are chosen
  ///
  /// In en, this message translates to:
  /// **'Filters {count}'**
  String filtersButtonActive(int count);

  /// Button that opens which environments the features table shows
  ///
  /// In en, this message translates to:
  /// **'Environments {shown} of {total}'**
  String environmentsShownButton(int shown, int total);

  /// Heading in the filters of the features table, above the types a feature can have
  ///
  /// In en, this message translates to:
  /// **'Type'**
  String get filterSectionType;

  /// Heading in the filters of the features table, above the portfolio's feature filters
  ///
  /// In en, this message translates to:
  /// **'Feature filters'**
  String get filterSectionFeatureFilters;

  /// Hint in the field that searches the list of feature filters
  ///
  /// In en, this message translates to:
  /// **'Find a filter'**
  String get findFeatureFilter;

  /// Shown when searching the list of feature filters finds nothing
  ///
  /// In en, this message translates to:
  /// **'No feature filter has this in its name.'**
  String get noFeatureFilterMatches;

  /// Heading above the environments the features table can show
  ///
  /// In en, this message translates to:
  /// **'Environments to show'**
  String get environmentsToShow;

  /// Button that shows every environment in the features table
  ///
  /// In en, this message translates to:
  /// **'Show all'**
  String get showAllEnvironments;

  /// Removable chip shown while the features table includes archived features
  ///
  /// In en, this message translates to:
  /// **'Including archived'**
  String get filterChipArchived;

  /// The small label above the current portfolio's name in the top bar
  ///
  /// In en, this message translates to:
  /// **'Portfolio'**
  String get navPortfolio;

  /// The small label above the current application's name in the top bar
  ///
  /// In en, this message translates to:
  /// **'Application'**
  String get navApplication;

  /// The application button when none is chosen
  ///
  /// In en, this message translates to:
  /// **'Choose an application'**
  String get navChooseApplication;

  /// Tooltip and accessible name of the portfolio button, with the full name
  ///
  /// In en, this message translates to:
  /// **'Switch portfolio: {name}'**
  String navSwitchPortfolio(String name);

  /// Tooltip and accessible name of the application button, with the full name
  ///
  /// In en, this message translates to:
  /// **'Switch application: {name}'**
  String navSwitchApplication(String name);

  /// Hint in the portfolio switcher's search field
  ///
  /// In en, this message translates to:
  /// **'Find a portfolio'**
  String get navFindPortfolio;

  /// Hint in the application switcher's search field
  ///
  /// In en, this message translates to:
  /// **'Find an application'**
  String get navFindApplication;

  /// How many of the portfolios or applications the switcher shows
  ///
  /// In en, this message translates to:
  /// **'{shown} of {total}'**
  String navShownOf(String shown, String total);

  /// The switcher's list when the search matches nothing
  ///
  /// In en, this message translates to:
  /// **'Nothing matches'**
  String get navNoMatch;

  /// The application switcher when there are none
  ///
  /// In en, this message translates to:
  /// **'This portfolio has no applications you can see.'**
  String get navNoApplications;

  /// Marks the current portfolio in the switcher
  ///
  /// In en, this message translates to:
  /// **'Current'**
  String get navCurrent;

  /// Link at the foot of the portfolio switcher
  ///
  /// In en, this message translates to:
  /// **'Manage portfolios'**
  String get navManagePortfolios;

  /// Link at the foot of the application switcher
  ///
  /// In en, this message translates to:
  /// **'All applications'**
  String get navAllApplications;

  /// Side menu heading over the current application's pages
  ///
  /// In en, this message translates to:
  /// **'Application'**
  String get menuApplicationHeading;

  /// Side menu heading over the current portfolio's pages
  ///
  /// In en, this message translates to:
  /// **'Portfolio'**
  String get menuPortfolioHeading;

  /// Side menu heading over the organization's pages
  ///
  /// In en, this message translates to:
  /// **'Organization'**
  String get menuOrganizationHeading;

  /// The Admin UI's version at the foot of the side menu
  ///
  /// In en, this message translates to:
  /// **'v{version}'**
  String menuVersion(String version);

  /// At the foot of the side menu, when a newer release of FeatureHub than the one running is out
  ///
  /// In en, this message translates to:
  /// **'New version available v{version}'**
  String newVersionAvailable(String version);

  /// The search box in the top bar, which opens the search
  ///
  /// In en, this message translates to:
  /// **'Search features, apps, people'**
  String get searchButton;

  /// Tooltip of the search box in the top bar
  ///
  /// In en, this message translates to:
  /// **'Search (Ctrl+K)'**
  String get searchShortcut;

  /// Hint in the search field
  ///
  /// In en, this message translates to:
  /// **'Search features, applications, strategies, groups, rollouts, people and pages'**
  String get searchHint;

  /// Search scope: only the current portfolio
  ///
  /// In en, this message translates to:
  /// **'This portfolio'**
  String get searchScopePortfolio;

  /// Search scope: every portfolio you can see
  ///
  /// In en, this message translates to:
  /// **'Everywhere'**
  String get searchScopeEverywhere;

  /// Heading of the features found
  ///
  /// In en, this message translates to:
  /// **'Features'**
  String get searchResultsFeatures;

  /// Heading of the applications found
  ///
  /// In en, this message translates to:
  /// **'Applications'**
  String get searchApplications;

  /// Heading of the people found
  ///
  /// In en, this message translates to:
  /// **'People'**
  String get searchPeople;

  /// Heading of the Admin UI pages found
  ///
  /// In en, this message translates to:
  /// **'Pages'**
  String get searchPages;

  /// Under a heading whose results were cut short
  ///
  /// In en, this message translates to:
  /// **'There are more: type more to narrow the search.'**
  String get searchMore;

  /// Shown before the query is long enough
  ///
  /// In en, this message translates to:
  /// **'Type at least 2 characters to search features, applications and people.'**
  String get searchTooShort;

  /// Shown when nothing at all was found
  ///
  /// In en, this message translates to:
  /// **'Nothing found for “{query}”.'**
  String searchNothing(String query);

  /// Shown when the search request failed
  ///
  /// In en, this message translates to:
  /// **'The search failed. Try again.'**
  String get searchFailed;

  /// Where a feature found is
  ///
  /// In en, this message translates to:
  /// **'{application} in {portfolio}'**
  String searchInPortfolio(String application, String portfolio);

  /// Tooltip of the search panel's close button
  ///
  /// In en, this message translates to:
  /// **'Close search'**
  String get searchClose;

  /// Keyboard help at the foot of the search panel
  ///
  /// In en, this message translates to:
  /// **'Enter opens the first result, Esc closes'**
  String get searchKeys;

  /// Tooltip of the help button in the top bar
  ///
  /// In en, this message translates to:
  /// **'Help and documentation'**
  String get helpMenu;

  /// Tooltip of the person's menu in the top bar
  ///
  /// In en, this message translates to:
  /// **'Your account: {name}'**
  String userMenu(String name);

  /// The signed-in person's role, under their name
  ///
  /// In en, this message translates to:
  /// **'Superuser'**
  String get userRoleSuperuser;

  /// The signed-in person's role in the current portfolio, under their name
  ///
  /// In en, this message translates to:
  /// **'Portfolio admin'**
  String get userRolePortfolioAdmin;

  /// The signed-in person's role when they are neither a superuser nor a portfolio admin
  ///
  /// In en, this message translates to:
  /// **'Member'**
  String get userRoleMember;

  /// The language choice in the person's menu
  ///
  /// In en, this message translates to:
  /// **'Language'**
  String get userLanguage;

  /// Heading of the service accounts found by the search
  ///
  /// In en, this message translates to:
  /// **'Service accounts'**
  String get searchResultsServiceAccounts;

  /// Heading of the application strategies found by the search
  ///
  /// In en, this message translates to:
  /// **'Application strategies'**
  String get searchApplicationStrategies;

  /// Heading of the portfolio strategies found by the search
  ///
  /// In en, this message translates to:
  /// **'Portfolio strategies'**
  String get searchPortfolioStrategies;

  /// Heading of the feature groups found by the search
  ///
  /// In en, this message translates to:
  /// **'Feature groups'**
  String get searchFeatureGroups;

  /// Heading of the scheduled rollouts found by the search
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollouts'**
  String get searchScheduledRollouts;

  /// Where a feature group or scheduled rollout found by the search is
  ///
  /// In en, this message translates to:
  /// **'{application} · {environment}'**
  String searchInEnvironment(String application, String environment);

  /// Title of the error shown when a search result's portfolio can't be switched to
  ///
  /// In en, this message translates to:
  /// **'Can\'t open that result'**
  String get searchCannotOpenTitle;

  /// Shown when a search result's portfolio can't be switched to
  ///
  /// In en, this message translates to:
  /// **'Its portfolio can\'t be opened: it may have been deleted, or you may no longer have access to it. Search again to see what you can open now.'**
  String get searchCannotOpen;

  /// Shown when a search result's application doesn't load in time, so its environment can't be chosen
  ///
  /// In en, this message translates to:
  /// **'Its application didn\'t open: it may have been deleted, or it is slow to load. Try the result again, or search again to see what you can open now.'**
  String get searchCannotOpenApplication;

  /// Title of the page that copies strategies between environments, and its menu item
  ///
  /// In en, this message translates to:
  /// **'Copy strategies'**
  String get copyStrategies;

  /// Under the page's title
  ///
  /// In en, this message translates to:
  /// **'Copy strategies from one environment to others. Who each strategy is for is copied exactly as it is, and you choose what it gives people in each environment.'**
  String get copyIntro;

  /// What a copy is called when there is another of the same name
  ///
  /// In en, this message translates to:
  /// **'{name} (from {environment})'**
  String copyNameOfCopy(String name, String environment);

  /// The end of a list: first is all but the last, already joined
  ///
  /// In en, this message translates to:
  /// **'{first} and {last}'**
  String copyListAnd(String first, String last);

  /// Between the items of a list, but not the last two
  ///
  /// In en, this message translates to:
  /// **', '**
  String get copyListSeparator;

  /// A value and the percentage who get it
  ///
  /// In en, this message translates to:
  /// **'{value} at {percentage}'**
  String copyValueAt(String value, String percentage);

  /// Label on a feature group's strategy
  ///
  /// In en, this message translates to:
  /// **'Group'**
  String get copyKindGroup;

  /// What an inline strategy is
  ///
  /// In en, this message translates to:
  /// **'Set on one feature. Each environment gets its own copy.'**
  String get copyAboutFeatureStrategy;

  /// What an application strategy is
  ///
  /// In en, this message translates to:
  /// **'Shared by the features of this application.'**
  String get copyAboutApplicationStrategy;

  /// What a portfolio strategy is
  ///
  /// In en, this message translates to:
  /// **'Shared by the applications of this portfolio.'**
  String get copyAboutPortfolioStrategy;

  /// What a group strategy is
  ///
  /// In en, this message translates to:
  /// **'Shared by the features in a feature group. Copied with its group.'**
  String get copyAboutGroupStrategy;

  /// Label of the environment to copy from
  ///
  /// In en, this message translates to:
  /// **'Copy from'**
  String get copyFrom;

  /// Label of the environments to copy to
  ///
  /// In en, this message translates to:
  /// **'Copy to'**
  String get copyTo;

  /// Under an environment whose values this person can't change: policy is its policy
  ///
  /// In en, this message translates to:
  /// **'{policy}, view only'**
  String copyViewOnly(String policy);

  /// Shown instead of the steps
  ///
  /// In en, this message translates to:
  /// **'There is nowhere to copy to: you can see only one environment of this application.'**
  String get copyNeedsTwoEnvironments;

  /// The first step
  ///
  /// In en, this message translates to:
  /// **'Choose features'**
  String get copyStepChoose;

  /// The second step, and the button that goes to it
  ///
  /// In en, this message translates to:
  /// **'Set values'**
  String get copyStepValues;

  /// The last step
  ///
  /// In en, this message translates to:
  /// **'Review and copy'**
  String get copyStepReview;

  /// A step with how it is going
  ///
  /// In en, this message translates to:
  /// **'{step} ({note})'**
  String copyStepNote(String step, String note);

  /// How many features are chosen, in a step's name
  ///
  /// In en, this message translates to:
  /// **'{count} chosen'**
  String copyChosenCount(int count);

  /// How many things need fixing or an answer, in a step's name
  ///
  /// In en, this message translates to:
  /// **'{count} to sort out'**
  String copyToDo(int count);

  /// Goes to the step before
  ///
  /// In en, this message translates to:
  /// **'Back'**
  String get copyBack;

  /// Goes to the last step
  ///
  /// In en, this message translates to:
  /// **'Review'**
  String get copyReview;

  /// The button that copies
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Copy to 1 environment} other{Copy to {count} environments}}'**
  String copyDo(int count);

  /// The button that copies, while it does
  ///
  /// In en, this message translates to:
  /// **'Copying...'**
  String get copyCopying;

  /// Label of the search
  ///
  /// In en, this message translates to:
  /// **'Add features or feature groups from {environment}'**
  String copyFind(String environment);

  /// Under the search
  ///
  /// In en, this message translates to:
  /// **'Searches names, keys, strategies and feature groups'**
  String get copyFindHelp;

  /// Heading of the features found
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 feature} other{{count} features}}'**
  String copyFeaturesFound(int count);

  /// When the search finds nothing
  ///
  /// In en, this message translates to:
  /// **'No features match.'**
  String get copyNoFeatures;

  /// Adds every feature found that isn't added yet
  ///
  /// In en, this message translates to:
  /// **'Add all {count}'**
  String copyAddAll(int count);

  /// Adds a feature found
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get copyAdd;

  /// The button that adds a feature, for screen readers
  ///
  /// In en, this message translates to:
  /// **'Add {feature}'**
  String copyAddFeature(String feature);

  /// On a feature found that is added: pressing it removes it again
  ///
  /// In en, this message translates to:
  /// **'Added'**
  String get copyAdded;

  /// The button that removes a feature found, for screen readers
  ///
  /// In en, this message translates to:
  /// **'{feature} is added. Remove it'**
  String copyAddedFeature(String feature);

  /// Removes everything chosen
  ///
  /// In en, this message translates to:
  /// **'Remove all'**
  String get copyRemoveAll;

  /// About features that match the search but can't be added
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 more has no strategies in {environment}, so there is nothing to copy.} other{{count} more have no strategies in {environment}, so there is nothing to copy.}}'**
  String copyNothingFrom(int count, String environment);

  /// Tooltip: closes what the search found
  ///
  /// In en, this message translates to:
  /// **'Close the results'**
  String get copyCloseFound;

  /// Shows more of the features found: count is how many aren't shown
  ///
  /// In en, this message translates to:
  /// **'Show {count} more'**
  String copyShowMore(int count);

  /// What a group's strategy gives a feature
  ///
  /// In en, this message translates to:
  /// **'{feature}: {value}'**
  String copyGivesFeature(String feature, String value);

  /// Chooses every feature of a group
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Add its feature} other{Add all {count} features}}'**
  String copyGroupAddAll(int count);

  /// Chooses the features of a group that aren't chosen yet
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Add the last one} other{Add the other {count}}}'**
  String copyGroupAddRest(int count);

  /// When nothing can be chosen
  ///
  /// In en, this message translates to:
  /// **'There are no strategies in {environment} to copy.'**
  String copyNoStrategies(String environment);

  /// Tooltip of a strategy's info button
  ///
  /// In en, this message translates to:
  /// **'Show details of {strategy}'**
  String copyShowDetails(String strategy);

  /// Tooltip of a strategy's info button when it is open
  ///
  /// In en, this message translates to:
  /// **'Hide details of {strategy}'**
  String copyHideDetails(String strategy);

  /// A strategy and its feature
  ///
  /// In en, this message translates to:
  /// **'{strategy} on {feature}'**
  String copyStrategyOn(String strategy, String feature);

  /// What no strategy gives
  ///
  /// In en, this message translates to:
  /// **'Everyone else in {environment} gets {value}'**
  String copyEveryoneElse(String environment, String value);

  /// A strategy an environment has, and what it gives there
  ///
  /// In en, this message translates to:
  /// **'Already in {environment}: {value}'**
  String copyThereAlready(String environment, String value);

  /// A strategy whose name is used
  ///
  /// In en, this message translates to:
  /// **'{environment} has another of the same name, with different rules'**
  String copyThereDifferent(String environment);

  /// A strategy an environment doesn't have
  ///
  /// In en, this message translates to:
  /// **'Not in {environment} yet'**
  String copyNotThere(String environment);

  /// Beside a lock
  ///
  /// In en, this message translates to:
  /// **'Locked in {environment}'**
  String copyLockedIn(String environment);

  /// Beside a lock, about a group's features
  ///
  /// In en, this message translates to:
  /// **'{locked} of {count} locked in {environment}'**
  String copySomeLockedIn(int locked, int count, String environment);

  /// Beside an open lock
  ///
  /// In en, this message translates to:
  /// **'Unlocked in {environment} for this copy, then locked again'**
  String copyUnlockedIn(String environment);

  /// Heading of what is chosen
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =0{Nothing chosen yet} =1{1 feature to copy} other{{count} features to copy}}'**
  String copyChosen(int count);

  /// When nothing is chosen
  ///
  /// In en, this message translates to:
  /// **'Search above to add the features that work together. You can come back and change them at any step.'**
  String get copyChosenHelp;

  /// Tooltip: takes a feature out of what is chosen
  ///
  /// In en, this message translates to:
  /// **'Remove {feature}'**
  String copyRemove(String feature);

  /// About a group with only some of its features chosen
  ///
  /// In en, this message translates to:
  /// **'A feature group is copied whole, so its strategy is left out unless you add {features}.'**
  String copyGroupIncomplete(String features);

  /// Asks whether to create a group
  ///
  /// In en, this message translates to:
  /// **'You have all of its features. Create this group in the other environments too?'**
  String get copyGroupAsk;

  /// Answers whether to create a group
  ///
  /// In en, this message translates to:
  /// **'Create the group'**
  String get copyGroupCreate;

  /// Answers whether to create a group
  ///
  /// In en, this message translates to:
  /// **'Leave its strategy out'**
  String get copyGroupLeave;

  /// Ticks an environment to create a group in
  ///
  /// In en, this message translates to:
  /// **'in {environment}'**
  String copyGroupIn(String environment);

  /// About a group being created
  ///
  /// In en, this message translates to:
  /// **'Some of its features are locked in {environments}. You can unlock them for this copy in Set values.'**
  String copyGroupLockedIn(String environments);

  /// Under a group's name in Set values
  ///
  /// In en, this message translates to:
  /// **'Feature group, copied with all of its features'**
  String get copyGroupWhole;

  /// At the top of Set values
  ///
  /// In en, this message translates to:
  /// **'Set what each strategy gives people in each environment. Who each is for is copied exactly as it is.'**
  String get copyValuesIntro;

  /// After Fill new strategies with is changed
  ///
  /// In en, this message translates to:
  /// **'New strategies in {environment} filled in again.'**
  String copyRefilled(String environment);

  /// Undoes the last fill, or an unlock
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get copyUndo;

  /// Label of the choice of what new strategies start with
  ///
  /// In en, this message translates to:
  /// **'Fill new strategies with'**
  String get copyFillWith;

  /// A new strategy starts with the default value
  ///
  /// In en, this message translates to:
  /// **'What everyone gets now, 0%'**
  String get copyFillEveryoneGets;

  /// A new strategy starts with no value
  ///
  /// In en, this message translates to:
  /// **'Off or empty, 0%'**
  String get copyFillEmpty;

  /// A new strategy starts with what it gives where it is copied from
  ///
  /// In en, this message translates to:
  /// **'Same as {environment}'**
  String copyFillSame(String environment);

  /// About an environment
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 feature is locked, so it\'s left out.} other{{count} features are locked, so they\'re left out.}}'**
  String copyLockedCount(int count);

  /// About an environment
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 feature is locked, and you don\'t have permission to unlock it, so it\'s left out.} other{{count} features are locked, and you don\'t have permission to unlock them, so they\'re left out.}}'**
  String copyLockedNoPermission(int count);

  /// About an environment
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 is unlocked for this copy, then locked again.} other{{count} are unlocked for this copy, then locked again.}}'**
  String copyUnlockedCount(int count);

  /// Unlocks an environment's locked features
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Unlock it for this copy} other{Unlock {count} for this copy}}'**
  String copyUnlockCount(int count);

  /// Undoes unlocking an environment's features
  ///
  /// In en, this message translates to:
  /// **'Keep locked and leave out'**
  String get copyKeepLocked;

  /// Unlocks a feature, or a group's features
  ///
  /// In en, this message translates to:
  /// **'Unlock in {environment} for this copy'**
  String copyUnlock(String environment);

  /// What a strategy gives in the environment copied from
  ///
  /// In en, this message translates to:
  /// **'{environment}: {value}'**
  String copyInSource(String environment, String value);

  /// Asks what to do about a name that is used
  ///
  /// In en, this message translates to:
  /// **'{environment} has another strategy called {name}, with different rules.'**
  String copyClashStrategy(String environment, String name);

  /// Asks what to do about a name that is used
  ///
  /// In en, this message translates to:
  /// **'{environment} has another feature group called {name}.'**
  String copyClashGroup(String environment, String name);

  /// About a group that is there already
  ///
  /// In en, this message translates to:
  /// **'{environment} already has a feature group called {name}, with the same rules and features.'**
  String copyClashGroupAlike(String environment, String name);

  /// Answers what to do about a name that is used
  ///
  /// In en, this message translates to:
  /// **'Keep the one there'**
  String get copyClashKeep;

  /// Answers what to do about a name that is used
  ///
  /// In en, this message translates to:
  /// **'Add the one from {environment} as well'**
  String copyClashAdd(String environment);

  /// Leaves a strategy out of one environment
  ///
  /// In en, this message translates to:
  /// **'Leave out'**
  String get copySkip;

  /// Undoes leaving a strategy out
  ///
  /// In en, this message translates to:
  /// **'Copy it after all'**
  String get copyUnskip;

  /// Label of a value
  ///
  /// In en, this message translates to:
  /// **'Value'**
  String get copyValue;

  /// What a field is about, for screen readers
  ///
  /// In en, this message translates to:
  /// **'{feature}, {strategy}, {environment}'**
  String copyCellOf(String feature, String strategy, String environment);

  /// A field's name, for screen readers
  ///
  /// In en, this message translates to:
  /// **'Value for {what}'**
  String copyValueFor(String what);

  /// A field's name, for screen readers
  ///
  /// In en, this message translates to:
  /// **'Percentage for {what}'**
  String copyPercentageFor(String what);

  /// A problem with a percentage
  ///
  /// In en, this message translates to:
  /// **'The percentages of this feature\'s strategies add up to more than 100% here.'**
  String get copyOver100;

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'Already in {environment}. Nothing changes unless you edit it.'**
  String copyNoteUnchanged(String environment);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'The feature is retired in {environment}, so nobody sees this.'**
  String copyNoteRetired(String environment);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'Already there. Changes from {value}.'**
  String copyNoteWas(String value);

  /// Under a value at 0%
  ///
  /// In en, this message translates to:
  /// **'Nobody gets this yet.'**
  String get copyNoteNobody;

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'Same as everyone else gets, so nothing changes.'**
  String get copyNoteSame;

  /// Under a value that is the same as everyone else gets, when a strategy that gives something else is checked after it
  ///
  /// In en, this message translates to:
  /// **'Checked before {strategy}, so anyone who matches both gets {value} instead.'**
  String copyNoteCheckedBefore(String strategy, String value);

  /// Under a value at 0% whose strategy has rules
  ///
  /// In en, this message translates to:
  /// **'0% means no limit here, so everyone who matches gets {value}. To hold it back, set the value to {default_}.'**
  String copyNoteNoLimit(String value, String default_);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'{percentage} of people who match get {value}.'**
  String copyNoteSomeMatching(String percentage, String value);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'Everyone who matches gets {value}.'**
  String copyNoteMatching(String value);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'{percentage} of everyone gets {value}.'**
  String copyNoteSome(String percentage, String value);

  /// Under a value
  ///
  /// In en, this message translates to:
  /// **'Everyone gets {value}.'**
  String copyNoteEveryone(String value);

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'Locked in {environment}, so it\'s left out.'**
  String copyLeftLocked(String environment);

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'{environment} has another of the same name. Choose what to do in Set values.'**
  String copyLeftClash(String environment);

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'You kept the one of the same name in {environment}.'**
  String copyLeftKept(String environment);

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'You left it out.'**
  String get copyLeftSkipped;

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'Already in {environment}, and unchanged.'**
  String copyLeftUnchanged(String environment);

  /// Why something isn't copied
  ///
  /// In en, this message translates to:
  /// **'The feature has no value in {environment} to add it to.'**
  String copyLeftNoValue(String environment);

  /// Why a group isn't copied
  ///
  /// In en, this message translates to:
  /// **'Not all of its features are chosen.'**
  String get copyLeftGroupIncomplete;

  /// Why a group isn't copied
  ///
  /// In en, this message translates to:
  /// **'You left it out.'**
  String get copyLeftGroupLeft;

  /// Why a group isn't copied
  ///
  /// In en, this message translates to:
  /// **'Not created, as some of its features are locked in {environment}.'**
  String copyLeftGroupLocked(String environment);

  /// In the review
  ///
  /// In en, this message translates to:
  /// **'{value}, to nobody yet (0%)'**
  String copyToNobody(String value);

  /// In the review
  ///
  /// In en, this message translates to:
  /// **'{value}, to all who match (0% is no limit)'**
  String copyToAllMatching(String value);

  /// In the review
  ///
  /// In en, this message translates to:
  /// **'Everyone else gets {value}'**
  String copyEveryoneElseGets(String value);

  /// Heading in the review
  ///
  /// In en, this message translates to:
  /// **'Not copied'**
  String get copyNotCopied;

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'Nothing to copy'**
  String get copyNothing;

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'Everything chosen is locked, left out or already there.'**
  String get copyNothingWhy;

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'People will see a change'**
  String get copyPeopleSee;

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'{values, plural, =1{1 value is copied.} other{{values} values are copied.}} {features, plural, =1{What people get changes for 1 feature, shown in bold.} other{What people get changes for {features} features, shown in bold.}}'**
  String copyPeopleSeeDetail(int values, int features);

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'Nobody will see a change'**
  String get copyNobodySees;

  /// In the review of an environment
  ///
  /// In en, this message translates to:
  /// **'{values, plural, =1{1 value is copied, ready for you to turn on later.} other{{values} values are copied, ready for you to turn on later.}}'**
  String copyNobodySeesDetail(int values);

  /// What is in the way of going on
  ///
  /// In en, this message translates to:
  /// **'Choose at least one environment to copy to.'**
  String get copyNeedsTarget;

  /// What is in the way of going on
  ///
  /// In en, this message translates to:
  /// **'Choose at least one feature.'**
  String get copyNeedsFeature;

  /// What is in the way of going on
  ///
  /// In en, this message translates to:
  /// **'Decide whether to create the {group} group.'**
  String copyNeedsGroupChoice(String group);

  /// What is in the way of copying
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 name is there already: choose what to do about it in Set values.} other{{count} names are there already: choose what to do about them in Set values.}}'**
  String copyNeedsAnswers(int count);

  /// What is in the way of copying
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 value needs fixing in Set values.} other{{count} values need fixing in Set values.}}'**
  String copyNeedsFixing(int count);

  /// What is in the way of copying
  ///
  /// In en, this message translates to:
  /// **'There is nothing to copy.'**
  String get copyNeedsSomething;

  /// Beside the button that copies
  ///
  /// In en, this message translates to:
  /// **'Each environment is copied to completely, or not at all.'**
  String get copyAllOrNothing;

  /// Worth knowing before going on
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 feature group is left out, as not all of its features are chosen.} other{{count} feature groups are left out, as not all of their features are chosen.}}'**
  String copyIncompleteGroups(int count);

  /// When an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'Nothing was copied'**
  String get copyFailed;

  /// When the server's answer about an environment never came
  ///
  /// In en, this message translates to:
  /// **'This may have been copied'**
  String get copyUncertain;

  /// Why it isn't known whether an environment was copied to
  ///
  /// In en, this message translates to:
  /// **'The server didn\'t say whether it was copied. Review it again to see what is there now.'**
  String get copyUncertainWhy;

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'There was nothing to copy'**
  String get copyNothingWas;

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'Copied, and people now see a change'**
  String get copyDoneSeen;

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'Copied, and nobody sees a change'**
  String get copyDoneUnseen;

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'Feature groups created: {groups}'**
  String copyGroupsCreated(String groups);

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'Features you unlocked for the copy are locked again.'**
  String get copyRelocked;

  /// About an environment, once it is done
  ///
  /// In en, this message translates to:
  /// **'To raise the percentages over time, start a scheduled rollout with these features.'**
  String get copyRolloutHint;

  /// Starts a scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Create scheduled rollout'**
  String get copyRollout;

  /// Goes back with only the environments that failed
  ///
  /// In en, this message translates to:
  /// **'Review those not copied'**
  String get copyTryAgain;

  /// Starts again with the same environments
  ///
  /// In en, this message translates to:
  /// **'Start another copy'**
  String get copyAnother;

  /// Why an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'Something went wrong. Check that the server can be reached and that you can still change values there, then review it again.'**
  String get copyFailedUnknown;

  /// Why an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'{name} was changed by someone else.'**
  String copyFailedChanged(String name);

  /// Why an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'Someone else was changing one of the features.'**
  String get copyFailedChangedSomething;

  /// Why an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'{name} was locked by someone else.'**
  String copyFailedLocked(String name);

  /// Why an environment wasn't copied to
  ///
  /// In en, this message translates to:
  /// **'{name}, or one of its strategies, is no longer there.'**
  String copyFailedMissing(String name);

  /// What a scheduled rollout sets at a point: what is a strategy or the default value
  ///
  /// In en, this message translates to:
  /// **'{what} to {value}'**
  String rolloutChangeTo(String what, String value);

  /// Title of the banner on a feature value's page
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout \"{name}\" changes this value'**
  String featureRolloutTitle(String name);

  /// Who a scheduled rollout makes its changes as
  ///
  /// In en, this message translates to:
  /// **'Enabled by {name}'**
  String featureRolloutEnabledBy(String name);

  /// What a scheduled rollout does next to the feature value on the page
  ///
  /// In en, this message translates to:
  /// **'Next change, {at}: {changes}'**
  String featureRolloutNext(String at, String changes);

  /// What a stopped scheduled rollout does next to the feature value on the page
  ///
  /// In en, this message translates to:
  /// **'Its next change, once it is resumed, is the one for {at}: {changes}'**
  String featureRolloutNextStopped(String at, String changes);

  /// Shown when a scheduled rollout has no more changes for the feature value on the page
  ///
  /// In en, this message translates to:
  /// **'It has nothing left to change here.'**
  String get featureRolloutNothingLeft;

  /// Warning on the banner on a feature value's page
  ///
  /// In en, this message translates to:
  /// **'If you change what it sets, its next change replaces yours.'**
  String get featureRolloutOverwrites;

  /// Shown beside a Reload button, when the page has changes that aren't saved
  ///
  /// In en, this message translates to:
  /// **'A scheduled rollout has changed this value since you opened it. Reloading shows it as it is now, without any changes you haven\'t saved.'**
  String get featureRolloutChangedSince;

  /// Button that shows the feature value as a scheduled rollout left it
  ///
  /// In en, this message translates to:
  /// **'Reload the value'**
  String get featureRolloutReload;

  /// Button that opens the scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'View scheduled rollout'**
  String get featureRolloutOpen;

  /// Badge on a cell of the features table: when a scheduled rollout next changes it
  ///
  /// In en, this message translates to:
  /// **'Changes {at}'**
  String featureRolloutBadgeNext(String at);

  /// Badge on a cell of the features table, when there is no more to say
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout'**
  String get featureRolloutBadge;

  /// Badge on a cell of the features table: something is wrong with its scheduled rollout
  ///
  /// In en, this message translates to:
  /// **'Rollout needs attention'**
  String get featureRolloutBadgeProblem;

  /// Badge on a cell of the features table
  ///
  /// In en, this message translates to:
  /// **'Rollout paused'**
  String get featureRolloutBadgePaused;

  /// Button that undoes what was just done
  ///
  /// In en, this message translates to:
  /// **'Undo'**
  String get undo;

  /// Read out by a screen reader while changes are being saved
  ///
  /// In en, this message translates to:
  /// **'Saving'**
  String get saving;

  /// Above the table of groups' permissions
  ///
  /// In en, this message translates to:
  /// **'What each group can do in each environment. Pick one to change it, or pick a group to see everything it can do.'**
  String get accessGroupsIntro;

  /// Above the table of service accounts' permissions
  ///
  /// In en, this message translates to:
  /// **'What each service account can do in each environment. Pick one to change it, or pick a service account to see everything it can do.'**
  String get accessServiceAccountsIntro;

  /// A level of access to an environment
  ///
  /// In en, this message translates to:
  /// **'No access'**
  String get accessLevelNone;

  /// A level of access to an environment
  ///
  /// In en, this message translates to:
  /// **'View'**
  String get accessLevelView;

  /// A level of access to an environment
  ///
  /// In en, this message translates to:
  /// **'Change'**
  String get accessLevelChange;

  /// A level of access to an environment
  ///
  /// In en, this message translates to:
  /// **'Manage'**
  String get accessLevelManage;

  /// A mix of permissions in an environment that isn't one of the levels
  ///
  /// In en, this message translates to:
  /// **'Custom'**
  String get accessLevelCustom;

  /// What the No access level allows
  ///
  /// In en, this message translates to:
  /// **'Can\'t see this environment'**
  String get accessLevelNoneHelp;

  /// What the View level allows
  ///
  /// In en, this message translates to:
  /// **'Sees values, changes nothing'**
  String get accessLevelViewHelp;

  /// What the Change level allows
  ///
  /// In en, this message translates to:
  /// **'Changes and retires values'**
  String get accessLevelChangeHelp;

  /// What the Manage level allows
  ///
  /// In en, this message translates to:
  /// **'Changes, retires, locks and unlocks values'**
  String get accessLevelManageHelp;

  /// What the Custom level is
  ///
  /// In en, this message translates to:
  /// **'A mix of single permissions'**
  String get accessLevelCustomHelp;

  /// What a level allows, with reading extended data as well
  ///
  /// In en, this message translates to:
  /// **'{access}, and reads extended data'**
  String accessWithExtendedData(String access);

  /// Under a group's name: the environment its access is being changed in
  ///
  /// In en, this message translates to:
  /// **'in {environment}'**
  String accessInEnvironment(String environment);

  /// A cell of the permissions table, read out by a screen reader
  ///
  /// In en, this message translates to:
  /// **'{name} in {environment}: {level}'**
  String accessCell(String name, String environment, String level);

  /// Names the choice of level for an environment, for a screen reader
  ///
  /// In en, this message translates to:
  /// **'Access to {environment}'**
  String accessTo(String environment);

  /// Marks an environment whose permissions were changed but not saved
  ///
  /// In en, this message translates to:
  /// **'Not saved'**
  String get accessNotSaved;

  /// Button that shows each permission in an environment
  ///
  /// In en, this message translates to:
  /// **'Single permissions for {environment}'**
  String accessSinglePermissions(String environment);

  /// Beside the single permissions
  ///
  /// In en, this message translates to:
  /// **'Read comes with every other permission.'**
  String get accessReadComesWith;

  /// Heading above what a group may do with features and strategies
  ///
  /// In en, this message translates to:
  /// **'Across the whole application'**
  String get accessWholeApplication;

  /// What a group may do with the features of an application
  ///
  /// In en, this message translates to:
  /// **'Features'**
  String get accessFeatures;

  /// What a group may do with the strategies of an application
  ///
  /// In en, this message translates to:
  /// **'Application strategies'**
  String get accessStrategies;

  /// No permission to create, edit or delete
  ///
  /// In en, this message translates to:
  /// **'None'**
  String get accessApplicationNone;

  /// Permission to create, but not to edit or delete
  ///
  /// In en, this message translates to:
  /// **'Create'**
  String get accessApplicationCreate;

  /// Permission to create, edit and delete
  ///
  /// In en, this message translates to:
  /// **'Create, edit, delete'**
  String get accessApplicationAll;

  /// Under the name of an administrators group
  ///
  /// In en, this message translates to:
  /// **'Always full access'**
  String get accessAdministrators;

  /// Shown in place of an administrators group's permissions
  ///
  /// In en, this message translates to:
  /// **'This portfolio\'s administrators can always do everything in every application, so there is nothing to set.'**
  String get accessAdministratorsHelp;

  /// Under the name of a group that has the Group Member Manager role
  ///
  /// In en, this message translates to:
  /// **'Manages group members only'**
  String get accessMemberManagers;

  /// Shown in place of the permissions of a group that has the Group Member Manager role
  ///
  /// In en, this message translates to:
  /// **'A group with the Group Member Manager role can\'t be given permissions. Take that role away on the Groups page first.'**
  String get accessMemberManagersHelp;

  /// Warning when a group is given more access to a production environment
  ///
  /// In en, this message translates to:
  /// **'This is production. Everyone in {name} would be able to make live changes.'**
  String accessProductionGroup(String name);

  /// Warning when a service account is given more access to a production environment
  ///
  /// In en, this message translates to:
  /// **'This is production. Anything using {name}\'s keys would be able to make live changes.'**
  String accessProductionServiceAccount(String name);

  /// Button back to the table of all groups
  ///
  /// In en, this message translates to:
  /// **'All groups'**
  String get accessAllGroups;

  /// Button back to the table of all service accounts
  ///
  /// In en, this message translates to:
  /// **'All service accounts'**
  String get accessAllServiceAccounts;

  /// Button from one environment's access to all of a group's or service account's
  ///
  /// In en, this message translates to:
  /// **'Everything {name} can do'**
  String accessEverything(String name);

  /// Field that filters the table of groups
  ///
  /// In en, this message translates to:
  /// **'Find a group'**
  String get accessFindGroup;

  /// Field that filters the table of service accounts
  ///
  /// In en, this message translates to:
  /// **'Find a service account'**
  String get accessFindServiceAccount;

  /// When a filter finds nothing
  ///
  /// In en, this message translates to:
  /// **'Nothing matches \"{query}\".'**
  String accessNoMatches(String query);

  /// Title of the message when groups were given the Group Member Manager role while their permissions were being changed, so the changes were dropped
  ///
  /// In en, this message translates to:
  /// **'Permissions not saved for {names}'**
  String accessNotSavedFor(String names);

  /// Error on the permissions pages
  ///
  /// In en, this message translates to:
  /// **'The permissions couldn\'t be read.'**
  String get accessLoadFailed;

  /// Button that repeats what failed
  ///
  /// In en, this message translates to:
  /// **'Try again'**
  String get tryAgain;

  /// Field on the Groups page
  ///
  /// In en, this message translates to:
  /// **'Find or add someone by name or email'**
  String get membersFindOrAdd;

  /// How many are in a group
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =0{No members yet} =1{1 member} other{{count} members}}'**
  String membersCount(int count);

  /// Button that adds a person to a group
  ///
  /// In en, this message translates to:
  /// **'Add'**
  String get membersAdd;

  /// Button that adds a person to a group, for a screen reader
  ///
  /// In en, this message translates to:
  /// **'Add {name}'**
  String membersAddNamed(String name);

  /// Button that removes a member from a group
  ///
  /// In en, this message translates to:
  /// **'Remove {name}'**
  String membersRemoveNamed(String name);

  /// After adding someone to a group
  ///
  /// In en, this message translates to:
  /// **'{name} added to {group}'**
  String membersAdded(String name, String group);

  /// After removing someone from a group
  ///
  /// In en, this message translates to:
  /// **'{name} removed from {group}'**
  String membersRemoved(String name, String group);

  /// After trying to remove someone from a group that a directory group also puts them in
  ///
  /// In en, this message translates to:
  /// **'{name} stays in {group}, as your identity provider puts them there'**
  String membersStay(String name, String group);

  /// Marks a group member that is an admin service account, not a person
  ///
  /// In en, this message translates to:
  /// **'Machine'**
  String get membersMachine;

  /// When a search for people to add to a group finds nobody
  ///
  /// In en, this message translates to:
  /// **'No one else matches \"{query}\". A person has to be created in Users before they can be added.'**
  String membersNoOneElse(String query);

  /// When a search finds no members of a group
  ///
  /// In en, this message translates to:
  /// **'Nobody in this group matches \"{query}\".'**
  String membersNoneMatch(String query);

  /// Under a list of people found that isn't all of them
  ///
  /// In en, this message translates to:
  /// **'More people match. Type more of the name or email to narrow it down.'**
  String get membersMorePeople;

  /// Button that shows more of a group's members
  ///
  /// In en, this message translates to:
  /// **'Show more'**
  String get membersShowMore;

  /// Marks a member who can't be removed from an administrators group, as superusers are always in it
  ///
  /// In en, this message translates to:
  /// **'Superuser'**
  String get membersSuperuser;

  /// Under the name of an administrators group
  ///
  /// In en, this message translates to:
  /// **'Portfolio administrators'**
  String get membersAdministrators;

  /// When looking for people to add to a group fails
  ///
  /// In en, this message translates to:
  /// **'People couldn\'t be searched. Try again.'**
  String get membersSearchFailed;

  /// How many permissions were changed and not saved
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 change} other{{count} changes}}'**
  String accessChanges(int count);

  /// After saving the permissions of several groups or service accounts
  ///
  /// In en, this message translates to:
  /// **'Permissions saved for {names}'**
  String accessSavedSeveral(String names);

  /// Said when nothing matches what was typed
  ///
  /// In en, this message translates to:
  /// **'No service account matches \"{find}\"'**
  String saNoneFound(String find);

  /// Button that asks which of a service account's API keys to reset
  ///
  /// In en, this message translates to:
  /// **'Reset keys'**
  String get saResetKeys;

  /// Said before a service account's API keys are reset
  ///
  /// In en, this message translates to:
  /// **'Everything using the old keys stops working'**
  String get saResetQuestion;

  /// Button that resets the client evaluated API keys
  ///
  /// In en, this message translates to:
  /// **'Reset client keys'**
  String get saResetClientKeys;

  /// Button that resets the server evaluated API keys
  ///
  /// In en, this message translates to:
  /// **'Reset server keys'**
  String get saResetServerKeys;

  /// Button that leaves the API keys as they are
  ///
  /// In en, this message translates to:
  /// **'Keep them'**
  String get saKeepKeys;

  /// Said before a service account is deleted
  ///
  /// In en, this message translates to:
  /// **'Delete it? Everything using its keys stops working, and this can\'t be undone'**
  String get saDeleteQuestion;

  /// Button that deletes a service account
  ///
  /// In en, this message translates to:
  /// **'Delete for good'**
  String get saDeleteForGood;

  /// Button that leaves the service account as it is
  ///
  /// In en, this message translates to:
  /// **'Keep it'**
  String get saKeepIt;

  /// What resetting or deleting affects. places is a list of saReaches
  ///
  /// In en, this message translates to:
  /// **'Affects {places}.'**
  String saAffects(String places);

  /// Said when the service account reaches no environment
  ///
  /// In en, this message translates to:
  /// **'It has no access to any environment, so nothing should be using it.'**
  String get saAffectsNothing;

  /// An application, and the names of its environments that a service account reaches
  ///
  /// In en, this message translates to:
  /// **'{application} ({environments})'**
  String saReaches(String application, String environments);

  /// In the tile of an application that the service account can't reach. Pressing it goes to where access is given
  ///
  /// In en, this message translates to:
  /// **'No access yet. Add some'**
  String get saNoAccessYet;

  /// Said once the client evaluated API keys were reset
  ///
  /// In en, this message translates to:
  /// **'{name} has new client keys'**
  String saNewClientKeys(String name);

  /// Said once the server evaluated API keys were reset
  ///
  /// In en, this message translates to:
  /// **'{name} has new server keys'**
  String saNewServerKeys(String name);

  /// Button that goes to the API keys page
  ///
  /// In en, this message translates to:
  /// **'See API keys'**
  String get saSeeKeys;

  /// Said when nothing matches what was typed
  ///
  /// In en, this message translates to:
  /// **'No portfolio matches \"{find}\"'**
  String portfolioNoneFound(String find);

  /// Asked before a portfolio is deleted
  ///
  /// In en, this message translates to:
  /// **'Delete it and everything in it?'**
  String get portfolioDeleteQuestion;

  /// What goes with a portfolio. applications and groups are portfolioApplicationCount and portfolioGroupCount
  ///
  /// In en, this message translates to:
  /// **'{applications} and {groups} go too, with their environments and features. So do its service accounts, so everything using their keys stops working. This can\'t be undone.'**
  String portfolioDeleteDetail(String applications, String groups);

  /// Label of the field that the name is typed into before a portfolio can be deleted
  ///
  /// In en, this message translates to:
  /// **'Type the portfolio\'s name to confirm'**
  String get portfolioTypeName;

  /// Button that deletes a portfolio
  ///
  /// In en, this message translates to:
  /// **'Delete for good'**
  String get portfolioDeleteForGood;

  /// Button that leaves the portfolio as it is
  ///
  /// In en, this message translates to:
  /// **'Keep it'**
  String get portfolioKeepIt;

  /// How many applications are in a portfolio
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 application} other{{count} applications}}'**
  String portfolioApplicationCount(int count);

  /// How many groups are in a portfolio
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 group} other{{count} groups}}'**
  String portfolioGroupCount(int count);

  /// Said on the card of an admin service account that is in no group
  ///
  /// In en, this message translates to:
  /// **'In no groups, so it can\'t do anything.'**
  String get adminSaNoGroups;

  /// Button that goes to where the account's groups are chosen
  ///
  /// In en, this message translates to:
  /// **'Add it to a group'**
  String get adminSaAddToGroup;

  /// Button that asks about resetting an admin service account's token
  ///
  /// In en, this message translates to:
  /// **'Reset token'**
  String get adminSaResetToken;

  /// Asked before an admin service account's token is reset
  ///
  /// In en, this message translates to:
  /// **'Replace every token it has?'**
  String get adminSaResetQuestion;

  /// What resetting an admin service account's token does, and the other way
  ///
  /// In en, this message translates to:
  /// **'Everything using any of them stops working until it has the new one. To change over without stopping anything, edit the account and create another token instead.'**
  String get adminSaResetDetail;

  /// Button that resets the token
  ///
  /// In en, this message translates to:
  /// **'Replace them'**
  String get adminSaResetConfirm;

  /// Button that leaves the tokens as they are
  ///
  /// In en, this message translates to:
  /// **'Keep them'**
  String get adminSaKeepTokens;

  /// Asked before an admin service account is deleted
  ///
  /// In en, this message translates to:
  /// **'Delete this account?'**
  String get adminSaDeleteQuestion;

  /// What deleting an admin service account does
  ///
  /// In en, this message translates to:
  /// **'It is removed from its groups, and everything using its tokens stops working. This can\'t be undone.'**
  String get adminSaDeleteDetail;

  /// Button that leaves the account as it is
  ///
  /// In en, this message translates to:
  /// **'Keep it'**
  String get adminSaKeepIt;

  /// Button that puts a new token away: it can't be shown again
  ///
  /// In en, this message translates to:
  /// **'I\'ve copied it'**
  String get adminSaTokenCopied;

  /// Under a new admin service account token on its card
  ///
  /// In en, this message translates to:
  /// **'Copy it now. It won\'t be shown again.'**
  String get adminSaTokenOnce;

  /// Field that finds people
  ///
  /// In en, this message translates to:
  /// **'Search by name or email'**
  String get peopleSearch;

  /// For a screen reader: what the filter of people is for
  ///
  /// In en, this message translates to:
  /// **'Show'**
  String get peopleShow;

  /// Filter: people whatever their status
  ///
  /// In en, this message translates to:
  /// **'Everyone'**
  String get peopleEveryone;

  /// Someone who can sign in
  ///
  /// In en, this message translates to:
  /// **'Active'**
  String get peopleActive;

  /// Filter: people who were added and haven't registered
  ///
  /// In en, this message translates to:
  /// **'Waiting to register'**
  String get peopleWaiting;

  /// Filter: people who were added and haven't signed in, where they don't register
  ///
  /// In en, this message translates to:
  /// **'Not signed in yet'**
  String get peopleNotSignedIn;

  /// Someone who can no longer sign in
  ///
  /// In en, this message translates to:
  /// **'Deactivated'**
  String get peopleDeactivated;

  /// Someone who was added and hasn't registered or signed in
  ///
  /// In en, this message translates to:
  /// **'Invited'**
  String get peopleInvited;

  /// Someone whose registration link has expired
  ///
  /// In en, this message translates to:
  /// **'Link expired'**
  String get peopleLinkExpired;

  /// Column: when someone last signed in
  ///
  /// In en, this message translates to:
  /// **'Last sign in'**
  String get peopleLastSignIn;

  /// Someone who has never signed in
  ///
  /// In en, this message translates to:
  /// **'Never'**
  String get peopleNever;

  /// They last signed in today
  ///
  /// In en, this message translates to:
  /// **'Today'**
  String get peopleToday;

  /// They last signed in yesterday
  ///
  /// In en, this message translates to:
  /// **'Yesterday'**
  String get peopleYesterday;

  /// They last signed in this many days ago, from 2 to 6
  ///
  /// In en, this message translates to:
  /// **'{days} days ago'**
  String peopleDaysAgo(String days);

  /// The search and filter found nobody
  ///
  /// In en, this message translates to:
  /// **'No one matches'**
  String get peopleNoneMatch;

  /// Button: show everyone again
  ///
  /// In en, this message translates to:
  /// **'Clear search and filter'**
  String get peopleClear;

  /// For a screen reader: the panel about someone
  ///
  /// In en, this message translates to:
  /// **'Details of {name}'**
  String peopleDetailsOf(String name);

  /// Title above someone's registration link
  ///
  /// In en, this message translates to:
  /// **'They haven\'t registered yet'**
  String get peopleNotRegistered;

  /// What to do with a registration link
  ///
  /// In en, this message translates to:
  /// **'Send them their registration link again if they lost it.'**
  String get peopleCopyLinkHelp;

  /// Title of the warning that a registration link has expired
  ///
  /// In en, this message translates to:
  /// **'Their registration link has expired'**
  String get peopleLinkHasExpired;

  /// What to do about an expired registration link
  ///
  /// In en, this message translates to:
  /// **'Make a new one, and send it to them.'**
  String get peopleRenewLinkHelp;

  /// Button: copy the registration link
  ///
  /// In en, this message translates to:
  /// **'Copy link'**
  String get peopleCopyLink;

  /// Button: make a new registration link and copy it
  ///
  /// In en, this message translates to:
  /// **'Renew and copy link'**
  String get peopleRenewLink;

  /// Message after copying a registration link
  ///
  /// In en, this message translates to:
  /// **'Registration link copied'**
  String get peopleLinkCopied;

  /// Message after making and copying a new registration link
  ///
  /// In en, this message translates to:
  /// **'New registration link copied'**
  String get peopleLinkRenewed;

  /// Someone who is in no groups
  ///
  /// In en, this message translates to:
  /// **'They aren\'t in any groups.'**
  String get peopleInNoGroups;

  /// After trying to remove someone from a group that a directory group also puts them in
  ///
  /// In en, this message translates to:
  /// **'{name} stays in {group}, as your identity provider puts them there'**
  String peopleStaysInGroup(String name, String group);

  /// Button: choose a group to put someone in
  ///
  /// In en, this message translates to:
  /// **'Add to a group'**
  String get peopleAddToGroup;

  /// Button: take someone out of a group
  ///
  /// In en, this message translates to:
  /// **'Remove from {group}'**
  String peopleRemoveFrom(String group);

  /// The group whose members control everything
  ///
  /// In en, this message translates to:
  /// **'Organization super admin'**
  String get peopleSuperAdmin;

  /// Field that finds a group to pick
  ///
  /// In en, this message translates to:
  /// **'Find a group or portfolio'**
  String get peopleFindGroup;

  /// No group was found
  ///
  /// In en, this message translates to:
  /// **'No group matches \"{text}\"'**
  String peopleNoGroupFound(String text);

  /// Someone is in every group they could be put in
  ///
  /// In en, this message translates to:
  /// **'There are no other groups to add them to.'**
  String get peopleNoGroupsToPick;

  /// Button: stop someone from signing in
  ///
  /// In en, this message translates to:
  /// **'Deactivate'**
  String get peopleDeactivate;

  /// Asks before stopping someone from signing in
  ///
  /// In en, this message translates to:
  /// **'Deactivate {name}?'**
  String peopleDeactivateQuestion(String name);

  /// What deactivating someone does
  ///
  /// In en, this message translates to:
  /// **'They can\'t sign in any more, and are removed from all of their groups. You can activate them again later, but have to put them back in their groups.'**
  String get peopleDeactivateDetail;

  /// Button: don't deactivate them
  ///
  /// In en, this message translates to:
  /// **'Keep them active'**
  String get peopleKeepActive;

  /// Heading and button: add people to the organisation
  ///
  /// In en, this message translates to:
  /// **'Add people'**
  String get addPeople;

  /// Heading above the email addresses of the people to add
  ///
  /// In en, this message translates to:
  /// **'Who?'**
  String get addPeopleWho;

  /// How to enter the email addresses
  ///
  /// In en, this message translates to:
  /// **'Type an email address and press Enter, or paste several.'**
  String get addPeopleWhoHelp;

  /// Field for the email addresses of the people to add
  ///
  /// In en, this message translates to:
  /// **'Email addresses'**
  String get addPeopleEmails;

  /// What was typed isn't an email address
  ///
  /// In en, this message translates to:
  /// **'That doesn\'t look like an email address'**
  String get addPeopleNotAnEmail;

  /// Heading above the groups to put people in
  ///
  /// In en, this message translates to:
  /// **'Which groups?'**
  String get addPeopleGroups;

  /// Choosing groups isn't needed to add people
  ///
  /// In en, this message translates to:
  /// **'You can do this later too.'**
  String get addPeopleGroupsHelp;

  /// Warning while people are to be added as super admins
  ///
  /// In en, this message translates to:
  /// **'They will control every portfolio, person and setting.'**
  String get addPeopleSuperAdminOn;

  /// People aren't to be added as super admins
  ///
  /// In en, this message translates to:
  /// **'Off. They only get what their groups allow.'**
  String get addPeopleSuperAdminOff;

  /// Heading while people are being added
  ///
  /// In en, this message translates to:
  /// **'{done} of {total} added'**
  String addPeopleProgress(String done, String total);

  /// What to do with the registration links
  ///
  /// In en, this message translates to:
  /// **'Send each person their own link. It lets them set up their account, and works for 7 days. You can copy it again on the Users page.'**
  String get addPeopleSendLinks;

  /// The people were added and don't have to register
  ///
  /// In en, this message translates to:
  /// **'They can sign in now.'**
  String get addPeopleCanSignIn;

  /// This email address belongs to someone who was added before
  ///
  /// In en, this message translates to:
  /// **'They are already a user.'**
  String get addPeopleAlready;

  /// Someone is a user, but isn't in all of the groups picked: a request to add them failed before it was finished, or someone else added them
  ///
  /// In en, this message translates to:
  /// **'They are a user now, but not in all of the groups you chose. Check on the Users page.'**
  String get addPeopleSomeGroups;

  /// Someone wasn't added, for a reason that isn't known
  ///
  /// In en, this message translates to:
  /// **'They couldn\'t be added.'**
  String get addPeopleNotAdded;

  /// Someone wasn't added, and why, in the server's words
  ///
  /// In en, this message translates to:
  /// **'They couldn\'t be added: {reason}'**
  String addPeopleNotAddedWhy(String reason);

  /// Button: this link has been copied
  ///
  /// In en, this message translates to:
  /// **'Copied'**
  String get addPeopleCopied;

  /// Button: back to the empty form
  ///
  /// In en, this message translates to:
  /// **'Add more people'**
  String get addPeopleMore;

  /// Button: back to the list of people
  ///
  /// In en, this message translates to:
  /// **'Done'**
  String get addPeopleFinish;

  /// Button: add the people whose addresses were entered
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Add 1 person} other{Add {count} people}}'**
  String addPeopleCount(int count);

  /// Heading once people have been added
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =0{No one was added} =1{1 person added} other{{count} people added}}'**
  String addPeopleDone(int count);

  /// Button: try to add those who couldn't be
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{Try the one that failed again} other{Try the {count} that failed again}}'**
  String addPeopleRetry(int count);

  /// Tab of the feature value page where the values and strategies are edited
  ///
  /// In en, this message translates to:
  /// **'Values'**
  String get valuesTab;

  /// Tab of the feature value page that lists what was changed
  ///
  /// In en, this message translates to:
  /// **'History'**
  String get historyTab;

  /// Title above the strategies and default value of a feature in an environment
  ///
  /// In en, this message translates to:
  /// **'Who gets what in {environment}'**
  String whoGetsWhat(String environment);

  /// Under the title above the strategies of a feature value
  ///
  /// In en, this message translates to:
  /// **'Evaluated from the top. The first match decides.'**
  String get whoGetsWhatOrder;

  /// Who last changed a feature value, and how long ago
  ///
  /// In en, this message translates to:
  /// **'Updated by {name}, {when}'**
  String updatedByWhen(String name, String when);

  /// Heading above the strategies that belong to this feature value alone
  ///
  /// In en, this message translates to:
  /// **'Inline strategies'**
  String get ownStrategies;

  /// Heading above the application strategies a feature value uses, or can use
  ///
  /// In en, this message translates to:
  /// **'Application strategies'**
  String get applicationStrategiesUsed;

  /// Heading above the portfolio strategies a feature value uses, or can use
  ///
  /// In en, this message translates to:
  /// **'Portfolio strategies'**
  String get portfolioStrategiesUsed;

  /// Heading above the strategies a feature value gets from its feature groups
  ///
  /// In en, this message translates to:
  /// **'Feature group strategies'**
  String get featureGroupStrategiesUsed;

  /// Who gets the default value, below the strategies
  ///
  /// In en, this message translates to:
  /// **'Everyone else'**
  String get everyoneElse;

  /// Who gets the default value when there are no strategies
  ///
  /// In en, this message translates to:
  /// **'Everyone'**
  String get everyone;

  /// Under who gets the default value
  ///
  /// In en, this message translates to:
  /// **'The default value'**
  String get theDefaultValue;

  /// Opens the feature group a strategy is from
  ///
  /// In en, this message translates to:
  /// **'Go to group settings'**
  String get goToGroupSettings;

  /// Tooltip of the handle that moves a strategy among those of its type
  ///
  /// In en, this message translates to:
  /// **'Drag to change the order'**
  String get dragToReorder;

  /// Button that shows the strategies that can be added to a feature value
  ///
  /// In en, this message translates to:
  /// **'Add strategy'**
  String get addStrategy;

  /// Opens the dialog that makes a strategy for this feature value alone
  ///
  /// In en, this message translates to:
  /// **'Create a new strategy'**
  String get createStrategyHere;

  /// Under the choice to create a new strategy
  ///
  /// In en, this message translates to:
  /// **'Only this feature, in this environment'**
  String get thisFeatureOnly;

  /// Field that narrows the application and portfolio strategies that can be added
  ///
  /// In en, this message translates to:
  /// **'Search shared strategies'**
  String get searchSharedStrategies;

  /// Beside a shared strategy that the feature value has already
  ///
  /// In en, this message translates to:
  /// **'Already used'**
  String get strategyAlreadyUsed;

  /// When searching the shared strategies finds none
  ///
  /// In en, this message translates to:
  /// **'No shared strategy matches “{search}”'**
  String noSharedStrategyMatches(String search);

  /// When there is no shared strategy to add
  ///
  /// In en, this message translates to:
  /// **'There are no application or portfolio strategies yet.'**
  String get noSharedStrategies;

  /// When the application or portfolio strategies could not be read
  ///
  /// In en, this message translates to:
  /// **'Some shared strategies could not be loaded.'**
  String get sharedStrategiesNotLoaded;

  /// Link to the Feature Groups page, under the strategies that can be added
  ///
  /// In en, this message translates to:
  /// **'Feature group strategies are set in Feature Groups'**
  String get groupStrategiesSetElsewhere;

  /// The part of a strategy's rule that is its percentage
  ///
  /// In en, this message translates to:
  /// **'{percentage}% of people'**
  String rulePercentage(String percentage);

  /// One targeting rule in plain words, such as: Country is Thailand
  ///
  /// In en, this message translates to:
  /// **'{field} {condition} {values}'**
  String ruleCondition(String field, String condition, String values);

  /// Joins two targeting rules, both of which have to match
  ///
  /// In en, this message translates to:
  /// **'{first} and {second}'**
  String ruleAnd(String first, String second);

  /// A strategy's targeting rules, then its percentage
  ///
  /// In en, this message translates to:
  /// **'{rules}, {percentage}'**
  String ruleWithPercentage(String rules, String percentage);

  /// Joins the last two values of a targeting rule, one of which has to match
  ///
  /// In en, this message translates to:
  /// **'{first} or {second}'**
  String ruleOr(String first, String second);

  /// The values of a targeting rule that aren't listed
  ///
  /// In en, this message translates to:
  /// **'{count} more'**
  String ruleMoreValues(int count);

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is'**
  String get ruleIs;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is not'**
  String get ruleIsNot;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'ends with'**
  String get ruleEndsWith;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'starts with'**
  String get ruleStartsWith;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is more than'**
  String get ruleMoreThan;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is at least'**
  String get ruleAtLeast;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is less than'**
  String get ruleLessThan;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'is at most'**
  String get ruleAtMost;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'contains'**
  String get ruleContains;

  /// Condition of a targeting rule
  ///
  /// In en, this message translates to:
  /// **'does not contain'**
  String get ruleDoesNotContain;

  /// Condition of a targeting rule that is a regular expression
  ///
  /// In en, this message translates to:
  /// **'matches'**
  String get ruleMatches;

  /// Title of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Changes in {environment}'**
  String historyChangesIn(String environment);

  /// Title of a feature's history in every environment
  ///
  /// In en, this message translates to:
  /// **'Changes in all environments'**
  String get historyChangesInAll;

  /// The same when there are environments they have no access to
  ///
  /// In en, this message translates to:
  /// **'Changes in all environments you can see'**
  String get historyChangesInAllSeen;

  /// How many entries a feature value's history has
  ///
  /// In en, this message translates to:
  /// **'{count, plural, =1{1 change} other{{count} changes}}'**
  String historyChangeCount(int count);

  /// Accessible name of the choice between one environment and all of them
  ///
  /// In en, this message translates to:
  /// **'Show changes from'**
  String get historyShowFrom;

  /// Choice to show the history of every environment
  ///
  /// In en, this message translates to:
  /// **'All environments'**
  String get historyAllEnvironments;

  /// Column of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'What changed'**
  String get historyWhatChanged;

  /// Column of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Who'**
  String get historyWho;

  /// Column of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Environment'**
  String get historyEnvironment;

  /// Above the changes made today
  ///
  /// In en, this message translates to:
  /// **'Today, {date}'**
  String historyToday(String date);

  /// Above the changes made yesterday
  ///
  /// In en, this message translates to:
  /// **'Yesterday, {date}'**
  String historyYesterday(String date);

  /// Button that shows a feature value as it was after a change
  ///
  /// In en, this message translates to:
  /// **'Show details'**
  String get historyShowDetails;

  /// Button that hides a feature value as it was after a change
  ///
  /// In en, this message translates to:
  /// **'Hide details'**
  String get historyHideDetails;

  /// Button that loads more of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Show older changes'**
  String get historyShowOlder;

  /// A feature value with no history
  ///
  /// In en, this message translates to:
  /// **'Nothing has been recorded yet.'**
  String get historyEmpty;

  /// The scheduled rollout that made a change
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout: {name}'**
  String historyByRollout(String name);

  /// The scheduled rollout whose change was undone
  ///
  /// In en, this message translates to:
  /// **'Scheduled rollout stepped back: {name}'**
  String historyByRolloutStepBack(String name);

  /// Whether a value was locked or retired
  ///
  /// In en, this message translates to:
  /// **'Yes'**
  String get historyYes;

  /// Whether a value was locked or retired
  ///
  /// In en, this message translates to:
  /// **'No'**
  String get historyNo;

  /// A feature value that had no strategies
  ///
  /// In en, this message translates to:
  /// **'No strategies'**
  String get historyNoStrategies;

  /// First entry of a feature value's history, with its default value
  ///
  /// In en, this message translates to:
  /// **'Created: {value}'**
  String changeCreated(String value);

  /// Oldest entry of a feature value that is older than its history, with its default value
  ///
  /// In en, this message translates to:
  /// **'First recorded: {value}'**
  String changeFirstRecorded(String value);

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Locked'**
  String get changeLocked;

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Unlocked'**
  String get changeUnlocked;

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Retired'**
  String get changeRetired;

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'No longer retired'**
  String get changeNotRetired;

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Default value: {before} → {after}'**
  String changeDefault(String before, String after);

  /// An entry of a feature value's history, when the value is too long to show
  ///
  /// In en, this message translates to:
  /// **'Default value changed'**
  String get changeDefaultLong;

  /// An entry of a feature value's history: the feature's type was changed
  ///
  /// In en, this message translates to:
  /// **'Type: {before} → {after}'**
  String changeType(String before, String after);

  /// An entry of a feature value's history: the feature's key was changed
  ///
  /// In en, this message translates to:
  /// **'Key: {before} → {after}'**
  String changeKey(String before, String after);

  /// An entry of a feature value's history: a strategy was added
  ///
  /// In en, this message translates to:
  /// **'Added {name}, serving {value}'**
  String changeAdded(String name, String value);

  /// An entry of a feature value's history: a strategy with a percentage was added
  ///
  /// In en, this message translates to:
  /// **'Added {name} at {percentage}, serving {value}'**
  String changeAddedAt(String name, String percentage, String value);

  /// An entry of a feature value's history: a strategy was removed
  ///
  /// In en, this message translates to:
  /// **'Removed {name}'**
  String changeRemoved(String name);

  /// An entry of a feature value's history: a strategy was renamed
  ///
  /// In en, this message translates to:
  /// **'Renamed {before} to {after}'**
  String changeRenamed(String before, String after);

  /// An entry of a feature value's history: a strategy's percentage or value was changed
  ///
  /// In en, this message translates to:
  /// **'{name}: {before} → {after}'**
  String changeStrategy(String name, String before, String after);

  /// An entry of a feature value's history, when a strategy's value is too long to show
  ///
  /// In en, this message translates to:
  /// **'{name}: value changed'**
  String changeStrategyValueLong(String name);

  /// An entry of a feature value's history: who a strategy is for was changed
  ///
  /// In en, this message translates to:
  /// **'{name}: rules changed'**
  String changeStrategyRules(String name);

  /// In an entry of a feature value's history, in place of a strategy's percentage
  ///
  /// In en, this message translates to:
  /// **'no percentage'**
  String get changeNoPercentage;

  /// An entry of a feature value's history
  ///
  /// In en, this message translates to:
  /// **'Changed the order of the strategies'**
  String get changeOrder;

  /// An entry of a feature value's history that is the same as the one before
  ///
  /// In en, this message translates to:
  /// **'Saved without changes'**
  String get changeNone;

  /// An entry of a feature value's history that is the same as the one before, where an application or portfolio strategy is used
  ///
  /// In en, this message translates to:
  /// **'No change on this feature. A shared strategy it uses may have been edited.'**
  String get changeMaybeShared;
}

class _AppLocalizationsDelegate
    extends LocalizationsDelegate<AppLocalizations> {
  const _AppLocalizationsDelegate();

  @override
  Future<AppLocalizations> load(Locale locale) {
    return SynchronousFuture<AppLocalizations>(lookupAppLocalizations(locale));
  }

  @override
  bool isSupported(Locale locale) =>
      <String>['en', 'zh'].contains(locale.languageCode);

  @override
  bool shouldReload(_AppLocalizationsDelegate old) => false;
}

AppLocalizations lookupAppLocalizations(Locale locale) {
  // Lookup logic when only language code is specified.
  switch (locale.languageCode) {
    case 'en':
      return AppLocalizationsEn();
    case 'zh':
      return AppLocalizationsZh();
  }

  throw FlutterError(
    'AppLocalizations.delegate failed to load unsupported locale "$locale". This is likely '
    'an issue with the localizations generation tool. Please file an issue '
    'on GitHub with a reproducible sample app and the gen-l10n configuration '
    'that was used.',
  );
}
