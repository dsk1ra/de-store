#!/usr/bin/env bash
# terraform destroy first if you want to watch it unwind; deleting the cluster takes
# the state's objects with it either way.
set -euo pipefail
docker info >/dev/null 2>&1 || export KIND_EXPERIMENTAL_PROVIDER=podman
kind delete cluster --name destore
