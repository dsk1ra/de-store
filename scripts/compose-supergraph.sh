#!/usr/bin/env bash
# Composes the seven subgraph schemas into graph/supergraph.graphql.
# Run this whenever a service's schema.graphqls changes; the result is committed
# so the router can start without a schema registry.
set -euo pipefail

cd "$(dirname "$0")/../graph"

docker run --rm \
  -v "$PWD/..:/work" \
  -w /work/graph \
  -e APOLLO_ELV2_LICENSE=accept \
  ghcr.io/apollographql/rover:0.41.0 \
  supergraph compose --config supergraph.yaml \
  > supergraph.graphql

echo "Wrote graph/supergraph.graphql ($(wc -l < supergraph.graphql) lines)"
