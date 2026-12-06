# Production image for the backend (Render free web service, 512 MB RAM). Build context: backend/.
#   docker build -t ai-support-backend .
# Works with the classic builder and BuildKit (no BuildKit-only syntax).

# ---- Build stage: compile and package with the Maven wrapper ----
FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace

# Dependencies first, in their own layer: rebuilt only when pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline

# Tests run in CI (they need Docker for Testcontainers), not inside the image build.
COPY src/ src/
RUN ./mvnw -B -q -o package -DskipTests \
    && java -Djarmode=tools -jar target/workspace-*.jar extract --layers --launcher --destination extracted

# ---- Runtime stage: JRE only, non-root ----
FROM eclipse-temurin:21-jre-noble
WORKDIR /app

RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

# Spring Boot layers, from least to most often changed, so a code change only replaces the last layer.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER app

# Memory flags for a 512 MB container (DEPLOYMENT.md §2). Render can override these with its own env var.
#   MaxRAMPercentage=75: heap up to ~384 MB, leaving room for metaspace, threads and buffers.
#   SerialGC: the smallest GC footprint for a 1-CPU, small-heap service.
#   TieredStopAtLevel=1: C1 compiler only; faster cold starts and less JIT memory.
#   ExitOnOutOfMemoryError: crash and let Render restart, instead of running half-broken.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError" \
    SPRING_PROFILES_ACTIVE=prod

# Render injects PORT; application-prod.yml listens on ${PORT:8080}.
EXPOSE 8080

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
