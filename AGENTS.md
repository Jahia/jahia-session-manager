# Guide for coding agents and new developers

## What the module is

Session manager is a Jahia 8.2 OSGi module. It lists the HTTP sessions of the signed-in users. An
administrator can end one session, or all the sessions of a user, on one server or on a cluster.
The [README](README.md) describes the behaviour and the limits.

## Folders

All Java paths start at `src/main/java/org/jahia/community/sessionmanager/`.

| Path | Content |
|---|---|
| `SessionTrackingFilter`, `SessionEndListener` | They record the requests and remove ended sessions. |
| `SessionManagerService` | It builds the `SessionManager` of the node and gives the node its name. |
| `core/` | The session list, the end of sessions, the ended references and the user node. |
| `cluster/` | The Hazelcast map and topic, and the format of the cluster messages. |
| `graphql/` | The GraphQL API and the permission checks. |
| `audit/` | The security events and their log line. |
| `src/test/java/` | The Java unit tests. |
| `src/javascript/SessionManager/` | The React administration page and its Vitest tests. |
| `src/main/resources/javascript/locales/` | The texts of the page, `en.json` and `fr.json`. |
| `src/main/import/` | The permission and the role. |
| `src/main/resources/META-INF/configurations/` | The API authorization file. |
| `tests/` | The Cypress suite, with its own `package.json`. |
| `.github/workflows/on-merge.yml` | The build and the upload of the bill of materials. |

`src/main/resources/javascript/apps/` is the output of the Vite build. Git ignores it.

## Build and test

Build with JDK 17 and Maven. A newer default JDK fails the build, so set `JAVA_HOME` to a JDK 17.

```bash
mvn clean install
```

The Maven build installs Node.js in the project folder. It runs Yarn through Corepack, builds the
page, and runs the Java tests and the page tests with coverage.

The page alone:

```bash
yarn install
yarn lint
yarn test
yarn test:coverage
yarn build
```

The end-to-end suite needs Docker, a Jahia license and a built module. Read the section
"End-to-end tests" of the README before the first run.

```bash
cd tests
cp .env.example .env    # first run only, then set JAHIA_IMAGE
./ci.build.sh && ./ci.startup.sh
docker cp "cypress:/home/jahians/results" .
```

`ci.build.sh` copies only the `-SNAPSHOT` JAR from `target/`.

## Rules that the code must keep

- Never log, return, show or send to another node a session ID. Use `SessionRefs.refOf`, the
  SHA-256 reference.
- Log the class of an exception, not its message, when the message can hold a session ID.
- Put every GraphQL operation under the one `sessionManager` field of `Query` or of `Mutation`.
- Require the permission `sessionManagerAdmin` on every operation.
- List each new GraphQL type in the API authorization file.
- Keep the first line of that file: `# default configuration - won't be overridden`.
- Only `root` ends a session of `root`. When the module cannot check the user, it ends nothing.
- Apply the `root` rule in the service, not only in the GraphQL API.
- Post an audit event for every request to end sessions, also when the request fails. The platform
  refuses a caller without the permission before it calls the module: `graphql/RefusalEvents` posts
  that event. Never put a value that has no valid form in an event.
- Keep the order of the servlet filter under the order of every core filter that reads the user of
  a session.
- Keep the files of the front-end build out of the jar: the `verify` phase checks the jar.
- Quote and escape each value in the log line. Remove the control and format characters.
- Parse cluster messages strictly. Never log the text of a message.
- A fault of the module must not stop a request. The one exception is an ended session that the
  filter cannot invalidate: the filter answers 503.
- Write the user node with no current user on the thread: see `core/SystemWork`.
- Add each UI text to `en.json` and `fr.json`.
- Give each plural text four keys: `key`, `key_plural`, `key_one` and `key_other`. The app-shell
  versions 4 and 5 read different keys.
- Keep the page at WCAG 2.2 level AAA.

## Traps that cost time

- A test mock must not be stricter than the real Jahia class. Jahia can return `null` or `false`
  where a mock throws.
- The Jahia license limits the number of signed-in users. Each Cypress spec must end the sessions
  that it opens.
- The harness uses the container names `jahia` and `cypress`. Only one such harness can run on a
  machine at a time.
- Keep the bill of materials of the page in CycloneDX 1.4 (`vite.config.js`). The on-merge
  workflow cannot read version 1.6.
- The end-to-end suite runs one cluster node. Test behaviour between nodes with unit tests, for
  example with `core/FakeCluster` in the test sources.

## Conventions

- Use conventional commits, and sign each commit: `git commit -S -s`.
- Open a pull request for every change to `main`.
- Name a release tag `X_X_X`, for example `1_0_0`.
- The SonarQube Quality Gate must pass. The project key is in `pom.xml`.
- Keep the test coverage at 80% or more.
- Update `CHANGELOG.md` with each change.
- Write documents in plain technical English.
