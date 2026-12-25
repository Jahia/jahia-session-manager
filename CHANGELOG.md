# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.1] - 2026-12-25

### Added

- **Security events for refused requests.** A request to end sessions posts an event when its
  value is not a session reference or a user key. It also posts one when the platform refuses the
  caller, for example a caller who does not hold the permission of the module. The module limits
  the events of refused callers to 5 in a minute for one caller. The README lists each case and
  each limit.

### Changed

- **The servlet filter has the order -3.5.** It runs before each filter of the Jahia core that
  reads the user of a session. A request with an ended session runs as the guest user on every URL.
- **The jar holds the files that the server serves.** The source maps, the SBOM and the manifests
  of the Vite build stay out of it, and its manifest has no `Jahia-Source-Folders` header. The
  profile `source-folders` keeps that header for a development server.

## [1.0.0] - 2026-12-24

First release. It requires Jahia 8.2.3.11 or later, with `graphql-dxm-provider` and `app-shell`
4.1 or later.

### Added

- **The list of the sessions of the signed-in users.** Each line shows the user, the start time,
  the last activity, the address of the client, the browser and the cluster node. The list covers
  every node of a cluster.
- **The end of one session, and of all the sessions of a user.** The second action also cancels
  the "remember me" cookies of the user, and it works on every cluster node. A read-only user node
  limits this action to the sessions that the module knows.
- **An administration page**, in **Administration > Server > Users and Roles > Sessions**, built
  with Vite, with English and French texts.
- **A GraphQL API** under the field `sessionManager` of `Query` and of `Mutation`. The field
  `truncated` of the status is `true` when the node reached the limit of its session list. The
  node then writes a warning in its log, and the administration page shows one.
- **The permission `sessionManagerAdmin`** and the server role `session-manager-administrator`.
- **Security events** on the OSGi event bus: `SESSION_TERMINATED` and `USER_SESSIONS_TERMINATED`.
- **A Cypress suite** in `tests/`, which runs against a Jahia in Docker. It checks the API, the
  permissions, the answer to a cross-site request and the administration page in a browser.

### Security

- **The module never shows or logs a session ID.** It uses the SHA-256 hash of the ID as the
  reference of the session.
- **Only `root` can end a session of `root`.** For another administrator, both mutations return the
  status `FORBIDDEN`, and the module posts a security event with the outcome `failure`.
- **The module ends no session when it cannot check whether a user is `root`.** It reads the node
  of the user in the repository, and after a fault it returns `FAILED`, not `FORBIDDEN`. When the
  lookup of the user also fails, `terminateUserSessions` returns `NOT_FOUND`.
- **An elevated request of the `jahia-sudo` module never has the right of `root`.** The module
  takes each request that has the real-user attribute for an elevated request, whatever the value.
- **A request with an ended session does not run when the session cannot be invalidated.** The
  servlet filter answers with the HTTP status 503. On a response that is already committed, the
  filter sends no status and still stops the request.
- **A security event tells a request apart from a result.** The event of a request to another node
  has the outcome `requested`. The node that the shared list names posts the result, also when it
  does not hold the session.
- **A node that cannot end a session of a user at the request of another node posts a failure
  event.** In cluster mode, the mutation returns `FAILED` when the module could neither change the
  user node nor send the request to the other nodes.
- **A node that ends a session because of a message of another node posts an event** with the
  property `relayed`. The event has no `actor` when the message does not name the administrator.
- **Security events have the property `actorPath`**, the JCR path of the administrator.
- **The log line of a security event has a fixed order and quoted values.** A value cannot add a
  property or start a line.
- **The values of a security event keep no control character and no format character of Unicode.**
  The module replaces each of them with a space, in the log line and in the event.
- **A cluster node that has no `cluster.node.serverId` gets a generated name**, and writes one
  warning in its log.
- **A node compares no time of another node when it ends sessions for a message.** The check of
  the Jahia core does compare two times, so synchronize the clocks of the cluster nodes.
- **A node keeps the reference of an ended session for the longer of 24 hours and the timeout of
  the session.** The time starts again each time the node sees the session. The upper limit is 30
  days, and the list holds 100,000 references at most. Above this limit, the node drops the
  reference that it saw least recently.
- **The messages between cluster nodes have a strict format.** Each field is in Base64, and a node
  ignores a message that is not valid. A node also ignores an entry of the shared map whose key is
  not the reference of its session.
- **The test harness publishes its ports on `127.0.0.1` only.** The image of the tests leaves out
  `.env`, and `ci.startup.sh` does not print the password of `root`. The plugin of `@jahia/cypress`
  still prints it in the output of Cypress.
