# Deploying DE-Store on Kubernetes

The estate that `docker/docker-compose.yml` runs on one machine, running on a cluster:
one Helm chart, one Terraform root, and a script for the two things a cloud provider
would otherwise give you.

```
./up.sh                                   # cluster + images (local only)
terraform -chdir=terraform init
terraform -chdir=terraform apply          # namespace, ingress controller, the estate
open http://localhost:8080/login.html
```

`up.sh` takes a few minutes the first time — twelve JVM images to build, 1.3 GB to
push into the node. `apply` then waits until every pod is ready, so when it returns
the saga will run.

## What owns what

| Layer | Where | Why there |
|---|---|---|
| Cluster, image build, image load | `up.sh` | Local-only. A managed cluster and a registry replace this wholesale. |
| Namespace, ingress controller, the estate | `terraform/` | Identical on kind, EKS and GKE. |
| 25 workloads | `helm/destore/` | One chart. Adding a service is one entry in `values.yaml`. |

The split is the point: nothing under `terraform/` or `helm/` knows it is running on a
laptop. Moving to EKS is a cluster, a registry, and two variables:

```hcl
image_registry        = "123456789012.dkr.ecr.eu-west-2.amazonaws.com"
ingress_use_host_port = false   # the controller asks for a LoadBalancer instead
```

## The chart

Twelve Spring Boot services differ only by port, database and a few environment
variables, so there is one Deployment template ranging over `values.yaml`, not twelve
near-identical files. A service that declares `db:` gets its own Postgres StatefulSet,
its own PVC, and Kafka, Eureka and Zipkin wired in; that is where database-per-service
stops being a claim in a diagram.

Three decisions worth knowing about:

**Almost nothing in the application changed.** The supergraph names its subgraphs
`http://pricing-service:8082/graphql`, the gateway is configured with
`INVENTORY_SERVICE_URL=http://inventory-service:8083`, and Kubernetes Services carry
exactly those names in the namespace. Compose service names and Kubernetes Service names
being the same DNS is why this port needed almost no code.

The one exception is a line of Spring Security. auth-service permitted `/auth/**` and
nothing else, so every actuator path answered 403 — including the health endpoint a probe
reads, which made Kubernetes restart a service that was working. It now permits the health
group and only that; `/actuator/**` would have opened env and metrics with it. Compose
never caught this because it ran no healthcheck against auth-service.

**Eureka stays, and is now redundant.** Kubernetes Services already do discovery, so
the registry earns nothing here. Ripping it out means touching twelve services'
configuration to prove a point about a platform, so it keeps running and this
paragraph is the honest version of what a reader would otherwise assume.

**There is no startup ordering.** Compose had `depends_on: service_healthy`; Kubernetes
has restarts. A service whose database or broker is not up yet fails its startup probe,
gets restarted, and converges — so the first ninety seconds of an install look alarming
in `kubectl get pods` and are not. `startupProbe` gives each JVM 200 seconds before
liveness arms, which is what stops a slow boot from being mistaken for a hang.

## Operating it

```bash
kubectl -n destore get pods                       # 25 of them
kubectl -n destore logs -f deploy/order-service   # saga steps and compensations
kubectl -n destore port-forward svc/zipkin 9411:9411     # traces
kubectl -n destore port-forward svc/kafka 9092:9092      # consumer groups, offsets
helm -n destore diff upgrade destore ./helm/destore      # if you have the diff plugin
./down.sh                                         # delete the cluster
```

Everything the browser calls is same-origin through the ingress: `/` is the console,
`/api`, `/auth`, `/graphql` and `/actuator` go to the gateway, and the gateway routes
onward as it always did. Under compose the console still finds the gateway on port
8080 — `web/assets/js/utils.js` picks between the two by which port served the page.

## Two things that look like bugs and are not

**Every service crash-loops for the first minute or two.** Compose had
`depends_on: condition: service_healthy`; Kubernetes has restarts. A service whose
database or broker is not up yet fails its startup probe, is restarted, and converges.
`startupProbe` gives each JVM 200 seconds before liveness arms, because a liveness probe
that fires during a slow boot turns a cold start into a crash loop across the estate.

**The ingress answers nothing, and the controller is `1/1 Running`.** The node runs the
whole cluster inside one container, so the container runtime's default pids limit — 2048
under podman — is a ceiling on 25 pods rather than on one workload. During the boot storm
nginx loses the race, fails `pthread_create` with `EAGAIN`, and ends up bound to 443 but
not 80: a controller that reports healthy and serves nothing. `up.sh` raises the limit
before anything is scheduled. If you build the cluster by hand, do the same:

```bash
podman update --pids-limit=-1 destore-control-plane
```

One related trap: the controller holds hostPort 80, and only one pod can. A
`kubectl rollout restart` deadlocks, because the new pod cannot bind until the old one
exits and the old one will not exit until the new one is ready. Delete the pod instead.

## Not done

- One Kafka broker and one Postgres per database, no replicas. Strimzi and an operator
  or a managed database are the answer if you want to survive losing a node, and
  neither belongs in a chart that has to come up on a laptop.
- Zipkin keeps spans in memory, so traces die with the pod.
- The Postgres password is a Secret with a hardcoded default, which is a Secret in name
  only. `--set postgres.password` or External Secrets for anything real.
- No HPA. Nothing here has load worth scaling to.
