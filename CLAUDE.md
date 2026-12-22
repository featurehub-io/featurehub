# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What Is FeatureHub

FeatureHub is a Cloud Native feature flag and A/B testing platform. It supports self-hosted (open source) and SaaS modes. The primary open-source repository contains the backend services, Flutter web admin console, and SDK end-to-end tests.

## Search / Review Scope

Maven builds populate `backend/*/target/` with generated `.jar`, `.class`, and other build artifacts. Never search, list, or read inside `target/` directories (or any `.jar` files) — they are build output, not source, and scanning them wastes time and context. This applies to code review, exploration, and rg/grep/find usage alike. When doing a code review, use the gh tool to determine what changes have been made against main, and focus on correctness, completeness, security (authorisation and authentication). 

## Changelog (required for every PR)

Every pull request created in this repository MUST add one new file to the `changelog/` folder, as part of the
change, while developing it (features, bug fixes, security fixes and so on). The build fails without one
(`tools/check-changelog.sh`, run from `pipeline/app-build-pipeline/cloudbuild.yaml`). Name the file after the change
(e.g. `changelog/fix-group-save.md`), and write it as release notes for a FeatureHub user, not a reviewer:

```
---
type: feature
---
What changed, for someone reading the release notes.
```

`type` is one of `breaking`, `security`, `feature`, `improvement`, `bugfix`, `docs`, `none` (nothing a user would
notice). Add the file in the same PR, never edit another PR's entry, and never edit `CHANGELOG.md` by hand: at release,
`tools/release-ready/release_ready.py` moves the entries into it and deletes them. Details are in
`changelog/README.md`. Branches named `release/*` and `dependabot/*` are exempt.

## Build Commands

### Full Build (from root)
```sh
# Step 1: Build tiles (Maven build infrastructure) first — required once per environment or after tile changes
cd backend && mvn -f pom-first.xml install && cd ..

# Step 2: Build all backend modules in parallel
mvn -T4C clean install

# Combined (as used in CI):
sh build_all_and_test.sh
```

### Backend Only
```sh
mvn -DskipTests -T4C clean install         # skip tests
mvn -f pom-apis.xml -DskipTests -T4C clean install  # regenerate OpenAPI artifacts only
```

### Run a Single Backend Module's Tests
```sh
cd backend/<module-name>
mvn test -Dgib.disable=true                      # all tests
mvn test -Dgib.disable=true -Dtest=MySpec        # specific Spock spec

# subset of reactor modules (from a parent directory)
mvn install -Dgib.disable=true -pl <module-a>,<module-b> -am
```

### Admin Frontend (Flutter)
The admin frontend is built using Flutter. Locally, requires Flutter installed:
```sh
cd admin-frontend
sh build-frontend.sh <version>              # e.g., sh build-frontend.sh 1.9.3
# Or with Docker if Flutter not installed:
# The script auto-detects and uses featurehub/flutter_web Docker image
```

Run Flutter tests:
```sh
cd admin-frontend/open_admin_app
flutter test
```

### E2E SDK Tests
These test the full flow (MR → Dacha → Edge → SDK):
```sh
cd adks/e2e-sdk
pnpm install
sh run.sh                    # run all e2e tests
sh run.sh @flag-lock         # run tests with a specific tag
pnpm run test                # directly via npm script
```

Requires a running FeatureHub instance. Configure with env vars:
- `REMOTE_BACKEND`: full URL of the backend
- `REMOTE_BEARER_TOKEN`: superuser bearer token
- `FEATUREHUB_EDGE_URL`: edge URL (if different from backend)

### Docker (Evaluation)
```sh
docker run -p 8085:8085 -v featurehub-party:/db featurehub/party-server:latest
```

### Release Build
```sh
python3 tools/release-ready/release_ready.py   # turn the -RC in current-rc.txt into the release (see its README), then review and commit
sh build_all_and_test.sh           # builds all artifacts + generates APIs
cd backend && sh build.sh <version> # builds and tags Docker images
cd backend && sh release.sh  # pushes Docker images
```

