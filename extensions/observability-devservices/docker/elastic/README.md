# All-in-One Elastic Observability Image

Single-container image bundling Elasticsearch, Kibana, and APM Server for
Quarkus Dev Services. Modeled after `grafana/docker-otel-lgtm`.

## Components

| Component     | Port | Purpose                        |
|---------------|------|--------------------------------|
| Elasticsearch | 9200 | Storage and search             |
| Kibana        | 5601 | Dashboards and UI              |
| APM Server    | 8200 | OTLP ingestion (gRPC and HTTP) |

APM Server natively accepts OpenTelemetry data on port 8200, so Quarkus
applications can send traces, metrics, and logs using the standard OTLP
exporters without any additional configuration.

## Building

The `build.sh` script builds multi-arch images (amd64 + arm64) and pushes
them to a registry:

```bash
# Default: docker.io/alesj/otel-elastic:0.1.0
./build.sh

# Custom image name and version
./build.sh docker.io/youruser/otel-elastic 0.2.0
```

The script builds each platform separately to avoid disk-space issues with
large multi-stage builds, then combines them into a single multi-arch
manifest using `docker buildx imagetools`.

Prerequisites: Docker with BuildKit support (`docker buildx`).

## Running Standalone

```bash
docker run --rm -p 9200:9200 -p 5601:5601 -p 8200:8200 \
    docker.io/alesj/otel-elastic:0.1.0
```

## Configuration

| Variable                          | Default              | Description                      |
|-----------------------------------|----------------------|----------------------------------|
| `ELASTIC_PASSWORD`                | `changeme`           | Password for the `elastic` user  |
| `ES_JAVA_OPTS`                    | `-Xms512m -Xmx512m`  | Elasticsearch JVM options        |
| `ELASTICSEARCH_EXTRA_ARGS`        | (none)               | Extra `-E` flags for Elasticsearch |
| `KIBANA_EXTRA_ARGS`               | (none)               | Extra `--` flags for Kibana      |
| `APM_SERVER_EXTRA_ARGS`           | (none)               | Extra flags for APM Server       |
| `KIBANA_REPORTING_ENABLED`        | `false`              | Enable Kibana reporting plugin   |
| `KIBANA_CANVAS_ENABLED`           | `false`              | Enable Kibana canvas plugin      |
| `KIBANA_SECURITY_SOLUTION_ENABLED`| `false`              | Enable security solution         |
| `KIBANA_CASES_ENABLED`            | `false`              | Enable cases plugin              |

## Endpoints

Once running, the following endpoints are available:

- **Elasticsearch:** `http://localhost:9200` (auth: `elastic` / `$ELASTIC_PASSWORD`)
- **Kibana:** `http://localhost:5601`
- **APM / OTLP gRPC:** `localhost:8200`
- **APM / OTLP HTTP:** `http://localhost:8200`
- **Kibana MCP:** `http://localhost:5601/api/agent_builder/mcp`

## Health Check

The built-in health check polls all three components. A container is healthy
when Elasticsearch, Kibana, and APM Server are all responding.

## Architecture

The image is based on `ubi9-minimal` and uses a multi-stage build to extract
binaries from the official Elastic images. All processes run under a shared
`elastic` user (UID 1000). The image supports running as an arbitrary UID
for OpenShift compatibility.

Startup order: Elasticsearch starts first, then a Kibana service-account
token is created, and finally Kibana and APM Server start in parallel.
