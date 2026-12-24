# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0-SNAPSHOT] — Unreleased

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

### Fixed

- **The plural texts of the administration page on app-shell 4.** The count line and the button
  that ends all the sessions of a user showed the name of their translation key.
- **The bill of materials of the administration page.** The build writes it in CycloneDX 1.4. The
  workflow that runs on a merge to `main` could not read version 1.6, and its upload to
  Dependency-Track failed.
