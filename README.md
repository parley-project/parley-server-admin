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
signs in to it from the page with a Parley user account that holds the `parley-admin` permission; the password is used
for that one sign in and is not kept. The administrator can put installed servers in groups (the mail suite, say); a
group has settings its servers share, kept by bare key (`dataStore`) and applied to each member that has that setting,
under the member's own values. The application keeps the groups and each server's own settings, and sends the process
what a server now has (its group's values with its own on top) each time they are saved; the process keeps its own record
of the servers and starts the ones that are on when it starts. New settings of a running server apply when it is
restarted; nothing restarts a server by itself. Without the process, what is installed can still be listed, but nothing
can be described, saved, started or deleted.

What is installed is kept in a folder (the system property `parley.admin.folder`, or `.parley-server-admin` in the home
folder of the user that runs Tomcat): `setups.txt` has one line, `uuid,kind,name`, for each, and `<uuid>.properties`
holds the settings that differ from what the server would have anyway (its default, or its group's value). The line also names the group, and `groups.txt` has one line, `uuid,name`, for each group, with the shared settings in `<uuid>.properties`.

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
