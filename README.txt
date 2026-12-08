LAUNDERYPING JAVA WEBSITE
Requirements for local use: JDK 17 or later.

RUN LOCALLY:
1. Open this folder in VS Code.
2. Open Terminal > New Terminal.
3. Compile: javac --add-modules jdk.httpserver -d out src/Main.java
4. Run: java --add-modules jdk.httpserver -cp out Main
5. Open Chrome at http://localhost:8080
Keep the terminal open. Stop with Ctrl+C.

DEPLOYMENT:
This project includes a Dockerfile for deployment as a Java web service on Render.
Connect the GitHub repository to Render and select Docker as the runtime. The app reads Render's PORT environment variable.

LIMITATIONS:
This is a classroom prototype. Registrations are kept in memory and reset whenever the server restarts or redeploys. Ping is a simulated on-screen reminder, not a real phone notification. Do not use this as a secure public laundry system yet.
