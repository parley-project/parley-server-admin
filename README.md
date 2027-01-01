# parley-server-admin

A web application that installs, configures and runs Parley servers of any kind from a browser. It knows no
protocol: a server describes itself and the application does the rest. It is meant to replace
[parley-mail-admin](../parley-mail-admin), which has each server's details built in.

Where it stands: the page has the look of Parley Mail Admin (swing-widgets' themes, a side with the logo and links, a top bar with the theme). It lists what is installed,
walks the administrator through installing a server (pick it, name it, set its settings, review), and shows the settings
of an installed server to look at and change, with its state and Start, Stop, Restart and Turn on / Turn off.

The application knows nothing about any server but what the process that runs the servers tells it. That process is a
`ServerManagerMain` (parley-net): its own JVM, apart from Tomcat, so servers keep running when this application is
redeployed. The application asks it, over JMX on the loopback address (port 9020, `parley.admin.managerPort`), which
types of server it has (`IrcServer`, `FtpServer`, ...), what each one's settings are (label, description, type, default,
required, advanced, allowed words, range, fields of a record) and whether a set of values can be used. The administrator
signs in to it from the page with a Parley user account that holds the `admin` permission and belongs to the primary domain;
the password is used for that one sign in and is not kept. The administrator can put installed servers in groups (the mail suite, say); a
group has settings its servers share, kept by bare key (`dataStore`) and applied to each member that has that setting,
under the member's own values. The application keeps the groups and each server's own settings, and sends the process
what a server now has (its group's values with its own on top) each time they are saved; the process keeps its own record
of the servers and starts the ones that are on when it starts. New settings of a running server apply when it is
restarted; nothing restarts a server by itself. Without the process, what is installed can still be listed, but nothing
can be described, saved, started or deleted.

What is installed is kept in the **data store**: a folder on any file system Parley reaches (a path or a `filesource:`
address), holding `setups.txt` (one line, `uuid,kind,name,group`, for each) and `<uuid>.properties` (the settings that
differ from what the server would have anyway: its default, or its group's value), and `groups.txt` (one line,
`uuid,name`, for each group, with the shared settings in `<uuid>.properties`).

### What the deployer gives it

The application keeps nothing on the disk it runs on. It reads what the deployer gives it from **the same file as the
process that runs the servers**: `parley-manager.properties` in Parley's settings folder. One set of values is one file, and
both read it.

The application's context file (in Tomcat, `conf/Catalina/localhost/admin.xml`, which needs no restart) has
at most **one** parameter, `PARLEY_CONF`, the same name and meaning as the environment variable the process reads: the Parley
file (`parley.properties`; a path or a `filesource:` address, and the file itself need not exist), whose folder holds the settings files. Without it the folder is the one the process uses
(`$PARLEY_CONF`, else `/etc/parley` or `%ProgramData%\Parley`), so a machine that sets the environment variable needs no
context parameter at all.

```xml
<Context>
  <Parameter name="PARLEY_CONF" value="/etc/parley/parley.properties" override="false"/>
</Context>
```

The file holds, by the names the process reads them under (a `-D` system property of the same name wins over the file):

1. **`parley.manager.dataStore`**: where the data store is, a path or a `filesource:` address.
2. **`parley.iam.registry`** and the registry's own settings (`parley.iam.registry.file` for a users file, a database's URL
   and password, ...): the user registry that says who may sign in. It is the only thing that has to be on the local disk,
   unless it is a database.
3. Optionally **`parley.manager.jmxPort`**: the port of the process (9020), and **`parley.admin.systemManager=true`**
   where a system service starts it (below).

Without the first two the application does nothing: every call is refused and the page says which value is missing, and in
which file. Set it there and reload the application. A registry password may be written in the file; it should be readable
only by the account that runs the process (and the one that runs Tomcat).

### The process that runs the servers

The servers run in a separate process (`ServerManagerMain`), so they keep running while the application is reloaded or
Tomcat is restarted. The application reaches it over JMX on this machine's loopback address, port 9020 (`parley.manager.jmxPort`).

- **The process reads the same file**, so the two agree. Nothing is passed from this application to a process that is
  running: if they differ (a `-D` option on one of them, or the file changed after the process started), the page shows where,
  after sign-in, and the process needs a restart.
