# The Workix web app and the public web server in front of the API, as a container image.
#   docker build -t workix-frontend frontend
FROM node:24-alpine AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# Caddy, the web server, built here instead of taken ready-made: its official program is only rebuilt with a new Caddy
# release, so security fixes in Go and its libraries would arrive months later. When the image scan reports one of these
# libraries, raise it here; when a Caddy release contains the version itself, remove the line.
FROM caddy:2.11-builder-alpine AS server
RUN xcaddy build \
    --replace golang.org/x/net=golang.org/x/net@v0.64.0 \
    --replace github.com/klauspost/compress=github.com/klauspost/compress@v1.20.2

FROM caddy:2.11-alpine
# Security fixes that came out after the base image was built. The server runs as its own user; /data keeps the HTTPS
# certificates.
RUN apk upgrade --no-cache \
    && addgroup -S workix && adduser -S -G workix workix \
    && chown -R workix:workix /data /config
COPY --from=server /usr/bin/caddy /usr/bin/caddy
COPY Caddyfile /etc/caddy/Caddyfile
COPY --from=build /build/dist /srv
USER workix
EXPOSE 80 443
HEALTHCHECK --interval=10s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:8081/ || exit 1
