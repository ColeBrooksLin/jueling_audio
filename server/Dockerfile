ARG BASE_REGISTRY=docker.io/library
FROM ${BASE_REGISTRY}/rust:1.83-bookworm AS builder
WORKDIR /app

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
