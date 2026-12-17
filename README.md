# parley-server-admin

A web application that installs, configures and runs Parley servers of any kind from a browser. It knows no
protocol: a server describes itself and the application does the rest. It is meant to replace
[parley-mail-admin](../parley-mail-admin), which has each server's details built in.

Where it stands: the page has the Parley look (parley-brand's `/parley-look/` files). It lists what is installed,
walks the administrator through installing a server (pick it, name it, set its settings, review), and shows the settings
of an installed server to look at and change, with its state and Start, Stop, Restart and Turn on / Turn off.

The application knows nothing about any server but what the process that runs the servers tells it. That process is a
`ServerManagerMain` (parley-net): its own JVM, apart from Tomcat, so servers keep running when this application is
redeployed. The application asks it, over JMX on the loopback address (port 9020, `parley.admin.managerPort`), which
types of server it has (`IrcServer`, `FtpServer`, ...), what each one's settings are (label, description, type, default,
required, advanced, allowed words, range, fields of a record) and whether a set of values can be used. The administrator
signs in to it from the page with a Parley user account that holds the `admin` permission; the password is used
for that one sign in and is not kept. The administrator can put installed servers in groups (the mail suite, say); a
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

### What the admin keeps on the disk it runs on

At most two files, in one folder:

1. **The settings file** names the data store (`dataStore=...`). It is `.parley-server-admin/settings.properties` in the
   home folder of the user that runs Tomcat, or the file the system property or context parameter `parley.admin.settings`
   names (in Tomcat's context file for the application, which needs no restart).
2. **The secret file** (`data-store.secret`, beside it), only when the data store's address needs a secret such as a
   password. The address names it with Parley's credential reference, `...&password=@file:<path>`, and the file holds the
   secret and nothing else. Both files are readable by their owner only.

### The process that runs the servers

The servers run in a separate process (`ServerManagerMain`), so they keep running while the application is reloaded or
Tomcat is restarted. The application reaches it over JMX on this machine's loopback address, port 9020 (`parley.admin.managerPort`).

- **If one answers, the application uses it.** The page says who started it (the system, or this page).
- **If none answers, the application starts one** from the jars it carries, with the Java that runs it, and tells it where
  the settings file is (`-Dparley.admin.settings=...`). That process keeps nothing of its own on a disk: it reads the data
  store from the settings file. If the start fails, or the process stops later, the page shows a **Start** button. There is
  no Stop button.
- **Where a system service starts it** (as on a server: `systemctl start parley-manager`), set `parley.admin.systemManager=true`
  (a context parameter or system property). The application then never starts one and says to start the service.

### First run

Nothing is configured, and no one has to prepare the machine. **Nothing is written to any disk until the data store is set.**

1. The process starts with no administrator and a user registry that lives in memory. The first person to open the page is
   asked to choose a name and password for the first one. The name is `name@domain`, such as `admin@example.com`; the
   domain becomes the **primary domain**, and the user gets the `admin` permission. This works once: after that the form
   is gone. Whoever reaches an unconfigured page first can make this administrator, so limit the page to the machine (or a
   network you trust) until it is done; the process's own connection is on the loopback address only, but the page
   connects to it on behalf of every visitor. If the application restarts before step 2 is done, this step starts again.
2. The page asks where to keep what is installed (the **data store**). A folder on this machine is suggested (the admin's
   own folder, `data` in the folder of the settings file); a `filesource:` address with a secret works too. A place on this
   machine's disk must be inside the folders that whoever installed the application allows (`parley.admin.dataRoots`, a
   context parameter or system property, folders separated as in a class path; by default only the admin's own folder). A
   link or `..` can't take it out, and the application's own folder is always refused. The page writes the settings file
   (and the secret file), makes the folder, and the process reads the data store and keeps what it runs in its `manager`
   folder.
3. The new administrator chooses the **kind of user registry** from a drop-down (a users file, a database, ...) and fills
   in what that kind needs. A users file is suggested in the data store (`manager/users.txt`). If no registry is there, the
   page offers to make it, with a first administrator for it; if one is, the page asks for an administrator of that
   registry, one of its primary domain, to sign in with. The choice is kept in the data store (`manager/registry.properties`;
   a secret in an owner-only file the setting refers to), and the process uses the registry at once; the page signs out and
   the administrator signs in again. If the data store already holds a registry, the process uses it as soon as the data
   store is set, and the page asks for one of its administrators.
4. Afterwards, only an administrator of the **primary domain** may change the user registry or the data store (the
   **Data store** and **User registry** links). Changing the data store copies what is installed (and the process's
   `manager` folder) to the new place, which must be empty; the old place is left as it was.
5. The **Users** page adds, changes and removes the users of the process (an administrator can manage the servers). The
   last administrator can't be removed.

A process that a system service started before this change (it reads `/etc/parley/manager` and `parley-manager.properties`)
keeps working as it did: it is told where the data store is only as it starts.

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
