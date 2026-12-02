# 티핑 앱 이미지 (멀티스테이지). 빌드: docker build -t tipping-app .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# 의존성 레이어를 먼저 받아 소스가 바뀌어도 다시 받지 않게 한다
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true
COPY src src
RUN ./gradlew --no-daemon bootJar -x test && cp build/libs/*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:25-jre
WORKDIR /app
RUN useradd --system --uid 10001 tipping
COPY --from=build /app.jar /app/app.jar
USER tipping
EXPOSE 8080
# JAVA_OPTS로 힙 등을 바꾼다 (예: -Xms1g -Xmx1g)
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
