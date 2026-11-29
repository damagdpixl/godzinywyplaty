# 1.83 cannot parse edition2024 manifests in the locked deps (time-core, idna_adapter);
# 1.99 matches the dev toolchain that produced Cargo.lock.
FROM rust:1.99-slim AS build
WORKDIR /src
COPY Cargo.toml Cargo.lock* ./
COPY src ./src
COPY migrations ./migrations
RUN cargo build --release

FROM debian:bookworm-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 10001 --no-create-home --shell /usr/sbin/nologin gw
COPY --from=build /src/target/release/gw-server /usr/local/bin/gw-server
COPY --from=build /src/migrations /app/migrations
USER gw
ENV BIND=0.0.0.0:8081
EXPOSE 8081
CMD ["gw-server"]
