# Build Stage
FROM maven:3.9.16-eclipse-temurin-17-noble AS builder
WORKDIR /app/order-service

COPY pom.xml .
COPY src ./src
COPY --from=contracts-proto . /app/contracts/proto

RUN mvn clean package -DskipTests

RUN $JAVA_HOME/bin/jlink \
	--add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.security.sasl,java.sql,java.transaction.xa,java.xml,jdk.crypto.ec,jdk.unsupported \
	--strip-debug \
	--no-man-pages \
	--no-header-files \
	--compress=2 \
	--output /opt/jre

# Define the dedicated runtime user and group metadata in the builder stage.
RUN printf 'order-service:x:10001:10001:Order service application user:/app:/sbin/nologin\n' > /tmp/order-service-passwd \
	&& printf 'order-service:x:10001:\n' > /tmp/order-service-group

# Run Stage
FROM gcr.io/distroless/base-debian13:nonroot@sha256:90ec1ffea069bc956aefca8e868eaf22db7126950e25fc63913c07a5c518ec75 AS worker
WORKDIR /app

COPY --from=builder /opt/jre /opt/jre
COPY --from=builder --chown=order-service:order-service /app/order-service/target/order-service-0.0.1-SNAPSHOT.jar app.jar
COPY --from=builder /tmp/order-service-passwd /etc/passwd
COPY --from=builder /tmp/order-service-group /etc/group

USER order-service

EXPOSE 8080

ENTRYPOINT ["/opt/jre/bin/java", "-jar", "app.jar"]
