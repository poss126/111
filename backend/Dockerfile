FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
# 注意：settings.xml 不能放在 /root/.m2 下，否则会被下面的 cache 挂载整个遮蔽
COPY maven-settings.xml /build/settings.xml
COPY pom.xml .
COPY src ./src
# 用 BuildKit 缓存挂载 /root/.m2：依赖只下一次，后续改代码重建秒级复用
# 显式 -s 指定镜像配置，确保走阿里云（否则 central 只有几 kB/s，必然超时）
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    mvn -B -s /build/settings.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd -m exam
COPY --from=build /build/target/agt02-scaffold-1.0.0.jar /app/app.jar
USER exam
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]