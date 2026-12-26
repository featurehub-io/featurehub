import {setDefaultTimeout, setWorldConstructor, World} from '@cucumber/cucumber';
import {
  Application, ApplicationFeatureValues,
  ApplicationRolloutStrategyServiceApi,
  ApplicationServiceApi,
  AuthServiceApi,
  Configuration,
  Environment,
  Environment2ServiceApi,
  EnvironmentFeatureServiceApi,
  EnvironmentServiceApi,
  Feature, FeatureFilterServiceApi,
  FeatureGroup,
  FeatureGroupServiceApi,
  FeatureHistoryList,
  FeatureHistoryServiceApi,
  FeatureHistoryValue,
  FeatureServiceApi,
  FeatureValue, Group,
  GroupServiceApi,
  ListApplicationRolloutStrategyItem,
  Person,
  PersonServiceApi,
  PersonalAccessTokenServiceApi,
  Portfolio, PortfolioRolloutStrategyServiceApi,
  PortfolioServiceApi,
  ScheduledRolloutServiceApi,
  ServiceAccount,
  ServiceAccountPermission,
  ServiceAccountServiceApi,
  SystemConfigServiceApi,
  TokenizedPerson,
  WebhookServiceApi
} from '../apis/mr-service';
import {axiosLoggingAttachment, logger} from './logging';
import globalAxios, {AxiosInstance, InternalAxiosRequestConfig} from 'axios';
import {Configuration as EdgeConfig, FeatureServiceApi as EdgeService} from '../apis/edge';
import {
  ClientContext,
  EdgeFeatureHubConfig,
  FeatureHubRepository,
  FeatureStateHolder
} from 'featurehub-javascript-node-sdk';
import {expect} from 'chai';
import {edgeHost, mrHost} from './discovery';
import {attachSessionOnlyFallback, NamedPersonalAccessToken} from './personal_access_tokens';

let apiKey: string;

export class ApiUser {
  public readonly adminApiConfig: Configuration;
  public readonly portfolioApi: PortfolioServiceApi;
  public readonly applicationApi: ApplicationServiceApi;
  public readonly environmentApi: EnvironmentServiceApi;
  public readonly environment2Api: Environment2ServiceApi;
  public readonly featureGroupApi: FeatureGroupServiceApi;
  public readonly featureApi: FeatureServiceApi;
  public readonly groupApi: GroupServiceApi;
  public readonly loginApi: AuthServiceApi;
  public readonly personApi: PersonServiceApi;
  public readonly serviceAccountApi: ServiceAccountServiceApi;
  public readonly featureValueApi: EnvironmentFeatureServiceApi;
  public readonly edgeApi: EdgeService;
  public readonly historyApi: FeatureHistoryServiceApi;
  public readonly systemConfigApi: SystemConfigServiceApi;
  public readonly adminUrl: string;
  public readonly webhookApi: WebhookServiceApi;
  public readonly featureUrl: string;
  public readonly authorisationApi: AuthServiceApi;
  public readonly anonAuthorizationAPi: AuthServiceApi;
  public readonly featureHistoryApi: FeatureHistoryServiceApi;
  public readonly applicationStrategyApi: ApplicationRolloutStrategyServiceApi;
  public readonly featureFilterApi: FeatureFilterServiceApi;
  public readonly portfolioStrategyApi: PortfolioRolloutStrategyServiceApi;
  public readonly personalAccessTokenApi: PersonalAccessTokenServiceApi;
  public readonly scheduledRolloutApi: ScheduledRolloutServiceApi;
  public readonly apiKey: string;
  public me: Person;

  public serviceAccounts: Array<ServiceAccount> = [];

