# The recipe for config-server's image. Build the jar first (mvnw -pl config-server package), then from the shop
# folder: docker build -t shop-config-server:local config-server

# Start from an image that already has Java 25 on a small Ubuntu. "jre": only what runs Java, no compiler
FROM eclipse-temurin:25-jre

# Metadata: where the source code is. GitHub uses it to link the image in its registry (GHCR) to the repository
LABEL org.opencontainers.image.source="https://github.com/darko-todorovic/shop"

# Run as an ordinary user, not root: a security hole in the app then gives an attacker much less inside the container
RUN useradd --system app
USER app

# The folder the next lines work in, and where the app starts
WORKDIR /app

# Copy the jar Maven built (relative to the build context, the config-server folder) into the image
COPY target/config-server-*.jar app.jar

# Documentation only: the app listens on 8888. Publishing the port is still "docker run -p ..."
EXPOSE 8888

# What a container of this image runs. The settings are NOT in the image: config-server reads ./config-repo, so
# /app/config-repo, which "docker run -v" mounts from outside. The same image then serves any settings
ENTRYPOINT ["java", "-jar", "app.jar"]
