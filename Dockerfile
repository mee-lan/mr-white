FROM node:22-bookworm-slim@sha256:7d44e1134e45410e9d513b5b0ca605e0d5b2140eee40fcf77e85f3dded87e4ce AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/index.html frontend/tsconfig.json frontend/vite.config.ts ./
COPY frontend/src/ src/
COPY frontend/public/ public/
RUN npm run build

FROM eclipse-temurin:21-jdk-alpine@sha256:2537ea1d5dea808ac260397dccf99d1c98b386677bb316a7c8554c504d232645 AS backend
WORKDIR /build/backend
COPY backend/pom.xml backend/mvnw ./
COPY backend/.mvn/wrapper/maven-wrapper.properties .mvn/wrapper/
COPY backend/src/main/ src/main/
COPY --from=frontend /build/frontend/dist /build/frontend/dist
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -Dmaven.test.skip=true package \
    && cp target/time-travel-whiteboard-*.jar /build/whiteboard.jar

FROM eclipse-temurin:21-jre-alpine@sha256:c788d7d9ddc1cf0cf38a1735e14792eb2ff4dc6886e9658771095b7e36a69523
ARG WHITEBOARD_REVISION=local
LABEL org.opencontainers.image.title="Time-Travel Whiteboard" \
      org.opencontainers.image.source="https://github.com/mee-lan/mr-white" \
      org.opencontainers.image.revision="${WHITEBOARD_REVISION}" \
      org.opencontainers.image.version="${WHITEBOARD_REVISION}"
WORKDIR /app
COPY --from=backend /build/whiteboard.jar ./
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/whiteboard.jar"]
