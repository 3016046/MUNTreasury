# Builds and runs the MUN Treasury website. Render uses this file to deploy it.

# Step 1: compile the code into target/MUNTreasury.jar (tests run on GitHub, so they're skipped here)
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -q package -DskipTests

# Step 2: a small image that only contains Java and the finished jar
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/MUNTreasury.jar app.jar
ENV PORT=10000
EXPOSE 10000
CMD ["java", "-Xmx300m", "-jar", "app.jar"]
