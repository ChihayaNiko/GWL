ARG BUILD_MODE=source
FROM node:22-bookworm-slim AS ui
WORKDIR /ui
COPY example.gwl /example.gwl
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm test && npm run build

FROM maven:3.9-eclipse-temurin-21 AS source
WORKDIR /build
COPY pom.xml example.gwl ./
COPY src/ src/
COPY --from=ui /ui/dist/ frontend/dist/
RUN --mount=type=cache,target=/root/.m2 mvn -B package && cp target/workshop-*.jar /workshop.jar

FROM scratch AS prebuilt
COPY target/workshop-0.9.0.jar /workshop.jar
FROM ${BUILD_MODE} AS artifact

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --chmod=0444 --from=artifact /workshop.jar app.jar
USER 10001:10001
EXPOSE 18765
ENTRYPOINT ["java","-Xms64m","-Xmx320m","-jar","app.jar"]
