# M2 — Integration Service (`m2-integration-service`)

> Responsable : **Youssef Jaouani** · Port **8082** · PostgreSQL (JSONB) · RabbitMQ · Microservice « technologie avancée »
> Fiche : [`Documentation/Fiches/03-M2-integration-service.md`](../../Documentation/Fiches/03-M2-integration-service.md)

M2 connecte les boutiques e-commerce (Shopify, WooCommerce) à DropFlow : il reçoit leurs **webhooks** de commande,
conserve le **payload brut** (JSONB), le **normalise**, **vérifie chaque SKU auprès de M1** (`m1-product-service`)
puis publie **`EXTERNAL_ORDER_IMPORTED`** pour M3 (commandes / call center). M2 ne possède pas l'agrégat Commande
et ne touche pas au stock : M3 réserve / décrémente auprès de M1 après la confirmation téléphonique.

## Architecture

```mermaid
sequenceDiagram
    participant B as Boutique (Shopify / WooCommerce)
    participant GW as API Gateway :8080
    participant M2 as m2-integration-service :8082
    participant DB as PostgreSQL (JSONB)
    participant MQ as RabbitMQ (dropflow.events.topic)
    participant M1 as m1-product-service :8081
    participant M3 as order-service (M3)

    B->>GW: POST /api/webhooks/{shopId}/orders + signature HMAC
    GW->>M2: lb://m2-integration-service (Eureka)
    M2->>M2: vérifie HMAC-SHA256 (401 si faux)
    M2->>DB: payload brut (idempotent : boutique + id externe)
    M2->>MQ: WEBHOOK_RECEIVED (webhooks.received)
    M2-->>B: 202 Accepted
    MQ->>M2: m2.webhooks.received
    M2->>M2: adaptateur de la plateforme → commande normalisée
    M2->>M1: OpenFeign GET /api/products/sku/{sku} (jeton SERVICE, circuit breaker)
    alt SKU connus, actifs, stock disponible suffisant
        M2->>DB: IMPORTED (+ productId de M1 par ligne)
        M2->>MQ: EXTERNAL_ORDER_IMPORTED (orders.imported)
        MQ->>M3: m3.orders.imported
    else SKU inconnu / inactif / stock insuffisant
        M2->>DB: REJECTED
        M2->>MQ: WEBHOOK_SYNC_FAILED (→ m7.webhooks.sync-failed)
    else M1 indisponible (3 essais : +1 s, +2 s)
        M2->>MQ: message → m2.webhooks.received.dlq
        M2->>DB: QUARANTINED + WEBHOOK_SYNC_FAILED
        Note over M2: POST /api/integrations/shops/{id}/sync rejoue la quarantaine
    end
```

### Ce qui fait de M2 le service « technologie avancée »

| Technique | Où |
|---|---|
| Webhooks signés **HMAC-SHA256**, comparaison en temps constant | `adapter/WebhookSignature` |
| **Pattern Adapter** par plateforme (format et en-tête de signature différents) | `adapter/ShopifyAdapter`, `adapter/WooCommerceAdapter` |
| Payload brut en **JSONB**, requêtable | `domain/RawOrder` |
| **Idempotence** à la réception (contrainte unique) et à la consommation | `WebhookService`, `OrderImportService.startAttempt` |
| Réponse **202** immédiate, import **asynchrone** par RabbitMQ | `WebhookService` → `messaging/WebhookReceivedListener` |
| **OpenFeign** par nom Eureka, jeton **client_credentials**, **circuit breaker** Resilience4j | `client/ProductStockClient`, `ProductStockClientConfig` |
| Publication fiable : **publisher confirms** + **mandatory**, `messageId = eventId` | `messaging/EventPublisher` |
| **Retry** (3 essais, backoff exponentiel) puis **dead-letter queue** + **quarantaine** | `messaging/QuarantineRecoverer` |
| Noms RabbitMQ en configuration (`dropflow.messaging.*`), aucun en dur | `messaging/MessagingProperties` |

## API (via la Gateway, `http://localhost:8080`)

| Méthode | URI | Codes | Rôle |
|---|---|---|---|
| POST | `/api/webhooks/{shopId}/orders` | 202, 200 (doublon), 400, 401, 404, 409 | Public, signature HMAC |
| POST | `/api/integrations/shops` | 201, 400, 409 | ADMIN, MERCHANT |
| GET | `/api/integrations/shops` | 200 | ADMIN (toutes), MERCHANT (les siennes) |
| GET / PATCH | `/api/integrations/shops/{id}` | 200, 404 | activer / désactiver |
| GET | `/api/integrations/shops/{id}/orders?status=` | 200, 404 | RECEIVED, IMPORTED, REJECTED, QUARANTINED |
| POST | `/api/integrations/shops/{id}/sync` | 202, 404 | rejoue la quarantaine |
| GET | `/api/integrations/shops/{id}/logs`, `/api/integrations/logs` | 200 | journal |
| GET | `/api/integrations/orders/{id}` | 200, 404 | détail + payload brut |

Rôles `ADMIN`, `MERCHANT` (alias `ECOMMERCANT`), `SUPPORT`. Swagger : <http://localhost:8082/swagger-ui.html>

## Événements RabbitMQ

Mêmes conventions que M1 (README §8.6) : exchange `dropflow.events.topic`, files durables avec
`x-dead-letter-exchange = dropflow.events.dlx` et `x-dead-letter-routing-key = <file>.dlq`, JSON plat persistant.