## Architecture

### Deployment Modes

FeatureHub can run as separate microservices or as combined deployments:

| Deployable | Contents |
|------------|----------|
| `party-server` | MR + Dacha2 + Edge all-in-one (primary open-source deployment) |
| `party-server-ish` | Variant of party-server |
| `mr` | Management Repository alone |
| `dacha` / `dacha2` | Cache layer alone |
| `edge-rest` | Edge server alone |

### Backend Service Roles

**MR (Management Repository)** (`backend/mr`, `backend/mr-db-sql`, `backend/mr-db-ebean`, etc.):
- Central data store and admin API. Handles portfolios, applications, environments, features, rollout strategies, users, groups, service accounts.
- Persists to PostgreSQL (H2 in tests) via **Ebean ORM**.
- OpenAPI spec: `backend/mr-api/mr-api.yaml` and companion YAML files — generated into Java model classes. If you do a `mvn clean install` of the `backend/mr-api` module, it will generate a single file `final.yaml` which will give you the entire API.

**Dacha (Cache)** (`backend/dacha`, `backend/dacha2`):
- In-memory feature state cache that sits between MR and Edge.
- `dacha2` is the current version using CloudEvents for updates.
- Edge talks to Dacha via internal HTTP or NATS messaging.
- The HTTP API is defined in the `backend/dacha-api` module, but it is fragmented across several yaml files. To assemble a complete API do a `mvn clean install` of `backend/mr-api`, and then a `mvn clean install` of `backend/dacha-api`. The resulting
complete API is in `backend/dacha-api/target/final.yaml`.
- The `backend/dacha-api-java-server` module builds the `final.yaml` into Java classes.

**Edge** (`backend/edge-full`, `backend/edge-rest`, `backend/edge-common`):
- Client-facing API used by SDKs to retrieve feature states.
- Supports SSE (Server-Sent Events) for streaming and REST polling.
- OpenAPI spec is in the module `backend/edge-api`, but fragmented. Parts are in `backend/mr-api`, so a `mvn clean install` of `backend/mr-api`, and then a `mvn clean install` of `backend/edge-api`. The resulting
  complete API is in `backend/edge-api/target/final.yaml`. The actual Java classes 
are generated by `backend/edge-api-java-server`. 

**Eventing** (`backend/eventing-nats`, `backend/eventing-google-pubsub`, `backend/eventing-kinesis`, `backend/eventing-cloudevents`, `backend/eventing-kafka`):
- Pluggable messaging between MR and Dacha/Edge.
- CloudEvents is the base abstraction; NATS is the primary open-source transport.
- The details of how this operates is stored in `docs/machine-usage/cloudevents.md`.

**Security** (`backend/security-oauth`, `backend/security-saml`, `backend/security-common`):
- Pluggable auth: local password, OAuth2, SAML/SSO. Auth providers are registered via `AuthProviderCollection`.

### Backend Technology Stack

