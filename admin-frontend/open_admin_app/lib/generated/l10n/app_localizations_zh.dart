// ignore: unused_import
import 'package:intl/intl.dart' as intl;

import 'app_localizations.dart';

// ignore_for_file: type=lint

/// The translations for Chinese (`zh`).
class AppLocalizationsZh extends AppLocalizations {
  AppLocalizationsZh([String locale = 'zh']) : super(locale);

  @override
  String get refreshCacheDescription => '将所有功能、环境和服务账号缓存发布到 Dacha';

  @override
  String get refreshCacheTitle => '将所有数据发布到缓存';

  @override
  String get refreshConfigurationSubtitle => '将所有功能及相关数据发布到缓存，用于系统更新。';

  @override
  String get refreshCacheAction => '立即开始刷新';

  @override
  String get signInTitle => '登录 FeatureHub';

  @override
  String get signInWithCredentials => '或使用用户名和密码登录';

  @override
  String get emailLabel => '电子邮件地址';

  @override
  String get emailRequired => '请输入您的电子邮件';

  @override
  String get passwordLabel => '密码';

  @override
  String get passwordRequired => '请输入您的密码';

  @override
  String get incorrectCredentials => '电子邮件地址或密码不正确';

  @override
  String get signInButton => '登录';

  @override
  String get forgotPassword => '忘记密码？';

  @override
  String get forgotPasswordTitle => '忘记了密码？';

  @override
  String get forgotPasswordHelp =>
      '请联系您的 FeatureHub 管理员：管理员可以在「用户」页面重置您的密码，并将新密码告诉您。FeatureHub 不会发送电子邮件。';

  @override
  String get backToSignIn => '返回登录';

  @override
  String get theme => '主题';

  @override
  String get themeLight => '浅色';

  @override
  String get themeDark => '深色';

  @override
  String get themeSystem => '跟随系统';

  @override
  String get screenReaderSupportOn => '开启屏幕阅读器支持';

  @override
  String get screenReaderSupportOff => '关闭屏幕阅读器支持';

  @override
  String get signOut => '退出登录';

  @override
  String get applicationSettings => '应用程序设置';

  @override
  String get portfolioSettings => '项目组合设置';

  @override
  String get organizationSettings => '组织设置';

  @override
  String get portfolios => '项目组合';

  @override
  String get users => '用户';

  @override
  String get adminServiceAccounts => '管理员服务账号';

  @override
  String get systemConfig => '系统配置';

  @override
  String get groups => '用户组';

  @override
  String get serviceAccounts => '服务账号';

  @override
  String get environments => '环境';

  @override
  String get groupPermissions => '用户组权限';

  @override
  String get serviceAccountPermissions => '服务账号权限';

  @override
  String get integrations => '集成';

  @override
  String get applications => '应用程序';

  @override
  String get features => '功能标志';

  @override
  String get featureGroups => '功能标志组';

  @override
  String get applicationStrategies => '应用程序策略';

  @override
  String get portfolioStrategies => '项目组合策略';

  @override
  String get apiKeys => 'API 密钥';

  @override
  String deleteConfirmTitle(String thing) {
    return '删除$thing？';
  }

  @override
  String applicationStrategyThingLabel(String name) {
    return '应用程序策略「$name」';
  }

  @override
  String portfolioStrategyThingLabel(String name) {
    return '项目组合策略「$name」';
  }

  @override
  String featureGroupThingLabel(String name) {
    return '功能标志组「$name」';
  }

  @override
  String get cannotBeUndone => '此操作无法撤销！';

  @override
  String get cancel => '取消';

  @override
  String get delete => '删除';

  @override
  String get reset => '重置';

  @override
  String get ok => '确定';

  @override
  String get edit => '编辑';

  @override
  String get viewDocumentation => '查看文档';

  @override
  String get createNewApplication => '创建新应用程序';

  @override
  String get applicationsDocumentation => '应用程序文档';

  @override
  String get republishPortfolioCache => '重新发布项目组合缓存';

  @override
  String get republishPortfolioCacheWarningTitle => '警告：高强度系统操作';

  @override
  String get republishPortfolioCacheWarningContent => '您确定要重新发布整个项目组合的缓存吗？';

  @override
  String get featureFlags => '功能标志';

