# Build Stage
FROM maven:3.9.16-eclipse-temurin-17-noble AS builder
WORKDIR /app

COPY user-service/pom.xml user-service/pom.xml
COPY user-service/src user-service/src
COPY contracts/proto contracts/proto
WORKDIR /app/user-service

RUN mvn clean package -DskipTests

RUN $JAVA_HOME/bin/jlink \
	--add-modules java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.sql,java.transaction.xa,java.xml,jdk.crypto.ec,jdk.unsupported \
	--strip-debug \
	--no-man-pages \
	--no-header-files \
	--compress=2 \
	--output /opt/jre

# Define the dedicated runtime user and group metadata in the builder stage.
RUN printf 'user-service:x:10001:10001:User service application user:/app:/sbin/nologin\n' > /tmp/user-service-passwd \
	&& printf 'user-service:x:10001:\n' > /tmp/user-service-group

# Run Stage
FROM gcr.io/distroless/base-debian13:nonroot@sha256:90ec1ffea069bc956aefca8e868eaf22db7126950e25fc63913c07a5c518ec75 AS worker
WORKDIR /app

COPY --from=builder /opt/jre /opt/jre
COPY --from=builder /tmp/user-service-passwd /etc/passwd
COPY --from=builder /tmp/user-service-group /etc/group
COPY --from=builder --chown=user-service:user-service /app/user-service/target/user-service-0.0.1-SNAPSHOT.jar app.jar

USER user-service

EXPOSE 8080 9090

ENTRYPOINT ["/opt/jre/bin/java", "-jar", "app.jar"]