- **Language**: Kotlin (main) + Groovy (Spock tests)
- **HTTP server**: Grizzly + Jersey (JAX-RS)
- **Dependency injection**: HK2 (Jersey's DI container), using `AbstractBinder` pattern
- **ORM**: Ebean with query beans (type-safe queries via `QDb*` classes)
- **DB migrations**: Ebean migration scripts in `backend/mr-db-ebean/src/main/resources/dbmigration/`
- **Testing**: Spock (Groovy) for unit/integration tests
- **Build**: Maven with tiles (`tile.xml`) for shared build configuration
- **App bootstrap**: `bathe-booter` + `cd.connect` config framework

### Jersey Feature / DI Pattern

Applications are wired using JAX-RS `Feature` classes as modules. Each `Feature.configure(FeatureContext)` registers resources and uses `AbstractBinder` to bind interface→implementation pairs as singletons. For example:

```kotlin
// In ManagementRepositoryFeature.kt
context.register(PortfolioServiceDelegator::class.java)
context.register(object : AbstractBinder() {
  override fun configure() {
    bind(PortfolioResource::class.java).to(PortfolioServiceDelegate::class.java).`in`(Singleton::class.java)
  }
})
```

Application entry points (e.g., `party-server/Application.kt`) compose `Feature` instances into a `ResourceConfig` and start with `FeatureHubJerseyHost(config).start()`.

### API Generation

OpenAPI specs live in `backend/mr-api/` (YAML files). Maven plugins generate Java model classes and server stubs during build. Regenerate with:
```sh
cd backend && sh make-apis.sh
```
Published API versions live in `infra/api-bucket/files/` for external consumers (SDKs, docs). These files (the versioned yaml files and `releases.json`) are generated and committed by the release process only. Never generate, add, edit or bump them as part of a change: change the source yaml files in `backend/*-api/` instead.

### Admin Frontend

- **Flutter** web application in `admin-frontend/open_admin_app/`
- **Dart API client** in `admin-frontend/app_mr_layer/` (generated from MR OpenAPI spec)
- Uses `rxdart`, `bloc_provider` for state management
- Depends on `mrapi` (the app_mr_layer package) for all backend communication
- If a change makes Admin UI pages that are already open unsafe to use (for example, they would save an object back
  without a new field), raise the Admin UI level so they reload: see `docs/machine-usage/admin-ui-reload.md`

#### Code the SaaS front end must not contain

The SaaS admin app (`front_end/admin_app` in its own repository) is built from this package, so everything here ends up
in the SaaS build unless it is left out. Code the SaaS front end must not contain (today: anything that sets or changes
a password: invitation registration, first-run setup, the local sign-in and its password reset, and the edit-user
password reset) is always left out at compile time with the constant `saasBuild` from `lib/config/build_flavour.dart`,
which the SaaS build sets with `--dart-define=featurehub.saas=true`:

- Guard the place that makes the code reachable (the route definition, the button, the widget factory method) with
  `if (!saasBuild)`, `!saasBuild && ...` or `saasBuild ? throw UnsupportedError(...) : ...`. Because the condition is
  a constant, dart2js drops the guarded code and everything only it reaches; a runtime check (such as
  `identityProviders.hasLocal`) or a SaaS override of a `WidgetCreator`/`RouteCreator` method does not, since the
  open-source implementation stays reachable.
- Use this one flag for everything the SaaS build leaves out, never a second one, and extend the comment on
  `saasBuild` with what else it now excludes.
- Check it worked: build the SaaS app with `--dump-info` and confirm the excluded classes (and any packages only they
  use) no longer appear in `build/web/main.dart.js.info.json`.

### E2E Tests (adks/e2e-sdk)

- **TypeScript + Cucumber** (cucumber-js)
- Tests end-to-end SDK data flow: creates portfolio/app/environment/features via MR API, connects via SDK, verifies feature state delivery through the full MR → Dacha → Edge → SDK pipeline
- Feature files in `adks/e2e-sdk/features/`
- Step definitions in `adks/e2e-sdk/app/steps/`
- Uses `featurehub-javascript-node-sdk` linked locally

### Maven Module Organization

- `backend/tile-*`: Shared Maven build tile configuration (must be built first via `pom-first.xml`)
- `backend/composite-*`: Shared dependency BOM/composites
- `backend/mr-api`: OpenAPI specs + generated Java models
- `backend/mr-db-*`: Database layer (Ebean models, SQL implementations, APIs)
- `backend/mr-*`: MR server code, eventing, webhooks
- `backend/edge-*`: Edge server and APIs
- `backend/dacha*`: Cache layer
- `backend/eventing-*`: Messaging integrations
- `backend/security-*`: Auth providers
- `backend/party-server`: Combined all-in-one deployment
