# ADR 5 — Kubernetes deployment: one templated chart, Terraform above it

**Status:** accepted

## Context

`docker/docker-compose.yml` brings the estate up on one machine and will never do more
than that: it has no scheduler, no restart policy worth the name, no way to express that
this service needs a volume that survives the container, and no path onto anything a
company actually runs. Compose is where the system was built. It is not where it runs.

Three questions had to be answered to put it on a cluster.

**How much YAML.** Twelve Spring Boot services differ by port, by which database they
own, and by a handful of environment variables. Nine Postgres instances differ by
database name. Written out per service that is roughly 1,500 lines of near-identical
manifests, where the diff between two files is three tokens and a reader cannot tell
which three.

**Who creates the cluster.** Terraform can create a kind cluster through a community
provider, and a managed cluster through the vendor's module. Doing both puts a
local-only resource in the same root module as everything portable, and puts the image
load — which has to happen after the cluster exists and before the chart installs —
inside Terraform as a provisioner.

**What happens to the application.** The obvious risk in a port like this is that
"deploy it on Kubernetes" quietly becomes "rewrite the services for Kubernetes", at
which point the thing being deployed is no longer the thing that was built.

## Decision

**One chart, templates that range over values.** `deploy/helm/destore` has a single
Deployment/Service template that iterates `.Values.services`, and a single
StatefulSet/Service/PVC template that iterates the subset declaring a `db`. Adding a
service is one map entry. The chart is 9 template files for 52 objects.

**Terraform owns what is portable; a script owns what is local.**
`deploy/terraform` creates the namespace, installs ingress-nginx, and installs the
chart — the same three resources against kind, EKS or GKE. `deploy/up.sh` builds the
images, creates the kind cluster and loads the images into the node, which is precisely
the work that a container registry and a cluster module replace in a cloud account.

**Almost nothing in the application changed** — one line of Java and no
`application.yml`. That is not restraint, it is a property that fell out of how the
system was already wired: the supergraph names its subgraphs `http://pricing-service:8082/graphql`,
the gateway is configured with `INVENTORY_SERVICE_URL=http://inventory-service:8083`,
and a Kubernetes Service named `pricing-service` in the namespace resolves to exactly
that. Compose service names and Kubernetes Service names are the same DNS names.

The one line: auth-service's `SecurityConfig` permitted `/auth/**` and nothing else, so
every actuator path answered 403. A Kubernetes probe reads health over HTTP, got the 403,
and restarted a service that was working — compose never noticed because it ran no
healthcheck against auth-service. It now permits the health group and only the health
group, because `/actuator/**` would have opened env and metrics along with it. Being
probeable is a platform requirement, so this belongs in the service, not worked around
with a TCP probe that would have hidden it.

Two things outside the JVM also had to change, both for the same reason — compose
bind-mounts host files, and a bind mount has no equivalent on a node that is not your
laptop. The Apollo Router's supergraph and the console's static files are now baked into
images (`deploy/images/`). The console also had its API base hardcoded to
`http://localhost:8080`; behind an ingress it is same-origin, so it now picks between
the two by which port served the page.

## Consequences

- `./deploy/up.sh && terraform apply` produces a working estate from a clean machine,
  and `apply` does not return until every pod is ready, so a green apply means the saga
  will run. `scripts/smoke-test.sh` proves it does, unchanged apart from an env var that
  skips the per-service health checks that only compose can reach.
- Moving to EKS or GKE is a cluster, a registry, and two variables: `image_registry`
  and `ingress_use_host_port`. Nothing else in `terraform/` or `helm/` knows where it
  is running.
- **Eureka is now redundant and still running.** Kubernetes Services do discovery; the
  registry earns nothing on a cluster. Removing it means editing twelve services to
  make a point about a platform, so it stays, and this line is the honest version of
  what a reader would otherwise have to guess.
- **Startup ordering is gone, and that is the correct answer.** Compose had
  `depends_on: condition: service_healthy`. Kubernetes has restarts: a service whose
  database is not up yet fails its startup probe, is restarted, and converges. The
  first ninety seconds of an install look alarming and are not. `startupProbe` gives
  each JVM 200 seconds before liveness arms, because a liveness probe that fires during
  a slow boot turns a cold start into a crash loop across the whole estate.
- The Postgres credentials moved from plain compose environment variables into a
  Secret. It has a hardcoded default, so it is a Secret in name only until it is set
  from outside.
- Single Kafka broker, one Postgres per database, no replicas, in-memory Zipkin. The
  chart has to come up on a laptop, and a Strimzi operator or a managed database does
  not. `deploy/README.md` lists what that costs.
- `kind load docker-image` cannot see a rootless podman image store, so `up.sh` saves a
  multi-image archive and loads that instead. Slower, and it works with either runtime.
- Two failures were worth the time it took to find them, because neither presents as what
  it is. Kafka in KRaft mode votes for its own controller at `kafka-0.kafka:9093`, a
  per-pod DNS name that a headless Service does not publish until the pod is Ready — and
  the pod cannot become Ready until it has reached that name. `publishNotReadyAddresses`
  breaks the deadlock. Separately, a whole cluster inside one container makes the
  runtime's default pids limit of 2048 a cluster-wide ceiling: nginx fails
  `pthread_create` during the boot storm and ends up bound to 443 but not 80, reporting
  `1/1 Running` while serving nothing. Both look like configuration errors in the chart
  and are properties of running a cluster on one machine.
