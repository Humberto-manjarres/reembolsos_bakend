# Etapa 1: compila el jar con el wrapper de Gradle (las pruebas se corren aparte con ./gradlew test).
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
# gradlew puede venir con fin de línea de Windows (CRLF) si se clonó en Windows.
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null
COPY src ./src
RUN ./gradlew --no-daemon bootJar && cp build/libs/reembolsos-*-SNAPSHOT.jar app.jar

# Etapa 2: imagen de ejecución solo con JRE y usuario sin privilegios.
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 10001 reembolsos
COPY --from=build /app/app.jar app.jar
USER reembolsos
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