| Événement | Clé | File | Consommateur |
|---|---|---|---|
| `WEBHOOK_RECEIVED` | `webhooks.received` | `m2.webhooks.received` | M2, M7 |
| `EXTERNAL_ORDER_IMPORTED` | `orders.imported` | `m3.orders.imported` (déclarée aussi par M2) | M3 |
| `WEBHOOK_SYNC_FAILED` | `webhooks.sync-failed` | `m7.webhooks.sync-failed` (déclarée aussi par M2) | M7 |

Exemple complet d'`EXTERNAL_ORDER_IMPORTED` : voir la fiche M2. Chaque ligne porte le `productId` de M1,
nécessaire à M3 pour `PUT /api/products/{id}/deduct`.

## Chapitre 7 — l'atelier RabbitMQ appliqué au projet

| Atelier (Job → Candidat) | DropFlow (M2 → M3) |
|---|---|
| Producer : `JobProducer` publie après `JobService.create()` | M2 : `EventPublisher` publie `EXTERNAL_ORDER_IMPORTED` après la vérification par M1 |
| Consumer : `JobConsumer`, `@RabbitListener(queues = "jobQueue")` | `order-service` : `ImportedOrderListener`, `@RabbitListener(queues = "m3.orders.imported")` |
| `jobQueue` durable, déclarée côté consommateur | `m3.orders.imported` durable, déclarée par M3 **et** par M2 (idempotent) |
| Exchange par défaut, message `String` | Exchange **topic**, clé `orders.imported`, message JSON |
| Aucun appel REST entre Job et Candidat | Aucun appel REST de M2 vers M3 |
| Étape 4 : arrêter Candidat, créer un Job, voir le message *Ready*, redémarrer | `demo/async-test.sh` fait ce test sur M3 |

## Lancer

### Avec Docker (configuration de l'équipe, vrai M1)

```bash
cp .env.example .env
docker compose --profile infra up -d m1-db m2-db rabbitmq keycloak
mvn -f Backend/pom.xml package -DskipTests
# puis config-server, eureka-server, api-gateway, m1-product-service, order-service, m2-integration-service depuis l'IDE
```

Keycloak doit connaître le client `m2-integration-service` (ajouté à `dropwear-realm.json` ; volume Keycloak à recréer s'il existe déjà, README §8.8).

### Sans Docker (poste de développement, Java 17 ou 21)

Le profil **`local`** remplace PostgreSQL par H2 et désactive Keycloak ; `Backend/infrastructure/dev-broker` fournit un
broker AMQP 0-9-1 en mémoire. Le vrai M1 exigeant MongoDB et Keycloak, `demo/M1ContractSimulator.java` imite **seulement**
son contrat `GET /api/products/sku/{sku}` et s'enregistre dans Eureka sous le nom `m1-product-service`.

```bash
cd Backend
mvn -Djava.version=17 -DskipTests -pl config-server,eureka-server,api-gateway,order-service,m2-integration-service package
mvn -f infrastructure/dev-broker/pom.xml -DskipTests package
m2-integration-service/demo/start-local.sh    # broker, config, Eureka, simulateur M1, order-service, M2, Gateway
m2-integration-service/demo/demo.sh           # scénario webhooks via la Gateway
m2-integration-service/demo/async-test.sh     # atelier RabbitMQ : consommateur M3 arrêté puis redémarré
m2-integration-service/demo/peek-queue.sh     # messages en attente (défaut : m3.orders.imported)
m2-integration-service/demo/stop-local.sh
```

`-Djava.version=17` n'est utile que si le poste n'a pas de JDK 21.

### Démontrer la résilience (M1 en panne)

1. Arrêter M1 (ou le simulateur), puis envoyer un webhook (`demo/send-webhook.sh`) : 3 essais, statut `QUARANTINED`,
   message dans `m2.webhooks.received.dlq`, événement `WEBHOOK_SYNC_FAILED`.
2. Relancer M1, puis `POST /api/integrations/shops/{id}/sync` : la commande passe `IMPORTED`.

## Tests

```bash
mvn -f Backend/m2-integration-service/pom.xml test     # 21 tests
```

| Classe | Tests | Ce qu'elle prouve |
|---|---:|---|
| `WebhookSignatureTest` | 3 | HMAC conforme à `openssl`, secret / corps altérés refusés |
| `PlatformAdaptersTest` | 3 | Shopify et WooCommerce donnent la même commande normalisée |
| `OrderImportServiceTest` | 7 | import, stock insuffisant, SKU inconnu, produit archivé, M1 en panne (retry), quarantaine, idempotence |
| `ProductStockClientContractTest` | 3 | vrai client Feign contre un serveur qui répond comme M1 : 200, 404 = SKU inconnu, 500 = indisponible, jeton `Bearer` envoyé |
| `WebhookControllerTest` | 5 | contrat HTTP 202 / 200 / 401 / 404, webhook public mais gestion protégée |

## Limites et perspectives

- Publication RabbitMQ après la transaction : un **outbox transactionnel** garantirait l'envoi en cas de crash entre les deux.
- M3 affiche la commande importée ; la création de la commande reste à faire dans M3 (`TODO M3`).
- Ajouter une plateforme (TikTok Shop) = une classe `PlatformAdapter`.