- **If one answers, the application uses it.** The page says who started it (the system, or this page).
- **If none answers, the application starts one** from the jars it carries, with the Java that runs it, and gives it its
  own two values on the command line (other users of the machine can see them in the process list). If the start fails, or the
  process stops later, the page shows a **Start** button. There is no Stop button.
- **Where a system service starts it** (as on a server: `systemctl start parley-manager`), set `parley.admin.systemManager=true`
  (in the file or as a system property). The application then never starts one and says to start the service.

### The first administrator

Nobody is made on the page. Whoever installs the system runs, once, on the machine:

```
parley-manager add-administrator admin@example.com
```

It reads the same settings as the process, asks for a password at the keyboard (twice, not shown; from standard input where
there is no keyboard), and adds the user with the `admin` permission to the registry (a users file, a database, ...). When the
registry has no primary domain yet, the user's domain becomes it. **Only administrators of the primary domain can sign in to
this application.** More users and domains are managed in the registry itself.

- Java 11 or later, Tomcat 10.1 or later (Jakarta Servlet 6.0)
- Apache License 2.0

## Running it

```
mvn package          # target/admin.war
```

From Eclipse, run `DevServer` (in the tests) as a Java Application with the project as the working directory; it serves
`http://localhost:8080/admin/`.

## Logs

The **Logs** page shows what the servers write and sets how much each one writes (errors only, warnings, normal or
detailed). A Logs button on each dashboard card opens it for that card's servers. It is for an administrator of the
primary domain.

- The administration starts the process with `us.bringardner.parley.server.admin.logs.AdminManagerMain`, which sets up
  the log control and then starts `ServerManagerMain`. **Where a system service starts the process, its start line must
  name `AdminManagerMain`** and have this application's classes on the class path; otherwise the page says so.
  The build makes them as `target/parley-server-admin-classes.jar`, beside the war. The class path also needs the three
  Jackson jars from the war's `WEB-INF/lib` (annotations, core and databind). Use the jar and war of one build.
- It works with Parley's logger (parley-logging, which the war carries), Logback and Log4j 2. To use Logback or Log4j,
  put it and its `System.Logger` bridge on the process's class path and leave parley-logging off it.
- A line belongs to a server by its session ID (`[FtpServer-15]`) or its thread's name. Servers of one type share that
  name, so they are shown and set together.
- The page holds the newest 5000 lines; older ones are only in the log files. Chosen levels are kept in
  `admin-log-levels.properties` in the data store and applied when the process starts.
- To keep them, set `parley.admin.logFile` (a system property, or a line in the manager's settings file, which wins;
  empty turns it off). `parley.admin.logFileMaxSize` (10M) and `parley.admin.logFileCount` (5) limit its size. It holds
  what the page receives: what is printed to the console, or logged before the log control starts, is not in it.
- The page lists the log files with a **Download** button for each.
- A server with a VM name runs in its own Java process. `AdminManagerMain` adds a Java agent to the Java options of
  every such process (`parley.manager.javaOptions`, after any value you gave), which sends its lines to the process that
  runs the servers over the loopback address. The agent's two files are in the temporary folder; its secret can be read
  by the account that runs the servers only.

## Ports

A server's own port is one of its settings. More ports are the server's `listeners` setting, shown as a table (Ports) with Add, Edit and Remove: a name, a port, and optionally an address, TLS, the most connections at once, whether the server can run without the port, and how soon to try again. They are saved with the other settings, in the form the server reads (`name=tls,port=8883,secure=true;name=lan,port=2121`), and opened when the server is next started.

## Starting and stopping

A server's page shows whether it is running, stopped, off or failed (and why), its ports with their connections, and
buttons that fit: Start, Stop, Restart, and Turn off / Turn on. A server that is off is not started by the process at
boot and Start is refused until it is turned on. A server that was installed before the process knew it is sent to the
process the first time it is started or saved.

## Where a server keeps its data

A server that keeps data has a *Data store* setting. Leave it empty and the admin gives the server a folder inside the
process's own folder (`<process folder>/data/<set-up id>`); the process makes it when the server starts and never takes it
away, even when the set-up is deleted. Give a path, or a `filesource:` URL, to keep the data somewhere else: then the
folder is yours to make and the process's user must be able to write in it.

## Deleting

"Delete this server" on a server's page removes it and its settings after a confirmation, and from the process that runs the servers; a server that is running is not deleted until it is stopped. "Delete this group" on a group's page does the same for the group, but only when no server is in it; the page names the ones that are, and you move or delete them first.
