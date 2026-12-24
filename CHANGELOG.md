# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0-SNAPSHOT] - Unreleased

### Added

- **The list of the sessions of the signed-in users.** Each line shows the user, the start time,
  the last activity, the address of the client, the browser and the cluster node. The list covers
  every node of a cluster.
- **The end of one session, and of all the sessions of a user.** The second action also cancels
  the "remember me" cookies of the user, and it works on every cluster node.
- **An administration page**, in **Administration > Server > Users and Roles > Sessions**, built
  with Vite. It requires app-shell 4.1.
- **A GraphQL API** under the field `sessionManager` of `Query` and of `Mutation`.
- **The permission `sessionManagerAdmin`** and the server role `session-manager-administrator`.
- **Security events** on the OSGi event bus: `SESSION_TERMINATED` and `USER_SESSIONS_TERMINATED`.
- **A Cypress suite** in `tests/`, which runs against a Jahia in Docker. It checks the API, the
  permissions, the answer to a cross-site request and the administration page in a browser.

### Security

- **Only `root` can end a session of `root`.** For another administrator, both mutations return the
  new status `FORBIDDEN`, and the module posts a security event with the outcome `failure`.
- **The module ends no session when it cannot check whether a user is `root`.** It reads the node
  of the user in the repository. After a fault of the repository, both mutations return `FAILED`,
  not `FORBIDDEN`. A deleted user is not `root`.
- **An elevated request of the `jahia-sudo` module never has the right of `root`.** The module
  takes each request that has the real-user attribute for an elevated request, whatever the value.
- **A request with an ended session does not run when the session cannot be invalidated.** The
  servlet filter answers with the HTTP status 503. Before, the request ran as the user of the session.
  On a response that is already committed, the filter sends no status and still stops the request.
- **A security event tells a request apart from a result.** The event of a request to another node
  has the outcome `requested`. The node that the shared list names posts the result, also when it
  does not hold the session.
- **A node that cannot end a session of a user at the request of another node posts a failure
  event.** In cluster mode, the mutation returns `FAILED` when the module could neither change the
  user node nor send the request to the other nodes.
- **A node that ends a session because of a message of another node always posts an event.** The
  event has the property `relayed`. It has no `actor` when the message does not name the administrator.
- **A cluster node that has no `cluster.node.serverId` gets a name of its own.** The module generates
  the name and writes one warning in the log. Two nodes with the same name post no `relayed` event
  for the messages of each other.
- **The end of the sessions of a user no longer depends on the clocks of two nodes.** A node ends
  each session of the user that it holds when it gets the request. The list of the ended sessions
  compares creation times only.
- **A node keeps the reference of an ended session for the longer of 24 hours and the timeout of
  the session.** The time starts again each time the node sees the session. The upper limit is 30
  days, and the list holds 100,000 references at most. Above this limit, the node drops the
  reference that it saw least recently, so a session that a client still uses stays refused.
- **The log line of a security event has a fixed order and quoted values.** A value can no longer
  add a property or start a line.
- **The values of a security event keep no control character and no format character of Unicode.**
  The module replaces each of them with a space, in the log line and in the event.
- **Security events have the properties `actorPath` and `relayed`.** The second one marks an event
  whose administrator comes from a cluster message.
- **The messages between cluster nodes have a strict format.** Each field is in Base64, and a node
  ignores a message that is not valid. A node also ignores an entry of the shared map whose key is
  not the reference of its session.
- **A cluster message carries any timeout and any creation time that a session can have.** Before,
  the nodes ignored the message of a session with a timeout of 10 digits. The message of the end of
  one session now names the node that sent it.
- **The GraphQL status has the field `truncated`.** It is `true` when the node reached the limit of
  its session list. The node then writes a warning in its log, and the administration page shows one.
- **The test harness keeps the password of `root` out of its output.** `ci.startup.sh` no longer
  prints it, the image of the tests leaves out `.env`, and Docker publishes the ports on `127.0.0.1`.
- **Dependabot also follows the GitHub Actions of the workflows.**

### Fixed

- **The end of all the sessions of a user no longer causes an error in the log of Jahia.** Jahia
  publishes a user node after each change, for the current user of the request. With the content
  versioning of Jahia 8.2.4, that publication failed for an administrator who is not `root`. The
  mutation returned `TERMINATED` and the sessions did end, because `j:invalidateSessionTime` was in
  both workspaces. The module now changes the user node with no current user on the thread, so Jahia
  publishes the node as the system.
- **The test harness has a Compose project name of its own**, `jahia-session-manager-tests`. With
  the default name `tests`, Docker Compose replaced the containers of the harness of another module
  on the same machine. A second harness with the container names `jahia` and `cypress` now stops
  with a name conflict.
- **The plural texts of the administration page on app-shell 4.** The count line and the button
  that ends all the sessions of a user showed the name of their translation key.
- **The bill of materials of the administration page.** The build writes it in CycloneDX 1.4. The
  workflow that runs on a merge to `main` could not read version 1.6, and its upload to
  Dependency-Track failed.
