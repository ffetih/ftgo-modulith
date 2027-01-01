# The jar comes from "mvn package", so the image holds exactly what the tests have seen.
FROM eclipse-temurin:25-jre AS layers
WORKDIR /work
COPY target/ftgo-modulith-*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:25-jre
WORKDIR /app
# what changes most comes last, so a new version is only a small layer
COPY --from=layers /work/extracted/dependencies/ ./
COPY --from=layers /work/extracted/spring-boot-loader/ ./
COPY --from=layers /work/extracted/snapshot-dependencies/ ./
COPY --from=layers /work/extracted/application/ ./
# a number and not a name, or Kubernetes cannot see that it is not root
USER 10001
EXPOSE 8094
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70"
ENTRYPOINT ["java", "-jar", "application.jar"]
