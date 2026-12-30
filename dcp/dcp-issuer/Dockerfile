
FROM node:22-alpine AS frontend-builder

WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:21-jre-alpine

# Set working directory
WORKDIR /home/nobody

# Copy the executable JAR (note: Maven creates dcp-issuer-exec.jar due to classifier)
COPY target/dcp-issuer-exec.jar /home/nobody/dcp-issuer.jar

# Copy the compiled Angular UI under /home/nobody/static/ui (served by Spring Boot at /ui/)
COPY --from=frontend-builder /frontend/dist/dcp-issuer-ui/browser /home/nobody/static/ui

# Allow the non-root runtime user to persist the DCP keystore and its cross-process lock file.
RUN mkdir -p /home/nobody/data/dcp && chown -R 65534:65534 /home/nobody

# Expose the application port
EXPOSE 8084

USER 65534

# Run the application
ENTRYPOINT ["java", "-jar", "/home/nobody/dcp-issuer.jar"]



