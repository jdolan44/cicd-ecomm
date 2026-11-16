# Build Stage
FROM maven:3.9.16-eclipse-temurin-17-noble AS builder
WORKDIR /app

COPY pom.xml .
COPY src ./src

RUN mvn clean package -DskipTests

RUN $JAVA_HOME/bin/jlink \
	--add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.sql,java.transaction.xa,java.xml,jdk.crypto.ec,jdk.unsupported \
	--strip-debug \
	--no-man-pages \
	--no-header-files \
	--compress=2 \
	--output /opt/jre

# Distroless has no useradd/groupadd tools, so define the dedicated runtime
# user and group metadata in the builder stage.
RUN printf 'user-service:x:10001:10001:User service application user:/app:/sbin/nologin\n' > /tmp/user-service-passwd \
	&& printf 'user-service:x:10001:\n' > /tmp/user-service-group

# Run Stage
FROM gcr.io/distroless/base-debian12:nonroot AS worker
WORKDIR /app

COPY --from=builder /opt/jre /opt/jre
COPY --from=builder /tmp/user-service-passwd /etc/passwd
COPY --from=builder /tmp/user-service-group /etc/group
COPY --from=builder --chown=user-service:user-service /app/target/user-service-0.0.1-SNAPSHOT.jar app.jar

USER user-service

EXPOSE 8080

ENTRYPOINT ["/opt/jre/bin/java", "-jar", "app.jar"]