  constructor(adminUrl: string, featureUrl: string, axiosInstance: AxiosInstance, apiKey: string) {
    this.adminUrl = adminUrl;
    this.featureUrl = featureUrl;
    this.apiKey = apiKey;
    this.adminApiConfig = new Configuration({ basePath: this.adminUrl, apiKey: apiKey, axiosInstance: axiosInstance, accessToken: apiKey });

    this.portfolioApi = new PortfolioServiceApi(this.adminApiConfig);
    this.personApi = new PersonServiceApi(this.adminApiConfig);

    this.applicationApi = new ApplicationServiceApi(this.adminApiConfig);
    this.environmentApi = new EnvironmentServiceApi(this.adminApiConfig);
    this.environment2Api = new Environment2ServiceApi(this.adminApiConfig);
    this.featureGroupApi = new FeatureGroupServiceApi(this.adminApiConfig);
    this.featureApi = new FeatureServiceApi(this.adminApiConfig);
    this.loginApi = new AuthServiceApi(this.adminApiConfig); // too noisy in logs
    this.serviceAccountApi = new ServiceAccountServiceApi(this.adminApiConfig);
    this.featureValueApi = new EnvironmentFeatureServiceApi(this.adminApiConfig);
    this.historyApi = new FeatureHistoryServiceApi(this.adminApiConfig);
    this.systemConfigApi = new SystemConfigServiceApi(this.adminApiConfig);
    this.authorisationApi = new AuthServiceApi(this.adminApiConfig);
    this.anonAuthorizationAPi = new AuthServiceApi(new Configuration({ basePath: this.adminUrl, axiosInstance: axiosInstance }));
    this.groupApi = new GroupServiceApi(this.adminApiConfig);
    this.webhookApi = new WebhookServiceApi(this.adminApiConfig);
    this.applicationStrategyApi = new ApplicationRolloutStrategyServiceApi(this.adminApiConfig);
    this.featureHistoryApi = new FeatureHistoryServiceApi(this.adminApiConfig);
    this.featureFilterApi = new FeatureFilterServiceApi(this.adminApiConfig);
    this.portfolioStrategyApi = new PortfolioRolloutStrategyServiceApi(this.adminApiConfig);
    this.personalAccessTokenApi = new PersonalAccessTokenServiceApi(this.adminApiConfig);
    this.scheduledRolloutApi = new ScheduledRolloutServiceApi(this.adminApiConfig);

    if (apiKey) {
      this.refreshPerson();
    }
  }

  public refreshPerson() {
    this.personApi.getPerson('self').then((person) => {
      this.me = person.data;
    }).catch((_) => {

    });
  }

  public get personId() { return this.me.id.id; }

  /** the bearer token this user's requests carry now: a login session, or a personal access token */
  public get bearerToken(): string {
    return this.adminApiConfig.accessToken as string;
  }

  public set bearerToken(token: string) {
    this.adminApiConfig.accessToken = token;
  }
}

export class SdkWorld extends World {
  private _portfolio: Portfolio;
  private _application: Application;
  public previousApplication: Application;
  public feature: Feature;
  public environment: Environment;
  public serviceAccountPermission: ServiceAccountPermission;
  public edgeServer: EdgeFeatureHubConfig;
  private _repository: FeatureHubRepository;
  public readonly adminUrl: string;
  public readonly featureUrl: string;

  private _clientContext: ClientContext;
  public sdkUrlClientEval: string;
  public sdkUrlServerEval: string;
  private scenarioId: string;
  public person: Person
  public featureGroup: FeatureGroup;
  public serviceAccount?: ServiceAccount;
  public applicationStrategies: Record<string,ListApplicationRolloutStrategyItem> = {};
  public featureHistory: FeatureHistoryList;
  public featureHistorySave: Record<string, FeatureHistoryValue> = {};
  public readonly _edgeApi: EdgeService;
  public currentGroup: Group;
  public namedGroups: Record<string, Group> = {};
  // the secret webhook headers (name to value) the environment's webhook was last saved with
  public webhookSecretHeaders: Record<string, string> = {};

  public readonly axiosInstance: AxiosInstance;
  public readonly superuser: ApiUser;
  public user: ApiUser | undefined;
  public currentUser: ApiUser;
  public dashboard: ApplicationFeatureValues | undefined;
  public namedUsers: Record<string, ApiUser> = {};
  // the personal access tokens made in this scenario, by the name given in the step
  public personalAccessTokens: Record<string, NamedPersonalAccessToken> = {};
  // every token the scenario made, revoked after it (the names above can repeat between people)
  public personalAccessTokensToRevoke: Array<NamedPersonalAccessToken> = [];

  constructor(props: any) {
    super(props);

    if (process.env.REMOTE_BEARER_TOKEN) {
      apiKey = process.env.REMOTE_BEARER_TOKEN;
      console.log('api key is ', apiKey);
    }

    this.adminUrl = mrHost();
    this.featureUrl = edgeHost();

    this.axiosInstance = globalAxios.create();
    this.superuser = new ApiUser(this.adminUrl, this.featureUrl, this.axiosInstance, apiKey);
    this.namedUsers["superuser"] = this.superuser;
    this.currentUser = this.superuser;

    const edgeConfig = new EdgeConfig({ basePath: this.featureUrl, axiosInstance: this.adminApiConfig.axiosInstance});
    this._edgeApi = new EdgeService(edgeConfig);

    axiosLoggingAttachment([this.adminApiConfig.axiosInstance]);
    attachSessionOnlyFallback(this.axiosInstance);
    const self = this;
    this.attachBaggageInterceptors(() => {
      return self.baggageHeader();
    }, [this.adminApiConfig.axiosInstance])
  }

  public get adminApiConfig() { return this.superuser.adminApiConfig; }
  public get portfolioApi() { return this.superuser.portfolioApi; }

