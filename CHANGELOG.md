# Changelog

## parley-server-admin 2.0.0 (unreleased)

### Added (2026-12-16: records)

- A setting a server describes as a list of records (parley-core `SettingType.RECORDS`, for example IRC's links) is shown as a table with Add, Edit and Remove, built from the fields the server describes, and is saved with Save like any other setting. The admin names nothing about IRC. A value in an older form (no `=`) is shown as it is, and adding or changing a record replaces it. `GET api/servers/<id>` gives each setting's `fields` for a list of records.

### Added (2026-12-16: delete)

- A server and a group can be deleted: a "Delete this server" / "Delete this group" button on each page, after a confirmation, and `DELETE api/setups/<uuid>` / `DELETE api/groups/<uuid>`. A group that still has servers in it is not deleted (409, naming the servers) because that would change the settings of each of them; move or delete them first. A server's or group's settings file is removed with it. Nothing is stopped by this: servers are not started from here yet.

### Added (2026-12-16: ports)

- The ports of a server are its `listeners` setting, which the server describes as a list of records (name, port, address, TLS, most connections, required, try again after), so they show as a table with Add, Edit and Remove on the settings form and are saved with Save, with every other list of records (see records). They are kept the way the server reads them, in the set-up's properties file (`name=tls,port=8883,secure=true;name=lan,port=2121`); the older four-field form is read too. Needs parley-net `ParleyServer` (branch `hub2`) describing `listeners` and `removeListener`.

### Added (2026-12-16: groups)

- Groups the administrator names, one level, a server in at most one. A group carries settings its servers share (by bare key); each member's server checks them, a member's own value wins, and the pages say where each value comes from. `setups.txt` lines gain a fourth field, the group; older lines are still read.

### Added (2026-12-16: install and view)

- Installing a server in four steps (server, name, settings, review), and a page for each installed server to see and change its name and settings. The settings come from the server's own descriptors; the server checks them (`POST api/servers/<id>/check`). What is installed is kept as one line per server (a UUID, the kind and the name) and one settings file per UUID, through FileSource.

### Added (2026-12-16: the first page)

- A web application with the Parley look and one drop down, the servers that can be installed. `GET api/servers` returns the list; the application is given a `ServerList` through the servlet context.
