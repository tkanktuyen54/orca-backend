# Orca backend

Spring Boot 4.2.0 on Java 27. The example resource is a task with a generated ID, a title and a completion flag.

## Project layout

```text
README.md
pom.xml
.mvn/wrapper/maven-wrapper.properties
mvnw
mvnw.cmd
src/
  main/
    java/com/orca/backend/
      BackendApplication.java
      config/CorsConfig.java
      features/
        fuelstation/
          controller/
          dto/
            request/
            response/
          exception/
          repository/
          service/
        health/HealthController.java
        postpaid/
          PostpaidApiContract.java
          controller/
          dto/
            response/
          exception/
          repository/
          service/
        task/
          controller/TaskController.java
          dto/TaskRequest.java
          dto/TaskResponse.java
          entity/Task.java
          repository/TaskRepository.java
          service/TaskService.java
    resources/
      application.yml
      db/migration/V1__create_tasks.sql
      db/migration/V2__create_internal_fuel_stations.sql
      db/migration/V3__create_postpaid_payments.sql
  test/
    java/com/orca/backend/
      BackendApplicationTests.java
      features/
        fuelstation/
        health/HealthControllerTest.java
        postpaid/
        task/TaskApiTest.java
    resources/test-datasource.properties
```

`BackendApplication` lives in the root package `com.orca.backend`, so Spring Boot discovers configuration, controllers, services, entities and repositories in its subpackages. Each feature owns its code under `features`, and application-wide CORS configuration lives under `config`. Main and test files use Maven's standard Java and resource directories. [Spring Boot code structure](https://docs.spring.io/spring-boot/reference/using/structuring-your-code.html) · [Maven directory layout](https://maven.apache.org/guides/introduction/introduction-to-the-standard-directory-layout.html)

For features with several endpoints, group controllers by resource and use the resource name for repositories. Put endpoint inputs and outputs in `dto/request` and `dto/response` as named Java records, with shared payload types under `dto`. The fuel station feature follows this layout. [Fuel station backend handoff](docs/internal-fuel-stations-be-handoff.md)

The postpaid payments feature (`features/postpaid`) follows the same layout. Its shared foundation lives in `PostpaidApiContract`, `controller` (`PostpaidEndpoint`, `PostpaidResponseFactory`, `PostpaidModuleFilter`, `PostpaidDemoController`), `exception`, the JDBC `repository` classes and the shared `service` classes for actors, clock, period policy, due dates, ledger, activity, notifications and demo seed. Settings live under `orca.postpaid` in `application.yml`; `demo.reset-enabled` stays `false` outside an isolated acceptance database. [Postpaid payments API contract](docs/postpaid-payments-api.md)

## Run locally

Point `JAVA_HOME` at JDK 27 and check the selected Java version with `.\mvnw.cmd -version`. Run these PowerShell commands from the repository root with a running Docker engine.

```powershell
$env:MYSQL_DATABASE = 'orca_backend'
$env:MYSQL_USER = 'orca_app'
$env:MYSQL_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Local MySQL app password' -AsSecureString)).Password
$env:MYSQL_ROOT_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Local MySQL root password' -AsSecureString)).Password

docker run -d --name orca-mysql -p 127.0.0.1:3306:3306 `
  --mount type=volume,source=orca-mysql-data,target=/var/lib/mysql `
  --env MYSQL_DATABASE --env MYSQL_USER --env MYSQL_PASSWORD --env MYSQL_ROOT_PASSWORD mysql:8.4
Remove-Item Env:MYSQL_ROOT_PASSWORD
```

