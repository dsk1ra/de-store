# Multi-stage build for Finance Approval Automation Service
FROM docker.io/library/eclipse-temurin:17-jdk AS builder
WORKDIR /app
COPY target/finance-approval-automation-1.0.0.jar app.jar
RUN java -Djarmode=layertools -jar app.jar extract

FROM docker.io/library/eclipse-temurin:17-jre
WORKDIR /app
COPY --from=builder /app/dependencies/ ./
COPY --from=builder /app/spring-boot-loader/ ./
COPY --from=builder /app/snapshot-dependencies/ ./
COPY --from=builder /app/application/ ./
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
EXPOSE 8086
