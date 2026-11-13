# Maven supplies the build tool; GraalVM compiles the Linux native executable.
FROM maven:3.9.16-eclipse-temurin-17-noble AS maven
FROM ghcr.io/graalvm/native-image-community:17 AS build
COPY --from=maven /usr/share/maven /usr/share/maven
ENV PATH="/usr/share/maven/bin:${PATH}"
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -Pnative native:compile -DskipTests

# Native executable plus required Linux libraries and certificates; no JVM.
FROM gcr.io/distroless/cc-debian13:nonroot
WORKDIR /app
COPY --from=build /app/target/catalog /app/catalog
EXPOSE 8080
ENTRYPOINT ["/app/catalog"]
