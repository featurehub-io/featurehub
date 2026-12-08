import 'package:mrapi/api.dart';

/// the ids of [appId]'s environments named in [environmentNames]. Environments of another application are never
/// chosen, even with the same names.
List<String> shownEnvironmentIds(List<Environment> environments, String appId,
        List<String> environmentNames) =>
    environments
        .where((env) =>
            env.applicationId == appId && environmentNames.contains(env.name))
        .map((e) => e.id)
        .toList();
