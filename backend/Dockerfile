FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
# 走阿里云 Maven 镜像，否则拉依赖会非常慢
COPY maven-settings.xml /root/.m2/settings.xml
COPY pom.xml .
RUN mvn -B -q -DskipTests dependency:go-offline || true
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -m exam
COPY --from=build /build/target/agtxx-scaffold-1.0.0.jar /app/app.jar
USER exam
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]