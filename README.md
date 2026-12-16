# parley-server-admin

A web application that installs, configures and runs Parley servers of any kind from a browser. It knows no
protocol: a server describes itself and the application does the rest. It is meant to replace
[parley-mail-admin](../parley-mail-admin), which has each server's details built in.

Where it stands: the page has the Parley look (parley-brand's `/parley-look/` files). It lists what is installed,
walks the administrator through installing a server (pick it, name it, set its settings, review), and shows the settings
of an installed server to look at and change. Everything about a server comes from the server: the kinds come from the
`META-INF/services/us.bringardner.parley.net.server.ParleyServer` files of the jars on the class path, and the settings
(label, description, type, default, required, advanced, allowed words, range) come from a server of that kind that is
made and not started. The administrator can put installed servers in groups (the mail suite, say); a group has settings its servers share, kept by bare key (`dataStore`) and applied to each member that has that setting, under the member's own values. Starting and stopping are not here yet.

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

## Deleting

"Delete this server" on a server's page removes it and its settings after a confirmation. "Delete this group" on a group's page does the same for the group, but only when no server is in it; the page names the ones that are, and you move or delete them first.
