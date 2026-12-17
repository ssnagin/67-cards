FROM eclipse-temurin:25-jdk-alpine AS build

WORKDIR /build

COPY backend/gradlew backend/build.gradle.kts backend/settings.gradle.kts ./
COPY backend/gradle ./gradle
COPY backend/src ./src

# Сборка внутри образа исключает попадание устаревшего локального JAR.
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon bootJar

FROM eclipse-temurin:25-alpine

# cwebp reduces uploaded image sizes and is available for x86-64 and ARM64.
RUN apk add --no-cache libwebp-tools ffmpeg

WORKDIR /67-cards

COPY --from=build /build/build/libs/app.jar app.jar

ENTRYPOINT ["java", "-jar", "app.jar"]
