ARG BASE_REGISTRY=docker.io/library
FROM ${BASE_REGISTRY}/rust:1-bookworm AS builder
WORKDIR /app

ARG CARGO_MIRROR_REGISTRY=""
RUN if [ -n "$CARGO_MIRROR_REGISTRY" ]; then \
      mkdir -p /usr/local/cargo && \
      printf '[source.crates-io]\nreplace-with = "nexus"\n\n[source.nexus]\nregistry = "%s"\n' "$CARGO_MIRROR_REGISTRY" > /usr/local/cargo/config.toml; \
    fi

COPY shared/core-rust ./shared/core-rust
COPY server ./server

WORKDIR /app/server
RUN cargo build --release

FROM ${BASE_REGISTRY}/debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /app

COPY --from=builder /app/server/target/release/jueling_server /usr/local/bin/jueling_server

ENV JUELING_PORT=8080
ENV JUELING_DATA_DIR=/data
ENV JUELING_CACHE_DIR=/cache

VOLUME ["/data", "/cache"]
EXPOSE 8080

CMD ["jueling_server"]
