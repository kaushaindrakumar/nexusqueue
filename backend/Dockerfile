FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY . .
ARG MODULE=api
RUN mvn -B -ntp -pl nexusqueue-${MODULE} -am package -DskipTests && \
    cp nexusqueue-${MODULE}/target/nexusqueue-${MODULE}-1.0.0-exec.jar /nexusqueue.jar

FROM eclipse-temurin:21.0.13.1_2-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl libc-bin libc6 locales \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system nexusqueue \
    && useradd --system -g nexusqueue nexusqueue
WORKDIR /app
COPY --from=build /nexusqueue.jar /app/nexusqueue.jar
USER nexusqueue
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65", "-jar", "/app/nexusqueue.jar"]
