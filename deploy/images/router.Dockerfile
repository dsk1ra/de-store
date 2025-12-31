# Build context is the repository root: podman build -f deploy/images/router.Dockerfile .
# The supergraph is a build artefact of scripts/compose-supergraph.sh; baking it in
# keeps the router self-contained instead of depending on a host mount.
FROM ghcr.io/apollographql/router:v1.59.1
COPY graph/supergraph.graphql /dist/schema/supergraph.graphql
COPY graph/router.yaml /dist/config/router.yaml
