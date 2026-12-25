# Session manager for Jahia

Session manager is a Jahia module that lists the HTTP sessions of the signed-in users. An
administrator can end one session, or all the sessions of a user.

Use it after an account compromise. Jahia has no screen that shows who is signed in. Jahia ends
the sessions of a user only as a side effect, when an administrator saves the user in the user
administration.

The module supports these controls of ISO/IEC 27001:2022, Annex A: 5.15 (access control) and 8.5
(secure authentication).

## Status

This is the status of the 1.0.1 release.

What is tested:

- 283 unit tests of the Java code.
- 58 unit tests of the administration page.
- A Docker-based Cypress suite of 3 specs and 28 tests: see [End-to-end tests](#end-to-end-tests).
  It covers the sessions, the permissions, cross-site requests and the administration page in a
  browser. It ran on Jahia 8.2.4.0-SNAPSHOT, on a cluster of one node.
- The SonarQube Quality Gate passes with no open issue.
- The code had three rounds of security review. The [CHANGELOG](CHANGELOG.md) describes the
  resulting behaviour.

What is not tested:

- The end-to-end suite runs on one node only. Only unit tests cover the behaviour between
  several cluster nodes.
- Only unit tests cover the generated name of a cluster node that has no server identifier.
- The end-to-end suite does not install the `distributed-sessions` module. Manual tests with
  its version 5.0.1 passed during development. They are older than the last changes to the
  cluster code.
- The module did not run on a production server.

The module is a community module, so it has no Jahia module signature.

## Requirements

- Jahia 8.2.3.11 or later.
- The modules `graphql-dxm-provider` and `app-shell` 4.1 or later. `app-shell` 4.1 loads the
  administration page, which is a Vite build.

The module works on a standalone server and on a cluster. It does not need the
`distributed-sessions` module, and it works with it.

## What the module does

- It lists the sessions of the signed-in users. Each line shows the user, the start time, the last
  activity, the address of the client, the browser and the cluster node.
- It ends one session.
- It ends all the sessions of a user, on every cluster node. This action also cancels the
  "remember me" cookies of the user.
- It posts a security event for each of these two actions: see [Security events](#security-events).

The module never shows, logs or sends a session ID. It shows a reference instead: the SHA-256 hash
of the session ID. Jahia writes the same hash in `jahia_access.log`, so you can match a line of the
page with the requests of that session.

## What the module does not do

- It does not cancel a personal API token.
- It does not block a request that sends a user name and a password, such as a request with HTTP
  basic authentication.
- It does not lock an account. To keep a user out, also lock the account or change its password.
- It does not list the sessions of the guest user.
- It does not set a session timeout or a limit on the number of sessions. A later version can add
  these limits.

## Install

1. Download `jahia-session-manager-1.0.1.jar` from the
   [1.0.1 release page](https://github.com/Jahia/jahia-session-manager/releases/tag/1_0_1).
2. In Jahia, open **Administration > Server > Modules and Extensions > Modules**.
3. Upload the JAR file that you downloaded in the first step.
4. Check that the module is started.

You can also build the module from source, as the section [Build](#build) describes. In that case,
upload `target/jahia-session-manager-<version>.jar` in the third step.

The list is empty at first. A session appears after the first request that its user sends once the
module is started.

## Use the administration page

Open **Administration > Server > Users and Roles > Sessions**.

- **Filter by user, address or node** keeps the sessions that contain your text in one of these.
- **End session** ends the session of the line.
- **End all sessions of the user** ends every session of that user. The button shows their number.
- **Refresh** reads the list again.

Each action asks for a confirmation. The page warns you when the action ends your own session.
The page has English and French texts.

A "remember me" cookie in the browser of a user signs the user in again at the next request. The
end of one session therefore does not sign that user out. Use **End all sessions of the user**,
which cancels the cookie.

## Permission

The module adds the permission `sessionManagerAdmin` and the server role
`session-manager-administrator`. The role gives this permission and the access to the
administration.

Each field of the GraphQL API requires `sessionManagerAdmin`. The `root` user has every permission.
Give the role to each other administrator who needs the page.

The role `server-administrator` of Jahia does not give `sessionManagerAdmin`. A server administrator
who is not `root` gets "Permission denied" from the API until a person gives the role of the module.

The module ships an API authorization file,
`org.jahia.bundles.api.authorization-jahia-session-manager.yml`. It opens the GraphQL API of the
module to the users who have `sessionManagerAdmin`. Its first line,
`# default configuration - won't be overridden`, keeps your changes to the file.

Only `root` can end a session of `root`, or all the sessions of `root`. For another administrator,
both mutations return the status `FORBIDDEN`. No session ends, and the module posts a security event
with the outcome `failure`. The module applies this rule in its service, not only in the GraphQL
API.

For this rule, the module reads the node of the user in the repository. A user that no longer
exists is not `root`. An administrator can still end each session of a deleted user with
`terminateSession`. The mutation `terminateUserSessions` returns `NOT_FOUND` for that user.

When the repository cannot answer, the module does not know whether the user is `root`. It then
ends no session and returns the status `FAILED`, not `FORBIDDEN`. The security event has the
outcome `failure`, and its detail gives the cause. The mutation `terminateUserSessions` first looks
up the user. When that lookup also fails, the mutation returns `NOT_FOUND` and ends no session.

The module takes a request that has the real-user attribute of the `jahia-sudo` module for an
elevated request. An elevated request never has the right of `root`, whatever the attribute holds.
The attribute can hold a name only, and a name does not prove that the real user is `root`. The
module therefore refuses an elevated request that names a session of `root`. This rule depends on
the name of the attribute: see [Security events](#security-events).

The module has no check of its own against a cross-site request. Jahia refuses a GraphQL request
that comes from another origin, before the module runs. The tests send such requests with the cookie
of an administrator, and no session ends.

## GraphQL API

The module adds one field to `Query` and one field to `Mutation`, both named `sessionManager`.

```graphql
query {
  sessionManager {
    status { node clusterWide distributedSessions truncated }
    sessions(user: "ali") {
      ref username userKey creationTime lastAccessTime maxInactiveSeconds
      sourceIp userAgent node current
    }
  }
}

mutation {
  sessionManager {
    terminateSession(ref: "<reference of the session>") { status count }
  }
}

mutation {
  sessionManager {
    terminateUserSessions(userKey: "/users/ab/cd/ef/alice") { status count }
  }
}
```

The argument `user` of `sessions` is optional. It keeps the users whose name contains the text,
without regard to case. A `ref` that is not 64 lower-case hexadecimal characters gives a GraphQL
error. So does a `userKey` that does not start with `/` or has more than 1,024 characters.

A mutation returns one of these values in `status`:

| Status | Meaning |
|---|---|
| `TERMINATED` | The node ended the sessions, or Jahia now refuses them. |
| `REQUESTED` | Another node holds the session, and the module sent the request to the cluster. |
| `PARTIAL` | The module ended the sessions that it knows, but Jahia could not change the user node. |
| `NOT_FOUND` | No session or no user matches. |
| `FORBIDDEN` | The sessions are those of `root`, and the administrator is not `root`. No session ended. |
| `FAILED` | The server could not end the sessions, or it could not check whether the user is `root`. The server log gives the cause. |

When the module cannot check whether the user is `root`, no session ends and `count` is 0: see
[Permission](#permission).

In cluster mode, the end of all the sessions of a user returns `FAILED` in one more case. The module
could not change the user node, and it could not send the request to the other nodes. The sessions
of the other nodes then stay valid.

The field `truncated` of `status` is `true` when the node that answers reached the limit of its
list: see [Cluster](#cluster).

## How it works

### The list

A servlet filter records each request of a signed-in user: the user, the address of the client and
the user agent. A session listener removes a session from the list when the session ends.

The address is the address that the servlet container gives. The module does not read the
`X-Forwarded-For` header, because any client can send it. Behind a reverse proxy, configure the
`RemoteIpValve` of Tomcat so that the container gives the address of the client.

The user agent comes from the client, so it is a hint and not a proof.

### The end of one session

- On a server without `distributed-sessions`, the module invalidates the session object.
- With `distributed-sessions`, the module asks the service of that module to remove the session
  from the shared store.

Each node also keeps the reference of an ended session, with the creation time of that session.
The servlet filter invalidates a session with that reference before the request runs, and before
the Jahia core reads the user of the session. This check covers two cases: a request that was in progress when the session ended, and a node that did not
record the session yet.

The filter compares the creation time of the session with the creation time that the node kept. A
later creation time means a new session that a store gave the same ID, and the filter accepts it.
The filter compares no time of one node with the clock of another node.

A node keeps a reference for the longer of 24 hours and the timeout of the session. The time starts
again each time the node sees the session, so a session that stays in use stays refused. The upper
limit is 30 days, which is also the time for a session with no timeout.

A node keeps 100,000 references at most. Above this limit, the node drops the reference that it saw
least recently, and it writes a warning in its log. A node sees a reference when the session ends,
and at each request with that session. The reference of a session that a client still uses is
therefore the last one to go.

A node keeps these references in memory. It loses them when it restarts, and when a person deploys
the module again.

If the filter cannot invalidate a session that an administrator ended, the request does not run.
The filter answers with the HTTP status 503, because the request would run as the user of that
session. A fault of the check itself does not stop a request: the filter then does not know that
the session ended.

The filter gives this answer to each request with that session, until one of these events:

- The session is invalidated. The filter tries again at each request, and the container
  invalidates a session at its timeout.
- The browser no longer sends the cookie of the session. The filter does not remove this cookie.
- The node restarts, or a person deploys the module again.
- The node drops the reference of the session, at the end of its time or above the limit of the list.

After the last two events, the node no longer refuses the session. A session that still exists can
then work again.

When the response is already committed, the filter cannot send the status 503. It stops the
request, and it writes a warning in the log.

The servlet filter has the order -3.5. It runs after the session filters of `distributed-sessions`,
and before each filter of the Jahia core that reads the user of a session:

- the filter that checks the access to the URLs of the platform, such as the tools, at the order -3;
- the filter that signs the user in, at the order -1.

A request with an ended session therefore runs as the guest user on every URL.

### The end of all the sessions of a user

The module writes the current time in the property `j:invalidateSessionTime` of the user node. The
Jahia core refuses a session that started before that time, on every node, at the next request of
the session. The module also removes the key of the "remember me" cookie, and it ends the sessions
that it knows.

The module makes both changes in the default workspace and in the live workspace. Jahia reads the
user node in the live workspace first. The module makes them with the rights of the system, so the
administrator needs no right on the user node. The security event names the administrator.

In cluster mode, the module also sends a request to every node. A node that gets the request ends
each session of the user that it holds at that moment. It compares no time, so a difference between
the clocks of two nodes does not spare a session. A user who signs in again before a node gets the
request must sign in once more.

The check of the Jahia core still compares two times. One node writes the first time in the user
node. The second time is the creation time of a session, which can come from another node.
Synchronize the clocks of the cluster nodes, for example with NTP. Without that, the Jahia core can
accept a recent session that the module does not know.

A user of an external provider, such as LDAP, can have a read-only node. The module then ends the
sessions that it knows and returns the status `PARTIAL`. When it knows no session of the user, it
returns `FAILED`. A session that the module does not know
stays valid, and so does a "remember me" cookie: lock the account in the external provider. The
security event has the outcome `failure` with the cause.

### Cluster

In cluster mode, Jahia registers its Hazelcast instance as an OSGi service. The module uses it for
two things:

- a shared map of the sessions, so that the page of one node lists the sessions of every node,
- a topic that carries the request to end a session to the node that holds it.

The page shows each node by its cluster identifier, the value of `cluster.node.serverId`.

Each node needs an identifier of its own. A node takes a cluster message that has its own name for
its own message, and it posts no security event for that message. When cluster mode is active and
`cluster.node.serverId` has no value, the node uses a generated name, such as `unnamed-3f9a1c2b`.
The node writes one warning in its log when the module starts. The generated name changes each time
the module starts, so set the property on each node.

A node publishes a session when the session starts, and then once each minute while the session is
active. The last activity of a session of another node can therefore be one minute late. A session
with no timeout leaves the shared map after 24 hours without a request.

A cluster fault does not stop a request or an action. The module ends the sessions of its own
node, and the security event states what the module could not do. During the fault, the list
covers one node only.

A node records 200,000 sessions at most. At this limit, the node does not list a new session, and an
administrator cannot end that session by its reference. The node writes a warning in its log, once
every 10 minutes at most. The field `truncated` of the GraphQL status is then `true` for that node,
and the administration page shows a warning.

The module trusts the cluster. A program that can reach the Hazelcast port of a node can write in the
shared map and send a request to end sessions. Open the Hazelcast port to the cluster nodes only,
for example with a firewall. The module limits what a wrong value can do:

- It ignores an entry of the shared map whose key is not the reference of its session.
- It ignores a message that does not have the exact fields of its type, and it does not log the text.
- It marks each security event that a node posts because of a message: see
  [Security events](#security-events).

On a standalone server, Jahia does not export the Hazelcast packages. The import of the module is
optional, and the list then covers that server only. The page states which case applies.

## Security events

The module posts each event on the OSGi event bus, with `EventAdmin.postEvent`. The topic is
`org/jahia/community/security/audit/<EVENT_TYPE>`. A module that keeps a security log can register
an `EventHandler` for it. Without such a module, the event is lost and no error occurs. The module
also writes each event in the Jahia log, at the `INFO` level.

A log line has the event type, then each property as `name="value"`. The order is always the order
of the table below.

In each value, the module replaces these characters with a space: the control characters of
Unicode, its format characters, and its line and paragraph separators. The right-to-left override
is one of the format characters. The module does this for the log line and for the event. In a log
line, the module also writes a backslash before a quote or a backslash. A value therefore cannot
add a property, start a line or change the order of the text on a screen.

| Event type | When |
|---|---|
| `SESSION_TERMINATED` | An administrator ends one session, or asks for a session that does not exist or that the module refuses. A request to end one session is refused. |
| `USER_SESSIONS_TERMINATED` | An administrator ends all the sessions of a user, or names a user that does not exist or that the module refuses. A request to end the sessions of a user is refused. |

### Refused requests

Each request to end sessions posts an event, also when it ends nothing. The outcome is then
`failure`, and the detail gives the cause:

| Cause | Detail | Target in the event |
|---|---|---|
| No session has the reference, or no user has the key. | `no session has this reference`, or `no user has this key` | `sessionRef`, or `path` |
| The user is `root` and the administrator is not, or the module could not check the user. | `only root can end a session of root`, or `the module could not check whether the user is root` | `target`, `path`, and `sessionRef` for one session |
| The value is not a session reference or a user key. | `the session reference is not valid: <size>`, or `the user key is not valid: <size>` | None. The event gives the size of the value, and not the value. |
| The platform refuses the caller. | `the platform refused the caller` | `sessionRef` when the value is a session reference, or `path` when the value is the path of a user |

The platform refuses a caller who does not hold the permission of the module. The platform also
refuses a request whose API scope does not give the module. The platform takes that decision
before the module runs, and the module posts one event for each action of the request. In the
event, `actor` is the caller, and `actor` is `guest` for a caller who is not signed in.

The module limits these events, so that refused requests cannot fill the log:

| Caller | Events in a minute for one caller | Events in a minute for all the callers |
|---|---|---|
| A signed-in user, from every address | 5 | 60 |
| An address with no signed-in user | 5 | 30 |

The two groups have separate limits, so the requests of one group do not hide the requests of the
other. The detail of the last event states that the module posts no other refusal for up to one
minute. The detail of the next event gives the number of refusals that the module did not post.

When the session manager is not started, the module posts no event. It writes a line in the Jahia
log, at the `WARN` level, with the name and the address of the caller.

When another node holds the session, the module posts two `SESSION_TERMINATED` events:

1. The node of the administrator posts the first event when it sends the request. Its outcome is
   `requested`, and not `success`, because the session is not ended yet.
2. The node that the shared list names for the session posts the second event, with the result. The
   outcome is `success` or `failure`.

The second event has the outcome `failure` when its node does not hold the session. The detail then
states that the node refuses the session at its next request. Without a second event, the request
did not reach the node: the session is not confirmed as ended.

The second event has the name and the path of the administrator, and the property `relayed`. It has
no `sourceIp` and no `effectiveUser`.

Two nodes can hold the same session, for example with the `distributed-sessions` module. A node that
ends a session because of a message of another node always posts an event with the property
`relayed`. The outcome is `success`, or `failure` when the node cannot remove a session.

- After a request to end a session, each node that held the session ends it and posts a
  `SESSION_TERMINATED` event. The event has the name and the path of the administrator. On a node
  that the request does not name, the detail gives the node that the request names.
- When an administrator ends a session on the node that holds it, that node tells the other nodes.
  Each other node that also held the session ends it and posts a `SESSION_TERMINATED` event. This
  event has no `actor` and no `actorPath`, because the message does not name the administrator. Its
  detail names the node that sent the message, and the event of that node has the administrator.
- When an administrator ends all the sessions of a user, each other node ends its own sessions of
  that user. Each node that held at least one of them posts a `USER_SESSIONS_TERMINATED` event. The
  event has the name and the path of the administrator, and its `count` is the number of sessions
  that the node held.

A node that held no session posts no event for a message. The only exception is the failure of the
node that a request names, described above. The last two messages name the node that sent them. A
node posts no event with `relayed` for a message that names it as the sender. Its own event already
covers that action.

Every property is a string. A property with no value is absent.

| Property | Content |
|---|---|
| `actor` | The name of the administrator. For a refused request, the name of the caller. |
| `actorPath` | The JCR path of the administrator. It tells apart two users with the same name. |
| `effectiveUser` | The account that an elevated request runs as. It is absent when the request has no elevation. |
| `relayed` | `true` when the node acted on a cluster message, and not on a request. `actor` and `actorPath` then come from the message, or they are absent. |
| `sourceIp` | The address of the administrator, or of the caller of a refused request. |
| `target` | The name of the user whose sessions end. |
| `path` | The JCR path of that user. |
| `sessionRef` | The reference of the session, for `SESSION_TERMINATED` only. |
| `count` | The number of known sessions, for `USER_SESSIONS_TERMINATED` only. With `relayed`, the number of sessions that the node held. |
| `outcome` | `success`, `requested` or `failure`. |
| `detail` | The cause of a failure, or what the module could not do. |
| `reason` | `admin`. |
| `node` | The cluster node that posted the event. |
| `timestamp` | The time of the action, in ISO 8601 format, UTC. |

The outcome `requested` means that the node sent the request to the node that holds the session. A
later event gives the result.

A node cannot prove the `actor` of an event that has `relayed`. The value comes from a message of
the cluster, which the module trusts: see [Cluster](#cluster).

During an elevation of the `jahia-sudo` module, `actor` is the real user. The module reads the real
user from the request attribute `org.jahia.community.sudo.realUser`. The property `actorPath` is
absent when `jahia-sudo` gives the name of the real user only.

Each request that has this attribute has the property `effectiveUser`, also when both names are the
same. If the attribute holds neither a user nor a name, `actor` and `actorPath` are those of the
elevated account.

The name of the attribute is internal to `jahia-sudo`. If it changes, the module no longer sees the
elevation. Then `actor` holds the elevated account, and a request that is elevated to `root` has the
right of `root`.

## Build

Build with a JDK 17 and Maven:

```bash
JAVA_HOME=/path/to/jdk-17 mvn clean install
```

The build installs Node.js and Yarn in the project folder, and it builds the administration page
with Vite.

The jar holds the files that the server serves. The build keeps the other files of the Vite build
out of it: the source maps, the SBOM and the build manifests. It also removes the manifest header
`Jahia-Source-Folders`, which holds the path of the build folder. The `verify` phase fails when the
jar holds one of these. The build copies the SBOM of the page to `target/javascript-bom.json`.

Jahia uses the header `Jahia-Source-Folders` to reload the sources of a module on a development
server. The profile `source-folders` keeps the header, for a local build only:

```bash
JAVA_HOME=/path/to/jdk-17 mvn clean install -Psource-folders
```

These commands run the checks of the page alone:

```bash
yarn install
yarn lint
yarn test
yarn build
```

## End-to-end tests

The folder `tests/` holds a Cypress suite that runs against a Jahia in Docker. The suite uses the
`@jahia/cypress` harness, as the other Jahia modules do.

| Spec | What the spec checks |
| -- | -- |
| `01-sessions.cy.ts` | The list, the end of one session, the end of all the sessions of a user, and the changes on the user node. |
| `02-permissions.cy.ts` | Who can use the API, who can end a session of `root`, and the answer to a cross-site request. |
| `03-adminPage.cy.ts` | The administration page, in a browser. |

The three specs hold 8, 12 and 7 tests. The administrator of the tests has the role of the module
and no other role, because a test as `root` proves nothing about a permission. The `root` user
creates and deletes the test users. It also takes part in the tests about the sessions of `root`.

Build the module first, then run the suite:

```bash
cd tests
cp .env.example .env    # then set JAHIA_IMAGE, and the host ports if 8080 is in use
bash ci.build.sh        # builds the image of the tests, and copies the module into artifacts/
bash ci.startup.sh      # starts Jahia, installs the module and runs the specs
docker cp "cypress:/home/jahians/results" .    # copies the results out of the container
```

The script `ci.build.sh` copies the `-SNAPSHOT` JAR from `target/`, and no other JAR.

`ci.startup.sh` needs a Jahia license. It reads the variable `JAHIA_LICENSE`, which holds the
license in base64, or the file `/tmp/license.xml`.

Docker publishes the HTTP port and the debug port of the test Jahia on `127.0.0.1` only. The image of
the tests does not contain the file `.env`. The plugin of `@jahia/cypress` prints the password of
`root` in the output of Cypress. Use a password that serves for these tests only.

The Compose project of the harness has the name `jahia-session-manager-tests`. Its containers keep
the names `jahia` and `cypress`. Only one harness with these container names can run on a machine at
a time. The run stops with a name conflict if another one is up.

To run the specs from the host against a Jahia that already runs, set `JAHIA_URL` and
`SUPER_USER_PASSWORD`, then run `yarn e2e:ci`.

## License

MIT. See [LICENSE.txt](LICENSE.txt).
