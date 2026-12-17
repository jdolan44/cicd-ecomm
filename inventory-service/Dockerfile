# Build Stage
FROM maven:3.9.16-eclipse-temurin-17-noble AS builder
WORKDIR /app/inventory-service

COPY pom.xml .
COPY src ./src
COPY --from=inventory-proto inventory.proto /app/contracts/proto/inventory.proto

RUN mvn clean package -DskipTests

RUN $JAVA_HOME/bin/jlink \
	--add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.sql,java.transaction.xa,java.xml,jdk.crypto.ec,jdk.unsupported \
	--strip-debug \
	--no-man-pages \
	--no-header-files \
	--compress=2 \
	--output /opt/jre

# Define the dedicated runtime user and group metadata in the builder stage.
RUN printf 'inventory-service:x:10001:10001:Inventory service application user:/app:/sbin/nologin\n' > /tmp/inventory-service-passwd \
	&& printf 'inventory-service:x:10001:\n' > /tmp/inventory-service-group

# Run Stage
FROM gcr.io/distroless/base-debian13:nonroot@sha256:90ec1ffea069bc956aefca8e868eaf22db7126950e25fc63913c07a5c518ec75 AS worker
WORKDIR /app

COPY --from=builder /opt/jre /opt/jre
COPY --from=builder --chown=10001:10001 /app/inventory-service/target/inventory-1.0-SNAPSHOT.jar app.jar
COPY --from=builder /tmp/inventory-service-passwd /etc/passwd
COPY --from=builder /tmp/inventory-service-group /etc/group

USER inventory-service

EXPOSE 8080 9090

ENTRYPOINT ["/opt/jre/bin/java", "-jar", "app.jar"]
