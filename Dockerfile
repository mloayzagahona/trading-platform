FROM eclipse-temurin:25-jre AS extract
WORKDIR /build
COPY trading-app/target/trading-app-*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=extract /build/extracted/dependencies/ ./
COPY --from=extract /build/extracted/spring-boot-loader/ ./
COPY --from=extract /build/extracted/snapshot-dependencies/ ./
COPY --from=extract /build/extracted/application/ ./
USER 1000:1000
ENTRYPOINT ["java", "-jar", "application.jar"]
