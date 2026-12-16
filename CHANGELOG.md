# Changelog

## parley-server-admin 2.0.0 (unreleased)

### Added (2026-12-16: records)

- A setting a server describes as a list of records (parley-core `SettingType.RECORDS`, for example IRC's links) is shown as a table with Add, Edit and Remove, built from the fields the server describes, and is saved with Save like any other setting. The admin names nothing about IRC. A value in an older form (no `=`) is shown as it is, and adding or changing a record replaces it. `GET api/servers/<id>` gives each setting's `fields` for a list of records.

### Added (2026-12-16: ports)

- An installed server's page has a Ports section: each added port is listed (name, port, address, TLS, limit, required, retry) with Edit and Remove, and Add port opens a form with the fields of `addListener`. A port is saved at once (`PUT api/setups/<uuid>/ports`), not with Save, and the server checks it. The ports are kept the way the server reads them, in its `listeners` setting in the set-up's properties file, in the named form (`name=tls,port=8883,secure=true;...`); the older four-field form is read and shown. Saving the settings leaves the ports as they are. Needs parley-net `ParleyServer.removeListener` and the named `listeners` setting (parley-net `hub2`).

### Added (2026-12-16: groups)

- Groups the administrator names, one level, a server in at most one. A group carries settings its servers share (by bare key); each member's server checks them, a member's own value wins, and the pages say where each value comes from. `setups.txt` lines gain a fourth field, the group; older lines are still read.

### Added (2026-12-16: install and view)

- Installing a server in four steps (server, name, settings, review), and a page for each installed server to see and change its name and settings. The settings come from the server's own descriptors; the server checks them (`POST api/servers/<id>/check`). What is installed is kept as one line per server (a UUID, the kind and the name) and one settings file per UUID, through FileSource.

### Added (2026-12-16: the first page)

- A web application with the Parley look and one drop down, the servers that can be installed. `GET api/servers` returns the list; the application is given a `ServerList` through the servlet context.
