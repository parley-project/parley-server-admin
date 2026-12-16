# Changelog

## parley-server-admin 2.0.0 (unreleased)

### Added (2026-12-16: groups)

- Groups the administrator names, one level, a server in at most one. A group carries settings its servers share (by bare key); each member's server checks them, a member's own value wins, and the pages say where each value comes from. `setups.txt` lines gain a fourth field, the group; older lines are still read.

### Added (2026-12-16: install and view)

- Installing a server in four steps (server, name, settings, review), and a page for each installed server to see and change its name and settings. The settings come from the server's own descriptors; the server checks them (`POST api/servers/<id>/check`). What is installed is kept as one line per server (a UUID, the kind and the name) and one settings file per UUID, through FileSource.

### Added (2026-12-16: the first page)

- A web application with the Parley look and one drop down, the servers that can be installed. `GET api/servers` returns the list; the application is given a `ServerList` through the servlet context.
