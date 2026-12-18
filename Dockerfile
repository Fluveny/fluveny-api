FROM eclipse-temurin:25-jdk AS builder

WORKDIR /api

COPY .mvn/ .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -ntp dependency:go-offline

COPY src ./src
# O JSON Schema entra no classpath do jar (pom.xml), para a publicação validar o pacote.
COPY content/schema ./content/schema
RUN ./mvnw -B -ntp package -DskipTests

FROM eclipse-temurin:25-jre AS production

LABEL org.opencontainers.image.source="https://github.com/Fluveny/fluveny-api"

RUN groupadd --system app && useradd --system --gid app --no-create-home app

WORKDIR /api

COPY --from=builder /api/target/*.jar app.jar
# Só para o carregador do perfil local (o compose do App): a Unit 1 e a Unit 2
# congeladas como fixture de teste (história 8.10). Em homologação e produção o
# carregador nem existe, e o conteúdo chega pelo rascunho e pela promoção.
COPY src/test/resources/content-fixtures/units ./content-fixtures/units
COPY src/test/resources/content-fixtures/media.json ./content-fixtures/media.json
ENV FLUVENY_CONTENT_DIR=/api/content-fixtures

USER app

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
