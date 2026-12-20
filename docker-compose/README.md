This repository contains links to Flowset Control resources and supporting configuration files for running Docker Compose as a local development option.

## Using Docker Compose

The following Docker Compose files are provided:
1. [docker-compose-core.yaml](docker-compose-core.yaml) which contains these components:
    - **Flowset Control**
    - PostgresQL which is used by **Flowset Control**

   **Note:** This Docker Compose is suitable when you need to connect to already running external BPM engines (Operaton, Flowable, and others).
2. [docker-compose-full.yaml](docker-compose-full.yaml) which contains these components:
    - **Flowset Control**
    - PostgresQL which is used by **Flowset Control**
    - Operaton as the external BPM engine - an engine that runs on the `8082` port by default.
    - PostgresQL which is used by Operaton
3. [docker-compose-flowable.yaml](docker-compose-flowable.yaml) which contains these components:
    - **Flowset Control**
    - PostgresQL which is used by **Flowset Control**
    - **Flowable REST** (`flowable/flowable-rest`) on port `8080` by default (Process API root: `http://<host>:8080/flowable-rest/service`; DMN API: `http://<host>:8080/flowable-rest/dmn-api`; CMMN API: `http://<host>:8080/flowable-rest/cmmn-api` — Flowset Control discovers DMN and CMMN from the Process API URL automatically)
    - PostgresQL which is used by Flowable REST (host port `5434`)

   **DMN:** The bundled `flowable-rest` image includes DMN REST. Connect with engine type **Flowable** and base URL `http://flowable-rest:8080/flowable-rest/service` only; menus **Decisions** and **Decision instances** work without a separate DMN URL. Use DMN **1.3** models.

   **CMMN:** Case management in Flowset requires the engine to expose CMMN REST at `/cmmn-api`. For a Spring Boot engine, add `flowable-spring-boot-starter-cmmn-rest` and allow `/cmmn-api/**` in security. The bundled `flowable-rest` image must include CMMN REST for **Case definitions** and **Case instances** to work; otherwise use an external engine with CMMN enabled. See [Flowable CMMN](../README.md#flowable-cmmn) in the main README for UI capabilities and limits.

   **External Flowable 8 engine:** To use [digitilius/flowable-engine](https://github.com/digitilius/flowable-engine) (Flowable OSS 8.0.0, `/process-api`) instead of the bundled `flowable-rest` image, run `docker-compose-core.yaml` (or start Flowset Control from sources) and point a **Flowable** connection at your engine, for example `http://host.docker.internal:8080/process-api` or `http://127.0.0.1:8085/process-api`, with HTTP Basic admin credentials and history level `audit` or `full`. DMN requires `flowable-spring-boot-starter-dmn-rest` and `flowable-dmn-spring-configurator` on the engine and access to `/dmn-api/**`. CMMN requires `flowable-spring-boot-starter-cmmn-rest` and access to `/cmmn-api/**`.

## Published image

A prebuilt image is published to GitHub Container Registry by the [Publish image](../.github/workflows/image.yml) workflow when a git tag `v<version>` is pushed (for example `v0.1.0-flowable` publishes `ghcr.io/stasmakarov/flowset-control-community:0.1.0-flowable`). Published version tags are immutable. Run it with the same environment variables as in `docker-compose-core.yaml`:

```shell
docker pull ghcr.io/stasmakarov/flowset-control-community:0.1.0-flowable
```

## Running using Docker Compose

1. Clone this repository
2. Open a terminal 
3. Build a JAR from the sources using the following command (run from the root directory):
   ```shell
   .\gradlew clean bootJar -PbuildType=docker -Pvaadin.productionMode=true
   ```
   > For Windows, you need to use quotes
   >
   > ```shell
   > .\gradlew clean bootJar -PbuildType=docker "-Pvaadin.productionMode=true"
   >```

4. Go to the `docker-compose` directory:
   ```shell 
   cd docker-compose
   ```
5. Execute the following commands:
     - **Flowset Control only:** If you want to run Flowset Control without the Operaton engine, use:
        ```shell
        docker compose -f docker-compose-core.yaml up -d
        ```
        To check container statuses:
        ```shell
        docker container ls -f "name=flowset-control-app" -f "name=flowset-control-database"
        ```
    - **Flowset Control + external Operaton:** If you want to run not only Flowset Control, but also the Operaton engine, use
      ```shell
      docker compose -f docker-compose-full.yaml up -d
      ```
      To check container statuses:
      ```shell
      docker container ls -f "name=flowset-control-app" -f "name=flowset-control-database" -f "name=operaton-bpm-platform" -f "name=operaton-bpm-platform-database"
      ```
    - **Flowset Control + Flowable REST:** If you want Flowset Control with a local Flowable engine, use
      ```shell
      docker compose -f docker-compose-flowable.yaml up -d
      ```
      To check container statuses:
      ```shell
      docker container ls -f "name=flowset-control-app" -f "name=flowset-control-database" -f "name=flowable-rest" -f "name=flowable-rest-database"
      ```
      Flowable REST Swagger UI: [http://localhost:8080/flowable-rest/docs/](http://localhost:8080/flowable-rest/docs/) (default admin `rest-admin` / `test` from [.env](.env)). DMN endpoints are under `/flowable-rest/dmn-api` in the same API.

6. Open Flowset Control in your browser using the link [http://localhost:8081](http://localhost:8081) and login as `admin/admin`.
7. Configure your first connection to the BPM engine.

   **Operaton** (`docker-compose-full.yaml`):

   - **Engine type:** Operaton (or Camunda 7–compatible)
   - **Name**: any short name for the configuring engine, e.g. `Dev stand`
   - **Base URL**: `http://operaton-bpm-platform:8082/engine-rest`
   - **Authentication**: Enabled
   - **Authentication type**: Basic
   - **Username:** `admin`
   - **Password:** `admin`

   **Flowable REST** (`docker-compose-flowable.yaml`):

   - **Engine type:** Flowable
   - **Name**: e.g. `Local Flowable`
   - **Base URL**: `http://flowable-rest:8080/flowable-rest/service`
   - **Authentication**: Enabled
   - **Authentication type**: Basic
   - **Username:** `rest-admin` (or the value of `FLOWABLE_REST_ADMIN_USERNAME` in `.env`)
   - **Password:** `test` (or the value of `FLOWABLE_REST_ADMIN_PASSWORD` in `.env`)

8. Click **Test connection** to check that values are correct and the BPM engine is available.
9. Save the engine connection configuration.

Now you can deploy processes to the configured BPM engine and manage process instances running on this engine.

## Additional configuration
You can explore the environment variables used by services in the `.env` file and change them to run locally if necessary.
