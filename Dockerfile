# syntax=docker/dockerfile:1.7

FROM node:24-alpine AS web-build

ENV PNPM_HOME=/pnpm
ENV PATH=$PNPM_HOME:$PATH
WORKDIR /workspace

RUN corepack enable

COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY apps/api/package.json apps/api/package.json
COPY apps/web/package.json apps/web/package.json
COPY packages/shared/package.json packages/shared/package.json

RUN --mount=type=cache,id=cadence-pnpm,target=/pnpm/store \
    pnpm config set store-dir /pnpm/store && \
    pnpm install --frozen-lockfile

COPY packages/shared packages/shared
COPY apps/web apps/web
COPY tsconfig.base.json tsconfig.base.json
COPY parity parity

RUN pnpm --filter @cadence/shared build && \
    pnpm --filter @cadence/web build

FROM maven:3.9-eclipse-temurin-21 AS api-build

WORKDIR /workspace

COPY apps/api/pom.xml apps/api/pom.xml
RUN --mount=type=cache,id=cadence-maven,target=/root/.m2 \
    mvn -B -f apps/api/pom.xml dependency:go-offline

COPY apps/api/src apps/api/src
COPY --from=web-build /workspace/apps/web/dist apps/web/dist

RUN --mount=type=cache,id=cadence-maven,target=/root/.m2 \
    mvn -B -f apps/api/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre AS runtime

RUN apt-get update && \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends sqlite3 && \
    rm -rf /var/lib/apt/lists/* && \
    groupadd --system cadence && \
    useradd --system --gid cadence --home-dir /app cadence && \
    mkdir -p /app /data && \
    chown -R cadence:cadence /app /data

WORKDIR /app

COPY --from=api-build --chown=cadence:cadence /workspace/apps/api/target/quarkus-app/ /app/

ENV CADENCE_DB_PATH=/data/cadence.db

VOLUME ["/data"]
EXPOSE 8080

USER cadence

CMD ["java", "-jar", "/app/quarkus-run.jar"]
