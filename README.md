# Session manager for Jahia

Session manager is a Jahia module that lists the HTTP sessions of the signed-in users. An
administrator can end one session, or all the sessions of a user.

Use it after an account compromise. Jahia has no screen that shows who is signed in. Jahia ends
the sessions of a user only as a side effect, when an administrator saves the user in the user
administration.

The module supports these controls of ISO/IEC 27001:2022, Annex A: 5.15 (access control) and 8.5
(secure authentication).

## Status

The version is `1.0.0-SNAPSHOT`. It is not ready for a production server.

- The unit tests of the Java code and of the administration page pass.
- A test of the GraphQL API passed on a standalone Jahia 8.2 snapshot.
- The same test passed on a cluster of one processing node and one browsing node.
- The cluster test also passed with the `distributed-sessions` module 5.0.1, with one session
  that both nodes served.
- The tests ran by hand, with scripts. The module has no automated end-to-end test yet.
- The administration page was not yet tested in a browser.
- The module had one automated security review of its code, and no external audit.
- The module is a community module, so it has no Jahia module signature.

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

1. Build the module: see [Build](#build).
2. In Jahia, open **Administration > Server > Modules and Extensions > Modules**.
3. Upload `target/jahia-session-manager-1.0.0-SNAPSHOT.jar`.
4. Check that the module is started.

The list is empty at first. A session appears after the first request that its user sends once the
module is started.

## Use the administration page

Open **Administration > Server > Users and Roles > Sessions**.

- **Filter** keeps the sessions whose user name, address or node contains your text.
- **End session** ends the session of the line.
- **End all sessions of the user** ends every session of that user.
- **Refresh** reads the list again.

Each action asks for a confirmation. The page warns you when the action ends your own session.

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

The module has no check of its own against a cross-site request. Jahia refuses a GraphQL request
that comes from another origin, before the module runs. The tests send such requests with the cookie
of an administrator, and no session ends.

## GraphQL API

The module adds one field to `Query` and one field to `Mutation`, both named `sessionManager`.

```graphql
query {
  sessionManager {
    status { node clusterWide distributedSessions }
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

A mutation returns one of these values in `status`:

| Status | Meaning |
|---|---|
| `TERMINATED` | The node ended the sessions, or Jahia now refuses them. |
| `REQUESTED` | Another node holds the session, and the module sent the request to the cluster. |
| `PARTIAL` | The module ended the sessions that it knows, but Jahia could not change the user node. |
| `NOT_FOUND` | No session or no user matches. |
| `FAILED` | The server could not end the sessions. The server log gives the cause. |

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

Each node also keeps the reference of an ended session for 24 hours. The servlet filter
invalidates a session with that reference before the request runs, if the session started before
its end. This check covers two cases: a request that was in progress when the session ended, and a
node that did not record the session yet. A node loses these references when it restarts.

The servlet filter has the order -1.5. It runs after the session filters of `distributed-sessions`
and before the filter of the Jahia core that signs the user in. A request with an ended session
therefore runs as the guest user.

### The end of all the sessions of a user

The module writes the current time in the property `j:invalidateSessionTime` of the user node. The
Jahia core refuses a session that started before that time, on every node, at the next request of
the session. The module also removes the key of the "remember me" cookie, and it ends the sessions
that it knows.

A user of an external provider, such as LDAP, can have a read-only node. The module then ends the
sessions that it knows and returns the status `PARTIAL`. A session that the module does not know
stays valid, and so does a "remember me" cookie: lock the account in the external provider. The
security event has the outcome `failure` with the cause.

### Cluster

In cluster mode, Jahia registers its Hazelcast instance as an OSGi service. The module uses it for
two things:

- a shared map of the sessions, so that the page of one node lists the sessions of every node,
- a topic that carries the request to end a session to the node that holds it.

The page shows each node by its cluster identifier, the value of `cluster.node.serverId`.

A node publishes a session when the session starts, and then once each minute while the session is
active. The last activity of a session of another node can therefore be one minute late.

A cluster fault does not stop a request or an action. The module ends the sessions of its own
node, and the security event states what the module could not do. During the fault, the list
covers one node only.

A node records 200,000 sessions at most. Above this limit, the node does not list a new session.

On a standalone server, Jahia does not export the Hazelcast packages. The import of the module is
optional, and the list then covers that server only. The page states which case applies.

## Security events

The module posts each event on the OSGi event bus, with `EventAdmin.postEvent`. The topic is
`org/jahia/community/security/audit/<EVENT_TYPE>`. A module that keeps a security log can register
an `EventHandler` for it. Without such a module, the event is lost and no error occurs. The module
also writes each event in the Jahia log, at the `INFO` level.

| Event type | When |
|---|---|
| `SESSION_TERMINATED` | An administrator ends one session, or asks for a session that does not exist. |
| `USER_SESSIONS_TERMINATED` | An administrator ends all the sessions of a user, or names a user that does not exist. |

When another node holds the session, the module posts two `SESSION_TERMINATED` events. The node
of the administrator posts the first event when it sends the request. The node that holds the
session posts the second event with the result. The second event has the name of the
administrator, and no `sourceIp` and no `effectiveUser`.

Every property is a string. A property with no value is absent.

| Property | Content |
|---|---|
| `actor` | The name of the administrator. |
| `effectiveUser` | The account that the request runs as, when it is not the `actor`. |
| `target` | The name of the user whose sessions end. |
| `path` | The JCR path of that user. |
| `sourceIp` | The address of the administrator. |
| `outcome` | `success` or `failure`. |
| `detail` | The cause of a failure, or what the module could not do. |
| `timestamp` | The time of the action, in ISO 8601 format, UTC. |
| `node` | The cluster node that posted the event. |
| `sessionRef` | The reference of the session, for `SESSION_TERMINATED` only. |
| `reason` | `admin`. |
| `count` | The number of known sessions, for `USER_SESSIONS_TERMINATED` only. |

During an elevation of the `jahia-sudo` module, `actor` is the real user. The module reads the real
user from the request attribute `org.jahia.community.sudo.realUser`. That name is internal to
`jahia-sudo`. If it changes, `actor` holds the elevated account.

## Build

Build with a JDK 17 and Maven:

```bash
JAVA_HOME=/path/to/jdk-17 mvn clean install
```

The build installs Node.js and Yarn in the project folder, and it builds the administration page
with Vite. These commands run the checks of the page alone:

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
| `01-sessions.cy.ts` | The list, the end of one session and the end of all the sessions of a user. |
| `02-permissions.cy.ts` | Who can use the API, and the answer to a cross-site request. |
| `03-adminPage.cy.ts` | The administration page, in a browser. |

The administrator of the tests has the role of the module and no other role. The `root` user only
creates the test users, because a test as `root` proves nothing about a permission.

Build the module first, then run the suite:

```bash
cd tests
cp .env.example .env    # then set JAHIA_IMAGE, and the host ports if 8080 is in use
bash ci.build.sh        # builds the image of the tests, and copies the module into artifacts/
bash ci.startup.sh      # starts Jahia, installs the module and runs the specs
```

`ci.startup.sh` needs a Jahia license. It reads the variable `JAHIA_LICENSE`, which holds the
license in base64, or the file `/tmp/license.xml`.

To run the specs from the host against a Jahia that already runs, set `JAHIA_URL` and
`SUPER_USER_PASSWORD`, then run `yarn e2e:ci`.

## License

MIT. See [LICENSE.txt](LICENSE.txt).