  public get applicationApi() { return this.superuser.applicationApi; }
  public get environmentApi() { return this.superuser.environmentApi; }
  public get environment2Api() { return this.superuser.environment2Api; }
  public get featureGroupApi() { return this.superuser.featureGroupApi; }
  public get featureApi() { return this.superuser.featureApi; }
  public get loginApi() { return this.superuser.loginApi; }
  public get personApi() { return this.superuser.personApi; }
  public get serviceAccountApi() { return this.superuser.serviceAccountApi; }
  public get featureValueApi() { return this.superuser.featureValueApi; }
  public get edgeApi() { return this._edgeApi; }
  public get historyApi() { return this.superuser.historyApi; }
  public get systemConfigApi() { return this.superuser.systemConfigApi; }
  public get webhookApi() { return this.superuser.webhookApi; }
  public get featureHistoryApi() { return this.superuser.featureHistoryApi; }
  public get applicationStrategyApi() { return this.superuser.applicationStrategyApi; }

  private attachBaggageInterceptors(baggageHeader: () => string | undefined, axiosInstances: Array<AxiosInstance>): void {
    axiosInstances.forEach((axios) => {
      axios.interceptors.request.use((reqConfig: InternalAxiosRequestConfig) => {
        const header = baggageHeader();

        if (header) {
          reqConfig.headers['baggage'] = header;
        }

        return reqConfig;
      }, (error) => Promise.reject(error));
    });
  }

  /** the w3c baggage for this scenario, for any request not made through the admin API axios instance */
  public baggageHeader(): string | undefined {
    const headers = [];

    if (this.scenarioId) {
      headers.push(`cucumberScenarioId=${this.scenarioId}`);
    }

    return headers.length == 0 ? undefined : headers.join(',');
  }

  public setUser(apiKey: string): ApiUser {
    this.user = new ApiUser(this.adminUrl, this.featureUrl, this.axiosInstance, apiKey);
    return this.user;
  }

  public setNamedUser(name: string, apiKey: string): ApiUser {
    const user = new ApiUser(this.adminUrl, this.featureUrl, this.axiosInstance, apiKey);
    this.namedUsers[name] = user;
    return user;
  }

  public setScenarioId(id: string) {
    this.scenarioId = id;
    logger.info('session id is %s', this.scenarioId);
    this.attach(`scenarioId=${id}`, 'text/plain');
  }

  public reset(): void {
    this._application = undefined;
    this._portfolio = undefined;
    this.feature = undefined;
    this.environment = undefined;
    this.serviceAccountPermission = undefined;
    this.edgeServer = undefined;
  }

  public set repository(r: FeatureHubRepository) {
    this._repository = r;
  }

  public get repository() {
    return this._repository;
  }

  public set group(g: Group) {
    this.currentGroup = g;
    this.namedGroups["current"] = g;
  }

  public get group(): Group {
    return this.currentGroup;
  }

  public featureState(key: string): FeatureStateHolder {
    if (this._clientContext) {
      return this._clientContext.feature(key);
    } else {
      return this.repository.feature(key);
    }
  }

  public get context(): ClientContext {
    if (!this._clientContext) {
      this._clientContext = this.edgeServer.newContext();
    }

    return this._clientContext;
  }

  public resetContext() {
    this._clientContext = this.edgeServer.newContext();
  }

  public set portfolio(p: Portfolio) {
    this._portfolio = p;
  }

  public get portfolio() {
    return this._portfolio;
  }

  public set application(a: Application) {
    this.previousApplication = this._application;
    this._application = a;
  }

  public get application() {
    return this._application;
  }

  public async getSelf() {
    this.person = (await this.personApi.getPerson('self',)).data;
  }

  public set apiKey(val: TokenizedPerson) {
    this.adminApiConfig.accessToken = val.accessToken;
    this.superuser.refreshPerson();
    this.superuser.me = val.person;
    this.person = val.person;
    apiKey = val.accessToken;
    logger.info('Successfully logged in');
  }

  async getFeatureValue(): Promise<FeatureValue> {
    try {
      const fValueResult = await this.currentUser.featureValueApi.getFeatureForEnvironment(this.environment.id, this.feature.key);
      return fValueResult.data;
    } catch (e: any) {
      expect(e.response.status).to.eq(404); // null value

      if (e.response.status === 404) {
        return new FeatureValue({key: this.feature.key});
      }
    }
  }

  async updateFeature(fValue: FeatureValue, status: number = 200) : Promise<FeatureValue> {
    fValue.whenUpdated = undefined;
    fValue.whoUpdated = undefined;
    const uResult = await this.currentUser.featureValueApi.updateFeatureForEnvironment(this.environment.id, this.feature.key, fValue);
    expect(uResult.status).to.eq(status);
    return uResult.data;
  }
}

setDefaultTimeout(30 * 1000);
setWorldConstructor(SdkWorld);
