<div align="center">

# 🚀 Flowset Control Community

**A powerful web application for managing and administering external BPM engines**

[![Website](https://img.shields.io/badge/Website-flowset.io-blue?style=for-the-badge&logo=google-chrome)](https://flowset.io/)
[![Demo](https://img.shields.io/badge/Demo-Try_Now-green?style=for-the-badge&logo=demo)](https://demo-control.flowset.io)
[![Documentation](https://img.shields.io/badge/Docs-Read_Here-orange?style=for-the-badge&logo=read-the-docs)](https://docs.flowset.io/flowset/intro.html)
[![GitHub](https://img.shields.io/badge/GitHub-flowset-black?style=for-the-badge&logo=github)](https://github.com/flowset)
[![Slack](https://img.shields.io/badge/Slack-Join_Us-purple?style=for-the-badge&logo=slack)](https://flowset-io.slack.com/)

---

![Flowset Control Community](img/preview.png)

---

</div>

**Key Features**
- **Connection Management:** Easily set up connections to various BPM engines and switch between them as needed.
- **Process Browsing:** Navigate through the processes deployed to the engine.
- **Process Deployment:** Deploy a new version of a business process with a convenient diagram preview.
- **Instance Management:** Manage process instances currently running on the BPM engine.
- **User Task Management:** View user tasks with the ability to reassign them.

### Supported BPM engines

Flowset Control Community can connect to multiple engine families:

| Family | Engine types | REST API |
|--------|----------------|----------|
| Camunda 7–compatible | Camunda 7, Operaton, Fluxnova, CIB seven | Camunda 7 `engine-rest` |
| Flowable | Flowable (OSS **8.0.0** BPMN + DMN + CMMN) | Flowable Process API; DMN at `/dmn-api` and CMMN at `/cmmn-api` (see below) |

**Camunda 7–compatible engines** support the full community feature set, including DMN (decision definitions and instances), external tasks, batch operations, and migration where the engine exposes them.

**Flowable** (Process API + DMN + CMMN) supports:

- **Deployments** and **process definitions** — view, BPMN diagram/XML, suspend, activate, delete
- **Process instances** — start, view, suspend, activate, terminate
- **User tasks** — view, assign, unassign, complete
- **Variables** — runtime and historic, create, update, binary upload/download, delete
- **Activities** — runtime and historic activity instances on process instances
- **Jobs** — executable, timer, suspended, and dead-letter jobs (view and retry)
- **Runtime incidents** — dead-letter jobs with stack traces; retry via move back to the executable queue (engine default retry count)
- **Dashboard** — statistics and the incidents card
- **DMN** — decision definitions and decision instances (see [Flowable DMN](#flowable-dmn))
- **CMMN** — case definitions and case instances (see [Flowable CMMN](#flowable-cmmn))

The following are **not** enabled for Flowable yet: external tasks, batch operations, and migration. Camunda-only deployment and termination options (for example skip listeners / IO mappings) are hidden for Flowable connections.

**Connecting to Flowable:** In **BPM engines**, choose engine type **Flowable** and set the **Base URL** to the Process API root only (DMN and CMMN are not separate connection settings):

- [digitilius/flowable-engine](https://github.com/digitilius/flowable-engine) (Flowable 8): `http://localhost:8080/process-api` when started with `./gradlew bootRun`, or `http://127.0.0.1:8085/process-api` with its Docker Compose stack
- Official REST WAR (`flowable/flowable-rest`): `http://localhost:8080/flowable-rest/service` (see [docker-compose/docker-compose-flowable.yaml](docker-compose/docker-compose-flowable.yaml))

Flowset Control derives the DMN and CMMN REST base URLs from this Process API URL (for example `…/process-api` → `…/dmn-api` and `…/cmmn-api`, `…/flowable-rest/service` → `…/flowable-rest/dmn-api` and `…/flowable-rest/cmmn-api`).

Enable **HTTP Basic** authentication with an administrator account that can call `GET /management/**` (required for the connection version check). On digitilius/flowable-engine use `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD`; the application account cannot access `/management/**`. Configure the engine history level to **`audit`** or **`full`** so historic process instances, tasks, activities, variables, DMN executions, and CMMN history are available in the UI.

#### Flowable DMN <a name="flowable-dmn"></a>

**Engine requirements.** The BPM engine must expose Flowable’s DMN REST API at `/dmn-api` next to the Process API. For a Spring Boot engine, add `flowable-spring-boot-starter-dmn-rest` and `flowable-dmn-spring-configurator` on the classpath (and allow authenticated access to `/dmn-api/**` in security configuration). The `flowable/flowable-rest` image in Docker Compose already includes DMN. No extra URL field is needed in Flowset Control: only the Process API base URL is configured; `/dmn-api` is resolved automatically.

**Supported in the UI:**

- **Decisions** menu — list and detail of decision definitions; decision table viewer and DMN XML tab; execution counts per version
- **Decision instances** — historic decision executions; inputs and outputs; matched rule highlighted on the decision table when audit data is available
- **Process instance history** — **Decisions** tab listing executions started from the process
- **Process diagrams** — decision tasks can link to related executions (BPMN must include a **BPMNDiagram** layout for the diagram to render)
- **Upload** — `.dmn` files via **Decisions → Deploy** or **Deployments → Create**; mixed BPMN + DMN uploads deploy processes and decisions separately (after a DMN-only upload you are taken to the decisions list or a single new decision)

**Limitations compared with Camunda 7:**

- **DMN 1.3** only (older DMN 1.1 models are rejected by the engine)
- No **decision requirements diagram (DRD)** support
- On the **Decisions** list there is no **version tag** filter; on **decision instances** the **evaluated after/before** range filter and **process definition** filter/column are hidden (**evaluation time** is still shown)
- **Deployment id** for a decision is shown but not linked (DMN deployments are separate from process deployments)
- BPMN **diagrams** need explicit diagram interchange in the model; without it the viewer may appear empty

#### Flowable CMMN <a name="flowable-cmmn"></a>

**Engine requirements.** The BPM engine must expose Flowable’s CMMN REST API at `/cmmn-api` next to the Process API. For a Spring Boot engine, add `flowable-spring-boot-starter-cmmn-rest` on the classpath (and allow authenticated access to `/cmmn-api/**` in security configuration). No extra URL field is needed in Flowset Control: only the Process API base URL is configured; `/cmmn-api` is resolved automatically from that REST URL.

**Supported in the UI** (Flowable connections only; menus are hidden for Camunda):

- **CMMN** menu — **Case definitions** and **Case instances**
- **Case definitions** — list (filter by key/name, latest versions) and detail; CMMN XML tab; PNG diagram when the model includes CMMNDI layout; version history; case instances for the definition; **Start case** (runtime case instance with optional variables and business key)
- **Case instances** — single list for **active** and **completed** cases (instance state filter); filters by definition key and business key; detail with **stage overview** strip, **plan items** table (stages, tasks, milestones, and other item states), **milestones** tab, **variables** (runtime or historic depending on instance state), **human tasks** tab with **claim**, **unclaim**, and **complete** on active cases, **terminate** for active cases, and a **diagram** tab (PNG from the engine for active instances)
- **Upload** — `.cmmn`, `.cmmn.xml`, `.cmmn10.xml`, and `.cmmn11.xml` via **Deployments → Create** (or deploy actions); mixed **BPMN + DMN + CMMN** uploads deploy to the process, DMN, and CMMN APIs separately with a per-file outcome summary (after a **CMMN-only** upload you are taken to the case definitions list or a single new case definition)

**Limitations compared with a full case-management workbench:**

- **CMMN 1.1** namespace only (models without the OMG CMMN 1.1 model namespace are rejected before deploy)
- Case **diagrams** are static PNG images from the engine; there is **no runtime highlighting** of active plan items on the diagram
- No **plan-item actions** (for example manual trigger, enable, disable, or change state on individual plan items)
- **Deployment id** for a case definition is shown but not linked (CMMN deployments are separate from process deployments)

Flowset Control Community is built using the open-source [Jmix](https://www.jmix.io) framework.

## Table of Contents

- [Running the Application](#running-the-application)
   - [Docker Image](#docker-image)
   - [Using Sources](#using-sources)
- [Usage](#usage)
   - [Connecting to BPM Engines](#connecting-to-bpm-engines)
   - [Working with Processes](#working-with-processes)
     - [Deploying a Process](#deploying-a-process)
     - [Uploading a Deployment](#uploading-a-deployment)
     - [Starting a Process](#starting-a-process)
   - [Managing Process Instances](#managing-process-instances)
   - [User Tasks](#user-tasks)
   - [Incidents](#incidents)
   - [Configuring Users](#configuring-users)
- [Running the Tests](#running-the-tests)  
   - [Running Integration Tests](#running-integration-tests) 
   - [Running UI Tests](#running-ui-tests) 
- [License](#license) 


## Running the Application <a name="running-the-application"></a>

You can run Flowset Control Community using either a Docker image or from source code.

### Docker Image <a name="docker-image"></a>
This method allows running Flowset Control Community with a pre-built Docker image.

**Prerequisites:**

You must have the following installed:
1. Docker
2. Docker Compose

Instructions can be found [here](docker-compose/README.md).

### Using Sources <a name="using-sources"></a>
This method allows building and running Flowset Control Community locally with Gradle.

**Prerequisites:**

You must have the following installed:
1. Git
2. Java 21 (JDK and JRE)
3. PostgreSQL

The project is built with Gradle 9, which is provided by the Gradle wrapper (`gradlew`), so no local Gradle installation is required.

**Instructions:**

1. Clone the repository:
    ```shell
     git clone https://github.com/flowset/flowset-control-community
    ```
2. Configure a PostgreSQL database.
   Flowset Control Community stores data such as connections to BPM engines in the database. 
   Flowset Control Community requires a PostgreSQL database by default:
   - Name: `flowset-control`
   - Connection username: `root`
   - Connection password: `root`
3. Navigate to the cloned project directory and open a terminal.
4. Run the following command:
   ```shell
    .\gradlew bootRun
   ```
The application is now running at http://localhost:8081 in the browser.

> **Note:** `bootRun` activates the `dev` Spring profile, which prefills the login form with the
> default `admin/admin` credentials for convenience. Production builds (`bootJar`) do not activate
> this profile, so the login form is empty. When starting the app directly from the IDE (running the
> `Application` main class instead of `bootRun`), add `dev` to the active profiles of the run
> configuration to get the same behavior.

## Usage <a name="usage"></a>
Flowset Control Community requires authenticated access. An administrative user with the credentials `admin/admin` is provided 
from the start. To add more users, see the [Configuring Users](#configuring-users) section.

### Connecting to BPM Engines <a name="connecting-to-bpm-engines"></a>
To add a connection to a running BPM engine, follow these steps:

1. Navigate to the **BPM engines** view using the application menu.
2. Click **Create**.
3. In the **New BPM engine** view, provide the following details:
    - _Name_: a short name for your server where BPM engine is running. (e.g., `Dev stand`).
    - _Base URL_.
4. If the target BPM engine requires authenticated access, set the **Enabled** checkbox in the Authentication group to true.
   You can then configure the credentials needed for this connection.
5. Click the **OK** button to save the connection.

   For **Flowable**, set engine type to **Flowable**, use a Process API base URL as described in [Supported BPM engines](#supported-bpm-engines), enable HTTP Basic, and use credentials with access to `/management/**`. Inside the Docker Compose stack, use `http://flowable-rest:8080/flowable-rest/service` with the admin user from [docker-compose/.env](docker-compose/.env).

![engine-list-view.png](img/engine-list-view.png)

You can configure as many connections as needed.

In the upper right corner, you can see which engine Flowset Control Community is currently connected to.

![engine-state.png](img/engine-state.png)

To switch to another configured BPM engine, click the **Edit** button next to the engine status badge.

![engine-detail-view.png](img/engine-detail-view.png)

### Working with Processes <a name="working-with-processes"></a>

To view the business processes deployed on the selected BPM engine, click the **Processes** item in the application menu.
The **Processes** view will open, enabling you to filter and sort deployed processes displayed in the table.
By default, only the latest versions of deployed processes are displayed.

The following actions are also available:
- **Refresh:** reloads process list from the BPM engine.
- **Deploy:** an action to deploy a BPMN 2.0 XML to the BPM engine.
- **Remove:** removes selected deployed processes and associated instances.
- **Activate:** activates suspended process versions and associated instances.
- **Suspend:** suspends active process versions and their associated instances.
- **View:** displays the details of the deployed process such as diagram, BPMN 2.0 XML and more.

![process-list-view.png](img/process-list-view.png)

#### Deploying a Process <a name="deploying-a-process"></a>
You can deploy a new process or a new version of an existing process using the **Deploy** action available in the **Processes** view (and the **Decisions** view for decisions). The action opens the **Upload deployment** view described below.

#### Uploading a Deployment <a name="uploading-a-deployment"></a>
A deployment with several resources (processes, decisions, forms, scripts, images) can be created at once using the **Create** button in the **Deployments** view, or the **Deploy** button in the **Processes** and **Decisions** views.
Clicking the button opens the **Upload deployment** view.

![deployment-upload-view.png](img/deployment-upload-view.png)

**Files.** Click **Upload** and select a file; repeat for every file of the deployment. The file type is defined by the extension:

| Type | Extensions |
|------|------------|
| BPMN | `.bpmn`, `.bpmn20.xml` |
| DMN | `.dmn`, `.dmn11.xml` |
| CMMN | `.cmmn`, `.cmmn.xml`, `.cmmn10.xml`, `.cmmn11.xml` |
| JSON form | `.form` |
| HTML form | `.html`, `.htm` |
| Script | `.js`, `.groovy`, `.py`, `.rb`, `.kts`, `.scala`, `.jexl` |
| Image | `.png`, `.jpg`, `.jpeg`, `.gif`, `.svg`, `.webp`, `.bmp` |
| Other | any other extension: the file is deployed as is, e.g. a template or a data file referenced by a process |

The number and the size of the files are limited by the following application properties:

| Property | Default | Description |
|----------|---------|-------------|
| `flowset.control.ui.deployment-upload-max-files` | `50` | Maximum number of files in a single deployment |
| `flowset.control.ui.deployment-upload-max-file-size-bytes` | `10485760` | Maximum size of a single file, in bytes |

The deployment name is set to the name of the first BPMN file by default and can be changed. If **Skip unchanged resources** is selected, a resource is deployed only if it differs from the latest deployed version with the same name.
Select a file in the grid to preview its content (diagram, decision table, form, image or source).

**Checks.** The file type is defined by the extension; an empty file, a file that is too large or a duplicate file name gets the **Error (N)** status. Clicking the status opens the list of the problems. The content of the files is checked by the engine on deployment.

**Result.** Clicking **Deploy** sends the files to the engine, which creates a deployment only if it accepts all of them. If the engine rejects a file, nothing is deployed: the file gets the **Error** status with the number of problems, clicking the status opens the full report, and the other files are marked as **Not checked**, because the engine stops at the first rejected file.
After a successful deployment, the details of the created deployment are opened (or, for **Flowable** DMN-only uploads, the decisions list or a single decision detail; for **Flowable** CMMN-only uploads, the case definitions list or a single case definition detail) and a notification shows the number of the deployed processes, decisions, case definitions, and forms.

**Permissions.** The **Create** and **Deploy** buttons are available to users with the permission to create deployments (`deployment.create`). The permission covers every resource type.

#### Starting a Process <a name="starting-a-process"></a>

To start a process instance immediately, simply click the **Start** button for the desired process.

To specify process variables prior to starting an instance, follow these steps:

1. Click **View** for the desired process.
2. Add required variables in the **Start process** dialog.
3. Click the **Start** button to start the process.

![start-process-dialog.png](img/start-process-dialog.png)

### Managing Process Instances <a name="managing-process-instances"></a>

To view process instances stored in the BPM engine, use the **Process instances** item in the application menu.

The **Process instances** view allows you to sort and filter the process instances loaded from the BPM engine. 
By default, only active instances are shown.

![process-instance-list-view.png](img/process-instance-list-view.png)

To view the execution details of a specific process instance, click the **View** button.

In the **Process instance** view, you can view runtime and history data related to this instance, including completed
and current activities, variable values, and more.

The right panel provides actions available for the process instance such as viewing instance information, activating 
or suspending the instance.

![process-instance-detail-view.png](img/process-instance-detail-view.png)

### User Tasks <a name="user-tasks"></a>

You can view active user tasks by selecting the **User tasks** item in the application menu. The **User tasks** view 
will open, enabling you to filter and sort the active tasks associated with the selected BPM engine. For tasks that are
not suspended, you have the option to complete or reassign them.

![user-task-list-view.png](img/user-task-list-view.png)

### Incidents <a name="incidents"></a>

You can view all opened incidents for the selected BPM engine by selecting the **Incidents** item in the application menu.
In addition to viewing, you can also increase the number of retries for incidents related to failed jobs and external tasks.

![incident-list-view.png](img/incident-list-view.png)

### Configuring Users <a name="configuring-users"></a>
Flowset Control Community stores users in the `USER_` table in the configured database.

#### Adding Users <a name="add-a-user"></a>

To add a new user, follow these steps:
1. Log in to Flowset Control Community with administrator credentials (by default, `admin/admin`).
2. In the menu, go to **Security** -> **Users** and then click the **Create** button.

![user-list-view.png](img/user-list-view.png)

3. In the opened **User** view, fill the required fields:
   - **Username**: should be a unique value
   - **Password** and **Confirm password**
4. Click **OK** to save the user.

![user-detail-view.png](img/user-detail-view.png)

#### User Permissions

Newly created users do not have any permissions and thus cannot log in to the application or use any of its functionality. 
To grant permissions to a user, follow these steps:

1. Select a user in the table and click the **Role assignments** button.
2. Click the **Add** button in the **Resource roles** group.
3. Select the row with the name **Full Access** and click the **Select** button.
4. Click **OK** to save.

![role-assignments-view_1.png](img/role-assignments-view_1.png)

![role-assignments-view_2.png](img/role-assignments-view_2.png)

The user can now log in to Flowset Control Community and use all the functionality.

## Running the Tests <a name="running-the-tests"></a>

### Running Integration Tests <a name="running-integration-tests"></a>
**Prerequisites:**

You must have the following installed:

1. Docker

Flowset Control Community tests use [Testcontainers](https://testcontainers.com/) to run database and BPM engine containers.
and do not require a pre-prepared running instances for them.

To run all integration tests in Flowset Control Community, use the following command:

```shell
.\gradlew test -PintegrationTests
```

By default, all integration tests related to the BPM engine features are performed on the Camunda Run (version 7.22) which
does not have the configured authentication.
It is possible to run tests for a specific BPM engine version and authentication using the `test-engine` Spring
profile.

When the `test-engine` profile is enabled as the active profile, the following application properties become available:

1. `flowset.control.testing.engine.type` - a type of BPM engine. Supported values: `camunda_7`. Default value:
   `camunda_7`.
2. `flowset.control.testing.engine.docker-image` - the full docker image of the BPM engine. Supported
   values: [Camunda Run docker images](https://hub.docker.com/r/camunda/camunda-bpm-platform/tags?name=run).
   Default value: `camunda/camunda-bpm-platform:run-7.22.0`
3. `flowset.control.testing.engine.auth-type` - an authentication type for the BPM engine used in the tests. Supported values:
   `Basic`. Default value: null.

You can pass the values of these properties as environment variables or by using the `-P` prefix in the Gradle task command.

**Example 1: Run tests for Camunda Run (version 7.21)**

Using environment variables in PowerShell:

```shell
  SPRING_PROFILES_INCLUDE=test-engine;FLOWSET_CONTROL_TESTING_ENGINE_DOCKER_IMAGE=camunda/camunda-bpm-platform:run-7.21.0 .\gradlew test -PintegrationTests
```

Using Gradle command properties:

```shell
  .\gradlew test -PintegrationTests -Dspring.profiles.include=test-engine -Dflowset.control.testing.engine.docker-image=camunda/camunda-bpm-platform:run-7.21.0
```

**Example 2: Run tests for the default engine (Camunda Run 7.22) with basic authentication configured**

Using environment variables in PowerShell:

```shell
  SPRING_PROFILES_INCLUDE=test-engine;FLOWSET_CONTROL_TESTING_ENGINE_AUTH_TYPE=Basic .\gradlew test -PintegrationTests
```

Using Gradle command properties:

```shell
  .\gradlew test -PintegrationTests -Dspring.profiles.include=test-engine -Dflowset.control.testing.engine.auth-type=Basic
```

### Running UI Tests <a name="running-ui-tests"></a>

**Prerequisites:**

You must have the following running:

1. External Flowset Control instance:
   - Running with the Spring profile `ui-test`
   - Connected to the database supported multiple connections, e.g., PostgreSQL
2. External running BPM engine instance (e.g., Camunda 7)

**Example: Start Flowset Control from sources for UI tests**

MacOS and Linux:
```shell
./gradlew bootRun -Dspring.profiles.active=ui-test
```

Windows:

```shell
.\gradlew bootRun "-Dspring.profiles.active=ui-test"
```

**Example: Run tests for Camunda 7 without authentication running locally on port 8088**

MacOS and Linux:
```shell
./gradlew test -PuiTests -Dflowset.control.testing.ui.engine.rest-base-url=http://localhost:8088/engine-rest
```
Windows:

```shell
.\gradlew test -PuiTests "-Dflowset.control.testing.ui.engine.rest-base-url=http://localhost:8088/engine-rest"
```
A full list of available properties can be found in the [application-ui-test.properties](src/test/resources/application-ui-test.properties) file.

## License <a name="license"></a>
Flowset Control Community is an open-source project distributed under the [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) license. 
