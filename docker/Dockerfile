ARG MODULE
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /build
COPY . .
RUN ./mvnw -pl ${MODULE} -am -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
ARG MODULE
ENV MODULE=${MODULE}

RUN addgroup -S appgroup && adduser -S appuser -G appgroup
USER appuser

WORKDIR /app
COPY --from=builder /build/${MODULE}/target/*.jar app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]
