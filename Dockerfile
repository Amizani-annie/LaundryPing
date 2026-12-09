
FROM maven:3.9-eclipse-temurin-25

WORKDIR /app

COPY pom.xml .
RUN mvn dependency:go-offline

COPY src ./src
COPY public ./public

RUN mkdir -p data
RUN mvn clean compile

EXPOSE 10000

CMD ["sh", "-c", "mvn -q exec:java -Dexec.mainClass=Main"]
