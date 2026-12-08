FROM eclipse-temurin:17-jdk
WORKDIR /app
COPY src ./src
COPY public ./public
RUN javac --add-modules jdk.httpserver -d out src/Main.java
EXPOSE 10000
CMD ["sh", "-c", "java --add-modules jdk.httpserver -cp out Main"]
