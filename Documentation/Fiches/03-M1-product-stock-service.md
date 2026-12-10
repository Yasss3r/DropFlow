# Fiche M1 — Product & Stock Service (`m1-product-service`)

| Élément | Valeur |
|---------|--------|
| Responsable | **Yasser Chebbi** |
| Rôle | Catalogue B2B des fournisseurs, variantes, prix de gros, verrouillage de stock réservé par marchand |
| Source de vérité | Présentation « DropFlow Hub » (Validation 1), pages 12–15, 17, 21–24, 46–48 |
| Base de données | MongoDB (`m1_product_db`), base dédiée, aucune base partagée |
| Messagerie | RabbitMQ uniquement (exchange `dropflow.events.topic`) — aucun Kafka dans M1 |
| Port / Eureka | 8081 / `M1-PRODUCT-SERVICE` |
| Remplace | `catalog-service` + `inventory-service` (archivés dans `Backend/_legacy/`) |
| Documentation d'API | Swagger UI `http://localhost:8081/swagger-ui.html` · collection Postman `Backend/m1-product-service/postman/` |

## 1. Traçabilité : présentation → implémentation → preuve

Les pages sont celles du PDF de la présentation. « Preuve » = test automatisé (`mvn verify`), contrôle en direct, ou les deux.