  @override
  String environmentCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个环境',
    );
    return '$_temp0';
  }

  @override
  String featureCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能标志',
    );
    return '$_temp0';
  }

  @override
  String get showMore => '显示更多';

  @override
  String get republishCacheForApp => '重新发布此应用程序的缓存';

  @override
  String get manageUsers => '管理用户';

  @override
  String get manageUsersDocumentation => '用户管理文档';

  @override
  String get columnName => '姓名';

  @override
  String get columnStatus => '状态';

  @override
  String get columnActions => '操作';

  @override
  String get notYetRegistered => '尚未注册';

  @override
  String get statusActive => '活跃';

  @override
  String get activate => '激活';

  @override
  String userActivated(String name) {
    return '用户「$name」已激活！';
  }

  @override
  String userDeactivated(String name) {
    return '用户「$name」已停用！';
  }

  @override
  String get copyUrlToClipboard => '复制链接到剪贴板';

  @override
  String get managePortfolios => '管理项目组合';

  @override
  String get managePortfoliosDocumentation => '项目组合管理文档';

  @override
  String get featureFilters => '功能过滤器';

  @override
  String get manageFeatureFilters => '管理功能过滤器';

  @override
  String get featureFiltersDocumentation => '功能过滤器文档';

  @override
  String get createNewFeatureFilter => '创建新功能过滤器';

  @override
  String get editFeatureFilter => '编辑功能过滤器';

  @override
  String get noFeatureFiltersFound => '项目组合中未找到过滤器。';

  @override
  String get filterNameLabel => '过滤器名称';

  @override
  String get filterDescriptionLabel => '过滤器描述';

  @override
  String get filterTableDescriptionLabel => '描述';

  @override
  String get filterNameRequired => '请输入过滤器名称';

  @override
  String get filterNameTooShort => '过滤器名称至少需要 4 个字符';

  @override
  String get filterDescriptionRequired => '请输入过滤器描述';

  @override
  String get filterDescriptionTooShort => '过滤器描述至少需要 4 个字符';

  @override
  String filterCreated(String name) {
    return '功能过滤器「$name」已创建！';
  }

  @override
  String filterUpdated(String name) {
    return '功能过滤器「$name」已更新！';
  }

  @override
  String filterDeleted(String name) {
    return '功能过滤器「$name」已删除！';
  }

  @override
  String appPlusFeatureCountSingular(String appName, int count) {
    return '$appName ($count 个功能标志)';
  }

  @override
  String appPlusFeatureCountPlural(String appName, int count) {
    return '$appName ($count 个功能标志)';
  }

  @override
  String get filterDeleteContent => '删除此过滤器会将其从所有功能和服务账号中移除。\n\n此操作无法撤销！';

  @override
  String get appsUsingFilter => '应用程序/功能';

  @override
  String get saUsingFilter => '服务账号';

  @override
  String get selectFiltersToApply => '选择要应用的过滤器';

  @override
  String get matchingServiceAccounts => '使用过滤器的服务账号';

  @override
  String get matchingFeatures => '使用过滤器的应用程序';

  @override
  String get createNewPortfolio => '创建新项目组合';

  @override
  String get editPortfolio => '编辑项目组合';

  @override
  String get portfolioNameLabel => '项目组合名称';

  @override
  String get portfolioNameRequired => '请输入项目组合名称';

  @override
  String get portfolioNameTooShort => '项目组合名称至少需要 4 个字符';

  @override
  String get portfolioDescriptionLabel => '项目组合描述';

  @override
  String get portfolioDescriptionRequired => '请输入项目组合描述';

  @override
  String get portfolioDescriptionTooShort => '项目组合描述至少需要 4 个字符';

  @override
  String portfolioDescriptionTooLong(int max) {
    return '项目组合描述不能超过 $max 个字符';
  }

  @override
  String portfolioCreated(String name) {
    return '项目组合「$name」已创建！';
  }

  @override
  String portfolioUpdated(String name) {
    return '项目组合「$name」已更新！';
  }

  @override
  String portfolioDeleted(String name) {
    return '项目组合「$name」已删除！';
  }

  @override
  String portfolioAlreadyExists(String name) {
    return '项目组合「$name」已存在';
  }

  @override
  String get searchPortfolios => '搜索项目组合';

  @override
  String get republishSystemCache => '重新发布系统缓存';

  @override
  String get republishEntireCacheWarningContent => '您确定要重新发布整个系统缓存吗？';

  @override
  String get manageGroupMembers => '管理用户组成员';

  @override
  String get userGroupsDocumentation => '用户组文档';

  @override
  String get fetchingGroups => '正在获取用户组...';

  @override
  String get createNewGroup => '创建新用户组';

  @override
  String get removeFromGroup => '从用户组中移除';

  @override
  String get noGroupsFound => '该项目组合中未找到用户组';

  @override
  String get portfolioGroups => '项目组合用户组';

  @override
  String get selectGroup => '选择用户组';

  @override
  String get addToGroup => '添加到用户组';

  @override
  String groupUpdated(String name) {
    return '用户组「$name」已更新！';
  }

  @override
  String get manageServiceAccounts => '管理服务账号';

  @override
  String get serviceAccountsDocumentation => '服务账号文档';

  @override
  String get createNewServiceAccount => '创建新服务账号';

  @override
  String saDeleteError(String name) {
    return '无法删除服务账号 $name';
  }

  @override
  String saDeleted(String name) {
    return '服务账号「$name」已删除！';
  }

  @override
  String get editServiceAccount => '编辑服务账号';

  @override
  String get saNameLabel => '服务账号名称';

  @override
  String get saNameRequired => '请输入服务账号名称';

  @override
  String get saNameTooShort => '服务账号名称至少需要 4 个字符';

  @override
  String get saDescriptionLabel => '服务账号描述';

  @override
  String get saDescriptionRequired => '请输入服务账号描述';

  @override
  String get saDescriptionTooShort => '服务账号描述至少需要 4 个字符';

  @override
  String get update => '更新';

  @override
  String get create => '创建';

  @override
  String saUpdated(String name) {
    return '服务账号「$name」已更新！';
  }

  @override
  String saCreated(String name) {
    return '服务账号「$name」已创建！';
  }

  @override
  String saAlreadyExists(String name) {
    return '服务账号「$name」已存在';
  }

  @override
  String get featuresConsole => '功能标志控制台';

  @override
  String get featuresDocumentation => '功能标志文档';

  @override
  String get createNewFeature => '创建新功能标志';

  @override
  String get noApplicationsInPortfolio => '此项目组合中没有应用程序';

  @override
  String get noApplicationsAccessMessage =>
      '此项目组合中没有应用程序，或您没有任何应用程序的访问权限。\n请联系您的管理员。';

  @override
  String get apiKeysDocumentation => 'API 密钥文档';

  @override
  String get goToServiceAccountsSettings => '前往服务账号设置';

  @override
  String get noServiceAccountsAvailable => '暂无可用服务账号';

  @override
  String get permissions => '权限';

  @override
  String apiKeysShowDetails(String environment) {
    return '显示 $environment 的详细信息';
  }

  @override
  String apiKeysHideDetails(String environment) {
    return '隐藏 $environment 的详细信息';
  }

  @override
  String get clientServerApiKeys => '客户端和服务端 API 密钥';

  @override
  String get clientEvalApiKey => '客户端评估 API 密钥';

  @override
  String get serverEvalApiKey => '服务端评估 API 密钥';

  @override
  String get noPermissionsDefined => '未定义权限';

  @override
  String get apiKeyUnavailable => 'API 密钥不可用，因为您对此环境的当前权限级别不足';

  @override
  String get manageAdminSdkServiceAccounts => '管理管理员 SDK 服务账号';

  @override
  String get adminServiceAccountsDocumentation => '管理员服务账号文档';

  @override
  String get createAdminServiceAccount => '创建管理员服务账号';

  @override
  String get invalidEmailAddress => '请输入有效的电子邮件地址';

  @override
  String get close => '关闭';

  @override
  String get appSettingsTitle => '应用程序设置';

  @override
  String get tabEnvironments => '环境';

  @override
  String get tabGroupPermissions => '用户组权限';

  @override
  String get tabServiceAccountPermissions => '服务账号权限';

  @override
  String get tabIntegrations => '集成';

  @override
  String get oauth2NotAuthorized => '您无权访问 FeatureHub';

  @override
  String get oauth2ContactAdmin => '请联系您的管理员，请他们将您的电子邮件添加到组织用户列表中';

  @override
  String get oauth2ProviderRefusedTitle => '您没有登录';

  @override
  String get oauth2ProviderRefused =>
      '您的身份提供商没有让您登录。如果您取消了登录，可以再试一次。如果它拒绝了您，请联系您的 FeatureHub 管理员。';

  @override
  String get oauth2ConfigurationTitle => '登录设置不正确';

  @override
  String get oauth2Configuration =>
      'FeatureHub 对此身份提供商的设置与提供商的设置不一致，因此目前无人能用它登录。请联系您的 FeatureHub 管理员：服务器日志会说明需要修正哪个设置。';

  @override
  String get oauth2CodeRefusedTitle => '无法完成登录';

  @override
  String get oauth2CodeRefused =>
      'FeatureHub 向您的身份提供商核实时，提供商拒绝了此次登录。登录时间过长或页面被重新加载时会出现这种情况，请再试一次。如果问题持续，请联系您的 FeatureHub 管理员：服务器日志会说明原因。';

  @override
  String get oauth2UnreachableTitle => 'FeatureHub 无法连接您的身份提供商';

  @override
  String get oauth2Unreachable =>
      '请几分钟后再试。如果问题持续，请联系您的 FeatureHub 管理员：服务器日志会说明原因。';

  @override
  String get oauth2NoIdentityTitle => '您的身份提供商没有说明您是谁';

  @override
  String get oauth2NoIdentity =>
      '它让您登录了，但没有向 FeatureHub 提供您的电子邮件地址和姓名。请联系您的 FeatureHub 管理员，他们需要允许 FeatureHub 请求这些信息。';

  @override
  String get oauth2ExpiredTitle => '您的登录已过期';

  @override
  String get oauth2Expired => '登录时间过长，或者是在与开始登录时不同的浏览器中完成的。请重新登录。';

  @override
  String get oauth2NotSetUpTitle => 'FeatureHub 尚未设置';

  @override
  String get oauth2NotSetUp => '必须先设置 FeatureHub，才能使用身份提供商登录。';

  @override
  String get oauth2ErrorTitle => '登录时出错';

  @override
  String get oauth2Error => '请再试一次。如果问题持续，请联系您的 FeatureHub 管理员：服务器日志会说明出了什么问题。';

  @override
  String get oauth2SignInAgain => '重新登录';

  @override
  String oauth2ProviderErrorCode(String code) {
    return '请将此错误代码告知管理员：$code';
  }

  @override
  String get registerUrlUnexpectedError => '发生意外错误\n请联系您的 FeatureHub 管理员。';

  @override
  String get registerUrlExpiredOrInvalid =>
      '此注册链接已过期或无效。\n\n请检查链接是否正确，或联系您的 FeatureHub 管理员。';

  @override
  String get validatingInvitationUrl => '正在验证您的邀请链接';

  @override
  String get welcomeToFeatureHub => '欢迎使用 FeatureHub';

  @override
  String get registerCompleteDetails => '请完成以下信息以完成注册';

  @override
  String get nameLabel => '姓名';

  @override
  String get nameRequired => '请输入您的姓名';

  @override
  String get passwordMustBe7Chars => '密码长度至少需要 7 个字符！';

  @override
  String get passwordsDoNotMatch => '两次输入的密码不匹配';

  @override
  String get confirmPasswordLabel => '确认密码';

  @override
  String get confirmPasswordRequired => '请确认您的密码';

  @override
  String get registerButton => '注册';

  @override
  String get passwordStrengthWeak => '弱';

  @override
  String get passwordStrengthBelowAverage => '较弱';

  @override
  String get passwordStrengthGood => '良好';

  @override
  String get passwordStrengthStrong => '强';

  @override
  String get notFoundMessage => '抱歉，找不到该页面！';

  @override
  String get pageNotFoundMessage => '好像找不到相关信息可以显示！';

  @override
  String get featureGroupsDocumentation => '功能标志组文档';

  @override
  String get createFeatureGroup => '创建功能标志组';

  @override
  String get applicationStrategiesDocumentation => '应用程序策略文档';

  @override
  String get portfolioStrategiesDocumentation => '项目组合策略文档';

  @override
  String get editUser => '编辑用户';

  @override
  String get resetPassword => '重置密码';

  @override
  String get editEmailAddress => '请输入电子邮件地址';

  @override
  String get editNames => '请输入姓名';

  @override
  String get removeOrAddUserToGroup => '从用户组中移除用户或添加到新用户组';

  @override
  String get saveAndClose => '保存并关闭';

  @override
  String userUpdated(String name) {
    return '用户「$name」已更新';
  }

  @override
  String get resetPasswordInstructions => '重置以下密码后，请务必将新密码通过电子邮件发送给该用户。';

  @override
  String get newPasswordLabel => '新密码';

  @override
  String get newPasswordRequired => '请输入新密码';

  @override
  String get confirmNewPasswordLabel => '确认新密码';

  @override
  String get confirmNewPasswordRequired => '请确认新密码';

  @override
  String get save => '保存';

  @override
  String get groupPrefix => '组：';

  @override
  String get applicationPrefix => '应用：';

  @override
  String get environmentPrefix => '环境：';

  @override
  String get applyAllChanges => '应用所有更改';

  @override
  String get featureGroupLockedTitle => '未保存任何更改';

  @override
  String featureGroupLockedMessage(String locked) {
    return '无法更改已锁定功能的值。请先在功能主面板中解锁。\n\n$locked';
  }

  @override
  String featureGroupSettingsUpdated(String name) {
    return '组「$name」的设置已更新';
  }

  @override
  String get noPermissions => '无权限';

  @override
  String get editSplitTargetingRules => '编辑分流定向规则';

  @override
  String get viewSplitTargetingRules => '查看分流定向规则';

  @override
  String get removeStrategy => '删除策略';

  @override
  String get addRolloutStrategy => '添加发布策略';

  @override
  String get featuresList => '功能标志列表';

  @override
  String get addFeature => '添加功能标志';

  @override
  String get featureValueLocked => '功能标志值已锁定。请在功能标志控制台中解锁以启用编辑';

  @override
  String get adminSaNameRequired => '请为管理员服务账号提供名称';

  @override
  String get adminSaGroupsHint => '分配到某些项目组合用户组，或留空稍后再添加';

  @override
  String adminSaCreated(String name) {
    return '管理员服务账号「$name」已创建！';
  }

  @override
  String get createAnotherServiceAccount => '再创建一个服务账号';

  @override
  String adminSaAlreadyExists(String name) {
    return '名称为「$name」的服务账号已存在';
  }

  @override
  String get editAdminSdkServiceAccount => '编辑管理员 SDK 服务账号';

  @override
  String get editName => '请输入名称';

  @override
  String get removeOrAddAdminSaToGroup => '从用户组中移除管理员服务账号或添加到新用户组';

  @override
  String adminSaUpdated(String name) {
    return '管理员服务账号「$name」已更新';
  }

  @override
  String createApplicationStrategyTitle(String name) {
    return '为「$name」创建应用程序策略';
  }

  @override
  String editApplicationStrategyTitle(String name) {
    return '编辑「$name」的应用程序策略';
  }

  @override
  String createPortfolioStrategyTitle(String name) {
    return '为「$name」创建项目组合策略';
  }

  @override
  String editPortfolioStrategyTitle(String name) {
    return '编辑「$name」的项目组合策略';
  }

  @override
  String get editApplication => '编辑应用程序';

  @override
  String get appNameLabel => '应用程序名称';

  @override
  String get appNameRequired => '请输入应用程序名称';

  @override
  String get appNameTooShort => '应用程序名称至少需要 4 个字符';

  @override
  String get appDescriptionLabel => '应用程序描述';

  @override
  String get appDescriptionRequired => '请输入应用程序描述';

  @override
  String get appDescriptionTooShort => '应用程序描述至少需要 4 个字符';

  @override
  String appUpdated(String name) {
    return '应用程序「$name」已更新！';
  }

  @override
  String appCreated(String name) {
    return '应用程序「$name」已创建！';
  }

  @override
  String appAlreadyExists(String name) {
    return '应用程序「$name」已存在';
  }

  @override
  String get createNewFeatureGroup => '创建新功能标志组';

  @override
  String get editFeatureGroup => '编辑功能标志组';

  @override
  String get featureGroupNameLabel => '功能标志组名称';

  @override
  String get featureGroupNameRequired => '请输入功能标志组名称';

  @override
  String get featureGroupNameTooShort => '功能标志组名称至少需要 4 个字符';

  @override
  String get featureGroupDescriptionLabel => '功能标志组描述';

  @override
  String get featureGroupDescriptionRequired => '请输入功能标志组描述';

  @override
  String get featureGroupDescriptionTooShort => '描述至少需要 4 个字符';

  @override
  String featureGroupUpdated(String name) {
    return '功能标志组「$name」已更新！';
  }

  @override
  String featureGroupCreated(String name) {
    return '功能标志组「$name」已创建！';
  }

  @override
  String featureGroupAlreadyExists(String name) {
    return '功能标志组「$name」已存在';
  }

  @override
  String get editGroup => '编辑用户组';

  @override
  String get groupNameLabel => '用户组名称';

  @override
  String get groupNameRequired => '请输入用户组名称';

  @override
  String get groupNameTooShort => '用户组名称至少需要 4 个字符';

  @override
  String groupCreated(String name) {
    return '用户组「$name」已创建！';
  }

  @override
  String groupAlreadyExists(String name) {
    return '用户组「$name」已存在';
  }

  @override
  String groupDeleteTitle(String name) {
    return '删除用户组「$name」？';
  }

  @override
  String get groupDeleteContent => '该用户组的所有权限将被删除 \n\n此操作无法撤销！';

  @override
  String groupDeleted(String name) {
    return '用户组「$name」已删除！';
  }

  @override
  String couldNotDeleteGroup(String name) {
    return '无法删除用户组「$name」';
  }

  @override
  String get portfolioRoleLabel => '项目组合角色';

  @override
  String get portfolioRoleNone => '无项目组合角色';

  @override
  String get portfolioRoleGroupMemberManager => '用户组成员管理员';

  @override
  String get portfolioRolePortfolioStrategyEdit => '项目组合策略编辑者';

  @override
  String get portfolioRolePortfolioStrategyEditAndDelete => '项目组合策略编辑与删除者';

  @override
  String get viewFeature => '查看功能标志';

  @override
  String get editFeature => '编辑功能标志';

  @override
  String get featureNameLabel => '功能标志名称';

  @override
  String get featureNameRequired => '请输入功能标志名称';

  @override
  String get featureNameTooShort => '功能标志名称至少需要 4 个字符';

  @override
  String get featureKeyLabel => '功能标志键';

  @override
  String get featureKeyHint => '用于在代码中与 FeatureHub SDK 配合使用';

  @override
  String get featureKeyRequired => '请输入功能标志键';

  @override
  String get featureKeyNoWhitespace => '不能包含空格';

  @override
  String get featureDescriptionLabel => '描述（可选）';

  @override
  String get featureDescriptionHint => '关于功能标志的一些信息';

  @override
  String get featureLinkLabel => '参考链接（可选）';

  @override
  String get featureLinkHint => '外部追踪系统的可选链接，例如 Jira';

  @override
  String get selectFeatureType => '选择功能标志类型';

  @override
  String featureUpdated(String name) {
    return '功能标志「$name」已更新！';
  }

  @override
  String featureCreated(String name) {
    return '功能标志「$name」已创建！';
  }

  @override
  String featureKeyAlreadyExists(String key) {
    return '键为「$key」的功能标志已存在';
  }

  @override
  String get featureTypeString => '字符串';

  @override
  String get featureTypeNumber => '数字';

  @override
  String get featureTypeBoolean => '标准开关（布尔值）';

  @override
  String get featureTypeJson => '远程配置（JSON）';

  @override
  String get unableToResetToken => '无法重置访问令牌';

  @override
  String get unableToResetApiKey => '无法重置 API 密钥';

  @override
  String viewMetadataFor(String name) {
    return '查看「$name」的元数据';
  }

  @override
  String editMetadataFor(String name) {
    return '编辑「$name」的元数据';
  }

  @override
  String get setValue => '设置值';

  @override
  String featureMetadataUpdated(String name) {
    return '功能标志「$name」的元数据已更新！';
  }

  @override
  String get setFeatureValue => '设置功能标志值';

  @override
  String get addRolloutStrategyTargetingRules => '添加发布策略定向规则';

  @override
  String get splitStrategyName => '分流策略名称';

  @override
  String get splitStrategyNameExample => '例如：20% 灰度发布';

  @override
  String get strategyNameRequired => '请输入策略名称';

  @override
  String get percentageValue => '百分比值';

  @override
  String get percentageValueHelperText => '您可以输入最多 4 位小数的值，例如 0.0005 %';

  @override
  String get percentageValueRequired => '请输入百分比值';

  @override
  String get addPercentageRolloutRule => '添加百分比发布规则';

  @override
  String get addPercentage => '+ 百分比';

  @override
  String get percentageTotalOver100Error => '所有发布值的百分比总和不能超过 100%。请输入不同的值。';

  @override
  String get add => '添加';

  @override
  String get searchFeatures => '按名称或键搜索';

  @override
  String get createNewStrategy => '创建新策略';

  @override
  String get searchStrategy => '搜索策略';

  @override
  String get columnStrategyName => '名称';

  @override
  String get columnDateCreated => '创建时间 (UTC)';

  @override
  String get columnDateUpdated => '更新时间 (UTC)';

  @override
  String get columnCreatedBy => '创建人';

  @override
  String get columnUsedIn => '使用情况';

  @override
  String get cannotCreateStrategyNoApps => '此项目组合中没有应用程序，无法创建应用程序策略';

  @override
  String get appStrategyDeleteContent => '它将从使用它的所有功能标志中移除。此操作无法撤销。';

  @override
  String appStrategyDeleted(String name) {
    return '应用程序策略「$name」已删除！';
  }

  @override
  String get portfolioStrategyDeleteContent => '它将从使用它的所有功能标志中移除。此操作无法撤销。';

  @override
  String portfolioStrategyDeleted(String name) {
    return '项目组合策略「$name」已删除！';
  }

  @override
  String strategyUsage(int envCount, int featureCount) {
    return '环境：$envCount，功能标志值：$featureCount';
  }

  @override
  String portfolioStrategyUsage(int appCount, int envCount, int featureCount) {
    return '应用：$appCount，环境：$envCount，功能标志值：$featureCount';
  }

  @override
  String get addRule => '添加规则';

  @override
  String get addCustomRule => '添加自定义规则';

  @override
  String get addCustomButton => '+ 自定义';

  @override
  String get selectCondition => '选择条件';

  @override
  String get selectValueType => '选择值类型';

  @override
  String get selectValue => '选择值';

  @override
  String get selectCountry => '选择国家/地区';

  @override
  String get selectDevice => '选择设备';

  @override
  String get selectPlatform => '选择平台';

  @override
  String get customKey => '自定义键';

  @override
  String get customKeyExample => '例如：\"warehouse-id\"';

  @override
  String get ruleNameRequired => '请输入规则名称';

  @override
  String get deleteRule => '删除规则';

  @override
  String get userKeys => '用户键';

  @override
  String get userKeyExample => '例如：bob@xyz.com';

  @override
  String get versions => '版本号';

  @override
  String get versionExample => '例如：1.3.4, 7.8.1-SNAPSHOT';

  @override
  String get customValues => '自定义值';

  @override
  String get customValuesExample => '例如：WarehouseA, WarehouseB';

  @override
  String regexValuesExample(String example) {
    return '请逐个添加正则表达式，例如：$example';
  }

  @override
  String get numbers => '数字';

  @override
  String get numberExample => '例如：6, 7.87543';

  @override
  String get dates => '日期 - YYYY-MM-DD';

  @override
  String get dateExample => '例如：2017-04-16';

  @override
  String get dateTimes => '日期/时间 - UTC/ISO8601 格式';

  @override
  String get dateTimeExample => '例如：2007-03-01T13:00:00Z';

  @override
  String get ipAddresses => 'IP 地址（支持 CIDR）';

  @override
  String get ipAddressExample => '例如：168.192.54.3 或 192.168.86.1/8';

  @override
  String get addValue => '添加值';

  @override
  String get envOrderUpdated => '环境顺序已更新！';

  @override
  String envDeleted(String name) {
    return '环境「$name」已删除！';
  }

  @override
  String envDeleteError(String name) {
    return '无法删除环境 $name';
  }

  @override
  String get environmentName => '环境名称';

  @override
  String get envNameRequired => '请输入环境名称';

  @override
  String get envNameTooShort => '环境名称至少需要 2 个字符';

  @override
  String envUpdated(String name) {
    return '环境 $name 已更新！';
  }

  @override
  String envCreated(String name) {
    return '环境 $name 已创建！';
  }

  @override
  String envAlreadyExists(String name) {
    return '名为 $name 的环境已存在';
  }

  @override
  String get environmentsDocumentation => '环境文档';

  @override
  String get group => '用户组';

  @override
  String get goToManageGroupMembers => '前往管理组成员';

  @override
  String get groupPermissionsDocumentation => '用户组权限文档';

  @override
  String get needToCreateEnvironmentsFirst => '请先为此应用创建「环境」。';

  @override
  String get permRead => '读取';

  @override
  String get permLock => '锁定';

  @override
  String get permUnlock => '解锁';

  @override
  String get permSetValue => '设置值';

  @override
  String get permRetire => '停用';

  @override
  String get permReadExtendedData => '读取扩展功能数据';

  @override
  String noServiceAccountsInPortfolio(String name) {
    return '「$name」组合中没有服务账号。';
  }

  @override
  String get goToServiceAccountSettings => '前往服务账号设置';

  @override
  String get serviceAccount => '服务账号';

  @override
  String get serviceAccountInfoMessage =>
      '我们强烈建议将生产环境的服务账号权限设置为仅「读取」。「锁定/解锁」和「修改值」权限通常用于测试目的，例如通过 SDK 在运行测试时更改功能值状态。';

  @override
  String serviceAccountUpdated(String name) {
    return '服务账号「$name」已更新！';
  }

  @override
  String get environmentLabel => '环境';

  @override
  String get noEnvironments => '暂无环境';

  @override
  String get integrationTypeLabel => '集成类型';

  @override
  String get selectWebhookType => '选择 Webhook 类型';

  @override
  String get selectEnvironment => '选择环境';

  @override
  String get slackChannelSettings => 'Slack 频道设置（按环境）';

  @override
  String get slackIntegrationDocumentation => 'Slack 集成文档';

  @override
  String get enabled => '已启用';

  @override
  String get slackChannelId => 'Slack 频道 ID（留空则使用默认值）';

  @override
  String get slackChannelIdExample => '例如：C0150T7AF25';

  @override
  String get slackSettingsUpdated => 'Slack 设置已更新';

  @override
  String get messageDeliveryStatus => '消息投递状态';

  @override
  String get refresh => '刷新';

  @override
  String get noActivity => '暂无活动记录。';

  @override
  String unacknowledgedRequest(String time) {
    return '未确认的请求，发送时间：$time';
  }

  @override
  String deliveryStatusReceived(String status, String time) {
    return '状态：$status，接收时间：$time';
  }

  @override
  String deliveryStatusError(String status, String time) {
    return '$status，接收时间：$time';
  }

  @override
  String get responseHeaders => '响应头：';

  @override
  String get content => '内容';

  @override
  String get moreRecords => '更多记录';

  @override
  String get retry => '重试';

  @override
  String get deliveredSuccessfully => '投递成功';

  @override
  String get undeliverableInfo => '无法投递，缺少部分信息';

  @override
  String get unableToCreateData => '无法创建向远程系统发送所需的数据';

  @override
  String get systemConfigMissing => '缺少完成操作所需的系统配置';

  @override
  String get remoteSystemError => '与远程系统通信时发生错误（例如系统宕机）';

  @override
  String get unexpectedResult => '远程系统返回意外结果';

  @override
  String get networkError => '网络错误，主机未知';

  @override
  String get webhookHistory => 'Webhook 历史记录';

  @override
  String get webhookConfiguration => 'Webhook 配置';

  @override
  String get webhooksDocumentation => 'Webhooks 文档';

  @override
  String get colType => '类型';

  @override
  String get colMethod => '方法';

  @override
  String get colHttpCode => 'HTTP 状态码';

  @override
  String get colWhenSent => '发送时间';

  @override
  String get colActions => '操作';

  @override
  String get webhookWhenSent => '发送时间';

  @override
  String get webhookCloudEventType => 'Webhook 云事件类型';

  @override
  String get webhookUrl => 'URL';

  @override
  String get webhookDetailMethod => '方法';

  @override
  String get webhookHttpStatus => 'HTTP 状态';

  @override
  String get cloudEventType => '云事件类型';

  @override
  String get incomingHeaders => '传入请求头';

  @override
  String get outgoingHeaders => '传出请求头';

  @override
  String get webhookContent => 'Webhook 内容';

  @override
  String get copyContent => '复制内容';

  @override
  String adminSADeleted(String name) {
    return '服务账号「$name」已删除！';
  }

  @override
  String get accessToken => '访问令牌';

  @override
  String get copyAccessToken => '复制访问令牌到剪贴板';

  @override
  String get accessTokenSecurityNote => '出于安全考虑，关闭此窗口后将无法再查看访问令牌。';

  @override
  String get systemConfigurationsTitle => '系统配置';

  @override
  String get siteConfigurationTitle => '站点配置';

  @override
  String get siteConfigurationSubtitle => '配置您的 FeatureHub 系统';

  @override
  String get slackConfigurationTitle => 'Slack 配置';

  @override
  String get slackConfigurationSubtitle => '允许 FeatureHub 发送 Slack 消息';

  @override
  String get encryptionRequiredForSlack =>
      '您需要在 FeatureHub 系统属性文件中配置加密密钥/密码才能启用 Slack 集成';

  @override
  String get encryptionDocumentation => '加密文档';

  @override
  String get siteUrlLabel => '您组织的 FeatureHub 应用地址';

  @override
  String get siteUrlEmptyError => '不能指定空的 URL';

  @override
  String get siteUrlInvalidError => '必须为您的站点指定有效的 URL';

  @override
  String get enableSlack => '启用 Slack';

  @override
  String get connectFeatureHubToSlack => '将 FeatureHub 连接到 Slack';

  @override
  String get installFeatureHubBot => '将 FeatureHub Bot 应用安装到您的 Slack 工作区';

  @override
  String get connectToSlack => '连接到 Slack';

  @override
  String get disconnectSlack => '断开 Slack 连接';

  @override
  String get slackBotTokenLabel => 'Slack Bot 用户 OAuth 令牌';

  @override
  String get slackBotTokenRequired => '请输入 Slack Bot 用户 OAuth 令牌';

  @override
  String get defaultSlackChannelIdLabel => '默认 Slack 频道 ID';

  @override
  String get slackChannelIdRequired => '请输入 Slack 频道 ID';

  @override
  String get externalSlackDeliveryMessage =>
      '如果您的 Slack 消息由外部应用程序负责投递，请在此处指定相关信息。';

  @override
  String externalSlackDeliveryUrlLabel(String prefixes) {
    return '外部 Slack 消息投递服务（可选，有效前缀：$prefixes）';
  }

  @override
  String get invalidUrlPrefix => '必须选择有效的 URL 前缀';

  @override
  String get clickToEdit => '点击编辑';

  @override
  String get showAction => '显示';

  @override
  String get clearAction => '清除';

  @override
  String get decryptAction => '解密';

  @override
  String get encryptAction => '加密';

  @override
  String addRowButton(String name) {
    return '添加 $name';
  }

  @override
  String get headerColumnLabel => '标头';

  @override
  String get valueColumnLabel => '值';

  @override
  String appThingLabel(String name) {
    return '应用程序「$name」';
  }

  @override
  String appDeleted(String name) {
    return '应用程序「$name」已删除！';
  }

  @override
  String appDeleteError(String name) {
    return '无法删除应用程序 $name';
  }

  @override
  String get undelivered => '未投递';

  @override
  String get webhookDetailsTitle => 'Webhook 详情';

  @override
  String get viewWebhookDetails => '查看 Webhook 详情';

  @override
  String get enableJsonValidation => '启用 JSON 验证';

  @override
  String get formatJson => '格式化 JSON';

  @override
  String get jsonValue => 'JSON 值';

  @override
  String get errorNotFound => '找不到请求的资源';

  @override
  String get errorForbidden => '您没有权限访问此资源';

  @override
  String get errorInternalServer => '发生内部服务器错误';

  @override
  String get errorLoadingData => '加载数据时发生错误';

  @override
  String get yourCurrentPortfolio => '您当前的项目组合';

  @override
  String get selectPortfolio => '选择项目组合';

  @override
  String get selectApplication => '选择应用程序';

  @override
  String get featureOn => '开';

  @override
  String get featureOff => '关';

  @override
  String get notSet => '未设置';

  @override
  String get retired => '已停用';

  @override
  String featureThingLabel(String name) {
    return '功能标志「$name」';
  }

  @override
  String get featureDeleteContent =>
      '您需要确保所有相关代码已清理，且能够在没有此功能标志的情况下正常运行！\n\n此功能标志将被归档。您之后可以通过在「筛选」中开启「显示已归档」来恢复它。';

  @override
  String featureDeleted(String name) {
    return '功能标志「$name」已删除！';
  }

  @override
  String get showArchivedFeatures => '显示已归档';

  @override
  String get archivedFeatureBadge => '已归档';

  @override
  String archivedFeatureTooltip(String date) {
    return '归档于 $date';
  }

  @override
  String get restore => '恢复';

  @override
  String featureRestored(String name) {
    return '功能标志「$name」已恢复！';
  }

  @override
  String featureRestoreError(String name) {
    return '无法恢复功能标志 $name';
  }

  @override
  String featureRestoreNameCollision(String name) {
    return '已存在名为「$name」的功能标志。请先重命名或归档该功能标志，然后再恢复此功能标志。';
  }

  @override
  String get featureRestoreContent => '此操作将恢复已归档的功能标志，并使其在所有环境中重新生效。';

  @override
  String featureRestoreTitle(String name) {
    return '恢复功能标志「$name」？';
  }

  @override
  String get noPermissionsForOperation => '您没有权限执行此操作';

  @override
  String featureDeleteError(String name) {
    return '无法删除功能标志 $name';
  }

  @override
  String get featureGroupDeleteContent => '其策略将一并删除，其中的功能标志会保留。此操作无法撤销。';

  @override
  String featureGroupDeleted(String name) {
    return '功能标志组「$name」已删除！';
  }

  @override
  String featureGroupDeleteError(String name) {
    return '无法删除功能标志组 $name';
  }

  @override
  String get noEnvironmentsAvailable => '暂无可用环境';

  @override
  String get selectFeatureToAdd => '选择要添加的功能标志';

  @override
  String get setupWelcomeTitle => '让我们开始吧！';

  @override
  String get setupWelcomeMessage =>
      '做得好，FeatureHub 已成功运行。您将成为 FeatureHub 账户的第一位「组织超级管理员」。';

  @override
  String get setupOrRegisterBelow => '或通过填写以下信息进行注册';

  @override
  String get next => '下一步';

  @override
  String get setupOrganizationTitle => '设置组织和项目组合';

  @override
  String get setupOrganizationMessage =>
      '做得好。接下来，在添加应用程序之前，我们需要一个「项目组合」来存放您的应用程序。';

  @override
  String get setupOrganizationNameLabel => '组织名称';

  @override
  String get setupOrganizationNameHint => '您的组织的名称';

  @override
  String get setupOrganizationNameRequired => '请输入您的组织名称';

  @override
  String get setupPortfolioHint => '您的第一个应用程序分组的名称';

  @override
  String get setupPortfolioRequired => '请输入您的第一个项目组合的名称';

  @override
  String get back => '返回';

  @override
  String get submit => '提交';

  @override
  String get openQuickSetup => '打开快速设置';

  @override
  String get setupAllSet => '一切就绪！';

  @override
  String get setupNextStepsMessage =>
      '下一步是创建您的第一个应用程序并添加一些功能标志。默认情况下，系统会创建第一个名为「Production」的环境。您可以点击应用栏右侧的「火箭」图标，通过「快速设置」助手查看您的进度。';

  @override
  String get stepperTitle => '应用程序设置进度';

  @override
  String get stepCreateApplication => '创建应用程序';

  @override
  String get stepSelectApplicationHint => '选择一个应用程序，或点击下方链接创建新应用程序';

  @override
  String get goToApplications => '前往应用程序';

  @override
  String get stepCreateTeamGroup => '创建团队用户组';

  @override
  String get stepCreateTeamGroupHint =>
      '用户组适用于整个项目组合。建议为每个应用程序创建专属用户组，例如「MyApp 开发者」';

  @override
  String get goToGroups => '前往用户组';

  @override
  String get stepCreateServiceAccount => '创建服务账号';

  @override
  String get stepCreateServiceAccountHint =>
      '服务账号适用于整个项目组合。建议为每个应用程序至少创建两个专属服务账号，例如「SA-MyApp-Prod」和「SA-MyApp-Non-Prod」';

  @override
  String get goToServiceAccounts => '前往服务账号';

  @override
  String get stepCreateEnvironment => '创建环境';

  @override
  String get stepCreateEnvironmentHint => '为所选应用程序创建一个环境，例如「test」、「dev」、「prod」';

  @override
  String get goToEnvironments => '前往环境';

  @override
  String get stepGiveAccessToGroups => '授予用户组访问权限';

  @override
  String get stepGiveAccessToGroupsHint => '为用户组分配应用程序环境级别的权限';

  @override
  String get goToGroupPermissions => '前往用户组权限';

  @override
  String get stepGiveAccessToServiceAccount => '授予服务账号访问权限';

  @override
  String get stepGiveAccessToServiceAccountHint => '为服务账号分配应用程序环境级别的权限';

  @override
  String get goToSAPermissions => '前往服务账号权限';

  @override
  String get stepCreateFeature => '创建功能标志';

  @override
  String get stepCreateFeatureHint => '为应用程序创建一个功能标志';

  @override
  String get goToFeatures => '前往功能标志';

  @override
  String get featureHubAdministrators => 'FeatureHub 管理员';

  @override
  String get portfolioLabel => '项目组合';

  @override
  String get andOperator => '且';

  @override
  String systemConfigUpdated(String section) {
    return '$section 已成功更新';
  }

  @override
  String systemConfigNoUpdates(String section) {
    return '未发现 $section 的更新';
  }

  @override
  String get unableToSaveUpdates => '无法保存更新';

  @override
  String get showValue => '显示值';

  @override
  String get strategyNameTooLong => '策略名称过长';

  @override
  String get strategyEmptyMatchCriteria => '您尚未提供任何匹配规则，请添加规则';

  @override
  String get strategyNegativePercentage => '百分比不能为负数';

  @override
  String get strategyPercentageOver100 => '所有策略的百分比总和超过 100%，请降低百分比规则';

  @override
  String get strategyArrayAttributeNoValues => '请为此规则提供至少一个值';

  @override
  String get strategyAttrInvalidWellKnownEnum => '此规则包含不在列表中的值。请将其移除，并从列表中选择。';

  @override
  String get strategyAttrBooleanBothValues =>
      '此规则同时包含 true 和 false，但只能有一个值。请移除列表下方的值，或在列表中改选该值。';

  @override
  String get strategyAttrMissingValue => '请为此规则提供一个值';

  @override
  String get strategyConditionNeverMatches => '永远不会匹配';

  @override
  String get strategyAttrConditionalNeverMatches =>
      '此条件永远不会匹配这种类型的值，因此该规则不会生效。请选择其他条件。';

  @override
  String get strategyAttrValUnsafeRegex =>
      'FeatureHub 按 JavaScript 语法读取正则表达式，而此表达式在该语法中无效（例如不支持 (?i) 或 a++），或可能需要很长时间才能完成检查，这会拖慢所有使用该功能的应用（例如 (a+)+ 这样的重复分组，或 (a|aa)+ 这样的选择分支）。请简化它，并保持在 1000 个字符以内。';

  @override
  String get strategySavedInvalid => '此策略保存时包含的规则已不再有效（见下文）。在修复这些规则之前，无法更新此策略。';

  @override
  String get strategyInvalidCantUpdate =>
      '此策略包含一条永远无法匹配的规则（条件永远无法匹配其值类型，或使用了 IPv6 地址）。在修复该规则之前，无法更新此策略。';

  @override
  String get strategyAttrMissingConditional => '请为此规则选择匹配条件';

  @override
  String get strategyAttrMissingFieldName => '请输入规则名称';

  @override
  String get strategyAttrMissingFieldType => '请为此规则选择值类型';

  @override
  String get strategyAttrValNotSemanticVersion => '请提供有效的语义化版本号';

  @override
  String get strategyAttrValNotNumber => '请提供有效的数字';

  @override
  String get strategyAttrValNotDate => '请提供 YYYY-MM-DD 格式的有效日期';

  @override
  String get strategyAttrValNotDateTime => '请提供 YYYY-MM-DDTHH:MM:SS 格式的有效日期时间';

  @override
  String get strategyAttrValNotCidr =>
      '请提供有效的 IPv4 地址或 CIDR 地址块（IPv6 地址永远不会匹配）';

  @override
  String get strategyAttrUnknownFailure => '出现未知策略验证错误';

  @override
  String get strategyDefault => '默认';

  @override
  String get wellKnownCountry => '国家/地区';

  @override
  String get wellKnownDevice => '设备';

  @override
  String get wellKnownPlatform => '平台';

  @override
  String get wellKnownVersion => '版本';

  @override
  String get wellKnownUserKey => '用户键';

  @override
  String get tooltipUserKey => '用户键';

  @override
  String get tooltipCountry => '国家/地区';

  @override
  String get tooltipPlatform => '平台';

  @override
  String get tooltipDevice => '设备';

  @override
  String get tooltipVersion => '版本';

  @override
  String get tooltipCustom => '自定义';

  @override
  String get tooltipFeatureStrategy => '内联策略';

  @override
  String get tooltipRollout => '发布比例';

  @override
  String get tooltipPercentageOverridden => '已针对此功能覆盖';

  @override
  String get tooltipRulesAllMatch => '规则（须全部匹配）';

  @override
  String get tooltipNoRules => '无定向规则';

  @override
  String get tooltipRulesUnavailable => '规则详情不可用';

  @override
  String get tooltipRulesLoading => '正在加载规则详情…';

  @override
  String get unsavedChanges => '您有未保存的更改，是否保存？';

  @override
  String featureValueUpdated(String feature, String environment) {
    return '功能标志 $feature 在环境 $environment 中已更新！';
  }

  @override
  String get defaultValue => '默认值';

  @override
  String get percentageOverrideRolloutAt => '发布比例';

  @override
  String get percentageOverridePercentSign => '%';

  @override
  String get retiredStatus => '退役状态';

  @override
  String get retiredStatusInfo =>
      '当功能标志在您的应用程序中不再需要并准备删除时，您可以先在指定环境中将此功能「退役」，以测试应用程序的行为。这意味着 SDK 将看不到该功能，模拟「已删除」状态。如果改变主意，您可以取消勾选来「取消退役」，此操作是可逆的。两者都需要该环境中的「停用」权限。在所有环境中退役功能值并确认应用程序行为符合预期后，即可删除整个功能。';

  @override
  String get showHistory => '显示历史记录';

  @override
  String get historyColumnLocked => '已锁定';

  @override
  String get groupStrategyTooltip => '功能标志组策略';

  @override
  String get applicationStrategyTooltip => '应用程序策略';

  @override
  String get portfolioStrategyTooltip => '项目组合策略';

  @override
  String get lockedStatus => '锁定状态';

  @override
  String get lockedStatusInfo =>
      '锁定机制在将未完成代码部署到生产环境时，为功能更改提供了额外的保障。锁定状态会阻止对默认值、策略、策略值和「退役」状态的任何更改。通常，开发人员通过锁定功能来表示该功能尚未准备好向测试人员、产品负责人、客户及其他利益相关者开放。';

  @override
  String get clickToUnlock => '点击解锁';

  @override
  String get clickToLock => '点击锁定';

  @override
  String get featureIsLocked => '功能已锁定，无法更改';

  @override
  String get featureIsUnlocked => '功能已解锁，可以更改';

  @override
  String get featuresColumnHeader => '功能标志';

  @override
  String get noFeaturesToDisplay => '没有可显示的功能标志';

  @override
  String get noEnvironmentsForApp => '此应用程序尚未定义任何环境，或您没有访问任何环境的权限';

  @override
  String get goToEnvironmentsSettings => '前往环境设置';

  @override
  String get noFeaturesForApp => '此应用程序尚未定义任何功能标志';

  @override
  String get setAsOrgSuperAdmin => '将此用户设为组织超级管理员';

  @override
  String get copyFeatureKeyToClipboard => '复制功能标志键到剪贴板';

  @override
  String get editDetails => '编辑详情';

  @override
  String get viewDetails => '查看详情';

  @override
  String get editMetadata => '编辑元数据';

  @override
  String get viewMetadata => '查看元数据';

  @override
  String get manageGroup => '管理分组';

  @override
  String get strategy => '策略';

  @override
  String editNamed(String name) {
    return '编辑 $name';
  }

  @override
  String deleteNamed(String name) {
    return '删除 $name';
  }

  @override
  String removeNamed(String name) {
    return '移除 $name';
  }

  @override
  String get openMenu => '打开菜单';

  @override
  String get closeMenu => '关闭菜单';

  @override
  String get clearSearch => '清除搜索';

  @override
  String get removePercentage => '移除百分比';

  @override
  String get adminUiReloadTitle => 'FeatureHub 已升级';

  @override
  String get adminUiReloadMessage => '请重新加载此页面以继续使用。未保存的内容将会丢失，请先记下来。';

  @override
  String get adminUiReloadButton => '重新加载';

  @override
  String get adminUiStillOldTitle => '此页面仍不是最新版本';

  @override
  String get adminUiStillOldMessage =>
      '升级可能仍在进行中，请几分钟后重试。如果问题持续存在，请联系管理员升级 FeatureHub 管理界面。';

  @override
  String get accessTokens => '访问令牌';

  @override
  String get accessTokensDescription =>
      '个人访问令牌让脚本、命令行或其他工具以您的身份使用 FeatureHub，而无需您的密码。令牌的权限不会超过您自己的权限。';

  @override
  String get accessTokensTurnedOff => '您的组织已关闭个人访问令牌，因此无法创建令牌，现有令牌也不可用。';

  @override
  String get accessTokensNeedGroup => '您不属于任何群组，因此令牌没有任何访问权限。请联系管理员将您加入群组。';

  @override
  String get createAccessToken => '创建访问令牌';

  @override
  String get noAccessTokens => '您没有访问令牌。';

  @override
  String get noAccessTokensForPerson => '此用户没有有效的访问令牌。';

  @override
  String get showEndedTokens => '显示已过期和已撤销的令牌';

  @override
  String get tokenNameLabel => '令牌名称';

  @override
  String get tokenNameHelp => '令牌的用途，例如使用它的工具或机器';

  @override
  String get tokenNameRequired => '请输入令牌名称';

  @override
  String get tokenScopes => '权限范围';

  @override
  String get tokenCreated => '创建时间';

  @override
  String get tokenExpires => '过期时间';

  @override
  String get tokenLastUsed => '上次使用';

  @override
  String get tokenNeverUsed => '从未使用';

  @override
  String get tokenExpiresSoon => '将在一周内过期';

  @override
  String tokenExpiredOn(String time) {
    return '已于 $time 过期';
  }

  @override
  String tokenRevokedOn(String time) {
    return '已于 $time 撤销';
  }

  @override
  String inDays(int days) {
    return '$days 天后';
  }

  @override
  String get scopePresetReadOnly => '只读';

  @override
  String get scopePresetFeatures => '功能';

  @override
  String get scopePresetLimited => '受限';

  @override
  String get scopePresetFull => '完全';

  @override
  String get scopeNotAllowed => '您的组织不允许令牌使用此权限范围。';

  @override
  String get unableToCreateToken => '无法创建令牌，请重试。';

  @override
  String accessTokenCreated(String name) {
    return '访问令牌“$name”已创建';
  }

  @override
  String get accessTokenBaseUrl => '请使用此地址';

  @override
  String get revoke => '撤销';

  @override
  String revokeNamed(String name) {
    return '撤销 $name';
  }

  @override
  String revokeTokenTitle(String name) {
    return '撤销“$name”？';
  }

  @override
  String get revokeAllTokens => '全部撤销';

  @override
  String revokeAllTokensTitle(String name) {
    return '撤销 $name 的所有访问令牌？';
  }

  @override
  String get revokeTokenWarning => '正在使用它的工具将立即停止工作。此操作无法撤消。';

  @override
  String get tokenRevoked => '访问权限已撤销';

  @override
  String get organizationAccessTokens => '组织访问令牌';

  @override
  String get organizationAccessTokensDescription => '所有人的有效个人访问令牌。此处无法查看令牌的值。';

  @override
  String onlyTokensExpiringSoon(int days) {
    return '仅显示 $days 天内过期的令牌';
  }

  @override
  String get noOrganizationAccessTokens => '没有可显示的有效访问令牌。';

  @override
  String get previousPage => '上一页';

  @override
  String get nextPage => '下一页';

  @override
  String pageOf(int page, int pages) {
    return '第 $page 页，共 $pages 页';
  }

  @override
  String get mcpConnections => 'AI 智能体';

  @override
  String get mcpConnectionsDescription =>
      'AI 智能体（包括 Claude 和 ChatGPT 等助手，以及 Claude Code 和 Cursor 等编程工具）可以通过 MCP 连接到 FeatureHub 并以您的身份操作，权限不会超过您本人。在智能体中将此地址添加为连接器，它会请您登录并批准。以下是您的连接：不再使用的请断开。';

  @override
  String get mcpAddress => '连接地址：';

  @override
  String get mcpOrganizationConnections => 'AI 智能体连接';

  @override
  String get mcpOrganizationConnectionsDescription =>
      '当前连接到 FeatureHub 的所有 AI 智能体及其所属人员。断开后立即结束；如该人员仍有权限，可以重新连接。';

  @override
  String get mcpNoConnections => '没有已连接的 AI 智能体。';

  @override
  String get mcpAgent => '智能体';

  @override
  String get mcpPerson => '人员';

  @override
  String get mcpAccess => '权限';

  @override
  String get mcpConnected => '连接时间';

  @override
  String get mcpEnds => '结束时间';

  @override
  String mcpNameUnverified(String name) {
    return '$name（名称未验证）';
  }

  @override
  String get mcpUnverified => '（站点未验证）';

  @override
  String get mcpReadOnly => '只读';

  @override
  String get mcpReadAndChange => '读取和修改';

  @override
  String mcpEndedOn(String time, String reason) {
    return '已于 $time 结束：$reason';
  }

  @override
  String get mcpEndDisconnected => '已断开';

  @override
  String get mcpEndExpired => '已过期';

  @override
  String get mcpEndPolicy => '不再允许';

  @override
  String get mcpEndUserDisabled => '人员已停用';

  @override
  String get mcpEndRefreshReused => '令牌被重复使用';

  @override
  String get mcpDisconnect => '断开';

  @override
  String mcpDisconnectNamed(String name) {
    return '断开 $name？';
  }

  @override
  String get mcpDisconnectWarning => '智能体的下一次请求将被拒绝，必须重新连接才能使用。';

  @override
  String get mcpDisconnected => '已断开';

  @override
  String get mcpConfigurationTitle => 'AI 智能体 (MCP)';

  @override
  String get mcpConfigurationSubtitle => '谁可以连接 AI 智能体、哪些智能体可以连接，以及它们可以做什么';

  @override
  String get mcpWhoMayConnect => '谁可以连接 AI 智能体';

  @override
  String get mcpAccessNone => '任何人都不可以';

  @override
  String get mcpAccessEveryone => '所有人';

  @override
  String get mcpAccessGroups => '所选群组的成员';

  @override
  String get mcpSessionLength => '人员需要重新登录的间隔';

  @override
  String get mcpAccessTokenLength => '每个访问令牌的有效时间';

  @override
  String get mcpWhichAgents => '哪些 AI 智能体可以连接';

  @override
  String get mcpClientsAny => '任何智能体';

  @override
  String get mcpClientsAllowlist => '仅限所列智能体';

  @override
  String get mcpWhoMayConnectTitle => '谁可以连接';

  @override
  String get mcpWhoMayConnectHelp => '智能体以连接它的人员的身份操作，权限绝不超过其本人。';

  @override
  String get mcpAccessNoneHelp =>
      'AI 智能体无法连接。选择谁可以连接后，即可设置智能体可以做什么。你之前所做的选择会保留。';

  @override
  String get mcpAccessEveryoneHelp => '任何可以登录 FeatureHub 的人员都可以连接智能体。';

  @override
  String get mcpAddAGroup => '添加群组';

  @override
  String get mcpWhatTheyCanDo => '智能体可以做什么';

  @override
  String get mcpWhatTheyCanDoHelp =>
      '任何智能体最多可以做的事。人员本身仍需要相应权限，每个环境的策略决定智能体能否在其中进行修改。修改也会影响已连接的智能体。';

  @override
  String get mcpLookThingsUp => '查询信息';

  @override
  String get mcpLookThingsUpHelp => '每个智能体都可以查询，但只能看到该人员在 FeatureHub 中可以看到的内容。';

  @override
  String get mcpAlwaysOn => '始终开启';

  @override
  String get mcpLookThingsUpIncludes => '包括哪些内容';

  @override
  String get mcpReadsStructure => '组合、应用、环境和功能';

  @override
  String get mcpReadsValues => '功能在每个环境中的值和策略';

  @override
  String get mcpReadsHistory => '谁在何时修改了功能的值';

  @override
  String get mcpReadsPermissions => '该人员在应用中可以做什么';

  @override
  String get mcpMakeChanges => '进行修改';

  @override
  String get mcpMakeChangesHelp => '仅适用于智能体拥有读写权限的人员。';

  @override
  String get mcpAllOn => '全部开启';

  @override
  String get mcpAllOff => '全部关闭';

  @override
  String mcpSomeOn(int on, int total) {
    return '已开启 $on/$total';
  }

  @override
  String get mcpNoChanges => '智能体不能进行任何修改，即使拥有读写权限也不行。';

  @override
  String get mcpSkillsInEnvironment => '在单个环境中';

  @override
  String get mcpSkillsInApplication => '在整个应用中';

  @override
  String get mcpSkillFeatureValues => '设置功能值';

  @override
  String get mcpSkillFeatureValuesHelp => '开启或关闭功能，或修改其值。已锁定的值不能修改。';

  @override
  String get mcpSkillRetireFeatures => '停用和恢复功能';

  @override
  String get mcpSkillRetireFeaturesHelp => '仅在所选环境中。功能的值保持不变。';

  @override
  String get mcpSkillCreateFeatures => '创建功能';

  @override
  String get mcpSkillCreateFeaturesHelp => '新功能会在每个环境中获得其初始值，包括生产环境。';

  @override
  String get mcpSkillFeatureDetails => '编辑功能名称和描述';

  @override
  String get mcpSkillFeatureDetailsHelp => '键和类型不能修改。';

  @override
  String get mcpWhichAgentsTitle => '哪些智能体';

  @override
  String get mcpWhichAgentsHelp => '允许任何智能体，或仅允许你信任的智能体。';

  @override
  String get mcpSigningIn => '重新登录';

  @override
  String get mcpSigningInHelp => '缩短时间也会影响已连接的智能体。';

  @override
  String get mcpSessionLengthInvalid => '请输入 5 分钟到 30 天之间的时间';

  @override
  String get mcpAdvanced => '高级';

  @override
  String get mcpAccessTokenLengthInvalid => '请输入 5 分钟到 24 小时之间的时间';

  @override
  String get mcpAccessTokenHelp => '智能体会自行更新令牌。';

  @override
  String get mcpMinutes => '分钟';

  @override
  String get mcpHours => '小时';

  @override
  String get mcpDays => '天';

  @override
  String get mcpDiscard => '放弃';

  @override
  String get mcpUnsavedChanges => '你有未保存的修改';

  @override
  String get mcpNoUnsavedChanges => '没有未保存的修改';

  @override
  String get mcpAllowedClients => '允许的智能体';

  @override
  String get mcpAllowedClientsHelp =>
      '每行一个：智能体登录所用的站点（例如 claude.ai），或其元数据文档的 https 地址';

  @override
  String get mcpAllowLocalClients => '同时允许用户本机上的智能体';

  @override
  String get mcpAllowLocalClientsHelp =>
      '在 localhost 或回环地址接收访问权限的桌面和编辑器智能体，例如 Claude Code。FeatureHub 无法确认它们是哪个程序，因此无法逐一列出。应用链接在下方单独信任。';

  @override
  String get mcpTrustedAppSchemes => '受信任的应用链接';

  @override
  String get mcpTrustedAppSchemesHelp =>
      '每行一个：可以接收访问权限的应用链接的协议名，例如 cursor。FeatureHub 无法确认哪个应用会打开链接，而浏览器自己的链接（例如 x-safari-https 或 googlechromes）会把访问权限转交给网站，因此只列出你信任的应用。';

  @override
  String get mcpTrustedAppSchemesInvalid =>
      '每行只能是应用链接的协议名，例如 cursor，不能是 http 或 https';

  @override
  String get mcpSkillStrategyValues => '设置策略提供的值';

  @override
  String get mcpSkillStrategyValuesHelp =>
      '仅适用于功能已有的策略，以及与之关联的应用和组合策略。它们的规则、顺序和百分比保持不变。';

  @override
  String get mcpAccessGroupsDescription =>
      '这些群组的成员可以连接 AI 智能体。属于多个群组的人员获得其中最高的权限，但绝不超过其本人的权限。';

  @override
  String get mcpNoAccessGroups => '未选择任何群组，因此没有人可以连接。';

  @override
  String get mcpRemoveGroup => '移除';

  @override
  String get mcpAccessGroupsSaveFailed => '无法保存这些群组。请重试。';

  @override
  String get mcpAccessGroupsSaved => '可以连接 AI 智能体的群组已保存';

  @override
  String get scimMenu => '用户配置';

  @override
  String get scimTitle => '用户配置 (SCIM)';

  @override
  String get scimDescription =>
      '让您的身份提供商（例如 Okta 或 Microsoft Entra ID）添加、更新和停用可以登录的人员，并推送其群组，由您映射到 FeatureHub 群组。';

  @override
  String get scimDocumentation => 'SCIM 文档';

  @override
  String get scimSettings => '设置';

  @override
  String get scimEnabled => 'SCIM 已开启';

  @override
  String get scimEnabledHelp => '关闭时，所有 SCIM 请求都会被拒绝。令牌会保留。';

  @override
  String get scimSeatCap => '席位上限';

  @override
  String get scimSeatCapHelp => 'SCIM 最多可使活跃人员和管理员服务账号的总数达到的数量。留空表示无上限。';

  @override
  String get scimSeatCapInvalid => '至少为 1 的整数，或留空';

  @override
  String get scimAllowSuperuser => '允许映射到超级用户群组';

  @override
  String get scimAllowSuperuserHelp => '身份提供商将决定谁是超级用户：任何能更改其群组的人都可以让自己成为超级用户。';

  @override
  String get scimAllowPortfolioAdmin => '允许映射到项目组合管理员群组';

  @override
  String get scimAllowPortfolioAdminHelp => '身份提供商将决定谁管理每个项目组合。';

  @override
  String get scimAllowSuperuserEmail => '允许更改超级用户的电子邮件地址';

  @override
  String get scimAllowSuperuserEmailHelp =>
      '超级用户使用其电子邮件地址登录，因此任何能在身份提供商中更改该地址的人都可能接管其账户。关闭时，身份提供商的更改将被拒绝。';

  @override
  String get scimSwitchStillNeeded => '仍有目录群组映射到管理员群组：请先删除这些映射再关闭此项。';

  @override
  String get scimSettingsChangedElsewhere =>
      '自此页面加载以来，其他人已更改这些设置。请刷新页面后重新进行更改。';

  @override
  String get scimConnection => '连接您的身份提供商';

  @override
  String get scimConnectionHelp => '将此地址和一个令牌（作为 Bearer 令牌）提供给您的身份提供商。';

  @override
  String get scimBaseUrl => 'SCIM 基础 URL';

  @override
  String scimSeats(int active, int cap) {
    return '已使用 $active / $cap 个席位';
  }

  @override
  String scimSeatsNoCap(int active) {
    return '已使用 $active 个席位，无上限';
  }

  @override
  String get scimTokens => 'SCIM 令牌';

  @override
  String get scimTokensHelp => '最多可有两个有效令牌，以便无中断地更换令牌。令牌的值只在创建时显示一次。';

  @override
  String get scimCreateToken => '创建 SCIM 令牌';

  @override
  String get scimTokenNameHelp => '使用它的身份提供商，例如 Okta';

  @override
  String get scimNoTokens => '还没有 SCIM 令牌。';

  @override
  String get scimTokenHint => '开头为';

  @override
  String get scimTokenCreated => '创建时间';

  @override
  String get scimTokenLastUsed => '上次使用';

  @override
  String get scimTokenNeverUsed => '从未';

  @override
  String get scimDirectoryGroups => '目录群组';

  @override
  String get scimDirectoryGroupsHelp =>
      '身份提供商推送的群组。目录群组在映射之前不提供任何访问权限：映射后，其成员在属于该目录群组期间都在所映射的 FeatureHub 群组中。';

  @override
  String get scimDirectoryGroupFilter => '查找目录群组';

  @override
  String get scimNoDirectoryGroups =>
      '没有目录群组。在身份提供商中将群组分配给 FeatureHub 后即可在此看到。';

  @override
  String scimMemberCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 名成员',
    );
    return '$_temp0';
  }

  @override
  String get scimNotMapped => '未映射：不提供访问权限';

  @override
  String get scimEditMappings => '映射';

  @override
  String scimMapTitle(String name) {
    return '将 $name 映射到 FeatureHub 群组';
  }

  @override
  String get scimMapHelp => '其成员会加入您勾选的群组，并离开您取消勾选的群组，除非是管理员添加的或另一个目录群组将其放入。';

  @override
  String get scimMapFilter => '查找群组或项目组合';

  @override
  String get scimSuperuserGroupWarning => '成员将成为超级用户';

  @override
  String get scimPortfolioAdminGroupWarning => '成员将管理此项目组合';

  @override
  String get scimMemberManagerGroupWarning => '成员可以将任何人加入此项目组合的管理员组';

  @override
  String scimNeedsSwitch(String setting) {
    return '需要开启 $setting';
  }

  @override
  String scimMappingsSaved(String name) {
    return '已保存 $name 的映射';
  }

  @override
  String get scimMappingsChangedElsewhere =>
      '自您打开以来，其他人已更改此目录群组的映射。请关闭此窗口，刷新页面后重新进行更改。';

  @override
  String get unableToLoadGroups => '无法加载群组';

  @override
  String get legacyToken => '旧版';

  @override
  String get legacyTokenTooltip =>
      '从 1.12 版本之前该账户的令牌迁移而来，将在升级一年后过期：请创建新令牌，将使用此令牌的地方切换过去，然后撤销它。';

  @override
  String legacyTokenNotice(String date) {
    return '此账户仍有一个 1.12 版本之前的令牌，将于 $date 过期。请创建新令牌，将使用旧令牌的地方切换过去，然后撤销旧令牌。';
  }

  @override
  String get noAccessTokensForAccount => '此账户没有有效的访问令牌。';

  @override
  String get adminSaTokensSuperAdminOnly =>
      '只有超级管理员才能管理不属于任何群组、或属于您未管理的产品组合群组的管理服务账户的令牌。';

  @override
  String get adminSaNeedsGroup => '请将账户加入至少一个群组。只有超级管理员才能创建不属于任何群组的管理服务账户。';

  @override
  String accessTokenExpiresOn(String date) {
    return '此令牌将于 $date 过期。';
  }

  @override
  String get notifications => '通知';

  @override
  String get noNotifications => '您没有通知。';

  @override
  String get notificationsLoadFailed => '无法加载您的通知，请稍后再试。';

  @override
  String get notificationView => '查看';

  @override
  String get notificationDismissFailed => '无法关闭该通知，请稍后再试。';

  @override
  String get notificationDismiss => '忽略';

  @override
  String get notificationUnknown => '此版本的 FeatureHub 无法显示该通知。请升级管理界面以查看。';

  @override
  String notificationsTooltip(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '通知（$count 条未读）',
      zero: '通知',
    );
    return '$_temp0';
  }

  @override
  String notificationTokenExpiring(String name, String hint, String date) {
    return '您的访问令牌“$name”（$hint）将于 $date 过期。请在此之前创建新令牌并替换它。';
  }

  @override
  String notificationTokenExpired(String name, String hint, String date) {
    return '您的访问令牌“$name”（$hint）已于 $date 过期。仍在使用它的请求将被拒绝。';
  }

  @override
  String notificationServiceAccountTokenExpiring(
    String owner,
    String name,
    String hint,
    String date,
  ) {
    return '管理服务账号 $owner 的令牌“$name”（$hint）将于 $date 过期。请在此之前创建新令牌，将所有使用旧令牌的地方切换到新令牌，然后撤销旧令牌。';
  }

  @override
  String notificationServiceAccountTokenExpired(
    String owner,
    String name,
    String hint,
    String date,
  ) {
    return '管理服务账号 $owner 的令牌“$name”（$hint）已于 $date 过期。请创建新令牌，将所有使用旧令牌的地方切换到新令牌，然后撤销旧令牌。';
  }

  @override
  String get notificationViewFailed => '无法打开。相关内容可能已被删除，或者您不再有访问权限。';

  @override
  String get notificationViewTryAgain => '暂时无法打开，请重试。';

  @override
  String notificationRolloutStarted(String name, String environment) {
    return '环境 $environment 中的定时发布“$name”已开始。';
  }

  @override
  String notificationRolloutCompleted(String name, String environment) {
    return '环境 $environment 中的定时发布“$name”已完成。';
  }

  @override
  String notificationRolloutOwnerPermissions(String name, String environment) {
    return '你被指定为环境 $environment 中定时发布“$name”的负责人，但你缺少它所需的部分权限。请打开它查看缺少哪些权限。';
  }

  @override
  String notificationRolloutOwnerPermissionsPause(
    String name,
    String environment,
  ) {
    return '你被指定为环境 $environment 中定时发布“$name”的负责人，但你缺少它所需的部分权限，因此它将暂停。请打开它查看缺少哪些权限。';
  }

  @override
  String notificationRolloutProblem(
    String name,
    String environment,
    String problem,
  ) {
    return '环境 $environment 中的定时发布“$name”：$problem';
  }

  @override
  String notificationRolloutTargetGone(String feature) {
    return '它更改的某个策略或功能组已不在 $feature 上，因此不会再更改它。';
  }

  @override
  String get copyLink => '复制链接';

  @override
  String get linkCopied => '链接已复制';

  @override
  String get discardChanges => '放弃更改';

  @override
  String get leaveUnsavedTitle => '不保存就离开？';

  @override
  String leaveUnsavedMessage(String feature, String environment) {
    return '您对 $environment 中 $feature 的更改尚未保存。';
  }

  @override
  String get stayOnPage => '继续编辑';

  @override
  String get leavePage => '离开';

  @override
  String get featureValueNotFound => '找不到该特性值。特性、应用或环境可能已被删除或重命名，或者您没有访问权限。';

  @override
  String get savedButNotRead => '您的更改已保存，但无法重新加载页面。';

  @override
  String get backToFeatures => '返回特性列表';

  @override
  String get chooseEnvironment => '环境';

  @override
  String get lockedValueBanner => '此值已锁定，解锁后才能更改。';

  @override
  String get noAccess => '无访问权限';

  @override
  String get featureRetired => '已停用';

  @override
  String get featureLocked => '已锁定';

  @override
  String strategyCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个策略',
    );
    return '$_temp0';
  }

  @override
  String get strategyKindCustom => '内联';

  @override
  String get strategyKindGroup => '特性组';

  @override
  String get strategyKindApplication => '应用';

  @override
  String get strategyKindPortfolio => '产品组合';

  @override
  String showingFeatures(int from, int to, int total) {
    return '显示第 $from–$to 个，共 $total 个特性';
  }

  @override
  String get densityLabel => '行密度';

  @override
  String get densityCompact => '紧凑';

  @override
  String get densityComfortable => '宽松';

  @override
  String filterChipSearch(String term) {
    return '搜索：$term';
  }

  @override
  String filterChipType(String type) {
    return '类型：$type';
  }

  @override
  String filterChipFilter(String name) {
    return '特性筛选器：$name';
  }

  @override
  String removeFilterNamed(String name) {
    return '移除 $name';
  }

  @override
  String get clearAllFilters => '全部清除';

  @override
  String get sortFeaturesDescending => '按键 Z 到 A 排序';

  @override
  String get sortFeaturesAscending => '按键 A 到 Z 排序';

  @override
  String get hideAction => '隐藏';

  @override
  String get tableNameRequired => '请输入名称';

  @override
  String get tableNameRepeated => '该名称已被使用';

  @override
  String get featureValueNotSet => '该特性在此环境中没有值。';

  @override
  String get tooltipValue => '值';

  @override
  String get noFeatureFiltersYet => '此产品组合中还没有可用的功能过滤器。';

  @override
  String get setUpFeatureFilters => '设置功能过滤器';

  @override
  String get askForFeatureFilters => '请联系产品组合管理员进行设置。';

  @override
  String get scheduledRollouts => '定时发布';

  @override
  String get rolloutIntro => '在设定的时间逐步更改功能值。';

  @override
  String get rolloutNew => '新建定时发布';

  @override
  String get rolloutEditTitle => '编辑定时发布';

  @override
  String get rolloutNone => '此环境中没有定时发布。';

  @override
  String get rolloutShowArchived => '显示已归档';

  @override
  String get rolloutStatusDraft => '草稿';

  @override
  String get rolloutStatusScheduled => '已计划';

  @override
  String get rolloutStatusRunning => '进行中';

  @override
  String get rolloutStatusPaused => '已暂停';

  @override
  String get rolloutStatusSteppingBack => '正在回退';

  @override
  String get rolloutStatusStepBackIncomplete => '回退未完成';

  @override
  String get rolloutStatusCompleted => '已完成';

  @override
  String get rolloutStatusCancelled => '已取消';

  @override
  String get rolloutStatusArchived => '已归档';

  @override
  String rolloutNextAt(String at) {
    return '下次更改：$at';
  }

  @override
  String rolloutOwnedBy(String name) {
    return '所有者：$name';
  }

  @override
  String get rolloutTakeOwnership => '接管所有权';

  @override
  String rolloutTakeOwnershipHelp(String owner) {
    return '$owner 已不再处于活动状态，因此此发布将归您所有。由您决定还有谁可以编辑。您需要拥有进行其更改所需的权限。其编辑者保持不变。';
  }

  @override
  String get rolloutTakeOver => '接管执行';

  @override
  String rolloutTakeOverHelp(String enabler) {
    return '此发布的更改已无法再以 $enabler 的名义进行。更改将改为以您的名义、使用您的权限进行。在有人恢复之前，此发布会保持暂停。';
  }

  @override
  String get rolloutTransfer => '转移所有权';

  @override
  String get rolloutTransferHelp => '新所有者可以编辑此发布并选择其编辑者。';

  @override
  String rolloutTransferStaysEnabled(String enabler) {
    return '它将保持启用，其更改仍以启用者 $enabler 的名义进行。';
  }

  @override
  String get rolloutTransferLosesEdit => '之后您将无法编辑它，除非新所有者将您添加为编辑者。';

  @override
  String get rolloutNewOwner => '新所有者';

  @override
  String get rolloutChooseAnother => '选择其他人';

  @override
  String get rolloutChangePerson => '更换';

  @override
  String get rolloutCurrentEditors => '当前编辑者';

  @override
  String rolloutTransferChecking(String name) {
    return '正在检查 $name 的权限…';
  }

  @override
  String rolloutTransferReady(String name, String environment) {
    return '$name 在 $environment 中拥有此发布所需的全部权限';
  }

  @override
  String rolloutTransferLacks(int count, String name, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$name 在 $environment 中缺少 $count 项权限',
    );
    return '$_temp0';
  }

  @override
  String rolloutTransferLacksHelp(int count, String name) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '您仍然可以转移此发布。在获得这些权限之前，$name 无法启用它、在启用期间更改它，或在它暂停时接管执行。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutTransferWillPause => '无论所有者是谁，此发布都将在下一次更改时暂停';

  @override
  String rolloutTransferEnablerLacks(
    int count,
    String enabler,
    String environment,
  ) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$enabler 启用了它，但在 $environment 中缺少 $count 项权限：',
    );
    return '$_temp0';
  }

  @override
  String rolloutTransferEnablerGone(String enabler) {
    return '启用者 $enabler 已不再处于活动状态。';
  }

  @override
  String rolloutTransferUnchecked(String name) {
    return '无法检查 $name 的权限';
  }

  @override
  String rolloutTransferUncheckedHelp(String name) {
    return '您仍然可以转移此发布。如果缺少任何权限，$name 会收到通知。';
  }

  @override
  String get rolloutTryAgain => '重试';

  @override
  String rolloutTransferCannot(String name) {
    return '$name 不能成为新所有者';
  }

  @override
  String get rolloutTransferFailed => '所有权未转移';

  @override
  String get rolloutTransferring => '正在转移…';

  @override
  String rolloutTransferred(String name, String rollout) {
    return '$rollout 现在归 $name 所有';
  }

  @override
  String get rolloutEditors => '编辑者';

  @override
  String rolloutEditorsHelp(String environment) {
    return '编辑者可以更改、暂停和回退此发布。要进行其更改，他们需要在 $environment 中拥有自己的权限。';
  }

  @override
  String rolloutEditorsCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 位编辑者',
    );
    return '$_temp0';
  }

  @override
  String get rolloutEditorsNone => '暂无编辑者';

  @override
  String rolloutEditorsOwnerOnly(String owner) {
    return '只有此发布的所有者 $owner 可以更改其编辑者。';
  }

  @override
  String get rolloutEditorsArchived => '已归档发布的编辑者无法更改。';

  @override
  String get rolloutEditorsNotSaved => '编辑者未保存';

  @override
  String get rolloutEditorAdd => '添加编辑者';

  @override
  String rolloutEditorRemove(String name) {
    return '移除 $name';
  }

  @override
  String rolloutEditorsSaved(String name) {
    return '$name 的编辑者已保存';
  }

  @override
  String get rolloutEditorsFailed => '无法加载其编辑者。请关闭后重试。';

  @override
  String get rolloutPersonSearch => '按姓名或电子邮件搜索';

  @override
  String showAllCount(int count) {
    return '显示全部 $count 项';
  }

  @override
  String rolloutPersonNone(String text) {
    return '您可以选择的人中没有匹配“$text”的';
  }

  @override
  String rolloutPersonNeedsAccess(String environment) {
    return '他们需要有$environment的访问权限。';
  }

  @override
  String rolloutPersonWho(String environment) {
    return '您可以选择与您同在一个群组且有$environment访问权限的人员，以及项目组合管理员。';
  }

  @override
  String get rolloutPersonSearchFailed => '无法搜索人员。请重试。';

  @override
  String get rolloutBack => '返回定时发布';

  @override
  String rolloutView(String name) {
    return '查看 $name';
  }

  @override
  String get rolloutSortBy => '排序方式';

  @override
  String get rolloutSortName => '名称';

  @override
  String get rolloutSortStatus => '状态';

  @override
  String get rolloutSortUpdated => '最后更新';

  @override
  String get rolloutSortNext => '下次更改';

  @override
  String get rolloutSortAscending => '当前为升序，点击可反转';

  @override
  String get rolloutSortDescending => '当前为降序，点击可反转';

  @override
  String rolloutUpdatedAt(String at) {
    return '更新时间：$at';
  }

  @override
  String rolloutPointIsNow(String point) {
    return '$point（现在）';
  }

  @override
  String get rolloutBackToNow => '回到现在';

  @override
  String get rolloutViewDrag => '拖动或使用方向键查看每个时间点。';

  @override
  String rolloutChecked(int seconds) {
    String _temp0 = intl.Intl.pluralLogic(
      seconds,
      locale: localeName,
      other: '$seconds 秒前与服务器核对',
      zero: '刚刚与服务器核对',
    );
    return '$_temp0';
  }

  @override
  String rolloutCheckedMinutes(int minutes) {
    String _temp0 = intl.Intl.pluralLogic(
      minutes,
      locale: localeName,
      other: '$minutes 分钟前与服务器核对',
      one: '1 分钟前与服务器核对',
    );
    return '$_temp0';
  }

  @override
  String rolloutCheckedHours(int hours) {
    String _temp0 = intl.Intl.pluralLogic(
      hours,
      locale: localeName,
      other: '$hours 小时前与服务器核对',
      one: '1 小时前与服务器核对',
    );
    return '$_temp0';
  }

  @override
  String rolloutNowIs(String time) {
    return '现在 · $time';
  }

  @override
  String get rolloutDueNow => '即将应用';

  @override
  String rolloutInMinutes(int count) {
    return '$count 分钟后';
  }

  @override
  String rolloutInHours(int count) {
    return '$count 小时后';
  }

  @override
  String rolloutInDays(int count) {
    return '$count 天后';
  }

  @override
  String rolloutWillServe(String point, String environment) {
    return '在$point，$environment 将提供';
  }

  @override
  String rolloutWasToServe(String point, String environment) {
    return '在$point，$environment 按计划应提供';
  }

  @override
  String rolloutServedBefore(String environment) {
    return '开始之前，$environment 提供';
  }

  @override
  String rolloutServesNow(String environment) {
    return '现在，$environment 提供';
  }

  @override
  String get rolloutDiffersHelp => '与现在不同的内容已标出';

  @override
  String get rolloutDiffers => '与现在不同';

  @override
  String get rolloutNotKnown => '未知';

  @override
  String rolloutChangedSince(String feature, String what, String value) {
    return '$feature：此发布将$what设为 $value 后，它又被更改了。';
  }

  @override
  String get rolloutChangedSinceStays => '之后没有时间点会更改它，因此它保持现状。';

  @override
  String rolloutChangedSinceAgain(String point) {
    return '$point会再次更改它。';
  }

  @override
  String rolloutChangedSinceAgainIfResumed(String point) {
    return '如果恢复此发布，$point会再次更改它。';
  }

  @override
  String get rolloutChangedSinceStopped => '此发布不会再更改它，因此它保持现状。';

  @override
  String get rolloutCopy => '复制';

  @override
  String get rolloutViewStepBackHelp => '在进行任何更改之前，您可以查看将撤销的内容并作出选择。';

  @override
  String get rolloutViewStepBackPauses => '发布会先暂停。然后您可以查看将撤销的内容并作出选择，之后才会撤销。';

  @override
  String get rolloutRefreshFailed => '无法刷新，内容可能已过时。正在重试。';

  @override
  String get rolloutSetChange => '设置更改';

  @override
  String get rolloutClearValue => '清除该值（设为 null）';

  @override
  String rolloutProblemLocked(String feature) {
    return '$feature 已锁定，因此跳过了更改。请先解锁，然后选择“立即重试”。';
  }

  @override
  String rolloutProblemTargetGone(String name, String feature) {
    return '$feature 上已不存在 $name，因此不会对其进行更改。';
  }

  @override
  String rolloutProblemFeatureArchived(String feature) {
    return '$feature 已归档，因此无法更改。';
  }

  @override
  String get rolloutProblemNoPermission => '启用者不再拥有所需的权限。';

  @override
  String get rolloutProblemOwnerArchived => '其所有者已停用，需要新的所有者。';

  @override
  String get rolloutProblemEnablerArchived => '启用者已停用，因此无法进行更改。';

  @override
  String get rolloutProblemMissedTicks => '它错过了部分时间点，因此已停止以待检查。';

  @override
  String get rolloutProblemEndedWhilePaused => '其最后一个时间点在暂停期间已过。';

  @override
  String get rolloutProblemStepBackIncomplete => '未能完全回退。';

  @override
  String rolloutProblemChangeFailed(String feature) {
    return '无法更改 $feature。';
  }

  @override
  String rolloutProblemRelockFailed(String feature) {
    return '无法重新锁定 $feature。';
  }

  @override
  String get rolloutHistory => '历史记录';

  @override
  String get rolloutHistoryShow => '显示历史记录';

  @override
  String get rolloutHistoryHide => '隐藏历史记录';

  @override
  String get rolloutHistoryNone => '尚未执行任何操作。';

  @override
  String get rolloutHistoryMore => '显示更多';

  @override
  String rolloutHistoryCatchUp(String point) {
    return '追赶到 $point';
  }

  @override
  String rolloutHistoryFinish(String point) {
    return '立即完成，到 $point';
  }

  @override
  String rolloutHistoryRetry(String point) {
    return '重试 $point';
  }

  @override
  String rolloutHistoryStepBack(String point) {
    return '回退到 $point';
  }

  @override
  String get rolloutHistoryStepBackStart => '回退到开始之前';

  @override
  String rolloutHistoryDone(String at) {
    return '完成于 $at';
  }

  @override
  String rolloutHistoryIncomplete(String at) {
    return '结束于 $at，但未能全部撤销';
  }

  @override
  String get rolloutHistoryNotDone => '尚未完成';

  @override
  String rolloutHistoryBy(String name) {
    return '操作人：$name';
  }

  @override
  String rolloutHistoryUndone(String at) {
    return '撤销于 $at';
  }

  @override
  String get rolloutHistoryNoResults => '没有相关记录。';

  @override
  String get rolloutHistoryFeatureGone => '不再涵盖的功能';

  @override
  String get rolloutHistoryTargetGone => '不再更改的内容';

  @override
  String rolloutHistoryPercentageOf(String name) {
    return '$name 的百分比';
  }

  @override
  String rolloutHistoryValueOf(String name) {
    return '$name 的值';
  }

  @override
  String get rolloutResultApplied => '已更改';

  @override
  String get rolloutResultNoChange => '已是目标状态';

  @override
  String get rolloutResultLocked => '已跳过，因为已锁定';

  @override
  String get rolloutResultGone => '已跳过，因为已不存在';

  @override
  String get rolloutResultNotRun => '未执行。';

  @override
  String get rolloutResultEnablerArchived => '未执行，因为启用者已不再有效';

  @override
  String get rolloutResultNoPermission => '未执行，因为启用者缺少权限。';

  @override
  String get rolloutResultOrganisationArchived => '未执行，因为组织已归档';

  @override
  String get rolloutResultFeatureArchived => '已跳过，因为功能已归档';

  @override
  String get rolloutResultSuperseded => '未完成，因为执行期间发布已被更改';

  @override
  String get rolloutResultFailed => '失败。';

  @override
  String get rolloutResultUndone => '已撤销';

  @override
  String get rolloutResultKept => '已保留，因为之后被更改过';

  @override
  String get rolloutResultOverwritten => '已撤销，并覆盖了之后的更改';

  @override
  String rolloutCopyAction(String name) {
    return '复制 $name';
  }

  @override
  String rolloutCopyName(String name) {
    return '$name 的副本';
  }

  @override
  String get rolloutCopyTitle => '复制定时发布';

  @override
  String get rolloutCopyFromAnother => '从其他环境复制';

  @override
  String get rolloutCopySecond => '在此环境中再创建一个';

  @override
  String get rolloutCopyMatch => '匹配策略';

  @override
  String get rolloutCopyReview => '检查并创建';

  @override
  String rolloutCopyToChoose(int count) {
    return '$count 个待选择';
  }

  @override
  String rolloutCopyMatchHelp(String environment) {
    return '这些策略在每个环境中各自独立。请指定每项应更改 $environment 中的哪个策略。';
  }

  @override
  String get rolloutCopyUseSame => '使用所有相同的策略';

  @override
  String rolloutCopyWhich(String environment) {
    return '这在 $environment 中对应哪一个？';
  }

  @override
  String get rolloutCopyChosen => '已选择';

  @override
  String get rolloutCopyChoose => '请选择';

  @override
  String get rolloutCopySameName => '同名';

  @override
  String rolloutCopySameRules(String rules) {
    return '规则相同：$rules';
  }

  @override
  String rolloutCopyDifferentRules(String rules) {
    return '规则不同：$rules';
  }

  @override
  String rolloutCopyRulesIn(String environment, String rules) {
    return '$environment 中的规则：$rules';
  }

  @override
  String get rolloutCopyRulesEveryone => '所有人';

  @override
  String get rolloutCopyRulesOr => '，或';

  @override
  String get rolloutCopyLeaveOut => '不包含';

  @override
  String get rolloutCopyLeaveOutHelp => '不复制此更改';

  @override
  String get rolloutCopyMatched => '已自动匹配';

  @override
  String rolloutCopyMatchedHelp(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改无需选择。',
    );
    return '默认值以及应用或组合共享的策略在每个环境中都相同。$_temp0';
  }

  @override
  String rolloutCopyNeedsChoices(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '还有 $count 个策略需要选择。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyFirst => '首次更改';

  @override
  String get rolloutCopyFirstHelp => '使用您所在的时区。其他时间点的间隔保持不变。';

  @override
  String rolloutCopyNothing(String environment) {
    return '没有内容可以复制到 $environment';
  }

  @override
  String rolloutCopyLeftOutCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '未包含 $count 项更改',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyLeftChosen => '您选择了不包含。';

  @override
  String get rolloutCopyLeftArchived => '该功能已归档。';

  @override
  String rolloutCopyLeftNoValue(String environment) {
    return '该功能在 $environment 中没有值。';
  }

  @override
  String rolloutCopyLeftShared(String feature, String environment) {
    return '它未用于 $environment 中的 $feature。如果希望包含在此发布中，请先在那里添加。';
  }

  @override
  String get rolloutCopyLeftGone => '它已不存在。';

  @override
  String rolloutCopyLeftNoGroup(String feature, String environment) {
    return '$feature 不在 $environment 的任何功能组中。';
  }

  @override
  String rolloutCopyLeftNoStrategy(String feature, String environment) {
    return '$feature 在 $environment 中没有自己的策略。';
  }

  @override
  String get rolloutCopyNext => '接下来';

  @override
  String get rolloutCopyIsDraft => '它会保存为归您所有的草稿，在有人启用之前不会有任何更改。';

  @override
  String rolloutCopyEditors(String people) {
    return '$people 也可以编辑它，与原发布一样。';
  }

  @override
  String rolloutCopyLocked(int count, String features, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$features 在 $environment 中已锁定。启用之前，请编辑草稿以选择是否解锁。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyCreate => '创建草稿';

  @override
  String get rolloutCopyChanged => '原发布已更改';

  @override
  String get rolloutCopyChangedHelp =>
      '在您复制时有人更改了它，因此未创建任何内容。以下是它现在的状态：请检查后重新创建草稿。';

  @override
  String rolloutCopiedFrom(String name) {
    return '复制自 $name';
  }

  @override
  String get rolloutCopiedFromElsewhere => '复制自其他环境';

  @override
  String rolloutCopyPickTitle(String environment) {
    return '将定时发布复制到 $environment';
  }

  @override
  String rolloutCopyPickHelp(String environment) {
    return '选择要复制的发布。它将成为 $environment 中归您所有的新草稿。';
  }

  @override
  String get rolloutCopyPickFind => '查找定时发布';

  @override
  String get rolloutCopyPickFindHelp => '在您可以查看的此应用的所有其他环境中搜索名称和功能标志键';

  @override
  String get rolloutCopyPickNone => '您可以查看的其他环境中没有定时发布。';

  @override
  String get rolloutCopyPickNoMatch => '没有匹配项。';

  @override
  String rolloutCopyPickMore(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '还有 $count 个匹配项。请输入更多内容以缩小范围。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutCopyContinue => '继续';

  @override
  String rolloutCopyStaysLinked(String environment) {
    return '它会与 $environment 中的发布保持关联。如果后者发生更改，此发布的页面和列表会提示，由您选择是否拉取更改。';
  }

  @override
  String get rolloutPullTag => '有更改可拉取';

  @override
  String get rolloutPullUpToDate => '已是最新';

  @override
  String rolloutPullChanged(String environment) {
    return '$environment 中的原发布已更改';
  }

  @override
  String rolloutPullUpdated(String name, String at) {
    return '$name 最后更新于 $at。';
  }

  @override
  String rolloutPullDiffers(String changes) {
    return '差异：$changes。';
  }

  @override
  String get rolloutPullNotYet => '除非您拉取，否则此处不会有任何更改。';

  @override
  String get rolloutPullOnlyEditors => '由可以编辑此发布的人决定是否拉取。';

  @override
  String get rolloutPullReview => '查看更改';

  @override
  String get rolloutPullSkip => '跳过此更改';

  @override
  String rolloutPullPercentages(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个百分比',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullValues(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个值',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullNewPoints(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个新时间点',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullNewTargets(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个新策略',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullFewerPoints(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '移除了 $count 个时间点',
    );
    return '$_temp0';
  }

  @override
  String rolloutPullFewerTargets(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '移除了 $count 个策略',
    );
    return '$_temp0';
  }

  @override
  String get rolloutPullOtherTimes => '时间点的时间';

  @override
  String get rolloutLinked => '关联的发布';

  @override
  String get rolloutLinkedOriginal => '复制自';

  @override
  String get rolloutLinkedOriginalHelp => '副本可以从其原发布拉取更改。';

  @override
  String get rolloutLinkedUnseen => '它复制自您无法查看的环境中的发布，因此您无法从中拉取更改。';

  @override
  String rolloutLinkedCopies(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '从此发布创建了 $count 个副本。当您更改它时，由各副本的编辑者决定是否拉取更改。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutLinkedFailed => '无法加载此发布的关联信息。';

  @override
  String get rolloutUnlink => '取消关联';

  @override
  String rolloutUnlinkTitle(String environment) {
    return '取消与 $environment 的关联？';
  }

  @override
  String get rolloutUnlinkTitleUnseen => '取消与原发布的关联？';

  @override
  String rolloutUnlinkHelp(String name, String environment) {
    return '此发布会照常继续，但您将无法再从 $environment 中的 $name 拉取更改。';
  }

  @override
  String get rolloutUnlinkHelpUnseen => '此发布会照常继续，但任何人都无法再从原发布拉取更改。';

  @override
  String get rolloutUnlinkForGood => '取消后无法重新关联，需要创建新的副本。';

  @override
  String get rolloutUnlinkKeep => '保留关联';

  @override
  String get rolloutPullSkipTitle => '跳过此更改？';

  @override
  String rolloutPullSkipHelp(String environment) {
    return '$environment 保留自己的版本。如果原发布再次更改，您可以届时拉取，其中会包含您现在跳过的内容。';
  }

  @override
  String rolloutPullTitle(String environment) {
    return '从 $environment 拉取更改';
  }

  @override
  String rolloutPullMatchHelp(String from, String to) {
    return '这是 $from 中的新内容，而策略在每个环境中各自独立。请指定它对应 $to 中的哪一个。';
  }

  @override
  String rolloutPullChosenTwice(String other) {
    return '此项也已被选为$other的对应项。请选择其他项，或不包含其中之一。';
  }

  @override
  String get rolloutPullLeaveOutHelp => '不拉取此更改';

  @override
  String rolloutPullCant(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改无法直接拉取',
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
    return '$what：时间点 $number 已在此处应用，内容为 $done。$environment 中现在是 $wanted。如需使用，请先回退到时间点 $number 之前，再拉取。';
  }

  @override
  String rolloutPullAppliedWithout(
    String what,
    int number,
    String environment,
    String wanted,
  ) {
    return '$what：时间点 $number 已在此处应用。$environment 中现在还包含 $wanted。如需使用，请先回退到时间点 $number 之前，再拉取。';
  }

  @override
  String rolloutPullTooLate(String what, String environment, String wanted) {
    return '$what：$environment 在一个新时间点有 $wanted，而此处已应用了更晚的时间点。如需使用，请先回退到该时间点之前，再拉取。';
  }

  @override
  String rolloutPullAfter(String environment) {
    return '拉取后，$environment 将执行以下操作';
  }

  @override
  String get rolloutPullMarked => '更改之处已标记';

  @override
  String rolloutPullPointApplied(int number) {
    return '时间点 $number，已应用';
  }

  @override
  String rolloutPullPointWas(int number, int was) {
    return '时间点 $number，原为时间点 $was';
  }

  @override
  String rolloutPullPointRemoved(int was) {
    return '已移除，原为时间点 $was';
  }

  @override
  String get rolloutPullNewPoint => '新时间点';

  @override
  String get rolloutPullMovePoint => '更改时间';

  @override
  String rolloutPullMovePointOf(int number) {
    return '更改时间点 $number 的时间';
  }

  @override
  String get rolloutPullSameTime => '另一个时间点也在此时间';

  @override
  String get rolloutPullTooEarly => '早于已应用的时间点';

  @override
  String get rolloutPullGone => '此时间已过';

  @override
  String get rolloutPullNewRow => '此发布中的新内容';

  @override
  String get rolloutPullRemovedRow => '不再更改';

  @override
  String rolloutPullWasNow(String now, String was) {
    return '$now，原为 $was';
  }

  @override
  String rolloutPullWas(String was) {
    return '已移除，原为 $was';
  }

  @override
  String rolloutPullIsNew(String now) {
    return '新增：$now';
  }

  @override
  String get rolloutPullTimes => '时间';

  @override
  String rolloutPullKeepTimes(String environment) {
    return '保留 $environment 的时间';
  }

  @override
  String rolloutPullKeepTimesHelp(String environment) {
    return '仅为新时间点设定时间，间隔与 $environment 中相同';
  }

  @override
  String rolloutPullSpace(String environment) {
    return '按 $environment 的间隔安排时间点';
  }

  @override
  String get rolloutPullSpaceHelp => '第一个尚未到来的时间点保持不变，其他时间点随之移动';

  @override
  String get rolloutPullLocked => '已锁定的功能';

  @override
  String rolloutPullLockedHelp(String environment) {
    return '这些功能在 $environment 中已锁定，除非此发布将其解锁，否则无法更改。';
  }

  @override
  String get rolloutPullNoChange => '此发布的行为不会有任何变化';

  @override
  String get rolloutPullStays => '其名称、所有者、编辑者和锁定选项保持不变。';

  @override
  String get rolloutPullStaysPaused => '在有人恢复之前，它将保持暂停。';

  @override
  String get rolloutPullStaysScheduled => '它将保持已计划状态。';

  @override
  String get rolloutPullStaysDraft => '它仍为草稿。';

  @override
  String get rolloutPullStaysCancelled => '它将保持已取消状态。';

  @override
  String get rolloutPullPausesFirst => '它正在运行，因此会先暂停。';

  @override
  String get rolloutPullNotNow => '它目前无法更改，因此无法拉取任何内容。';

  @override
  String get rolloutPull => '拉取更改';

  @override
  String get rolloutPullPause => '暂停并拉取';

  @override
  String get rolloutPullPauseTitle => '暂停并拉取更改？';

  @override
  String rolloutPullPauseHelp(String at) {
    return '此发布正在运行，下一次更改在 $at。拉取更改之前会先将其暂停。';
  }

  @override
  String get rolloutPullPauseHelpNoNext => '此发布正在运行。拉取更改之前会先将其暂停。';

  @override
  String get rolloutPullMoved => '内容已更改';

  @override
  String get rolloutPullMovedHelp =>
      '在您查看时，此发布或其原发布发生了更改，因此未拉取任何内容。以下是现在的状态：请检查后重新拉取。';

  @override
  String get rolloutSaveEnable => '保存并启用';

  @override
  String get rolloutDraftHelp => '草稿在启用之前不会执行任何操作。启用后，它将按时间点运行，并以您的名义进行更改。';

  @override
  String get rolloutSavedNotEnabled => '已保存为草稿，但无法启用：';

  @override
  String rolloutNamedNotEnabled(String name) {
    return '“$name”已保存为草稿，但无法启用：';
  }

  @override
  String get rolloutNow => '现在';

  @override
  String rolloutPointOf(int index, int count, String at) {
    return '第 $index 个时间点（共 $count 个）：$at';
  }

  @override
  String get rolloutPlay => '播放';

  @override
  String get rolloutPausePlaying => '停止播放';

  @override
  String get rolloutPreviousPoint => '上一个时间点';

  @override
  String get rolloutNextPoint => '下一个时间点';

  @override
  String get rolloutChangedHere => '在此时间点更改';

  @override
  String get rolloutDefaultValue => '默认值';

  @override
  String get rolloutNoValue => '未设置 (null)';

  @override
  String get rolloutEmptyText => '（空）';

  @override
  String get rolloutOwnPercentage => '策略自身的百分比';

  @override
  String rolloutTargetStrategy(String name) {
    return '策略 $name';
  }

  @override
  String rolloutTargetApplicationStrategy(String name) {
    return '应用策略 $name';
  }

  @override
  String rolloutTargetPortfolioStrategy(String name) {
    return '组合策略 $name';
  }

  @override
  String rolloutTargetGroup(String name) {
    return '功能组 $name';
  }

  @override
  String rolloutTargetMissing(String name) {
    return '$name（已不存在）';
  }

  @override
  String get rolloutName => '名称';

  @override
  String get rolloutDescription => '描述';

  @override
  String get rolloutAddFeature => '添加功能';

  @override
  String get rolloutNoMoreFeatures => '没有更多可添加的功能';

  @override
  String rolloutRemoveFeature(String name) {
    return '移除 $name';
  }

  @override
  String get rolloutWhatChanges => '更改内容';

  @override
  String get rolloutGridHelp => '选择单元格以设置该时间的更改。空单元格保持不变。';

  @override
  String get rolloutAddPoint => '添加时间点';

  @override
  String get rolloutMovePoint => '更改时间';

  @override
  String rolloutRemovePoint(String at) {
    return '移除 $at';
  }

  @override
  String get rolloutApplied => '已应用';

  @override
  String get rolloutTime => '日期和时间';

  @override
  String get rolloutTimeHelp => '使用您所在的时区，例如 2027-01-31 09:00';

  @override
  String get rolloutTimeInvalid => '请输入类似 2027-01-31 09:00 的日期和时间';

  @override
  String get rolloutTimeTaken => '该时间已有时间点，或早于已应用的时间点';

  @override
  String get rolloutSetPercentage => '更改百分比';

  @override
  String get rolloutRemoveOverride => '恢复为策略自身的百分比';

  @override
  String get rolloutPercentage => '百分比（0 到 100）';

  @override
  String get rolloutNotAPercentage => '请输入 0 到 100 之间的百分比';

  @override
  String get rolloutSetValue => '更改值';

  @override
  String get rolloutValue => '值';

  @override
  String get rolloutNotANumber => '请输入数字';

  @override
  String get rolloutNotJson => '请输入有效的 JSON';

  @override
  String get rolloutFillRamp => '填充渐进';

  @override
  String get rolloutFill => '填充渐进';

  @override
  String get rolloutSetChangeConfirm => '设置更改';

  @override
  String get rolloutShiftConfirm => '移动时间点';

  @override
  String get rolloutStrategy => '策略';

  @override
  String get rolloutRampFrom => '从 (%)';

  @override
  String get rolloutRampTo => '到 (%)';

  @override
  String get rolloutRampCount => '时间点数量';

  @override
  String get rolloutRampGap => '时间点间隔（小时）';

  @override
  String get rolloutRampCountInvalid => '渐进可有 1 到 100 个时间点';

  @override
  String get rolloutRampGapInvalid => '时间点之间至少间隔一分钟';

  @override
  String get rolloutShift => '移动所有时间点';

  @override
  String get rolloutShiftHours => '推后小时数';

  @override
  String get rolloutShiftHelp => '已应用的时间点保持不变。使用负数可提前。';

  @override
  String get rolloutShiftTooFar => '这会将时间点移到已应用的时间点之前';

  @override
  String rolloutUnlock(String name) {
    return '开始时解锁 $name';
  }

  @override
  String get rolloutRelock => '结束时重新锁定';

  @override
  String get rolloutPreview => '预览';

  @override
  String get rolloutPreviewHelp => '点击播放或拖动滑块，查看每个时间点之后各功能提供的值。';

  @override
  String get rolloutPreviewFailed => '无法生成预览。请稍后重试。';

  @override
  String get rolloutSaveFailed => '无法保存。请稍后重试。';

  @override
  String get rolloutActionFailed => '操作失败。请稍后重试。';

  @override
  String get rolloutNeedsName => '请输入名称。';

  @override
  String get rolloutNeedsFeature => '请至少添加一个功能。';

  @override
  String get rolloutFeatureUnchanged => '某个功能没有任何更改。请设置更改或移除该功能。';

  @override
  String get rolloutPointEmpty => '某个时间点没有任何更改。请设置更改或移除该时间点。';

  @override
  String get rolloutSaveDraft => '保存为草稿';

  @override
  String get rolloutSave => '保存';

  @override
  String get rolloutEnable => '启用';

  @override
  String get rolloutEnableHelp => '此发布将按设定时间运行，更改将以您的名义进行。';

  @override
  String get rolloutDisable => '停用';

  @override
  String get rolloutDisableHelp => '此发布将恢复为草稿。它尚未进行任何更改。';

  @override
  String get rolloutPause => '暂停';

  @override
  String get rolloutPauseHelp => '在有人恢复之前，此发布不会再进行更改。已进行的更改将保留。';

  @override
  String get rolloutResume => '恢复';

  @override
  String rolloutResumeHelp(String enabler) {
    return '此发布将在下一个时间点以 $enabler 的名义继续。';
  }

  @override
  String get rolloutResumeOverdue =>
      '此发布停止期间已有时间点过去。恢复将立即应用它们，然后继续。如需稍后运行，请先编辑此发布并移动它们。';

  @override
  String get rolloutResumeSteppedBack => '此发布已被回退，因此必须先移动过去的时间点才能恢复。请先编辑此发布。';

  @override
  String get rolloutRetry => '立即重试';

  @override
  String get rolloutRetryHelp => '应用此发布跳过的更改。';

  @override
  String get rolloutFinishNow => '立即完成';

  @override
  String rolloutFinishNowHelp(String enabler) {
    return '以 $enabler 的名义立即应用此发布的所有剩余时间点。';
  }

  @override
  String get rolloutCancel => '取消发布';

  @override
  String get rolloutKeep => '保留发布';

  @override
  String get rolloutActionRefused => '无法执行此操作';

  @override
  String get rolloutItsEnabler => '启用者';

  @override
  String get rolloutItsOwner => '其所有者';

  @override
  String get rolloutCancelHelp => '除非有人恢复，否则此发布将永久停止。已进行的更改将保留。';

  @override
  String get rolloutArchive => '归档';

  @override
  String get rolloutArchiveHelp => '除非显示已归档的发布，否则此发布将从列表中隐藏。';

  @override
  String get rolloutUnarchive => '取消归档';

  @override
  String get rolloutUnarchiveHelp => '此发布将恢复原状，您将成为其所有者。';

  @override
  String rolloutEditAction(String name) {
    return '编辑 $name';
  }

  @override
  String rolloutActionsFor(String name) {
    return '$name 的操作';
  }

  @override
  String get rolloutOn => '开';

  @override
  String get rolloutOff => '关';

  @override
  String get rolloutStepBack => '回退';

  @override
  String get rolloutPauseStepBack => '暂停并回退';

  @override
  String get rolloutPauseStepBackHelp =>
      '确认后此发布将立即暂停，这样在您选择要撤销的内容时不会再有更改。在下一个页面确认之前，不会撤销任何内容。';

  @override
  String get rolloutPausedToStepBack => '已暂停以进行回退';

  @override
  String get rolloutStopSteppingBack => '停止回退';

  @override
  String get rolloutStopSteppingBackHelp => '如果停止，不会撤销任何内容，它将保持暂停。';

  @override
  String get rolloutStepBackDrag => '拖回到要返回的时间点，或使用方向键。';

  @override
  String get rolloutBeforeStart => '开始之前';

  @override
  String rolloutPointNumber(int number) {
    return '时间点 $number';
  }

  @override
  String get rolloutNotReached => '尚未到达';

  @override
  String get rolloutPassedOver => '已跳过';

  @override
  String get rolloutStepBackToHere => '回退到此处';

  @override
  String rolloutViewCannotStepBackTo(String point) {
    return '无法回退到$point。请选择另一个点，或开始之前。';
  }

  @override
  String rolloutStepBackHandle(String stop) {
    return '回退到$stop';
  }

  @override
  String rolloutStepBackChanges(String point) {
    return '回退到$point将更改';
  }

  @override
  String get rolloutStepBackStartChanges => '回退到开始之前将更改';

  @override
  String rolloutStepBackSummary(int features, int values) {
    return '$features 个功能 · $values 个值';
  }

  @override
  String rolloutStepBackSince(int count) {
    return '$count 个此后被他人更改';
  }

  @override
  String get rolloutColumnFeature => '功能';

  @override
  String get rolloutColumnWhat => '内容';

  @override
  String rolloutColumnAt(String point) {
    return '在$point';
  }

  @override
  String get rolloutColumnResult => '结果';

  @override
  String rolloutStepBackGoesBack(String value) {
    return '恢复为 $value';
  }

  @override
  String get rolloutStepBackNoChange => '无更改';

  @override
  String get rolloutStepBackIsArchived => '已归档，因此保持不变';

  @override
  String get rolloutStepBackIsLocked => '已锁定，因此不更改';

  @override
  String rolloutStepBackKeep(String value) {
    return '保留 $value';
  }

  @override
  String rolloutStepBackPutBack(String value) {
    return '恢复为 $value';
  }

  @override
  String rolloutStepBackOverwriteWith(String value) {
    return '覆盖为 $value';
  }

  @override
  String rolloutStepBackChoiceOf(String what, String feature) {
    return '$feature 的$what';
  }

  @override
  String rolloutStepBackChangedAfter(String name, String at, String value) {
    return '在此发布设为 $value 之后，由 $name 于 $at 更改';
  }

  @override
  String rolloutStepBackChangedBetween(String name, String at) {
    return '由 $name 于 $at 在两个时间点之间更改';
  }

  @override
  String rolloutStepBackChangedSince(String value) {
    return '在此发布设为 $value 之后已被更改';
  }

  @override
  String get rolloutStepBackNeedsUnlock => '它已锁定：要覆盖它，还需在下方解锁';

  @override
  String get rolloutStepBackOverwriteAll => '覆盖所有更改';

  @override
  String get rolloutStepBackThenCancel => '然后取消发布';

  @override
  String rolloutStepBackFooterPoint(String environment, String point) {
    return '回退后，$environment 将立即提供这些值。发布将在$point保持暂停，直到您恢复它；恢复前必须先移动已过去的时间点。';
  }

  @override
  String rolloutStepBackFooterStart(String environment) {
    return '回退后，$environment 将立即提供这些值。发布将保持暂停，如同尚未开始，直到您恢复它；恢复前必须先移动已过去的时间点。';
  }

  @override
  String rolloutStepBackFooterCancels(String environment) {
    return '回退后，$environment 将立即提供这些值。随后将取消发布，除非有内容无法撤销。';
  }

  @override
  String rolloutStepBackFooterCancelled(String environment) {
    return '回退后，$environment 将立即提供这些值。发布将保持已取消状态。';
  }

  @override
  String rolloutStepBackDo(String point, int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改',
      zero: '无更改',
    );
    return '回退到$point · $_temp0';
  }

  @override
  String rolloutStepBackDoStart(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改',
      zero: '无更改',
    );
    return '回退到开始之前 · $_temp0';
  }

  @override
  String get rolloutStepBackNothing => '不会更改任何功能值。';

  @override
  String get rolloutStepBackCheckFailed => '无法确定将更改的内容。请稍后重试。';

  @override
  String get rolloutStepBackCheckAgain => '重新检查';

  @override
  String get rolloutStepBackStrategyGone => '已不存在，因此无法还原';

  @override
  String rolloutStepBackArchived(String name) {
    return '$name 已归档，因此保持不变。如果恢复该功能，请再次回退以撤销更改。';
  }

  @override
  String rolloutStepBackUnlock(String name) {
    return '解锁 $name 以进行回退，之后会重新锁定';
  }

  @override
  String get rolloutStepBackUnlockHelp => '如果不解锁，它不会被更改，回退将处于未完成状态。';

  @override
  String get rolloutStepBackLock => '锁定状态';

  @override
  String get rolloutLocked => '已锁定';

  @override
  String get rolloutUnlocked => '未锁定';

  @override
  String rolloutNotSteppedBack(String name) {
    return '“$name”无法回退：';
  }

  @override
  String rolloutSteppedBackNotCancelled(String name) {
    return '“$name”已回退，但无法取消：';
  }

  @override
  String rolloutImpactTitle(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '保存会影响 $count 个定时发布',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactHelp(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '它们会更改您要移除的内容。保存后，它们将跳过这些更改并继续进行其余更改。',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactTarget(String feature, String what) {
    return '$feature：$what';
  }

  @override
  String get rolloutImpactUnknownTitle => '无法检查定时发布';

  @override
  String get rolloutImpactUnknown => '可能有定时发布会更改您要移除的内容。如果有，保存后它将跳过该内容。';

  @override
  String get rolloutImpactSave => '仍然保存';

  @override
  String get rolloutImpactKeepEditing => '继续编辑';

  @override
  String rolloutImpactDeleteTitle(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '这会影响 $count 个定时发布',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactDeleteStrategy(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '它们将跳过使用此策略的更改，并继续进行其余更改。',
    );
    return '$_temp0';
  }

  @override
  String rolloutImpactDeleteGroup(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '它们将跳过使用此功能标志组的更改，并继续进行其余更改。',
    );
    return '$_temp0';
  }

  @override
  String get rolloutImpactDeleteHiddenTitle => '这会影响您无法查看的定时发布';

  @override
  String get rolloutImpactDeleteHidden =>
      '它们位于您无权访问的环境中。它们将跳过使用此策略的更改，并继续进行其余更改。';

  @override
  String get rolloutImpactDeleteHiddenToo => '您无权访问的环境中也有定时发布会受到影响。';

  @override
  String get rolloutImpactDeleteStrategyUnknown => '如果有定时发布使用此策略，它将跳过这些更改。';

  @override
  String get rolloutImpactDeleteGroupUnknown => '如果有定时发布使用此功能标志组，它将跳过这些更改。';

  @override
  String get environmentPolicies => '环境策略';

  @override
  String get envPoliciesInfo =>
      '策略为环境中的功能值规定默认设置，并控制 AI 智能体能否进行修改。环境策略是可选的。新建环境时，默认应用“无策略”的设置。';

  @override
  String get envPoliciesLoadFailed => '无法读取项目组合的环境策略。';

  @override
  String get envPolicyNone => '无策略';

  @override
  String get envPolicyNoneDefault => '无策略（默认）';

  @override
  String envPolicyNamed(String name) {
    return '策略：$name';
  }

  @override
  String get envPolicyNew => '新建策略';

  @override
  String get envPolicyEdit => '编辑策略';

  @override
  String envPolicyEditNamed(String name) {
    return '编辑策略 $name';
  }

  @override
  String get envPolicyName => '策略名称';

  @override
  String get envPolicyNameHint => '例如：客户演示';

  @override
  String get envPolicyNameRequired => '请输入策略名称。';

  @override
  String envPolicyNameTaken(String name) {
    return '此项目组合已有名为“$name”的策略。';
  }

  @override
  String get envPolicyPicker => '策略';

  @override
  String get envPolicyOriginal => '最初的生产策略';

  @override
  String get envPolicyApplication => '应用';

  @override
  String get envPolicyUnused => '尚未用于任何环境。';

  @override
  String envPolicyImpact(int count) {
    return '此项目组合中有 $count 个环境使用它。';
  }

  @override
  String envPolicyColourHeading(String colour) {
    return '颜色：$colour';
  }

  @override
  String envPolicyColourUsedBy(String colour, String name) {
    return '$colour，已用于 $name';
  }

  @override
  String get envPolicyColourSlate => '石板灰';

  @override
  String get envPolicyColourRed => '红色';

  @override
  String get envPolicyColourOrange => '橙色';

  @override
  String get envPolicyColourAmber => '琥珀色';

  @override
  String get envPolicyColourGreen => '绿色';

  @override
  String get envPolicyColourTeal => '青色';

  @override
  String get envPolicyColourBlue => '蓝色';

  @override
  String get envPolicyColourViolet => '紫色';

  @override
  String get envPolicyColourPink => '粉色';

  @override
  String get envPolicyColourBrown => '棕色';

  @override
  String get envPolicyDefaultsTitle => '功能默认设置';

  @override
  String get envPolicyLockHelp => '在创建功能时生效。';

  @override
  String get envPolicyUnlocked => '未锁定';

  @override
  String get envPolicyLocked => '已锁定';

  @override
  String get envPolicyRetireHelp => '可用的功能会发送到您的 SDK。已停用的功能在有人取消停用之前不会发送。';

  @override
  String get envPolicyAvailable => '可用';

  @override
  String get envPolicyRetired => '已停用';

  @override
  String get envPolicyAiTitle => 'AI 智能体';

  @override
  String get envPolicyAiYes => '可以修改';

  @override
  String get envPolicyAiNo => '不能修改';

  @override
  String get envPolicyDeleteWarning => '显示删除警告';

  @override
  String get envPolicyDeleteWarningHelp => '删除这些环境时会显示更强的警告。';

  @override
  String get envPolicyLegacyProduction => '将旧版“production”字段设为 true';

  @override
  String get envPolicyLegacyProductionHelp =>
      '“production”字段自 1.12 版本起已弃用。仅当您有为 FeatureHub 1.11 或更早版本编写的脚本或集成会读取环境的“production”字段时，才使用此设置。它不影响功能，也不影响您应用程序中的 SDK。';

  @override
  String get envPolicyFeatureDefaults => '功能默认设置：';

  @override
  String get envPolicyEnvironmentSettings => '环境设置：';

  @override
  String get envPolicyFactLocked => '创建时已锁定';

  @override
  String get envPolicyFactUnlocked => '创建时未锁定';

  @override
  String get envPolicyFactRetired => '创建时已停用';

  @override
  String get envPolicyFactAvailable => '创建时可用（未停用）';

  @override
  String get envPolicyFactAi => 'AI 智能体可以修改';

  @override
  String get envPolicyFactNoAi => 'AI 智能体不能修改';

  @override
  String get envPolicySave => '保存策略';

  @override
  String get envPolicyCreate => '创建策略';

  @override
  String get envPolicyCreateAndUse => '创建并使用策略';

  @override
  String get envPolicyBack => '返回策略列表';

  @override
  String envPolicyCreated(String name) {
    return '策略 $name 已创建';
  }

  @override
  String envPolicyUpdated(String name) {
    return '策略 $name 已更新';
  }

  @override
  String envPolicyDeleted(String name) {
    return '策略 $name 已删除';
  }

  @override
  String get envPolicyDelete => '删除策略';

  @override
  String envPolicyDeleteTitle(String name) {
    return '删除策略 $name？';
  }

  @override
  String envPolicyDeleteMove(int count) {
    return '将使用它的 $count 个环境改为';
  }

  @override
  String envPolicyDeleteConflict(String name) {
    return '策略 $name 未删除：其他人修改了它或所选的替代策略。请检查后重试。';
  }

  @override
  String get envPolicyKeep => '保留';

  @override
  String envPolicyChangedElsewhere(String name) {
    return '策略 $name 未保存：其他人修改或删除了它。请关闭后重新打开，查看其当前状态。';
  }

  @override
  String envPolicyConflict(String name) {
    return '策略 $name 未保存：项目组合中已有同名策略，或其他人修改了它。';
  }

  @override
  String get envPolicyFinishFirst => '请先完成或取消策略编辑。';

  @override
  String get envPolicyChoose => '选择策略';

  @override
  String envPolicyAssigned(String environment, String policy) {
    return '$environment 现在使用策略 $policy';
  }

  @override
  String envPolicyRemovedMeanwhile(String name) {
    return '环境未保存：其他人删除了策略 $name。请选择其他策略后再次保存。';
  }

  @override
  String envChangedElsewhere(String name) {
    return '环境 $name 未保存：其他人更改了它。请检查后再次保存。';
  }

  @override
  String get envOrderHelp => '按发布顺序排列，从先到后。拖动可重新排序。';

  @override
  String get envOrderHelpReadOnly => '按发布顺序排列，从先到后。';

  @override
  String get envNew => '新建环境';

  @override
  String get envNameHint => '例如：预发布';

  @override
  String get envPanelIdleTitle => '选择要编辑的环境';

  @override
  String get envPanelIdle => '其名称和策略会在此处打开，您无需离开页面即可逐一处理。';

  @override
  String get envNone => '此应用还没有环境。';

  @override
  String get envCreateButton => '创建环境';

  @override
  String get envSaveButton => '保存环境';

  @override
  String get envDeleteButton => '删除环境';

  @override
  String envDeleteTitle(String name) {
    return '删除环境 $name？';
  }

  @override
  String get envDeleteStrong => '使用其 API 密钥的应用将不再获取功能。此操作无法撤销。';

  @override
  String get envDeleteOrdinary => '此操作无法撤销。';

  @override
  String envSaveFirst(String name) {
    return '请先保存或取消对 $name 的更改。';
  }

  @override
  String get envSaveFirstUnnamed => '请先保存或取消新环境。';

  @override
  String envMoveUp(String name) {
    return '上移 $name';
  }

  @override
  String envMoveDown(String name) {
    return '下移 $name';
  }

  @override
  String get filtersButton => '筛选';

  @override
  String filtersButtonActive(int count) {
    return '筛选 $count';
  }

  @override
  String environmentsShownButton(int shown, int total) {
    return '环境 $shown/$total';
  }

  @override
  String get filterSectionType => '类型';

  @override
  String get filterSectionFeatureFilters => '功能过滤器';

  @override
  String get findFeatureFilter => '查找过滤器';

  @override
  String get noFeatureFilterMatches => '没有名称包含此内容的功能过滤器。';

  @override
  String get environmentsToShow => '要显示的环境';

  @override
  String get showAllEnvironments => '全部显示';

  @override
  String get filterChipArchived => '包含已归档';

  @override
  String get navPortfolio => '项目组合';

  @override
  String get navApplication => '应用程序';

  @override
  String get navChooseApplication => '选择应用程序';

  @override
  String navSwitchPortfolio(String name) {
    return '切换项目组合：$name';
  }

  @override
  String navSwitchApplication(String name) {
    return '切换应用程序：$name';
  }

  @override
  String get navFindPortfolio => '查找项目组合';

  @override
  String get navFindApplication => '查找应用程序';

  @override
  String navShownOf(String shown, String total) {
    return '$shown / $total';
  }

  @override
  String get navNoMatch => '没有匹配项';

  @override
  String get navNoApplications => '此项目组合中没有您可以看到的应用程序。';

  @override
  String get navCurrent => '当前';

  @override
  String get navManagePortfolios => '管理项目组合';

  @override
  String get navAllApplications => '所有应用程序';

  @override
  String get menuApplicationHeading => '应用程序';

  @override
  String get menuPortfolioHeading => '项目组合';

  @override
  String get menuOrganizationHeading => '组织';

  @override
  String menuVersion(String version) {
    return 'v$version';
  }

  @override
  String newVersionAvailable(String version) {
    return '有新版本 v$version';
  }

  @override
  String get searchButton => '搜索功能、应用程序和人员';

  @override
  String get searchShortcut => '搜索 (Ctrl+K)';

  @override
  String get searchHint => '搜索功能标志、应用程序、人员和页面';

  @override
  String get searchScopePortfolio => '此项目组合';

  @override
  String get searchScopeEverywhere => '所有项目组合';

  @override
  String get searchResultsFeatures => '功能标志';

  @override
  String get searchApplications => '应用程序';

  @override
  String get searchPeople => '人员';

  @override
  String get searchPages => '页面';

  @override
  String get searchMore => '还有更多：输入更多内容以缩小搜索范围。';

  @override
  String get searchTooShort => '至少输入 2 个字符以搜索功能标志、应用程序和人员。';

  @override
  String searchNothing(String query) {
    return '没有找到“$query”。';
  }

  @override
  String get searchFailed => '搜索失败，请重试。';

  @override
  String searchInPortfolio(String application, String portfolio) {
    return '$portfolio 中的 $application';
  }

  @override
  String get searchClose => '关闭搜索';

  @override
  String get searchKeys => '回车打开第一个结果，Esc 关闭';

  @override
  String get helpMenu => '帮助和文档';

  @override
  String userMenu(String name) {
    return '您的账户：$name';
  }

  @override
  String get userRoleSuperuser => '超级用户';

  @override
  String get userRolePortfolioAdmin => '项目组合管理员';

  @override
  String get userRoleMember => '成员';

  @override
  String get userLanguage => '语言';

  @override
  String get searchResultsServiceAccounts => '服务账户';

  @override
  String get searchApplicationStrategies => '应用程序策略';

  @override
  String get searchPortfolioStrategies => '项目组合策略';

  @override
  String get searchFeatureGroups => '功能标志组';

  @override
  String get searchScheduledRollouts => '计划发布';

  @override
  String searchInEnvironment(String application, String environment) {
    return '$application · $environment';
  }

  @override
  String get searchCannotOpenTitle => '无法打开该结果';

  @override
  String get searchCannotOpen =>
      '无法打开它所在的项目组合：它可能已被删除，或者您已无权访问。请重新搜索，查看您现在可以打开的内容。';

  @override
  String get searchCannotOpenApplication =>
      '它所在的应用未能打开：它可能已被删除，或加载较慢。请再次打开该结果，或重新搜索，查看您现在可以打开的内容。';

  @override
  String get copyStrategies => '复制策略';

  @override
  String get copyIntro => '将策略从一个环境复制到其他环境。每个策略的适用对象会原样复制，您可以选择它在每个环境中提供的值。';

  @override
  String copyNameOfCopy(String name, String environment) {
    return '$name（来自$environment）';
  }

  @override
  String copyListAnd(String first, String last) {
    return '$first和$last';
  }

  @override
  String get copyListSeparator => '、';

  @override
  String copyValueAt(String value, String percentage) {
    return '$value，$percentage';
  }

  @override
  String get copyKindGroup => '功能组';

  @override
  String get copyAboutFeatureStrategy => '设置在单个功能上。每个环境都有自己的副本。';

  @override
  String get copyAboutApplicationStrategy => '由此应用程序的功能共享。';

  @override
  String get copyAboutPortfolioStrategy => '由此产品组合的应用程序共享。';

  @override
  String get copyAboutGroupStrategy => '由功能组中的功能共享，随功能组一起复制。';

  @override
  String get copyFrom => '复制自';

  @override
  String get copyTo => '复制到';

  @override
  String copyViewOnly(String policy) {
    return '$policy，仅可查看';
  }

  @override
  String get copyNeedsTwoEnvironments => '没有可复制到的环境：您只能看到此应用程序的一个环境。';

  @override
  String get copyStepChoose => '选择功能';

  @override
  String get copyStepValues => '设置值';

  @override
  String get copyStepReview => '检查并复制';

  @override
  String copyStepNote(String step, String note) {
    return '$step（$note）';
  }

  @override
  String copyChosenCount(int count) {
    return '已选择 $count 个';
  }

  @override
  String copyToDo(int count) {
    return '$count 个待处理';
  }

  @override
  String get copyBack => '返回';

  @override
  String get copyReview => '检查';

  @override
  String copyDo(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '复制到 $count 个环境',
    );
    return '$_temp0';
  }

  @override
  String get copyCopying => '正在复制...';

  @override
  String copyFind(String environment) {
    return '从$environment添加功能或功能组';
  }

  @override
  String get copyFindHelp => '搜索名称、键、策略和功能组';

  @override
  String copyFeaturesFound(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能',
    );
    return '$_temp0';
  }

  @override
  String get copyNoFeatures => '没有匹配的功能。';

  @override
  String copyAddAll(int count) {
    return '添加全部 $count 个';
  }

  @override
  String get copyAdd => '添加';

  @override
  String copyAddFeature(String feature) {
    return '添加$feature';
  }

  @override
  String get copyAdded => '已添加';

  @override
  String copyAddedFeature(String feature) {
    return '$feature已添加。移除';
  }

  @override
  String get copyRemoveAll => '全部移除';

  @override
  String copyNothingFrom(int count, String environment) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '另有 $count 个功能在$environment中没有策略，因此没有可复制的内容。',
    );
    return '$_temp0';
  }

  @override
  String get copyCloseFound => '关闭结果';

  @override
  String copyShowMore(int count) {
    return '再显示 $count 个';
  }

  @override
  String copyGivesFeature(String feature, String value) {
    return '$feature：$value';
  }

  @override
  String copyGroupAddAll(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '添加全部 $count 个功能',
    );
    return '$_temp0';
  }

  @override
  String copyGroupAddRest(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '添加其余 $count 个',
    );
    return '$_temp0';
  }

  @override
  String copyNoStrategies(String environment) {
    return '$environment中没有可复制的策略。';
  }

  @override
  String copyShowDetails(String strategy) {
    return '显示$strategy的详细信息';
  }

  @override
  String copyHideDetails(String strategy) {
    return '隐藏$strategy的详细信息';
  }

  @override
  String copyStrategyOn(String strategy, String feature) {
    return '$feature的$strategy';
  }

  @override
  String copyEveryoneElse(String environment, String value) {
    return '$environment中的其他人得到$value';
  }

  @override
  String copyThereAlready(String environment, String value) {
    return '已在$environment中：$value';
  }

  @override
  String copyThereDifferent(String environment) {
    return '$environment中有另一个同名但规则不同的策略';
  }

  @override
  String copyNotThere(String environment) {
    return '尚未在$environment中';
  }

  @override
  String copyLockedIn(String environment) {
    return '在$environment中已锁定';
  }

  @override
  String copySomeLockedIn(int locked, int count, String environment) {
    return '$count 个中有 $locked 个在$environment中已锁定';
  }

  @override
  String copyUnlockedIn(String environment) {
    return '在$environment中为此次复制解锁，之后重新锁定';
  }

  @override
  String copyChosen(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个要复制的功能',
      zero: '尚未选择任何内容',
    );
    return '$_temp0';
  }

  @override
  String get copyChosenHelp => '在上方搜索并添加需要配合使用的功能。您可以在任何步骤返回并更改。';

  @override
  String copyRemove(String feature) {
    return '移除$feature';
  }

  @override
  String copyGroupIncomplete(String features) {
    return '功能组只能整体复制，因此除非添加$features，否则不会复制其策略。';
  }

  @override
  String get copyGroupAsk => '您已选择其所有功能。是否也在其他环境中创建此功能组？';

  @override
  String get copyGroupCreate => '创建功能组';

  @override
  String get copyGroupLeave => '不复制其策略';

  @override
  String copyGroupIn(String environment) {
    return '在$environment中';
  }

  @override
  String copyGroupLockedIn(String environments) {
    return '其部分功能在$environments中已锁定。您可以在“设置值”中为此次复制解锁。';
  }

  @override
  String get copyGroupWhole => '功能组，与其所有功能一起复制';

  @override
  String get copyValuesIntro => '设置每个策略在每个环境中提供的内容。适用对象会原样复制。';

  @override
  String copyRefilled(String environment) {
    return '已重新填写$environment中的新策略。';
  }

  @override
  String get copyUndo => '撤消';

  @override
  String get copyFillWith => '新策略的初始值';

  @override
  String get copyFillEveryoneGets => '所有人当前得到的值，0%';

  @override
  String get copyFillEmpty => '关闭或空，0%';

  @override
  String copyFillSame(String environment) {
    return '与$environment相同';
  }

  @override
  String copyLockedCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能已锁定，因此不会复制。',
    );
    return '$_temp0';
  }

  @override
  String copyLockedNoPermission(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能已锁定，而您无权解锁，因此不会复制。',
    );
    return '$_temp0';
  }

  @override
  String copyUnlockedCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能将为此次复制解锁，之后重新锁定。',
    );
    return '$_temp0';
  }

  @override
  String copyUnlockCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '为此次复制解锁 $count 个功能',
    );
    return '$_temp0';
  }

  @override
  String get copyKeepLocked => '保持锁定且不复制';

  @override
  String copyUnlock(String environment) {
    return '在$environment中为此次复制解锁';
  }

  @override
  String copyInSource(String environment, String value) {
    return '$environment：$value';
  }

  @override
  String copyClashStrategy(String environment, String name) {
    return '$environment中有另一个名为$name但规则不同的策略。';
  }

  @override
  String copyClashGroup(String environment, String name) {
    return '$environment中有另一个名为$name的功能组。';
  }

  @override
  String copyClashGroupAlike(String environment, String name) {
    return '$environment中已有名为$name且规则和功能相同的功能组。';
  }

  @override
  String get copyClashKeep => '保留已有的';

  @override
  String copyClashAdd(String environment) {
    return '同时添加来自$environment的';
  }

  @override
  String get copySkip => '不复制';

  @override
  String get copyUnskip => '还是复制';

  @override
  String get copyValue => '值';

  @override
  String copyCellOf(String feature, String strategy, String environment) {
    return '$feature、$strategy、$environment';
  }

  @override
  String copyValueFor(String what) {
    return '$what的值';
  }

  @override
  String copyPercentageFor(String what) {
    return '$what的百分比';
  }

  @override
  String get copyOver100 => '此功能的策略百分比在此处合计超过 100%。';

  @override
  String copyNoteUnchanged(String environment) {
    return '已在$environment中。除非您编辑，否则不会更改。';
  }

  @override
  String copyNoteRetired(String environment) {
    return '此功能在$environment中已停用，因此没有人会看到。';
  }

  @override
  String copyNoteWas(String value) {
    return '已存在。将从$value更改。';
  }

  @override
  String get copyNoteNobody => '目前没有人得到此值。';

  @override
  String get copyNoteSame => '与其他人得到的相同，因此没有变化。';

  @override
  String copyNoteCheckedBefore(String strategy, String value) {
    return '先于$strategy检查，因此同时匹配两者的人将改为得到$value。';
  }

  @override
  String copyNoteNoLimit(String value, String default_) {
    return '此处 0% 表示没有限制，因此所有匹配的人都会得到$value。如需暂缓，请将值设为$default_。';
  }

  @override
  String copyNoteSomeMatching(String percentage, String value) {
    return '匹配的人中有 $percentage 得到$value。';
  }

  @override
  String copyNoteMatching(String value) {
    return '所有匹配的人都得到$value。';
  }

  @override
  String copyNoteSome(String percentage, String value) {
    return '所有人中有 $percentage 得到$value。';
  }

  @override
  String copyNoteEveryone(String value) {
    return '所有人都得到$value。';
  }

  @override
  String copyLeftLocked(String environment) {
    return '在$environment中已锁定，因此不会复制。';
  }

  @override
  String copyLeftClash(String environment) {
    return '$environment中有另一个同名项。请在“设置值”中选择如何处理。';
  }

  @override
  String copyLeftKept(String environment) {
    return '您保留了$environment中的同名项。';
  }

  @override
  String get copyLeftSkipped => '您选择不复制。';

  @override
  String copyLeftUnchanged(String environment) {
    return '已在$environment中且未更改。';
  }

  @override
  String copyLeftNoValue(String environment) {
    return '此功能在$environment中没有可添加到的值。';
  }

  @override
  String get copyLeftGroupIncomplete => '并非其所有功能都已选择。';

  @override
  String get copyLeftGroupLeft => '您选择不复制。';

  @override
  String copyLeftGroupLocked(String environment) {
    return '未创建，因为其部分功能在$environment中已锁定。';
  }

  @override
  String copyToNobody(String value) {
    return '$value，目前没有人得到（0%）';
  }

  @override
  String copyToAllMatching(String value) {
    return '$value，所有匹配的人（0% 表示没有限制）';
  }

  @override
  String copyEveryoneElseGets(String value) {
    return '其他人得到$value';
  }

  @override
  String get copyNotCopied => '不复制';

  @override
  String get copyNothing => '没有可复制的内容';

  @override
  String get copyNothingWhy => '所选内容均已锁定、未复制或已存在。';

  @override
  String get copyPeopleSee => '用户会看到变化';

  @override
  String copyPeopleSeeDetail(int values, int features) {
    String _temp0 = intl.Intl.pluralLogic(
      values,
      locale: localeName,
      other: '将复制 $values 个值。',
    );
    String _temp1 = intl.Intl.pluralLogic(
      features,
      locale: localeName,
      other: '$features 个功能提供的内容会变化，以粗体显示。',
    );
    return '$_temp0$_temp1';
  }

  @override
  String get copyNobodySees => '没有人会看到变化';

  @override
  String copyNobodySeesDetail(int values) {
    String _temp0 = intl.Intl.pluralLogic(
      values,
      locale: localeName,
      other: '将复制 $values 个值，您可以稍后启用。',
    );
    return '$_temp0';
  }

  @override
  String get copyNeedsTarget => '请至少选择一个要复制到的环境。';

  @override
  String get copyNeedsFeature => '请至少选择一个功能。';

  @override
  String copyNeedsGroupChoice(String group) {
    return '请决定是否创建功能组$group。';
  }

  @override
  String copyNeedsAnswers(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个名称已存在：请在“设置值”中选择如何处理。',
    );
    return '$_temp0';
  }

  @override
  String copyNeedsFixing(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个值需要在“设置值”中修正。',
    );
    return '$_temp0';
  }

  @override
  String get copyNeedsSomething => '没有可复制的内容。';

  @override
  String get copyAllOrNothing => '每个环境要么全部复制，要么完全不复制。';

  @override
  String copyIncompleteGroups(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 个功能组不会复制，因为并非其所有功能都已选择。',
    );
    return '$_temp0';
  }

  @override
  String get copyFailed => '未复制任何内容';

  @override
  String get copyUncertain => '可能已复制';

  @override
  String get copyUncertainWhy => '服务器未说明是否已复制。请重新检查以查看当前内容。';

  @override
  String get copyNothingWas => '没有可复制的内容';

  @override
  String get copyDoneSeen => '已复制，用户现在会看到变化';

  @override
  String get copyDoneUnseen => '已复制，没有人看到变化';

  @override
  String copyGroupsCreated(String groups) {
    return '已创建功能组：$groups';
  }

  @override
  String get copyRelocked => '您为复制解锁的功能已重新锁定。';

  @override
  String get copyRolloutHint => '如需逐步提高百分比，请使用这些功能创建定时发布。';

  @override
  String get copyRollout => '创建定时发布';

  @override
  String get copyTryAgain => '检查未复制的环境';

  @override
  String get copyAnother => '开始新的复制';

  @override
  String get copyFailedUnknown => '出现错误。请确认可以连接服务器且您仍可更改该环境中的值，然后重新检查。';

  @override
  String copyFailedChanged(String name) {
    return '$name已被他人更改。';
  }

  @override
  String get copyFailedChangedSomething => '其他人正在更改其中一个功能。';

  @override
  String copyFailedLocked(String name) {
    return '$name已被他人锁定。';
  }

  @override
  String copyFailedMissing(String name) {
    return '$name或其某个策略已不存在。';
  }

  @override
  String rolloutChangeTo(String what, String value) {
    return '$what 改为 $value';
  }

  @override
  String featureRolloutTitle(String name) {
    return '定时发布“$name”会更改此值';
  }

  @override
  String featureRolloutEnabledBy(String name) {
    return '启用者：$name';
  }

  @override
  String featureRolloutNext(String at, String changes) {
    return '下次更改（$at）：$changes';
  }

  @override
  String featureRolloutNextStopped(String at, String changes) {
    return '恢复后的下次更改（原定 $at）：$changes';
  }

  @override
  String get featureRolloutNothingLeft => '它在此处没有更多更改。';

  @override
  String get featureRolloutOverwrites => '如果您更改它所设置的内容，它的下次更改将替换您的更改。';

  @override
  String get featureRolloutChangedSince =>
      '自您打开此页面以来，定时发布已更改此值。重新加载可查看当前值，未保存的更改将丢失。';

  @override
  String get featureRolloutReload => '重新加载此值';

  @override
  String get featureRolloutOpen => '查看定时发布';

  @override
  String featureRolloutBadgeNext(String at) {
    return '$at 更改';
  }

  @override
  String get featureRolloutBadge => '定时发布';

  @override
  String get featureRolloutBadgeProblem => '发布需要处理';

  @override
  String get featureRolloutBadgePaused => '发布已暂停';

  @override
  String get undo => '撤销';

  @override
  String get saving => '正在保存';

  @override
  String get accessGroupsIntro => '每个用户组在每个环境中可以做什么。点击某一项即可更改，或点击用户组以查看其全部权限。';

  @override
  String get accessServiceAccountsIntro =>
      '每个服务账号在每个环境中可以做什么。点击某一项即可更改，或点击服务账号以查看其全部权限。';

  @override
  String get accessLevelNone => '无权限';

  @override
  String get accessLevelView => '查看';

  @override
  String get accessLevelChange => '修改';

  @override
  String get accessLevelManage => '管理';

  @override
  String get accessLevelCustom => '自定义';

  @override
  String get accessLevelNoneHelp => '无法看到此环境';

  @override
  String get accessLevelViewHelp => '可查看值，不能更改';

  @override
  String get accessLevelChangeHelp => '可修改和停用值';

  @override
  String get accessLevelManageHelp => '可修改、停用、锁定和解锁值';

  @override
  String get accessLevelCustomHelp => '单项权限的组合';

  @override
  String accessWithExtendedData(String access) {
    return '$access，并可读取扩展数据';
  }

  @override
  String accessInEnvironment(String environment) {
    return '在 $environment 中';
  }

  @override
  String accessCell(String name, String environment, String level) {
    return '$name 在 $environment 中：$level';
  }

  @override
  String accessTo(String environment) {
    return '对 $environment 的权限';
  }

  @override
  String get accessNotSaved => '未保存';

  @override
  String accessSinglePermissions(String environment) {
    return '$environment 的单项权限';
  }

  @override
  String get accessReadComesWith => '拥有任何其他权限时都会包含读取权限。';

  @override
  String get accessWholeApplication => '整个应用程序';

  @override
  String get accessFeatures => '功能';

  @override
  String get accessStrategies => '应用程序策略';

  @override
  String get accessApplicationNone => '无';

  @override
  String get accessApplicationCreate => '创建';

  @override
  String get accessApplicationAll => '创建、编辑、删除';

  @override
  String get accessAdministrators => '始终拥有全部权限';

  @override
  String get accessAdministratorsHelp => '此项目组合的管理员始终可以在每个应用程序中执行所有操作，因此无需设置。';

  @override
  String get accessMemberManagers => '仅管理用户组成员';

  @override
  String get accessMemberManagersHelp =>
      '拥有“用户组成员管理员”角色的用户组不能被授予权限。请先在“用户组”页面移除该角色。';

  @override
  String accessProductionGroup(String name) {
    return '这是生产环境。$name 中的所有人都将能够进行线上更改。';
  }

  @override
  String accessProductionServiceAccount(String name) {
    return '这是生产环境。任何使用 $name 密钥的程序都将能够进行线上更改。';
  }

  @override
  String get accessAllGroups => '所有用户组';

  @override
  String get accessAllServiceAccounts => '所有服务账号';

  @override
  String accessEverything(String name) {
    return '$name 的全部权限';
  }

  @override
  String get accessFindGroup => '查找用户组';

  @override
  String get accessFindServiceAccount => '查找服务账号';

  @override
  String accessNoMatches(String query) {
    return '没有与“$query”匹配的内容。';
  }

  @override
  String accessNotSavedFor(String names) {
    return '未保存 $names 的权限';
  }

  @override
  String get accessLoadFailed => '无法读取权限。';

  @override
  String get tryAgain => '重试';

  @override
  String get membersFindOrAdd => '按姓名或邮箱查找或添加人员';

  @override
  String membersCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 名成员',
      zero: '还没有成员',
    );
    return '$_temp0';
  }

  @override
  String get membersAdd => '添加';

  @override
  String membersAddNamed(String name) {
    return '添加 $name';
  }

  @override
  String membersRemoveNamed(String name) {
    return '移除 $name';
  }

  @override
  String membersAdded(String name, String group) {
    return '已将 $name 添加到 $group';
  }

  @override
  String membersRemoved(String name, String group) {
    return '已将 $name 从 $group 移除';
  }

  @override
  String membersStay(String name, String group) {
    return '$name 仍在 $group 中，因为您的身份提供商将其加入了该用户组';
  }

  @override
  String get membersMachine => '机器账号';

  @override
  String membersNoOneElse(String query) {
    return '没有其他人与“$query”匹配。需要先在“用户”中创建该人员，才能添加。';
  }

  @override
  String membersNoneMatch(String query) {
    return '此用户组中没有人与“$query”匹配。';
  }

  @override
  String get membersMorePeople => '还有更多匹配的人员。请输入更多姓名或邮箱以缩小范围。';

  @override
  String get membersShowMore => '显示更多';

  @override
  String get membersSuperuser => '超级用户';

  @override
  String get membersAdministrators => '项目组合管理员';

  @override
  String get membersSearchFailed => '无法搜索人员，请重试。';

  @override
  String accessChanges(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改',
    );
    return '$_temp0';
  }

  @override
  String accessSavedSeveral(String names) {
    return '已保存 $names 的权限';
  }

  @override
  String saNoneFound(String find) {
    return '没有与“$find”匹配的服务账号';
  }

  @override
  String get saResetKeys => '重置密钥';

  @override
  String get saResetQuestion => '所有使用旧密钥的程序都将停止工作';

  @override
  String get saResetClientKeys => '重置客户端密钥';

  @override
  String get saResetServerKeys => '重置服务端密钥';

  @override
  String get saKeepKeys => '保留密钥';

  @override
  String get saDeleteQuestion => '要删除吗？所有使用其密钥的程序都将停止工作，且无法撤销';

  @override
  String get saDeleteForGood => '永久删除';

  @override
  String get saKeepIt => '保留';

  @override
  String saAffects(String places) {
    return '受影响：$places。';
  }

  @override
  String get saAffectsNothing => '它无权访问任何环境，因此应该没有程序在使用它。';

  @override
  String saReaches(String application, String environments) {
    return '$application（$environments）';
  }

  @override
  String get saNoAccessYet => '尚无访问权限，点击添加';

  @override
  String saNewClientKeys(String name) {
    return '$name 已有新的客户端密钥';
  }

  @override
  String saNewServerKeys(String name) {
    return '$name 已有新的服务端密钥';
  }

  @override
  String get saSeeKeys => '查看 API 密钥';

  @override
  String portfolioNoneFound(String find) {
    return '没有与“$find”匹配的项目组合';
  }

  @override
  String get portfolioDeleteQuestion => '要删除它及其中的所有内容吗？';

  @override
  String portfolioDeleteDetail(String applications, String groups) {
    return '$applications和$groups以及其中的环境和功能也会被删除。其服务账号也会被删除，所有使用其密钥的程序都将停止工作。此操作无法撤销。';
  }

  @override
  String get portfolioTypeName => '输入项目组合的名称以确认';

  @override
  String get portfolioDeleteForGood => '永久删除';

  @override
  String get portfolioKeepIt => '保留';

  @override
  String portfolioApplicationCount(int count) {
    return '$count个应用程序';
  }

  @override
  String portfolioGroupCount(int count) {
    return '$count个用户组';
  }

  @override
  String get adminSaNoGroups => '不属于任何用户组，因此无法执行任何操作。';

  @override
  String get adminSaAddToGroup => '将其添加到用户组';

  @override
  String get adminSaResetToken => '重置令牌';

  @override
  String get adminSaResetQuestion => '要替换它的所有令牌吗？';

  @override
  String get adminSaResetDetail =>
      '使用其中任何令牌的程序都会停止工作，直到换上新令牌。如需在不中断的情况下更换，请编辑该账号并另外创建一个令牌。';

  @override
  String get adminSaResetConfirm => '替换';

  @override
  String get adminSaKeepTokens => '保留';

  @override
  String get adminSaDeleteQuestion => '要删除此账号吗？';

  @override
  String get adminSaDeleteDetail => '它将从所属的用户组中移除，使用其令牌的程序都会停止工作。此操作无法撤销。';

  @override
  String get adminSaKeepIt => '保留';

  @override
  String get adminSaTokenCopied => '我已复制';

  @override
  String get adminSaTokenOnce => '请立即复制，之后将不再显示。';

  @override
  String get peopleSearch => '按姓名或邮箱搜索';

  @override
  String get peopleShow => '显示';

  @override
  String get peopleEveryone => '所有人';

  @override
  String get peopleActive => '已启用';

  @override
  String get peopleWaiting => '等待注册';

  @override
  String get peopleNotSignedIn => '尚未登录';

  @override
  String get peopleDeactivated => '已停用';

  @override
  String get peopleInvited => '已邀请';

  @override
  String get peopleLinkExpired => '链接已过期';

  @override
  String get peopleLastSignIn => '上次登录';

  @override
  String get peopleNever => '从未';

  @override
  String get peopleToday => '今天';

  @override
  String get peopleYesterday => '昨天';

  @override
  String peopleDaysAgo(String days) {
    return '$days 天前';
  }

  @override
  String get peopleNoneMatch => '没有匹配的用户';

  @override
  String get peopleClear => '清除搜索和筛选';

  @override
  String peopleDetailsOf(String name) {
    return '$name 的详细信息';
  }

  @override
  String get peopleNotRegistered => '该用户尚未注册';

  @override
  String get peopleCopyLinkHelp => '如果对方丢失了注册链接，可以重新发送。';

  @override
  String get peopleLinkHasExpired => '该用户的注册链接已过期';

  @override
  String get peopleRenewLinkHelp => '生成新链接并发送给对方。';

  @override
  String get peopleCopyLink => '复制链接';

  @override
  String get peopleRenewLink => '更新并复制链接';

  @override
  String get peopleLinkCopied => '注册链接已复制';

  @override
  String get peopleLinkRenewed => '新的注册链接已复制';

  @override
  String get peopleInNoGroups => '该用户不属于任何用户组。';

  @override
  String peopleStaysInGroup(String name, String group) {
    return '$name 仍在 $group 中，因为您的身份提供商将其加入了该用户组';
  }

  @override
  String get peopleAddToGroup => '添加到用户组';

  @override
  String peopleRemoveFrom(String group) {
    return '从 $group 中移除';
  }

  @override
  String get peopleSuperAdmin => '组织超级管理员';

  @override
  String get peopleFindGroup => '查找用户组或项目组合';

  @override
  String peopleNoGroupFound(String text) {
    return '没有与「$text」匹配的用户组';
  }

  @override
  String get peopleNoGroupsToPick => '没有其他可添加的用户组。';

  @override
  String get peopleDeactivate => '停用';

  @override
  String peopleDeactivateQuestion(String name) {
    return '停用 $name？';
  }

  @override
  String get peopleDeactivateDetail =>
      '该用户将无法再登录，并会从所有用户组中移除。您以后可以重新启用该用户，但需要重新将其添加到用户组。';

  @override
  String get peopleKeepActive => '保持启用';

  @override
  String get addPeople => '添加用户';

  @override
  String get addPeopleWho => '添加谁？';

  @override
  String get addPeopleWhoHelp => '输入邮箱地址并按回车键，或粘贴多个地址。';

  @override
  String get addPeopleEmails => '邮箱地址';

  @override
  String get addPeopleNotAnEmail => '这似乎不是有效的邮箱地址';

  @override
  String get addPeopleGroups => '加入哪些用户组？';

  @override
  String get addPeopleGroupsHelp => '您也可以稍后再设置。';

  @override
  String get addPeopleSuperAdminOn => '他们将能管理所有项目组合、用户和设置。';

  @override
  String get addPeopleSuperAdminOff => '已关闭。他们只拥有所属用户组的权限。';

  @override
  String addPeopleProgress(String done, String total) {
    return '已添加 $done / $total';
  }

  @override
  String get addPeopleSendLinks =>
      '请将链接分别发送给每个人。对方可通过该链接设置账户，链接 7 天内有效。您可以在用户页面再次复制。';

  @override
  String get addPeopleCanSignIn => '他们现在可以登录了。';

  @override
  String get addPeopleAlready => '该用户已存在。';

  @override
  String get addPeopleSomeGroups => '该用户现已存在，但未加入您选择的所有用户组。请在用户页面查看。';

  @override
  String get addPeopleNotAdded => '无法添加该用户。';

  @override
  String addPeopleNotAddedWhy(String reason) {
    return '无法添加该用户：$reason';
  }

  @override
  String get addPeopleCopied => '已复制';

  @override
  String get addPeopleMore => '继续添加';

  @override
  String get addPeopleFinish => '完成';

  @override
  String addPeopleCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '添加 $count 位用户',
    );
    return '$_temp0';
  }

  @override
  String addPeopleDone(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '已添加 $count 位用户',
      zero: '未添加任何用户',
    );
    return '$_temp0';
  }

  @override
  String addPeopleRetry(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '重试失败的 $count 位',
    );
    return '$_temp0';
  }

  @override
  String get valuesTab => '值';

  @override
  String get historyTab => '历史记录';

  @override
  String whoGetsWhat(String environment) {
    return '$environment 中各用户获得的值';
  }

  @override
  String get whoGetsWhatOrder => '从上到下依次评估，以第一个匹配项为准。';

  @override
  String updatedByWhen(String name, String when) {
    return '由 $name 更新，$when';
  }

  @override
  String get ownStrategies => '内联策略';

  @override
  String get applicationStrategiesUsed => '应用程序策略';

  @override
  String get portfolioStrategiesUsed => '项目组合策略';

  @override
  String get featureGroupStrategiesUsed => '功能标志组策略';

  @override
  String get everyoneElse => '其他所有人';

  @override
  String get everyone => '所有人';

  @override
  String get theDefaultValue => '默认值';

  @override
  String get goToGroupSettings => '前往功能标志组设置';

  @override
  String get dragToReorder => '拖动以更改顺序';

  @override
  String get addStrategy => '添加策略';

  @override
  String get createStrategyHere => '创建新策略';

  @override
  String get thisFeatureOnly => '仅用于此环境中的此功能标志';

  @override
  String get searchSharedStrategies => '搜索共享策略';

  @override
  String get strategyAlreadyUsed => '已使用';

  @override
  String noSharedStrategyMatches(String search) {
    return '没有与“$search”匹配的共享策略';
  }

  @override
  String get noSharedStrategies => '尚无应用程序策略或项目组合策略。';

  @override
  String get sharedStrategiesNotLoaded => '部分共享策略无法加载。';

  @override
  String get groupStrategiesSetElsewhere => '功能标志组策略在功能标志组中设置';

  @override
  String rulePercentage(String percentage) {
    return '$percentage% 的用户';
  }

  @override
  String ruleCondition(String field, String condition, String values) {
    return '$field$condition $values';
  }

  @override
  String ruleAnd(String first, String second) {
    return '$first，且$second';
  }

  @override
  String ruleWithPercentage(String rules, String percentage) {
    return '$rules，$percentage';
  }

  @override
  String ruleOr(String first, String second) {
    return '$first 或 $second';
  }

  @override
  String ruleMoreValues(int count) {
    return '其他 $count 个';
  }

  @override
  String get ruleIs => '为';

  @override
  String get ruleIsNot => '不为';

  @override
  String get ruleEndsWith => '结尾为';

  @override
  String get ruleStartsWith => '开头为';

  @override
  String get ruleMoreThan => '大于';

  @override
  String get ruleAtLeast => '不小于';

  @override
  String get ruleLessThan => '小于';

  @override
  String get ruleAtMost => '不大于';

  @override
  String get ruleContains => '包含';

  @override
  String get ruleDoesNotContain => '不包含';

  @override
  String get ruleMatches => '匹配';

  @override
  String historyChangesIn(String environment) {
    return '$environment 中的更改';
  }

  @override
  String get historyChangesInAll => '所有环境中的更改';

  @override
  String get historyChangesInAllSeen => '您可以查看的所有环境中的更改';

  @override
  String historyChangeCount(int count) {
    String _temp0 = intl.Intl.pluralLogic(
      count,
      locale: localeName,
      other: '$count 项更改',
    );
    return '$_temp0';
  }

  @override
  String get historyShowFrom => '显示更改的范围';

  @override
  String get historyAllEnvironments => '所有环境';

  @override
  String get historyWhatChanged => '更改内容';

  @override
  String get historyWho => '操作者';

  @override
  String get historyEnvironment => '环境';

  @override
  String historyToday(String date) {
    return '今天，$date';
  }

  @override
  String historyYesterday(String date) {
    return '昨天，$date';
  }

  @override
  String get historyShowDetails => '显示详情';

  @override
  String get historyHideDetails => '隐藏详情';

  @override
  String get historyShowOlder => '显示更早的更改';

  @override
  String get historyEmpty => '尚无记录。';

  @override
  String historyByRollout(String name) {
    return '定时发布：$name';
  }

  @override
  String historyByRolloutStepBack(String name) {
    return '定时发布回退：$name';
  }

  @override
  String get historyYes => '是';

  @override
  String get historyNo => '否';

  @override
  String get historyNoStrategies => '无策略';

  @override
  String changeCreated(String value) {
    return '已创建：$value';
  }

  @override
  String changeFirstRecorded(String value) {
    return '首次记录：$value';
  }

  @override
  String get changeLocked => '已锁定';

  @override
  String get changeUnlocked => '已解锁';

  @override
  String get changeRetired => '已停用';

  @override
  String get changeNotRetired => '不再停用';

  @override
  String changeDefault(String before, String after) {
    return '默认值：$before → $after';
  }

  @override
  String get changeDefaultLong => '默认值已更改';

  @override
  String changeType(String before, String after) {
    return '类型：$before → $after';
  }

  @override
  String changeKey(String before, String after) {
    return '键：$before → $after';
  }

  @override
  String changeAdded(String name, String value) {
    return '已添加 $name，提供 $value';
  }

  @override
  String changeAddedAt(String name, String percentage, String value) {
    return '已添加 $name，比例 $percentage，提供 $value';
  }

  @override
  String changeRemoved(String name) {
    return '已移除 $name';
  }

  @override
  String changeRenamed(String before, String after) {
    return '已将 $before 重命名为 $after';
  }

  @override
  String changeStrategy(String name, String before, String after) {
    return '$name：$before → $after';
  }

  @override
  String changeStrategyValueLong(String name) {
    return '$name：值已更改';
  }

  @override
  String changeStrategyRules(String name) {
    return '$name：规则已更改';
  }

  @override
  String get changeNoPercentage => '无比例';

  @override
  String get changeOrder => '已更改策略顺序';

  @override
  String get changeNone => '已保存，无更改';

  @override
  String get changeMaybeShared => '此功能标志无更改。它使用的共享策略可能已被编辑。';
}
