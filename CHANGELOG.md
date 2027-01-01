# Changelog

## parley-server-admin 2.0.0 (unreleased)

### Added (2026-12-31: a log file, and downloading log files)

- The setting `parley.admin.logFile` names a file that the lines of the Logs page are written to, those of servers
  in their own Java process included. It is renamed and a new one started at `parley.admin.logFileMaxSize` (10M),
  and `parley.admin.logFileCount` (5) old ones are kept.
- The Logs page lists the log files and their older ones, each with a **Download** button.

### Changed (2026-12-30: the sign in page)

- Signed out, the page is a narrow form in the middle, as the other Parley sign in pages are.

### Added (2026-12-30: the install form fills in suggested ports)

- Installing a server fills in the values it suggests, such as its usual ports, to edit or delete before installing.
  A value from the group or the global settings wins. Installed servers are not changed.

### Added (2026-12-30: a file on the server can be imported with Browse)

- The deployment setting `parley.admin.importFolders` names folders of the server, separated by commas, such as the one
  that holds the certificate. Browse shows them read only beside the data store; choosing a file there copies it into
  `imported/` in the data store, and the setting holds that path. A different file of the same name is replaced only
  after asking. Without the setting nothing changes. The folders are read as the account the web application runs under,
  and every signed-in administrator can read what is in them.

### Changed (2026-12-26: a VM name is created on the Java page first)

- A VM name is created on the Java page, with its Java and options or with neither, and can be removed there when no
  server uses it. A server's page offers the created names, or none; a name that wasn't created is refused. The
  created names are kept in `vm-names.txt`; names servers already have count as created.

### Changed (2026-12-26: the admin keeps what it has read)

- Each of the admin's own files is read from the data store once, then kept and updated as it is saved. A file changed by
  something else (by hand, or by another war on the same store) is seen when the application is started again.
- The dashboard asks the process for a server type's description once for each sign in, not for every server at every
  refresh. The forms still ask each time.

### Added (2026-12-25: logs)

- **A Logs page**: the servers' newest lines, filtered by server, level or text, and a level for each server, with
  Parley's logger, Logback or Log4j, including servers that run in their own Java process. See Logs in the README, including what a system service's start line needs.
- The war now carries parley-logging.

### Added (2026-12-25: admin requests on the dashboard)

