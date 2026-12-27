FROM eclipse-temurin:17-jdk-jammy

RUN mkdir /app
COPY build/libs/portfolio-website-all.jar /app/
CMD exec java -jar /app/portfolio-website-all.jar
