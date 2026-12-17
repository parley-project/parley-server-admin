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

The application keeps nothing on the disk it runs on. Whoever deploys it gives it two things, as context parameters in the
application's context file outside the war (in Tomcat, `conf/Catalina/localhost/parley-server-admin.xml`, which needs no
restart) or as system properties; the context file wins:

1. **`parley.admin.dataStore`**: where the data store is, a path or a `filesource:` address.
2. **`parley.iam.registry`** and the registry's own settings (`parley.iam.registry.file` for a users file, a database's URL
   and password, ...): the user registry that says who may sign in. It is the only thing that has to be on the local disk,
   unless it is a database.

```xml
<Context>
  <Parameter name="parley.admin.dataStore" value="/var/lib/parley/admin" override="false"/>
  <Parameter name="parley.iam.registry" value="us.bringardner.parley.net.server.FileUserRegistry" override="false"/>
  <Parameter name="parley.iam.registry.file" value="/etc/parley/users.txt" override="false"/>
  <Parameter name="parley.admin.systemManager" value="true" override="false"/>
</Context>
```

Without either of the two the application does nothing: every call is refused and the page says which value is missing. Set
it in the context file and reload the application.

### The process that runs the servers

The servers run in a separate process (`ServerManagerMain`), so they keep running while the application is reloaded or
Tomcat is restarted. The application reaches it over JMX on this machine's loopback address, port 9020 (`parley.admin.managerPort`).

- **The process is deployed with the same two values**: `parley.manager.dataStore` and the `parley.iam.registry` settings,
  in its own settings file (`parley-manager.properties`) or `-D` options. A registry password may be written there; the file
  should be readable only by the account that runs the process. Nothing is passed from this application to a process that is
  running: if the two differ, the page shows where, after sign-in, and the process needs a restart.
- **If one answers, the application uses it.** The page says who started it (the system, or this page).
- **If none answers, the application starts one** from the jars it carries, with the Java that runs it, and gives it its
  own two values on the command line (other users of the machine can see them in the process list). If the start fails, or the
  process stops later, the page shows a **Start** button. There is no Stop button.
- **Where a system service starts it** (as on a server: `systemctl start parley-manager`), set `parley.admin.systemManager=true`
  (a context parameter or system property). The application then never starts one and says to start the service.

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
mvn package          # target/parley-server-admin.war
```

From Eclipse, run `DevServer` (in the tests) as a Java Application with the project as the working directory; it serves
`http://localhost:8080/parley-server-admin/`.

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
