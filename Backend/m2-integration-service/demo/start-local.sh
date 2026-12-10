#!/usr/bin/env bash
# Démarre, SANS Docker, la chaîne nécessaire à la démonstration de M2 :
#   broker AMQP (dev-broker) → config-server → eureka-server → simulateur du contrat M1 → order-service (M3, sur H2)
#   → m2-integration-service (M2, profil local) → api-gateway (profil local)
# M2 appelle « m1-product-service » par son nom Eureka ; tout passe par la Gateway.
# Avec Docker, utilisez le vrai M1 (voir README de M2) au lieu du simulateur.
# Prérequis : les jars sont construits (voir README de M2). Arrêt : ./stop-local.sh
set -euo pipefail

DEMO=$(cd "$(dirname "$0")" && pwd)
BACKEND=$(cd "$DEMO/../.." && pwd)
LOGS="$DEMO/logs"
mkdir -p "$LOGS"
: > "$LOGS/pids"

jar() { ls "$BACKEND/$1"/target/*-SNAPSHOT.jar 2>/dev/null | head -1; }

for module in config-server eureka-server order-service m2-integration-service api-gateway infrastructure/dev-broker; do
  if [ -z "$(jar "$module")" ]; then
    echo "Jar manquant pour $module : construisez d'abord les projets (voir README de M2)." >&2
    exit 1
  fi
done

H2_JAR=$(find "$HOME/.m2/repository/com/h2database/h2" -name 'h2-*.jar' 2>/dev/null | sort | tail -1)
if [ -z "$H2_JAR" ]; then
  echo "Pilote H2 introuvable dans ~/.m2 : construisez m2-integration-service d'abord." >&2
  exit 1
fi

start() {  # nom, puis la commande
  local name=$1; shift
  echo "→ $name"
  nohup "$@" > "$LOGS/$name.log" 2>&1 &
  echo "$! $name" >> "$LOGS/pids"
}

wait_http() {  # nom, url
  printf '   attente de %s' "$1"
  for _ in $(seq 1 90); do
    if curl -sf -o /dev/null "$2"; then echo " ✓"; return 0; fi
    printf '.'; sleep 2
  done
  echo " ✗ (voir $LOGS/$1.log)"; exit 1
}

if nc -z localhost 5672 2>/dev/null; then
  echo "→ RabbitMQ déjà présent sur 5672 (Docker ?) : dev-broker non lancé"
else
  start dev-broker java -jar "$(jar infrastructure/dev-broker)"
  printf '   attente du broker AMQP'
  for _ in $(seq 1 60); do nc -z localhost 5672 2>/dev/null && break; printf '.'; sleep 1; done
  echo " ✓"
fi

start config-server java -jar "$(jar config-server)"
wait_http config-server http://localhost:8888/actuator/health

start eureka-server java -jar "$(jar eureka-server)"
wait_http eureka-server http://localhost:8761/actuator/health

# Le vrai M1 exige MongoDB + Keycloak (Docker) : sans Docker, on lance le simulateur de son contrat GET /api/products/sku/{sku}.
if curl -sf -o /dev/null http://localhost:8081/actuator/health; then
  echo "→ un service répond déjà sur 8081 (vrai M1 ?) : simulateur non lancé"
else
  start m1-simulator java "$DEMO/M1ContractSimulator.java"
  wait_http m1-simulator http://localhost:8081/actuator/health
fi

# order-service (M3) tel quel, consommateur RabbitMQ de EXTERNAL_ORDER_IMPORTED : base H2 au lieu de PostgreSQL, Kafka non consommé.
start order-service env DB_URL='jdbc:h2:mem:order_db;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1' DB_USER=sa DB_PASSWORD= \
  java -Dloader.path="$H2_JAR" -cp "$(jar order-service)" org.springframework.boot.loader.launch.PropertiesLauncher \
  --spring.kafka.listener.auto-startup=false
wait_http order-service http://localhost:8083/actuator/health

start m2-integration-service env SPRING_PROFILES_ACTIVE=local java -jar "$(jar m2-integration-service)"
wait_http m2-integration-service http://localhost:8082/actuator/health

start api-gateway env SPRING_PROFILES_ACTIVE=local java -jar "$(jar api-gateway)"
wait_http api-gateway http://localhost:8080/actuator/health

echo
echo "Prêt. Eureka : http://localhost:8761   Swagger M2 : http://localhost:8082/swagger-ui.html"
echo "Démonstration : $DEMO/demo.sh   Atelier RabbitMQ : $DEMO/async-test.sh   Arrêt : $DEMO/stop-local.sh"
