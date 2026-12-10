#!/usr/bin/env bash
# Atelier RabbitMQ (chapitre 7), « Étape 4 — Test de la communication asynchrone », appliqué à DropWear :
#   producteur = m2-integration-service (M2), consommateur = order-service (M3), file = m3.orders.imported
# 1. arrêter le consommateur  2. publier une commande  3. le message attend (Ready)  4. redémarrer  5. il est consommé
# Prérequis : stack lancée par start-local.sh.
set -euo pipefail
cd "$(dirname "$0")"

GW=${GATEWAY_URL:-http://localhost:8080}
BACKEND=$(cd ../.. && pwd)
json() { python3 -c "import json,sys; d=json.load(sys.stdin); print(eval('d' + sys.argv[1]))" "$1"; }
title() { printf '\n\033[1m== %s\033[0m\n' "$1"; }

shop=$(curl -s -X POST "$GW/api/integrations/shops" -H 'Content-Type: application/json' \
  -d "{\"name\":\"DropFlow Async\",\"platform\":\"SHOPIFY\",\"domain\":\"dropflow-async-$(date +%s).myshopify.com\"}")
shop_id=$(echo "$shop" | json "['shop']['id']")
secret=$(echo "$shop" | json "['webhookSecret']")
order=$(mktemp)
sed "s/5847291038742/$(date +%s)/" shopify-order.json > "$order"

title "1. Arrêt du consommateur : order-service (M3)"
pid=$(awk '$2=="order-service"{print $1}' logs/pids)
kill "$pid" && sed -i '' '/ order-service$/d' logs/pids && echo "order-service arrêté"
sleep 3

title "2. Une boutique envoie une commande : M2 la vérifie auprès de M1 et publie EXTERNAL_ORDER_IMPORTED"
./send-webhook.sh "$shop_id" "$secret" shopify "$order" "$GW"
sleep 4

title "3. Le message attend dans la file (Ready) : rien n'est perdu"
./peek-queue.sh | head -1

title "4. Redémarrage du consommateur"
H2_JAR=$(find "$HOME/.m2/repository/com/h2database/h2" -name 'h2-*.jar' | sort | tail -1)
DB_URL='jdbc:h2:mem:order_db;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1' DB_USER=sa DB_PASSWORD= \
  nohup java -Dloader.path="$H2_JAR" -cp "$(ls "$BACKEND"/order-service/target/*-SNAPSHOT.jar | head -1)" \
  org.springframework.boot.loader.launch.PropertiesLauncher --spring.kafka.listener.auto-startup=false \
  > logs/order-service.log 2>&1 &
echo "$! order-service" >> logs/pids
printf 'attente de order-service'
for _ in $(seq 1 60); do curl -sf -o /dev/null http://localhost:8083/actuator/health && break; printf '.'; sleep 2; done
echo ' ✓'
sleep 3

title "5. Console de order-service : la commande en attente est consommée"
grep 'ImportedOrderListener' logs/order-service.log | sed -E 's/.*ImportedOrderListener *: //'
./peek-queue.sh | head -1
rm -f "$order"
