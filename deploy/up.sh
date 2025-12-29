#!/usr/bin/env bash
# Local stand-in for the two things a cloud gives you: a cluster, and a registry the
# cluster can pull from. On EKS or GKE this script is replaced by your cluster module
# plus a push to ECR or Artifact Registry — deploy/terraform is identical either way.
#
#   ./deploy/up.sh && terraform -chdir=deploy/terraform apply
set -euo pipefail
cd "$(dirname "$0")/.."

CLUSTER=destore
TAG=1.0.0
SERVICES=(eureka-server auth-service pricing-service inventory-service finance-service
          notification-service order-service fulfilment-service client-service
          analytics-service finance-approval-automation api-gateway)

if docker info >/dev/null 2>&1; then
  RUNTIME=docker
else
  RUNTIME=podman
  export KIND_EXPERIMENTAL_PROVIDER=podman   # kind still calls this experimental; it works
fi
echo "container runtime: $RUNTIME"

# 1. Jars. The Dockerfiles copy a built jar rather than building inside the image, so
#    the jars have to exist first. No Maven on the box is not a reason to install one.
if ! ls order-service/target/order-service-*.jar >/dev/null 2>&1; then
  echo "==> building jars"
  if command -v mvn >/dev/null 2>&1; then
    mvn -q -DskipTests package
  else
    "$RUNTIME" run --rm -v "$PWD":/w:z -v destore-m2:/root/.m2 -w /w \
      docker.io/library/maven:3.9-eclipse-temurin-17 mvn -q -DskipTests package
  fi
fi

# 2. Images. The two under deploy/images bake in what compose bind-mounts from the
#    host, because a bind mount has no equivalent on a remote node.
echo "==> building images"
for s in "${SERVICES[@]}"; do
  "$RUNTIME" build -q -t "localhost/destore/$s:$TAG" "$s" >/dev/null
  echo "    $s"
done
"$RUNTIME" build -q -t "localhost/destore/web:$TAG"           -f deploy/images/web.Dockerfile    . >/dev/null
"$RUNTIME" build -q -t "localhost/destore/apollo-router:$TAG" -f deploy/images/router.Dockerfile . >/dev/null

# 3. Cluster.
if ! kind get clusters 2>/dev/null | grep -qx "$CLUSTER"; then
  echo "==> creating cluster"
  kind create cluster --config deploy/kind-config.yaml
fi

# 4. The node runs the whole cluster in one container, so the runtime's default pids
#    limit of 2048 is a ceiling on 25 pods, not on one workload. nginx loses the race
#    during the boot storm and comes up bound to 443 but not 80, which reads as a
#    broken ingress and is not. Raise it before anything is scheduled.
if [ "$RUNTIME" = podman ]; then
  podman update --pids-limit=-1 "${CLUSTER}-control-plane" >/dev/null
else
  echo "note: docker sets no pids limit by default; nothing to raise"
fi

# 5. Images into the node. An archive, not `kind load docker-image`: that path looks
#    the image up in a docker daemon and cannot see a rootless podman store.
echo "==> loading images into the node"
ALL=("${SERVICES[@]/#/localhost/destore/}") ; ALL=("${ALL[@]/%/:$TAG}")
ALL+=("localhost/destore/web:$TAG" "localhost/destore/apollo-router:$TAG")
ARCHIVE=$(mktemp -t destore-images-XXXXXX.tar)
trap 'rm -f "$ARCHIVE"' EXIT
if [ "$RUNTIME" = podman ]; then
  podman save --multi-image-archive -o "$ARCHIVE" "${ALL[@]}"
else
  docker save -o "$ARCHIVE" "${ALL[@]}"
fi
kind load image-archive --name "$CLUSTER" "$ARCHIVE"

echo
echo "cluster ready. now:  terraform -chdir=deploy/terraform init && terraform -chdir=deploy/terraform apply"