| # | Page | Exigence de la présentation | Implémentation | Preuve |
|---|------|------------------------------|----------------|--------|
| 1 | 12, 21 | Catalogue B2B, prix de gros, réservation ; entités `Product`, `StockReservation` | `ProductService`, `ReservationService` ; collections `products`, `stock_reservations` | `ProductStockApiIT` (28) |
| 2 | 13, 21 | MongoDB, schéma souple pour tailles / couleurs / attributs | `attributes` libres sur produit et variante | `ProductStockApiIT` ; Postman 01, 06 |
| 3 | 21 | `supplierId` / `merchantId` par référence logique, zéro jointure inter-services | identifiants lus dans le JWT (`supplier_id` / `merchant_id`, sinon `sub`) | `KeycloakJwtConverterTest` (4) |
| 4 | 23 | `POST /api/products` → **201**, 400 | `ProductController.publish` | `invalidPayloadsAreRejectedWith400` ; Postman 01 |
| 5 | 23 | `GET /api/products` → 200 (catalogue **actif**) | liste paginée, `ACTIVE` par défaut | `listIsPaginatedFilteredAndHidesDraftProductsFromMerchants` ; Postman 02 |
| 6 | 23 | `GET /api/products/{id}` → 200, 404 (prix de gros) | `variants[].wholesalePrice` | Postman 03, 04, 21 |
| 7 | 23, 24 | `POST /api/products/{id}/reserve` → **201** `{reservationId, status: ACTIVE}`, **409** | `ReservationService.reserve` ; `merchantId` du jeton si absent | `reserveWithoutMerchantIdUsesTheAuthenticatedIdentity`, `reserveMoreThanAvailableReturns409AndDoesNotTouchTheStock` ; Postman 09, 11 |
| 8 | 23 | `PUT /api/products/{id}/deduct` → 200, **409** | `DeductionService` (idempotent par `orderId`) | `deductBeyondTheAvailableStockReturns409`, `deductWithoutReservationIdUsesTheMerchantsOldestReservationThenSharedStock` ; Postman 12–14 |
| 9 | 23 | Conflit de stock : opération atomique MongoDB `findAndModify` | filtre `$elemMatch` + opérateur positionnel, un seul document | `ReservationConcurrencyIT` : jamais de survente sous concurrence |
| 10 | 23 | Expiration automatique : une tâche planifiée libère les réservations non consommées après `expiresAt` | `ReservationExpiryJob` (toutes les 30 s) | `expiredReservationsAreReleasedByTheScheduler`, `anExpiredReservationCannotBeConsumedEvenBeforeTheSchedulerRuns` |
| 11 | 14, 18, 22 | M2 ↔ M1 : `GET /api/products/sku/{sku}` (SKU, productId vérifié) | `ProductController.bySku` | Postman 08 ; traversée de la gateway vérifiée en direct |
| 12 | 14, 20, 22 | M5 ↔ M1 : `GET /api/products/{id}` (prix de gros exact) | idem n°6 | Postman 03 |
| 13 | 22 | M6 : `POST /reserve` ; p. 43 : remise en stock si l'article est intact | rôle `SERVICE` / `ADMIN` avec `merchantId` ; `PUT /restock` idempotent par `referenceId` | `restockAddsStockAndIsIdempotentByReferenceId`, `PeerServiceContractsIT` (2) ; Postman 17 |
| 14 | 6 | Commande annulée : libération du stock réservé (M3, M1) | consommateur de `orders.cancelled` | `orderCancelledReleasesTheReferencedReservation` |
| 15 | 22, 24 | Événement `STOCK_LOW_ALERT` → RabbitMQ → M7, exchange topic | `LowStockService`, routing key `stock.low` | `LowStockServiceTest` (6) ; **message réel capturé** sur le broker (voir §3) |
| 16 | 15 | Exchange topic, files durables par service, ACK manuel + idempotence, retry puis dead-letter queue | `m1.orders.cancelled` (+ `.dlq`), `m7.stock.low` (+ `.dlq`), exchange `dropflow.events.dlx` | `IdempotentEventConsumerTest` (9), `RabbitMqMessagingIT` (10) ; files inspectées en direct |
| 17 | 17 | Keycloak émet le JWT ; la gateway vérifie signature et expiration ; le microservice contrôle rôle **et propriété** (`@PreAuthorize`) | `SecurityConfig`, `Actor`, alias `FOURNISSEUR`→`SUPPLIER`, `ECOMMERCANT`→`MERCHANT` | `ProductApiSecurityWebTest` (15) ; en direct via la gateway : sans jeton 401, signature altérée 401, marchand qui publie 403 |
| 18 | 17 | Secrets hors du code (variables d'environnement) | `${VAR}` partout ; `.env` ignoré par Git ; aucun secret en dur dans M1 | analyse des secrets sur l'export Git (§3) |
| 19 | 13, 47 | Une base dédiée par service ; dépôt `Backend/m1-product-service/` | service `m1-db` (MongoDB) dans `docker-compose.yml` | arborescence du dépôt |
| 20 | 47 | Risque n°1 : contrats REST / JSON incompatibles → validation croisée + **collection Postman partagée dans Git** | `postman/M1-product-stock.postman_collection.json` + OpenAPI | newman : 24 requêtes, 43 assertions, 0 échec |
| 21 | 48 | Spring Boot 3, Config Server, Eureka, Gateway, Keycloak, RabbitMQ, MongoDB, Docker Compose | M1 charge sa configuration depuis le Config Server et s'enregistre dans Eureka | démarrage réel sur Config Server + Eureka ; `mvn verify` sur un export propre |

## 2. Écarts assumés par rapport à la présentation

Détail et justification dans le README racine, §8.10. En résumé :

- **Java 21** (la présentation indique Java 17).
- **`wholesalePrice`** est le champ du prix de gros ; la page 20 parle de `supplierPrice` — à confirmer avec le responsable de M5.
- **`STOCK_LOW_ALERT`** : la charge utile contient les 5 champs de la page 24 **plus** `eventId`, `variantSku`, `supplierId`, `threshold`, `correlationId` ; `timestamp` est en UTC avec suffixe `Z` (la page 24 montre un horodatage local sans fuseau).
- **`ORDER_CANCELLED`** : charge utile non définie par la présentation ; M1 a fixé un contrat (README §8.6) que M3 doit respecter.
- **Consommateur M7** : la présentation (p. 46) demande à chaque membre d'écrire dans M7 le `@RabbitListener` de ses propres événements. Le service M7 n'existe pas encore dans le dépôt : M1 déclare donc la file durable `m7.stock.low` (liée à `stock.low`) pour qu'aucune alerte ne soit perdue en attendant. Contrat à reprendre dans M7 :

```java
@RabbitListener(queues = "m7.stock.low")
public void onStockLow(Map<String, Object> event) {
    // event : eventId, event="STOCK_LOW_ALERT", source="M1", productId, variantSku, supplierId,
    //         remainingSharedStock, threshold, timestamp (ISO-8601 UTC), correlationId
    // idempotence : dédoublonner sur eventId ; persister dans MongoDB (SystemEventLog)
}
```

## 3. Résultats de la validation (10/12/2026)

| Contrôle | Résultat |
|----------|----------|
| `mvn clean verify` sur un **export propre** de ce que Git publierait (fichiers ignorés exclus) | **93 tests, 0 échec** |
| Config Server, Eureka, API Gateway : packaging depuis le même export | succès |
| Swagger : les 15 opérations rejouées en direct avec de vrais jetons (SUPPLIER, MERCHANT, ADMIN, SERVICE, sans rôle) — `scripts/verify-swagger.py` | **141 scénarios, 141 conformes** (Keycloak du projet, port 8180) |
| Collection Postman exécutée par newman contre M1 en marche | **24 requêtes, 43 assertions, 0 échec** |
| Chaîne Front → API Gateway → M1 (gateway construite depuis l'export propre) | routage 200, sans jeton 401, signature altérée 401, rôle insuffisant 403, stock insuffisant 409, `/actuator/env` 401 |
| Broker RabbitMQ réel | exchange topic et DLX durables ; files `m1.orders.cancelled`, `m7.stock.low` durables avec DLQ ; `STOCK_LOW_ALERT` réel capturé (routing key `stock.low`, `delivery_mode` 2) |
| Analyse des secrets sur les fichiers qui seraient publiés | aucune clé privée, aucun jeton ; uniquement des valeurs de développement documentées (`${VAR:-défaut}`, realm de dev) |

### Rejouer la validation

```powershell
cd Backend\m1-product-service
mvn clean verify                                        # 93 tests (Docker requis pour Testcontainers)
python scripts\seed-demo-data.py                        # jeu de données de démonstration (rejouable)
python scripts\verify-swagger.py                        # 141 scénarios contre M1 en marche
npx newman run postman\M1-product-stock.postman_collection.json -e postman\M1-local.postman_environment.json `
  --env-var supplierPassword=... --env-var merchantPassword=... --env-var adminPassword=...
```