- The dashboard lists what running servers hand over to be done (parley-net's admin requests). **Add** gives one to a
  running server that can do it, asking which only when there is more than one. When none can, the details are shown so a
  person can do it. **Hide** takes it off the list; the dashboard shows how many are hidden, and they can be shown again.
  Servers that hand over the same request are listed together, once.
  Once added, a request says where and when, until the server that handed it over sees that it is done (kept in
  `added-requests.txt`).
  What was hidden is kept in `hidden-requests.txt`. This application knows nothing of what a request is for.

### Added (2026-12-23: a server's own page)

- **A server's page runs in a sandboxed frame** and can only have requests passed on to its own server. For those who
  write one: `mount(element, {call})` is unchanged, `page.js` must be one file, and the page has no network, no browser
  storage and no way to reach the rest of the application.
- A request that changes anything is taken only from this application's page: it needs the `X-Admin-Web` header, the
  session's token (`X-Admin-Csrf`) and, when the browser names it, this site's origin. Anything else that calls the API must
  send them too.
- **A running server that supplies a web page (parley-net's `WebInterface`), a DNS server for one, gets an "Open this
  server's page" button** on its settings page. The files and requests go through the process that runs the servers, as
  the person signed in; this application knows nothing of what is on the page.

### Added (2026-12-23: servers in separate Java virtual machines)

- Each server can be given a **VM name**. Servers with the same name run together in one Java virtual machine of their own; a blank name runs the server in the manager's, as before. The name is asked for when a server is installed, can be changed on its page, and is shown in the list of servers and on the dashboard.
- A new **Java** page chooses which Java and which options are used, for all server VMs and for each VM name, and shows the command line each name is started with. A Java is checked before it is used.
- The Java page lists the Javas found on the server, with their versions, to pick from.
- Its **Browse** shows only the folders Java may be chosen from, read only, as the account the application runs under.

### Added (2026-12-23: pseudo terminals for SSH shells)

- The war carries **pty4j**, so an SSH server started by the application can give an interactive login to an operating
  system shell (its **Shell command** setting). A manager process started some other way needs pty4j on its own class path.

### Added (2026-12-22: a dashboard)

- A **Dashboard** page, the first link at the side and the page the application opens on. It has a box for each group and one for each server in no group, with each server's state, ports and connections.
- **Start**, **Stop**, **Restart**, **Turn off** and **Turn on** on a box act on every server in it that the action fits. Turn off stops a running server first; Turn on starts it. **Start all** and **Stop all** act on every server.
- `GET api/setups` also gives each server's `connections` and `error` while the process can be reached.

### Changed (2026-12-22: where a setting's value comes from; settings boxes)

- On a server's settings, each field says beside its name whether it is **Set on this server** or comes **From group** *name* (or **From global settings**). A field the server overrides shows what the group says and has a **Use group value** button.
- The boxes of settings are closed until their heading is pressed. One with a missing or wrong value opens by itself.

### Changed (2026-12-18: the application reads the manager's settings file)

- **The application reads `parley-manager.properties`, the file the process that runs the servers reads**, in Parley's settings folder, and its context file has at most one parameter, `PARLEY_CONF`, the same name and meaning as the environment variable the process reads (the Parley file, whose folder holds the settings files; without it, the folder the process uses). The context parameters `parley.admin.dataStore`, `parley.iam.registry...`, `parley.admin.managerPort` and `parley.admin.systemManager` are no longer read: the file's names are `parley.manager.dataStore`, `parley.iam.registry...`, `parley.manager.jmxPort` and `parley.admin.systemManager`. The parameter may be a path or a `filesource:` address. A `-D` system property of the same name wins over the file, as it does for the process. The message that says a value is missing names the file to set it in.

### Changed (2026-12-17: the look of Parley Mail Admin)

- **The page has the look of Parley Mail Admin**: swing-widgets' themes (Gold, Dark, Light, Copper, Sage, Ocean, Slate, Plum; the choice is kept by the browser), a side with the logo and the links to what is installed and to installing a server, a top bar with the title, the theme and Sign out, panels with a header bar and gradient buttons. The page's own `css/app.css` carries it; `parley-look/look.css` and `look.js` (and their Look and feel dialog) are no longer used here. The pages, their order and the names of their links are the same.
- **Nothing but the sign in is shown until someone is signed in** (the pages and the links to them were visible before), and an empty list of types of server says why: the process that runs the servers found none on its class path.
- **A call that is refused because the session ended** (it was idle for the 30 minutes of `session-timeout`, or the application was reloaded) takes the page back to the sign in with a note that says so, where it used to show "The server answered 401".

### Changed (2026-12-17: the application is deployed with a data store and a user registry, and does nothing without them)

- **Whoever deploys the application gives it two things**, as context parameters in the application's context file outside the war (or system properties): `parley.admin.dataStore` (the data store, a path or a `filesource:` address) and `parley.iam.registry` with the registry's own settings (`parley.iam.registry.file`, a database's URL and password, ...). Nothing else is needed, and the application keeps no file of its own: **no settings file, no secret file, no first-run pages**.
- **Without either value the application does nothing and says which is missing**: `GET api/manager` answers `{"notSetUp":true,"missing":[...],"message"}` and every other call answers 409 with the same message; the page shows it and has no sign-in form.
- **Only an administrator of the primary domain signs in** (403 "Only administrators of the primary domain can sign in here" once the registry has accepted the password). The page has no Users, Data store or User registry pages and the application no calls for them: users and domains are the registry's own business, and the first administrator is made with `parley-manager add-administrator name@domain` (parley-net).
- **The process that runs the servers is deployed with the same two values** (its own settings file, `parley-manager.properties`), and neither side passes values to the other. After signing in, `GET api/manager` says in `differences` where this application's values differ from the ones the process runs with, and the page shows them with a note to restart the process; nothing is blocked. A registry password is never compared or shown.
- **The page finds or starts the process** (`ManagerLauncher`): it uses the process that answers on port 9020; when none does, and no system service is meant to start it (`parley.admin.systemManager`), it starts one from the jars it carries, with the Java that runs it, and gives it the two values on its command line (so another user of the machine can see them with the process list: where that matters, run the process as a system service). A **Start** button appears when the start fails or the process stops; there is no Stop button. The page says who started the process.
- **Everything the application keeps** (what is installed, the groups, each server's settings) is in the data store, opened when first used. `AdminSettings`, `dataRoots` and the secret files are gone.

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