MySQL creates the database and app account on the first start with an empty volume. Use the same credentials when reusing the volume. The named volume keeps data across container restarts. [MySQL Docker Official Image](https://hub.docker.com/_/mysql)

Wait for the following query to succeed. Enter the app password when prompted.

```powershell
docker exec -it orca-mysql mysql --host=127.0.0.1 --user=orca_app --password --database=orca_backend -e 'SELECT 1;'
```

Set the datasource environment variables and start the backend. For an existing MySQL server, use a database and account with schema migration and CRUD privileges, then substitute their connection details in these variables.

```powershell
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:3306/orca_backend'
$env:SPRING_DATASOURCE_USERNAME = $env:MYSQL_USER
$env:SPRING_DATASOURCE_PASSWORD = $env:MYSQL_PASSWORD
.\mvnw.cmd spring-boot:run
```

Flyway applies the schema migration at startup and Hibernate validates the schema. MySQL must be reachable when the backend starts. [Spring Boot SQL database configuration](https://docs.spring.io/spring-boot/reference/data/sql.html#data.sql.datasource), [Spring Boot Flyway migrations](https://docs.spring.io/spring-boot/how-to/data-initialization.html#howto.data-initialization.migration-tool.flyway), [Spring's MySQL integration guide](https://github.com/spring-guides/gs-accessing-data-mysql)

The backend listens on port `8080` by default. If that port is in use, set `SERVER_PORT` before starting the backend and use the new port in the examples. `GET /api/health` reports the backend status and `/api/**` accepts requests from the Angular origin `http://localhost:4200`.

Stop and resume the same database with `docker stop orca-mysql` and `docker start orca-mysql`.

## Tasks API

| Method | Path | Success |
| --- | --- | --- |
| POST | `/api/tasks` | `201 Created` with the task and its `Location` header |
| GET | `/api/tasks` | `200 OK` with a JSON array sorted by ID |
| GET | `/api/tasks/{id}` | `200 OK` with the task |
| PUT | `/api/tasks/{id}` | `200 OK` with the replaced task |
| DELETE | `/api/tasks/{id}` | `204 No Content` |

POST and PUT require a non-blank `title` of at most 120 characters and a `completed` boolean. Responses include `id`, `title` and `completed`. Invalid input returns `400 Bad Request`. Validation failures include an `errors` array with `field` and `message` entries. An unknown ID returns `404 Not Found` on GET, PUT and DELETE.

Run the examples in a second PowerShell window.

```powershell
$tasks = 'http://localhost:8080/api/tasks'
$newTask = @{ title = 'Write the README'; completed = $false } | ConvertTo-Json
$task = Invoke-RestMethod -Method Post -Uri $tasks -ContentType 'application/json' -Body $newTask
$taskUri = "$tasks/$($task.id)"

Invoke-RestMethod -Uri $tasks
Invoke-RestMethod -Uri $taskUri

$updatedTask = @{ title = 'Review the README'; completed = $true } | ConvertTo-Json
Invoke-RestMethod -Method Put -Uri $taskUri -ContentType 'application/json' -Body $updatedTask
Invoke-RestMethod -Method Delete -Uri $taskUri
```

## Tests

```powershell
.\mvnw.cmd verify
```

The application smoke test and task API tests use the in-memory H2 settings in `src/test/resources/test-datasource.properties`, even when MySQL datasource variables are set in the shell. The health controller tests check the health response and Angular CORS. [Spring test property sources](https://docs.spring.io/spring-framework/reference/testing/testcontext-framework/ctx-management/property-sources.html)

## Formatting

Java sources under `src/main/java` and `src/test/java` are formatted by [Spotless](https://github.com/diffplug/spotless/tree/main/plugin-maven) with the Eclipse JDT 4.41 formatter and the overrides in `eclipse-formatter.xml`: tabs, a one-tab continuation indent, a 140-column limit, existing line wraps kept, and imports grouped as static, `java`, `javax`, `jakarta`, `org`, `com`, then others. Line endings are left as they are. Run the goals with JDK 27.

```powershell
.\mvnw.cmd spotless:check
.\mvnw.cmd spotless:apply
```

On macOS or Linux, run `./mvnw spotless:check` and `./mvnw spotless:apply`. `spotless:check` fails and lists the differences when a file is not formatted. `spotless:apply` rewrites the files in place. `verify` does not run the check.
