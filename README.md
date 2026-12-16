# parley-server-admin

A web application that installs, configures and runs Parley servers of any kind from a browser. It knows no
protocol: a server describes itself and the application does the rest. It is meant to replace
[parley-mail-admin](../parley-mail-admin), which has each server's details built in.

Where it stands: the page has the Parley look (parley-brand's `/parley-look/` files) and one drop down, the servers that
can be installed. The list comes from a `ServerList` (the servlet context attribute
`us.bringardner.parley.server.admin.ServerList`); `GET api/servers` returns it as JSON.

- Java 11 or later, Tomcat 10.1 or later (Jakarta Servlet 6.0)
- Apache License 2.0

## Running it

```
mvn package          # target/parley-server-admin.war
```

From Eclipse, run `DevServer` (in the tests) as a Java Application with the project as the working directory; it serves
`http://localhost:8080/parley-server-admin/`.
