import {After, AfterAll, Before, BeforeAll} from '@cucumber/cucumber';
import { AuthServiceApi, PortfolioServiceApi, SetupServiceApi, UserCredentials } from '../apis/mr-service';
import { makeid } from './random';
import { SdkWorld } from './world';
import { discover } from './discovery';
import {resetCloudEvents, startWebServer, terminateServer} from './make_me_a_webserver';
import {logger} from "./logging";
import {revokeScenarioTokens, runWithPersonalAccessToken, scopeFrom} from './personal_access_tokens';

const superuserEmailAddress = 'irina@i.com';
// const superuserEmailAddress = 'superuser@mailinator.com';
// Must satisfy the server's password complexity policy (see backend PasswordPolicy). 'password123'
// had no uppercase letter and is rejected from 1.9.x onwards.
const superuserPassword = 'Password123';
// what a FeatureHub these tests set up before there was a policy still has: it only applies to setting a password
const superuserPasswordBeforePolicy = 'password123';

async function login(loginApi: AuthServiceApi) {
  const as = (password: string) => loginApi.login(new UserCredentials({ password, email: superuserEmailAddress }));
  try {
    return await as(superuserPassword);
  } catch (e: any) {
    if (e.response?.status !== 404) throw e; // 404 is a wrong email or password
    return as(superuserPasswordBeforePolicy);
  }
}

async function ensureLoggedIn(world: SdkWorld) {
  const portfolioService: PortfolioServiceApi = world.portfolioApi;

  try {
    const result = await portfolioService.findPortfolios();
  } catch (e: any) {
    if (e.response?.status == 401) {
      const loginApi: AuthServiceApi = world.loginApi;

      try {
        const loginResult = await login(loginApi);

        console.log('logged in', loginResult.data);
        world.apiKey = loginResult.data;
        world.person = (await world.personApi.getPerson('self')).data;
      } catch (loginError) {
        // console.log(loginError);
        const setupApi = new SetupServiceApi(world.adminApiConfig);
        try {
          const setupResult = await setupApi.setupSiteAdmin({
            portfolio: 'First Portfolio',
            organizationName: 'SampleOrg',
            emailAddress: superuserEmailAddress,
            password: superuserPassword,
            name: 'Superuser'
          });

          console.log('created account', setupResult.data);
          world.apiKey = setupResult.data;
          world.person = (await world.personApi.getPerson('self')).data;
        } catch (setupError) {
          console.error('Failed to create an account', setupError);
          process.exit(-1);
        }
      }
    }
  }
}

Before(async function ({pickle}) {
  const world = this as SdkWorld;
  await ensureLoggedIn(world);
  resetCloudEvents();

  // run the scenario's steps with a personal access token rather than the login session (see personal_access_tokens.ts)
  const tags = pickle.tags.map(t => t.name);
  const scope = tags.includes('@pat-full') ? 'full'
    : tags.includes('@pat-read') ? 'read'
      : tags.includes('@session-only') ? undefined : process.env.E2E_PAT_SCOPE;
  if (scope) {
    await runWithPersonalAccessToken(world, world.superuser, scopeFrom(scope));
  }
});

After(async function () {
  await revokeScenarioTokens(this as SdkWorld);
});

Before(function () {
  this.setScenarioId(makeid(30));
});

After(function () {
  const world = this as SdkWorld;
  try {
    if (world.edgeServer) {
      console.log('shutting down edge connection', world.edgeServer.getApiKeys(), world.edgeServer.url());
      world.edgeServer.close();
      console.log('edge connection closed');
    }
  } catch (e) {
    logger.error('failed', e);
  }
});

Before('@needs-webserver', async function() {
  await startWebServer();
});

After('@needs-webserver', async function() {
  try {
    await terminateServer();
  } catch (e) {
    logger.error('failed to terminate web server', e);
  }
});

BeforeAll(async function() {
  await discover();
});

