# ==========================================
# Stage 1: Build Stage (Heavy JDK)
# ==========================================
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS builder
WORKDIR /app

COPY pom.xml .

# Docker Cache utilization for faster builds
RUN mvn dependency:go-offline

COPY src ./src

# Building the final fat JAR
RUN mvn clean package -DskipTests

# ==========================================
# Stage 2: Runtime Stage (Slim JRE - Glibc Safe)
# ==========================================
FROM eclipse-temurin:21-jre-noble@sha256:0eda5830ed7b669abc246a8dc520ea8a23cab06f9a8d4b6964109e2f2394e46f



# Hum apt-get Dockerfile mein kyun use karte hain? Kyunki apt ki command syntax har naye Ubuntu version ke sath
# thodi-bohot badal sakti hai (backward compatibility broken ho sakti hai).
# Lekin apt-get scripting aur automation ke liye 100% stable hai aur saalo se
# wahi standard chala aa raha hai. Enterprise scripts mein reliability ke liye hamesha apt-get use hota hai.

RUN apt-get update && \
    apt-get upgrade -y && \
    apt-get purge -y wget && \
    apt-get autoremove -y && \
    rm -rf /var/lib/apt/lists/*

# /var/lib/apt/lists/*, all package lists store here, this is a cache folder temprorary.
# apt-get autoremove means to remove those packages, uninstall them, which was installed to satisfy dependencies for other softwares, but no logner needed.
# -rf stands for recursive (layer by layer) and forcefully (don't get anyone permission, just wipe out everything).

WORKDIR /app

# 🔒 1. Security: Root user avoidance
# Ubuntu/Debian base par user banane ka standard tareeqa
#-r flags stand for system group or user -g stands for group name tag
RUN groupadd -r appgroup && useradd -r -g appgroup appuser

# Copying only the single final app.jar (No asterisks, no snapshot confusion!)
#change ownership of this current container from root to appuser from appgroup
COPY --from=builder --chown=appuser:appgroup /app/target/app.jar app.jar

# Changing ownership of the file to our new non-root user
#RUN chown appuser:appgroup app.jar

# Switching to non-root user for execution
# all commands would run after this USER appuser would run with non-root user permissions
USER appuser

# port just for documentation, tells developer or user that this port is used by spring boot container to run
EXPOSE 8080

# 🏥 2. Healthcheck: Spring Boot Actuator Integration
# Docker har 30s baad check karega ke Actuator endpoint status 200 (OK) de raha hai ya nahi
#HEALTHCHECK --interval=30s --timeout=3s --start-period=15s --retries=3 \
#  CMD curl -f http://localhost:8080/actuator/health || exit 1
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -f http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java","-jar","app.jar"]