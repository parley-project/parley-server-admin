# Changelog

## parley-server-admin 2.0.0 (unreleased)

### Added (2026-12-17: the page finds or starts the process that runs the servers)

- **The page uses the process that answers on port 9020, and starts one when none does** (`ManagerLauncher`: the jars the application carries, the Java that runs it, `-Dparley.admin.settings=<its settings file>`; it writes no file). A **Start** button appears when none answers and none could be started; there is no Stop. `parley.admin.systemManager=true` says a system service starts it, so the page never does. API: `POST api/manager/start`; `GET api/manager` says `reachable`, `canStart`, `startedBy` and `managerFolder`.
- **Nothing is written until the data store is set**, and the first-run order is now: first administrator (in memory), data store, user registry. Setting the data store makes the process read it again (`reloadStore`); a registry the data store already holds signs the person out to sign in with it. A users file is suggested inside the data store.

### Added (2026-12-16: choosing the user registry, and changing the data store)

- **The first run asks which user registry to use** (kind from a drop-down, then what it needs), makes it when it is not there (with its first administrator), or asks for a known administrator of it; the process uses it at once and keeps the choice. API: `GET api/registries`, `GET api/registries/<type>`, `POST api/registries/<type>/exists|create|use`; `GET api/manager` also says `registryChosen`, `registryType`, `signedInAs`, `primaryDomain` and `primaryDomainAdministrator`.
- **The permission is `admin`**, the registry's own; the first administrator is `name@domain`, and only an administrator of that primary domain may change the registry or the data store.
- **The data store can be changed** (`POST api/manager/data-store` once it is chosen): everything installed is copied to the new, empty place and the old one is left alone; the secret file alternates between `data-store.secret` and `data-store-2.secret` while it is copied.
- **A data store on this machine's disk must be inside permitted folders** (`parley.admin.dataRoots`; by default the admin's own folder); links and `..` are resolved first, and the application's own folder is refused.
- The page has **Data store** and **User registry** links for an administrator of the primary domain, and a second drop-down (the kind of registry).

### Changed (2026-12-16: the admin keeps at most two files on its own disk)

- **Everything the admin keeps (what is installed, the groups, each server's settings) goes in a data store**: a folder at a path or a `filesource:` address, on any file system Parley reaches. The only things on the disk of the machine it runs on are the settings file, which names the data store, and a secret file when the address needs a secret (`password=@file:<path>`, the file holding the secret alone). Both are owner-readable only. The settings file is `.parley-server-admin/settings.properties` in the home folder of the user running it, or what the system property or context parameter **`parley.admin.settings`** names. **`parley.admin.folder` is gone**: the folder it named is now a data store that a person has to choose again, and what is in it is not moved.
- Until a data store is chosen, everything that reads or keeps what is installed answers 409, and the page, once someone has signed in, asks where to keep it (a folder is suggested). It is chosen through the page (`POST api/manager/data-store`); to use another later, see the entry above.
- The data store is opened when it is first used, so one that is not reachable at start does not stop the application.

### Added (2026-12-16: the first administrator and the users of the process)

- A process with no administrator (parley-net `ServerManagerMain`) makes the first one from the page: the sign-in form becomes "Make the administrator" (a name, a password twice), and it works once. `ManagerAccess` has `needsFirstAdministrator()` and `firstAdministrator(...)`; the API has `POST manager/first-administrator` and `GET manager` says `firstAdministrator` while it is needed.
- A **Users** page (`GET/POST users`, `PUT/DELETE users/<name>`): the users of the process's own registry, with administrators marked, adding a user, a new password (typed in a masked field) and removing a user. The last administrator can't be removed. It is shown only when the process's registry can be changed.

### Added (2026-12-16: a server that keeps data gets a data folder)

- When a type of server has a `dataStore` setting and the person gave no value, the admin sends the process's own data folder for the set-up (`<process folder>/data/<id>`, which the process reports) with the other settings, so the server starts with no folder made on the host. A value the person gave is sent as it is, and the admin does not keep the one it plugged in.
- Start and Restart send the set-up to the process as it is now, so a server saved before it had a data store gets one when it starts.

### Changed (2026-12-16: the servers are run by their own process)

- **The types of server and their settings no longer come from the war's class path: they come from the process that runs the servers** (`ServerManagerMain` in parley-net), over JMX on the loopback address (`parley.admin.managerPort`, default 9020; a context parameter or system property). The war needs no server jars for this. `ServerList`, `ServerEntry`, `ServiceServerList` and `ServerDescription` are gone: `ServerModel` is what the process says about one type, `ManagerAccess` / `JmxManagerAccess` reach the process.
- **Sign in**: the page asks for a Parley user account (`POST api/manager/signin`; `GET api/manager` says who is signed in). The account must hold the `admin` permission in the user registry the process uses. The password is not kept; the session holds the connection.
- **Start, Stop, Restart, Turn on, Turn off** on a server's page (`POST api/setups/<uuid>/<start|stop|restart|on|off>`), with the state, the ports and their connections, and "restart to apply" for settings saved since it started. The state is in the list too.
- What is saved is sent to the process (a new server, a changed server, and each member of a group whose shared settings changed), the group's values merged into the server's own. What the process refuses is not saved. Deleting a server deletes it in the process too, and is refused (409) while it runs.
- Without the process, what is installed is still listed and the page says why nothing else can be done (401 to sign in, 503 when it can't be reached).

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
