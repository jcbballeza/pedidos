# docker build --build-arg MODULO=servicio|consumidor-pos .

FROM maven:3.9-eclipse-temurin-21 AS build
ARG MODULO=servicio
WORKDIR /src
COPY pom.xml .
COPY dominio/pom.xml dominio/
COPY aplicacion/pom.xml aplicacion/
COPY servicio/pom.xml servicio/
COPY consumidor-pos/pom.xml consumidor-pos/
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${MODULO} -am dependency:go-offline -DskipTests || true
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -pl ${MODULO} -am package -DskipTests \
 && java -Djarmode=tools -jar ${MODULO}/target/${MODULO}.jar extract --layers --launcher --destination /app

FROM eclipse-temurin:21-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /app/dependencies/ ./
COPY --from=build /app/spring-boot-loader/ ./
COPY --from=build /app/snapshot-dependencies/ ./
COPY --from=build /app/application/ ./
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/./urandom"
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
