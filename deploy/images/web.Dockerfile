# Build context is the repository root: podman build -f deploy/images/web.Dockerfile .
FROM docker.io/library/nginx:alpine
COPY web/ /usr/share/nginx/html/
