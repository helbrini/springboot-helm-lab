# =====================================================================
#  Dockerfile multi-étapes pour une application Spring Boot
#  Étape 1 : compiler avec Maven   |   Étape 2 : image finale légère
#  => pas besoin d'installer Java ni Maven sur ta machine
# =====================================================================

# ---------- Étape 1 : BUILD ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# On copie d'abord le pom.xml seul : Docker met en cache le téléchargement
# des dépendances tant que le pom ne change pas (builds suivants plus rapides)
COPY pom.xml .
RUN mvn -q dependency:go-offline

# Puis le code source, et on construit le jar
COPY src ./src
RUN mvn -q package -DskipTests

# ---------- Étape 2 : RUNTIME ----------
# Image JRE seulement (pas de JDK ni de Maven) : plus petite, moins de failles
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/*

# Sécurité : on crée un utilisateur sans droits root, avec un UID NUMÉRIQUE
# (Kubernetes "runAsNonRoot" ne peut vérifier qu'un UID numérique)
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app app

# On récupère uniquement le jar construit à l'étape 1
COPY --from=build /build/target/app.jar app.jar
RUN chown 10001:10001 app.jar
USER 10001

EXPOSE 8080

# Mémoire JVM : la JVM utilise au max 75 % de la mémoire LIMITE du conteneur
# (évite le OOMKilled quand le pod a une limite mémoire)
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

# AUCUN secret ici : ils sont injectés au démarrage par Kubernetes
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
