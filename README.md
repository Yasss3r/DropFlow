# DropFlow Hub — plateforme de dropshipping, call center & fulfillment logistique

> Mini-projet AWD 2026-2027 · Architecture microservices (Spring Boot, Spring Cloud) · Classe : `CLASSE` · Groupe : `GROUPE`

## 1. Sujet

DropFlow Hub réunit les intervenants du e-commerce dans un seul environnement et automatise le cycle d’une commande, de la boutique jusqu’à la livraison et au règlement financier.

La plateforme doit permettre de :

- centraliser les **produits, commandes, livraisons, échanges et transactions** ;
- importer automatiquement les commandes depuis les boutiques e-commerce via **Webhooks** ;
- organiser la **qualification téléphonique** des clients par un call center ;
- gérer la **collecte fournisseur, l’emballage, les bordereaux et l’expédition** ;
- automatiser le **paiement à la livraison (COD)**, les commissions et les virements ;
- traiter les **retours, échanges et demandes SAV** ;
- centraliser les journaux d’événements et le support marketing.

Acteurs : **Administrateur**, **Fournisseur**, **E-commerçant**, **Agent de confirmation**, **Agent logistique**, **Agent financier**, **Agent technique / marketing** et **Client final**.

## 2. Membres et responsabilités

|Membre|Microservice|Rôle transverse|
|--|--|--|
|Membre|Microservice|Rôle transverse|
|--|--|--|
|Yasser Chebbi|Product & Stock Service (M1)|Catalogue B2B, variantes, réservation de stock|
|Youssef jaouani|Integration Service (M2)|Webhooks, synchronisation boutiques, import commandes|
|Hussain bouaziz|Order & Call Center Service (M3)|File d’appels, qualification client, confirmation commande|
|Eya frikha|Logistics & Fulfillment Service (M4)|Collecte, emballage, bordereaux, expédition|
|Aziz aarfewi|Transaction & Wallet Service (M5)|Commissions, répartition COD, portefeuilles, virements|
|Med ben lakhel|Exchange Service (M6)|Retours, inspections, échanges et réexpédition|
|**Toute l’équipe**|**Support & Logging Service (M7)**|Identity & Access Management, support Ads, journalisation RabbitMQ|

## 3. Architecture

|Composant|Port|Base de données|Rôle|
|--|--:|--|--|
|frontend (React)|3000|–|Interfaces des acteurs de la plateforme|
|api-gateway|8080|–|Point d’entrée unique, validation JWT, routage|
|eureka-server|8761|–|Découverte des services|
|config-server|8888|–|Configuration centralisée|
|keycloak|8180|PostgreSQL|OAuth2 / OIDC, jetons JWT, rôles|
|rabbitmq|5672 (15672)|–|Événements métier asynchrones, files durables, DLT|
|m1-product-service|8081|MongoDB|Catalogue B2B, produits, variantes, stock partagé, réservations (voir §8)|
|m2-integration-service|8082|PostgreSQL|Boutiques, Webhooks, payloads JSONB (voir §9)|
|m3-order-callcenter|8083|MySQL|Commandes, files d’appels, tentatives de confirmation|
|m4-logistics-service|8084|PostgreSQL|Collectes, colis, bordereaux, expéditions|
|m5-transaction-wallet|8085|PostgreSQL|Portefeuilles, règlements COD, commissions|
|m6-exchange-service|8086|MySQL|Demandes d’échange, inspections, SAV|
|m7-support-logging|8087|MongoDB|Tickets marketing, journal d’audit, métriques|

### Communication

- **Synchrone (OpenFeign + Resilience4j)** : vérification de produit / SKU, lecture du prix fournisseur, décrément de stock, contrôle de commande.
- **Asynchrone (RabbitMQ)** : `EXTERNAL_ORDER_IMPORTED`, `ORDER_CONFIRMED`, `ORDER_CANCELLED`, `PARCEL_DELIVERED`, `SHIPMENT_STATUS_UPDATED`, `EXCHANGE_APPROVED`, `PROFIT_CREDITED`, `STOCK_LOW_ALERT`, `WEBHOOK_SYNC_FAILED` et `EXCHANGE_LOGGED`.
- **Échange RabbitMQ** : `dropflow.events.topic`, avec files durables par service, ACK manuel, idempotence et dead-letter queue.
- **État de la migration** : **M1 et M2 communiquent exclusivement par RabbitMQ** (aucun Kafka dans M1 ni M2) ; `order-service` (M3) consomme déjà `EXTERNAL_ORDER_IMPORTED` sur RabbitMQ (voir §9). Les autres services du dépôt (`order`, `return`, `ticketing`, `fulfillment`…) conservent leur code et leur configuration actuels, dont Kafka ; ils n'ont pas été modifiés (voir §8.10).

## 4. Lancement

### Prérequis

- Docker Desktop
- Java 21
- Maven 3.9
- Node.js et npm pour le frontend React

### Option A — développement

```bash
cp .env.example .env
docker compose --profile infra up -d
```

```bash
mvn -f Backend/pom.xml package -DskipTests
```

Lancer ensuite, dans cet ordre : `config-server`, `eureka-server`, `api-gateway`, puis les microservices souhaités.

### Option B — démonstration complète

```bash
docker compose --profile all up -d --build
```

### URL utiles

|URL|Contenu|
|--|--|
|`http://localhost:3000`|Frontend React|
|`http://localhost:8080/api/...`|API via l’API Gateway|
|`http://localhost:8761`|Tableau de bord Eureka|
|`http://localhost:8180`|Console Keycloak|
|`http://localhost:15672`|Interface RabbitMQ|
|`http://localhost:8888/m1-product-service/default`|Configuration servie au service M1|

### Comptes de test

|Utilisateur|Mot de passe|Rôle|
|--|--|--|
|`admin1`|`Passw0rd!`|ADMIN|
|`fournisseur1`|`Passw0rd!`|SUPPLIER|
|`marchand1`|`Passw0rd!`|MERCHANT|
|`agent_confirmation`|`Passw0rd!`|CONFIRMATION_AGENT|
|`agent_logistique`|`Passw0rd!`|LOGISTICS_AGENT|
|`agent_financier`|`Passw0rd!`|FINANCE_AGENT|
|`agent_support`|`Passw0rd!`|SUPPORT_AGENT|

> Ces comptes sont destinés uniquement au développement et à la démonstration locale.

## 5. État à la Validation 1

Les projets sont créés et démarrent. Les contrats d’API, le découpage en microservices, les bases de données dédiées, les communications OpenFeign / RabbitMQ et la sécurité JWT sont définis.

|Vérification|Résultat attendu|
|--|--|
|`GET /api/products` sans jeton|`501` ou `401`, selon la configuration|
|`POST /api/webhooks/{storeId}/orders`|`202 Accepted` et payload sauvegardé|
|`PUT /api/orders/{id}/confirm`|Confirmation de commande et décrément de stock|
|`PUT /api/logistics/parcels/{id}/ship`|Remise du colis au transporteur|
|`POST /api/settlements/calculate`|Calcul de la répartition financière COD|
|`POST /api/exchanges`|Création d’une demande d’échange|
|Message RabbitMQ invalide|Retry puis dead-letter queue|

## 6. Arborescence

```text
Backend/
├── eureka-server/
├── api-gateway/
├── config-server/
├── m1-product-service/        ← M1 (MongoDB + RabbitMQ) : remplace catalog-service + inventory-service
├── _legacy/                   ← anciens catalog-service / inventory-service (Kafka + PostgreSQL), archivés, hors build
├── m2-integration-service/
├── m3-order-callcenter/
├── m4-logistics-service/
├── m5-transaction-wallet/
├── m6-exchange-service/
└── m7-support-logging/

Frontend/
Documentation/
├── Presentation/
├── Diagrams/
└── Fiches/

README.md
```

## 7. Conventions Git

- Branches : `main`, `develop`, `feature/<service>/<sujet>`, `docs/<sujet>` et `fix/<service>/<sujet>`.
- Pull requests vers `develop` avec relecture obligatoire.
- Commits : *Conventional Commits*, par exemple `feat(order): add call queue endpoints`.
- Suivi du projet : GitHub Projects.
- Documentation : diagrammes UML, contrats d’API, flux métier et présentation dans `Documentation/`.

## 8. M1 — Product & Stock Service

> Responsable : Yasser Chebbi. Code : `Backend/m1-product-service/`. Conforme à la présentation officielle (pages 21-24) ;
> les écarts connus sont listés en §8.10.

### 8.1 Responsabilités

M1 est la **source de vérité du catalogue B2B et du stock partagé** des fournisseurs :

- publication de produits et de variantes (SKU) par les fournisseurs, prix de gros par variante ;
- stock partagé par SKU : `physicalStock` (en entrepôt), `reservedStock` (verrouillé par des marchands), `availableStock = physicalStock − reservedStock` ;
- **réservation de quota** pour un marchand (durée limitée, libération automatique à l'expiration) ;
- **déduction définitive** du stock après confirmation d'une commande (M3), réintégration en cas d'annulation, réapprovisionnement (fournisseur, retours M6) ;
- alerte `STOCK_LOW_ALERT` vers M7 quand le stock partagé franchit le seuil.

M1 ne gère ni les commandes (M3), ni l'intégration boutiques (M2), ni les paiements (M5), ni les échanges (M6) : il expose seulement les contrats que ces services consomment.

|Pair|Interaction avec M1|Mode|
|--|--|--|
|M2|`GET /api/products/sku/{sku}` — vérifier la correspondance SKU → `productId`|REST (jeton `SERVICE`)|
|M3|`PUT /api/products/{id}/deduct` — décrémenter après confirmation ; `ORDER_CANCELLED` → M1 réintègre / libère|REST + RabbitMQ|
|M5|`GET /api/products/{id}` — lire le prix de gros exact (`variants[].wholesalePrice`, le « supplierPrice » de la présentation)|REST (jeton `SERVICE`)|
|M6|`PUT /api/products/{id}/restock` (réintégration d'un retour, idempotent par `referenceId`) ; `deduct` pour un échange|REST (jeton `SERVICE`)|
|M7|reçoit `STOCK_LOW_ALERT` sur la file `m7.stock.low`|RabbitMQ|

### 8.2 Architecture interne

```text
Front ──► API Gateway :8080 ──► /api/products/**  ──► M1 :8081
                                                      ├─ web/        ProductController, StockController, ApiExceptionHandler (RFC 7807)
                                                      ├─ service/    ProductService, ReservationService, DeductionService,
                                                      │              StockAdminService, LowStockService, OrderCancellationService
                                                      ├─ repository/ ProductStockStore (findAndModify atomiques), ReservationStore,
                                                      │              IdempotencyStore, DeductionStore, repositories Spring Data
                                                      ├─ messaging/  RabbitConfig, RabbitStockEventPublisher, consumer/IdempotentEventConsumer
                                                      ├─ scheduling/ ReservationExpiryJob (@Scheduled)
                                                      └─ security/   KeycloakJwtConverter, ActorResolver
                                  MongoDB :27017 (m1_product_db)  ◄── M1 ──►  RabbitMQ :5672  (dropflow.events.topic)
```

La couche web ne contient aucune règle métier ; les services sont injectés par constructeur ; les erreurs sont centralisées
(`application/problem+json` avec un champ `code` stable).

### 8.3 Modèle MongoDB (`m1_product_db`)

|Collection|Contenu|Index|
|--|--|--|
|`products`|`id`, `supplierId` (référence logique vers le fournisseur Keycloak), `name`, `description`, `brand`, `category`, `currency`, `status` (`DRAFT`/`ACTIVE`/`ARCHIVED`), `attributes`, `variants[]`, `createdAt`, `updatedAt`|**unique** sur `variants.sku` (un SKU n'existe qu'une fois dans toute la base) ; `supplierId` ; `(status, createdAt)`|
|↳ `variants[]`|`sku`, `attributes`, `wholesalePrice` (Decimal128), `physicalStock`, `reservedStock`, `availableStock`, `lowStockThreshold`, `lowStockAlerted`, `active`|—|
|`stock_reservations`|`id`, `productId`, `variantSku`, `supplierId`, `merchantId` (référence logique), `reservedQty`, `consumedQty`, `releasedQty`, `remainingQty`, `status` (`ACTIVE`/`CONSUMED`/`CANCELLED`/`EXPIRED`), `createdAt`, `expiresAt`, `closedAt`|`(status, expiresAt)`, `(merchantId, status)`, `(productId, variantSku)`|
|`stock_movements`|journal : `type` (`INITIAL_STOCK`, `RESERVATION`, `RELEASE`, `EXPIRATION`, `DEDUCTION`, `DEDUCTION_REVERSAL`, `RESTOCK`, `ADJUSTMENT`), `quantity`, `reservationId`, `referenceId`, `merchantId`, `actor`, `createdAt`|`(productId, variantSku, createdAt)`|
|`stock_deductions`|une déduction par `(productId, sku, orderId)` — clé primaire déterministe ⇒ idempotence de `PUT /deduct` ; statut `PENDING`/`APPLIED`/`REVERSED`|`orderId`|
|`processed_operations`|clés d'idempotence : `evt:<eventId>` (consommateurs RabbitMQ), `reserve:…` (en-tête `Idempotency-Key`), `restock:…` ; statut `PROCESSING`/`DONE` + bail|—|

`supplierId` et `merchantId` sont des **références logiques** (identifiants Keycloak) : M1 ne joint jamais les bases d'autres services.

**Invariants** (vérifiés par les tests, y compris sous concurrence) : `physicalStock = availableStock + reservedStock` ; aucun compteur négatif ;
`reservedStock = Σ remainingQty` des réservations `ACTIVE` du SKU.

### 8.4 API REST

Toutes les routes passent par l'API Gateway (`http://localhost:8080/api/products/...`) et exigent un JWT Keycloak. Erreurs : `application/problem+json`
`{ "title", "status", "detail", "code", … }` (`400` validation, `401` sans jeton, `403` rôle/propriété, `404`, `409` conflit métier).

**Swagger UI / OpenAPI** (généré depuis les contrôleurs, les DTO et les règles `@PreAuthorize`, donc toujours aligné sur le code) :

|Ressource|URL|
|--|--|
|Swagger UI|`http://localhost:8081/swagger-ui.html`|
|Spécification OpenAPI 3 (JSON)|`http://localhost:8081/v3/api-docs`|

Ces deux URL sont publiques (le navigateur ne peut pas envoyer de jeton pour charger la page) mais ne donnent accès à aucune donnée : l'API reste protégée, et « Try it out » envoie le jeton saisi via **Authorize** (schéma `bearerAuth`, JWT). Pour obtenir un jeton de développement : `Backend/m1-product-service/scripts/get-token.ps1 -Username marchand1 -Password <mot de passe du realm>` (utilisateurs et mots de passe dans `dropwear-realm.json`). Pour retirer la documentation d'un environnement : `M1_API_DOCS_ENABLED=false`. `scripts/verify-swagger.py` rejoue toutes les opérations documentées et signale tout écart entre la documentation et le comportement réel. Elle n'est pas routée par la Gateway : on la consulte directement sur M1 (port 8081).

|Méthode et chemin|Rôles|Réponses|
|--|--|--|
|`POST /api/products`|`SUPPLIER`, `ADMIN`|`201` + `Location`, `400`, `409` (SKU déjà utilisé)|
|`GET /api/products` — `page`, `size` (≤ 100), `q`, `category`, `supplierId`, `status`, `minPrice`, `maxPrice`, `inStock`|`SUPPLIER`, `MERCHANT`, `ADMIN`, `SERVICE`|`200` paginé|
|`GET /api/products/{id}`|idem|`200`, `404`|
|`GET /api/products/sku/{sku}`|idem (M2)|`200`, `404`|
|`POST /api/products/{id}/reserve` (en-tête optionnel `Idempotency-Key`)|`MERCHANT`, `ADMIN`, `SERVICE`|`201` `{reservationId, status:"ACTIVE", …}`, `400`, `403`, `404`, **`409` stock insuffisant**|
|`PUT /api/products/{id}/deduct`|`SERVICE`, `ADMIN`|`200` (idempotent : `duplicate:true` au rejeu), `400`, `404`, **`409`**|
|`GET /api/products/{id}/reservations/{reservationId}`|marchand propriétaire, fournisseur propriétaire du produit, `ADMIN`, `SERVICE`|`200`, `403`, `404`|
|`DELETE /api/products/{id}/reservations/{reservationId}` (annulation)|marchand propriétaire, `ADMIN`, `SERVICE`|`200` (idempotent), `403`, `404`, `409` si déjà consommée|
|`PUT /api/products/{id}/restock`|`SUPPLIER` (propriétaire), `ADMIN`, `SERVICE`|`200` (idempotent par `referenceId`)|
|`PUT /api/products/{id}/stock` (correction d'inventaire)|`SUPPLIER` (propriétaire), `ADMIN`|`200`, `409` si < stock réservé|
|`GET /api/products/{id}/movements`|`SUPPLIER` (propriétaire), `ADMIN`, `SERVICE`|`200` paginé|
|`PUT /{id}`, `PATCH /{id}/status`, `POST /{id}/variants`, `PUT /{id}/variants/{sku}`|`SUPPLIER` (propriétaire), `ADMIN`|`200` / `201`|

Exemples (obtenir un jeton : mot de passe pour un utilisateur, `client_credentials` pour un service) :

```bash
KC=http://localhost:8180/realms/dropwear/protocol/openid-connect/token
SUP=$(curl -s -d client_id=dropwear-frontend -d grant_type=password -d username=fournisseur1 -d 'password=Passw0rd!' $KC | jq -r .access_token)
MER=$(curl -s -d client_id=dropwear-frontend -d grant_type=password -d username=marchand1   -d 'password=Passw0rd!' $KC | jq -r .access_token)
SVC=$(curl -s -d client_id=order-service -d client_secret=order-service-secret -d grant_type=client_credentials $KC | jq -r .access_token)

# 1. Le fournisseur publie un produit  →  201 Created
curl -i -X POST http://localhost:8080/api/products -H "Authorization: Bearer $SUP" -H 'Content-Type: application/json' -d '{
  "name": "Montre connectée Pro", "brand": "Dropflow", "category": "watches", "currency": "TND",
  "variants": [{ "sku": "WATCH-BLK-PRO", "wholesalePrice": 129.900, "initialStock": 100, "lowStockThreshold": 10,
                 "attributes": { "color": "black" } }] }'
# → { "id": "prd_3f9c…", "supplierId": "<sub du fournisseur>", "status": "ACTIVE",
#     "variants": [{ "sku": "WATCH-BLK-PRO", "wholesalePrice": 129.900, "physicalStock": 100, "reservedStock": 0, "availableStock": 100, … }] }

# 2. Le marchand réserve 50 unités pour 48 h  →  201 Created   (409 si le stock disponible est insuffisant)
curl -i -X POST http://localhost:8080/api/products/prd_3f9c…/reserve -H "Authorization: Bearer $MER" -H 'Content-Type: application/json' \
  -d '{ "merchantId": "merch_42", "variantSku": "WATCH-BLK-PRO", "reservedQty": 50, "durationHours": 48 }'
# → { "reservationId": "res_77…", "status": "ACTIVE", "reservedQty": 50, "remainingQty": 50, "expiresAt": "2026-11-14T09:15:00Z", … }

# 3. M3 décrémente après confirmation de la commande  →  200 OK (409 si insuffisant ; rejeu = duplicate:true)
curl -i -X PUT http://localhost:8080/api/products/prd_3f9c…/deduct -H "Authorization: Bearer $SVC" -H 'Content-Type: application/json' \
  -d '{ "orderId": "ord_501", "variantSku": "WATCH-BLK-PRO", "quantity": 4, "reservationId": "res_77…" }'
# → { "source": "RESERVATION", "duplicate": false, "physicalStock": 96, "reservedStock": 46, "availableStock": 50, … }
```

Détails de contrat : le **`merchantId` d'un `MERCHANT` est dérivé du jeton** (s'il est fourni dans le corps et diffère → `403`) ; `ADMIN` / `SERVICE` doivent le fournir.
Un `SUPPLIER` ne publie et ne gère que ses propres produits (`supplierId` issu du jeton ; `403` sinon). Les compteurs `physicalStock` / `reservedStock` ne sont visibles que du fournisseur propriétaire, d'`ADMIN` et des services.
La durée de réservation vaut 48 h par défaut (`durationHours`, max 720 h). Les SKU sont normalisés en majuscules.

### 8.5 Cycle de vie d'une réservation

```text
                         reserve (409 si available < qty)
   stock partagé ───────────────────────────────────────────►  ACTIVE  (reserved += q, available −= q)
                                                          │      │
                    deduct (commande confirmée, M3)       │      │ DELETE / ORDER_CANCELLED          expiresAt dépassé (tâche planifiée)
                    physical −= q, reserved −= q          │      ▼                                          ▼
                                                          │   CANCELLED : reste → available            EXPIRED : reste → available
                                                          ▼
                                                     CONSUMED (quota entièrement consommé)
```

- **Réserver** : `findAndModify` conditionnel sur le sous-document de la variante (`availableStock ≥ q`) → aucun « lire puis écrire » : deux marchands ne peuvent pas obtenir la dernière unité.
- **Consommer** (`deduct`) : conditionnée à une réservation `ACTIVE`, non expirée, avec assez de quota restant (sinon `409`). Sans `reservationId`, M1 utilise la plus ancienne réservation active du marchand, puis le stock partagé.
- **Libérer** (annulation, expiration, `ORDER_CANCELLED`) : la réservation est d'abord *fermée* (transition atomique `ACTIVE → CANCELLED/EXPIRED`, une seule gagnante), puis son reste est *réclamé* (compare-and-set) et enfin restitué au stock. Un incident entre deux étapes ne peut laisser que du stock verrouillé, jamais du stock fantôme ; la tâche planifiée termine ces libérations interrompues.
- **Expiration** : `ReservationExpiryJob` s'exécute toutes les 30 s (`dropflow.m1.reservation.expiry-scan-interval`), est sûre avec plusieurs instances et face aux annulations / déductions concurrentes. Une réservation expirée ne peut plus être consommée, même avant le passage de la tâche.
- **Mouvements** : chaque étape écrit une ligne dans `stock_movements`.
- **Idempotence** : `deduct` (par `orderId`), `restock` (par `referenceId`), `reserve` (en-tête `Idempotency-Key`) et les événements (par `eventId`) peuvent être rejoués sans double effet.
- **Alerte stock faible** : émise à la **transition** (`availableStock ≤ lowStockThreshold`, drapeau levé atomiquement), pas à chaque opération ; le drapeau est réarmé quand le stock repasse au-dessus du seuil ; si la publication échoue, le drapeau est remis pour ne pas perdre l'alerte.

### 8.6 RabbitMQ

|Élément|Valeur|
|--|--|
|Échange|`dropflow.events.topic` (topic, durable)|
|Échange de lettres mortes|`dropflow.events.dlx` (direct, durable)|
|`stock.low` → file `m7.stock.low` (+ `m7.stock.low.dlq`)|`STOCK_LOW_ALERT`, **M1 → M7** ; la file est déclarée aussi par M1 (idempotent) pour ne perdre aucune alerte tant que M7 n'est pas démarré|
|`orders.cancelled` → file `m1.orders.cancelled` (+ `m1.orders.cancelled.dlq`)|`ORDER_CANCELLED`, **M3 → M1**|
|Files|durables, `x-dead-letter-exchange = dropflow.events.dlx`, `x-dead-letter-routing-key = <file>.dlq`|
|Messages|JSON, `deliveryMode = persistent`, `messageId = eventId`, publisher confirms + `mandatory` (un message non routable lève une erreur au lieu d'être perdu)|
|Consommateurs|ACK **manuel** après traitement, `prefetch = 10`, aucune remise en file automatique|

Tous les noms sont dans `m1-product-service.yml` (`dropflow.messaging.*`), nulle part en dur dans le code.

**`STOCK_LOW_ALERT`** (M1 → M7), conforme à la présentation, plus `variantSku`, `supplierId`, `threshold`, `correlationId` :

```json
{ "eventId": "evt_8d3c6f0a…", "event": "STOCK_LOW_ALERT", "source": "M1", "productId": "prd_3f9c…",
  "variantSku": "WATCH-BLK-PRO", "supplierId": "…", "remainingSharedStock": 8, "threshold": 10,
  "timestamp": "2026-11-12T09:15:00Z", "correlationId": "cor_…" }
```

**`ORDER_CANCELLED`** (M3 → M1) — la charge utile n'est pas définie dans la présentation : M1 en fixe le contrat minimal (champs inconnus ignorés) :

```json
{ "eventId": "evt_m3_1", "event": "ORDER_CANCELLED", "source": "M3", "orderId": "ord_501",
  "reservationId": "res_77…", "reason": "client injoignable", "timestamp": "2026-11-12T09:15:00Z" }
```

Effet : toute déduction `APPLIED` de `orderId` est réintégrée au stock partagé ; si `reservationId` est fourni, le reste de la réservation est libéré.

**Fiabilité de la consommation** (`IdempotentEventConsumer`) :

1. message illisible, champ obligatoire absent ou mauvais type d'événement → **DLQ immédiate**, sans nouvelle tentative ;
2. `eventId` déjà traité (`processed_operations`, persistant) → ACK sans retraitement (doublons et redélivrances) ;
3. erreur **temporaire** (base indisponible…) → nouvelles tentatives, backoff exponentiel (4 tentatives, 500 ms × 2, max 10 s) ;
4. erreur **permanente** (`PermanentProcessingException`) → DLQ sans nouvelle tentative ;
5. tentatives épuisées → **DLQ** ; le message est republié avec les en-têtes `x-failure-type`, `x-failure-reason`, `x-original-queue`, `x-original-routing-key` puis l'original est acquitté (repli : `basicNack(requeue=false)` et le DLX de la file fait le même routage) ;
6. l'ACK n'est envoyé qu'**après** l'opération métier et l'enregistrement de l'idempotence. Rejouer un message de la DLQ vers l'échange est possible : le claim d'idempotence d'une tentative échouée est libéré.

Console de gestion : <http://localhost:15672> (files, messages en DLQ, bindings).

### 8.7 Sécurité

- M1 est un **resource server OAuth2** : JWT Keycloak vérifié localement (signature, expiration, émetteur) ; l'API Gateway contrôle aussi le jeton. La sécurité n'est jamais désactivée ; seuls `/actuator/health/**` et `/actuator/info` sont publics.
- Rôles Keycloak (`realm_access.roles`) : `SUPPLIER`, `MERCHANT`, `ADMIN`, `SERVICE`. Les rôles historiques des realms du dépôt sont aliasés : `FOURNISSEUR → SUPPLIER`, `ECOMMERCANT → MERCHANT` (realms `dropwear` et `dropflow`).
- `@PreAuthorize` sur chaque route (matrice en §8.4) ; propriété contrôlée dans les services (un fournisseur ne touche que ses produits, un marchand que ses réservations).
- `supplierId` / `merchantId` sont **dérivés du jeton** : claim `supplier_id` / `merchant_id` si présent (mapper Keycloak à configurer), sinon `sub`. Ils ne sont jamais acceptés du corps de requête sans contrôle.
- Les appels inter-services (M2, M3, M5, M6) utilisent un jeton `client_credentials` portant le rôle `SERVICE` (comptes de service du realm).
- Aucun secret de production dans le dépôt : MongoDB et RabbitMQ lisent leurs identifiants dans l'environnement (`.env`, valeurs de développement dans `.env.example`) ; MongoDB tourne avec l'authentification activée.

### 8.8 Docker et exécution

```bash
cp .env.example .env                                   # valeurs de DÉVELOPPEMENT uniquement
docker compose --profile all up -d --build             # tout (Config Server, Eureka, Gateway, M1 + ses dépendances, Keycloak, Kafka pour les autres services…)
docker compose --profile infra up -d m1-db rabbitmq keycloak   # ou seulement l'infrastructure de M1, puis M1 depuis l'IDE
```

|Service compose|Image|Rôle|
|--|--|--|
|`m1-db`|`mongo:7.0` (authentification, volume `m1-db-data`)|base de M1|
|`rabbitmq`|`rabbitmq:3.13-management` (5672, **15672**, volume `rabbitmq-data`, healthcheck `rabbitmq-diagnostics ping`)|bus d'événements, console <http://localhost:15672>|
|`m1-product-service`|build `Backend/m1-product-service` (Java 21)|M1 (attend `m1-db`, `rabbitmq` sains ; services joints par leur **nom Docker**, jamais `localhost`)|

> **Keycloak** : le realm `dropwear` n'est importé qu'à la **première** création de sa base. Le fichier `Backend/infrastructure/keycloak/dropwear-realm.json` définit maintenant les rôles `SUPPLIER` / `MERCHANT` et l'utilisateur `marchand1` ; si votre volume `keycloak-db-data` existe déjà, supprimez-le (`docker compose down` puis `docker volume rm dropwear_keycloak-db-data`) ou créez ces éléments dans la console. `fournisseur1` fonctionne sans changement (`FOURNISSEUR` est aliasé en `SUPPLIER`).

M1 démarre avec `CONFIG_SERVER_URL`, `EUREKA_URL`, `M1_MONGO_URI`, `RABBITMQ_HOST/PORT/USER/PASSWORD` fournis par compose ; le reste vient du Config Server (`m1-product-service.yml`).
Le Config Server sert `http://localhost:8888/m1-product-service/default`. Les anciens `catalog-db`, `inventory-db`, `catalog-service` et `inventory-service` ont été retirés de compose.

### 8.9 Tests

```bash
mvn -f Backend/m1-product-service/pom.xml test       # unitaires + web : sans Docker
mvn -f Backend/m1-product-service/pom.xml verify     # + intégration : MongoDB et RabbitMQ réels (Testcontainers, Docker requis)
```

**Résultat de la dernière exécution de `mvn verify` (JDK 21, Docker Engine 29, images `mongo:7.0` et `rabbitmq:3.13-management`) : 93 tests, 0 échec, 0 erreur, 0 ignoré — `BUILD SUCCESS`.**

| Classe | Tests | Ce qu'elle prouve (infrastructure réelle sauf mention) |
|---|---:|---|
| `ProductStockApiIT` | 28 | REST complet sur MongoDB réel : création 201/400, liste paginée et filtrée, 200/404, `reserve` 201/409, `deduct` 200/409 et rejeu idempotent, `sku/{sku}`, annulation, restock idempotent, isolation fournisseur/marchand, réservation expirée refusée avant même le passage de la tâche, libération des réservations expirées par la tâche planifiée |
| `ReservationConcurrencyIT` | 4 | Course sur la dernière unité (un seul marchand gagne), jamais de survente sous charge, déduction concurrente d'une même commande appliquée une seule fois, course annulation / déduction sur 20 réservations avec 20 nouvelles réservations concurrentes : invariants `physique = disponible + réservé` et conservation des unités vérifiés |
| `RabbitMqMessagingIT` | 10 | Topologie durable + DLX/DLQ, `STOCK_LOW_ALERT` publié uniquement à la transition, publication non routable détectée, `ORDER_CANCELLED` (réintégration unique, doublon ignoré, libération de réservation), messages publiés consommateur arrêté puis traités au redémarrage du consommateur, message invalide → DLQ, retry puis succès, retries épuisés → DLQ puis rejeu, erreur permanente non rejouée |
| `OpenApiDocumentationIT` | 11 | Swagger / OpenAPI : spécification publique et valide, les 15 opérations documentées (rôles lus depuis `@PreAuthorize`, 401/403, erreurs RFC 7807), schéma `bearerAuth`, champs obligatoires, **les exemples affichés dans Swagger UI rejoués contre l'API réelle** (publication → réservation → déduction), chaque opération refuse l'absence de jeton (401) et un jeton sans rôle M1 (403), et les erreurs 4xx réellement renvoyées sont déclarées dans le contrat ; la page Swagger se charge sans jeton mais l'API et l'actuator restent protégés |
| `PeerServiceContractsIT` | 2 | Scénario M2 → M3 → M5/M6 → M7 **simulé** : les contrats d'appel sont rejoués contre M1, mais les autres services ne sont **pas** démarrés |
| `IdempotentEventConsumerTest` | 9 | Consommateur (unitaire, broker simulé) : ack après l'opération métier, doublon, JSON illisible, champ obligatoire manquant, type inattendu, erreur permanente, retry avec backoff, retries épuisés → DLQ, `nack` sans requeue si la DLQ ne confirme pas |
| `ProductApiSecurityWebTest` | 15 | 401 sans jeton, 403 par rôle (marchand/fournisseur/service), 400/404/409 et format d'erreur (`@WebMvcTest`, contrôleurs + sécurité sans base) |
| `LowStockServiceTest`, `ProductMapperTest`, `KeycloakJwtConverterTest` | 6 + 4 + 4 | Logique d'alerte (réarmement, échec de publication), mapping DTO, rôles du jeton dont l'alias `FOURNISSEUR`→`SUPPLIER`, identité issue du jeton (unitaires) |

Contrôle complémentaire, hors `mvn` : `python Backend/m1-product-service/scripts/verify-swagger.py` exécute **toutes** les opérations documentées contre M1 en marche, avec de vrais jetons Keycloak (`SUPPLIER`, `MERCHANT`, `ADMIN`, `SERVICE`, et un utilisateur sans rôle M1), et compare chaque réponse au contrat publié (code HTTP, code métier, corps conforme au schéma). Dernière exécution : **141 scénarios, 141 conformes** ; 76 des 77 codes documentés ont été obtenus (le `409` de `restock` n'apparaît que sous concurrence : 40 réapprovisionnements simultanés de même `referenceId` ont donné un seul `200` et 39 `409 REQUEST_IN_PROGRESS`, stock appliqué une seule fois — vérifié à part). Dans Swagger UI : jeton collé dans **Authorize**, « Try it out » sur `POST /api/products` (`201`) puis réservation de 5000 unités (`409 INSUFFICIENT_STOCK`). Précédemment : jar M1 + Config Server + Eureka + API Gateway lancés en local contre `m1-db` et `rabbitmq` de `docker-compose.yml` et un Keycloak réel importé depuis `dropwear-realm.json` — 401 sans jeton (direct et via la gateway), création `201`, réservation `201` puis `409`, `merchantId` usurpé `403`, `deduct` rejoué `200` sans double décrément, annulation qui restitue le stock, et un seul `STOCK_LOW_ALERT` lu dans la file `m7.stock.low` du vrai broker.

**Données de démonstration** : `python Backend/m1-product-service/scripts/seed-demo-data.py` charge, **via l'API** et avec de vrais jetons (jamais directement dans MongoDB), 8 produits (SKU préfixés `DW-`) chez deux fournisseurs — dont un brouillon, un archivé, des variantes en stock bas et en rupture, un produit en EUR — ainsi que des réservations (active, partiellement consommée, consommée, annulée), une déduction sur le stock partagé et un réapprovisionnement idempotent. Le script est rejouable sans doublon (SKU déjà présent ignoré, `Idempotency-Key`, `orderId` et `referenceId` fixes) et refuse de s'exécuter contre un M1 non local. Si `marchand1` existe dans Keycloak (rôle `MERCHANT`), les réservations sont faites avec son jeton, sous des `orderId` suffixés `-MER` (une déduction est idempotente par `orderId`) ; sinon `admin1` réserve pour le marchand fictif `mrc_demo_001`. Relancer le script après avoir créé `marchand1` ajoute donc une seconde série de réservations, celles de ce marchand. Les produits `DRAFT` / `ARCHIVED` n'apparaissent pas dans la liste par défaut (catalogue actif) : un fournisseur les liste avec `GET /api/products?supplierId=<son id>&status=DRAFT`.

**Collection Postman partagée** (présentation p. 47, risque n°1) : `Backend/m1-product-service/postman/` contient un scénario ordonné de 24 requêtes qui couvre les 15 opérations de M1, les codes de la page 23 (201 / 200 / 404 / 409), la réservation de la page 24 et les contrôles d'accès (401 / 403), chacune avec ses tests. Aucun secret n'y figure : les identifiants se saisissent dans l'environnement Postman (variables `secret`). Exécution en ligne de commande : `npx newman run Backend/m1-product-service/postman/M1-product-stock.postman_collection.json -e Backend/m1-product-service/postman/M1-local.postman_environment.json --env-var supplierPassword=… --env-var merchantPassword=… --env-var adminPassword=…` (dernière exécution : **24 requêtes, 43 assertions, 0 échec**). Chaque exécution publie puis archive un produit `PM-…`. La **fiche M1** `Documentation/Fiches/03-M1-product-stock-service.md` donne la traçabilité présentation → code → preuve, les écarts assumés et le contrat d'événement à reprendre dans M7.

**Ce que ces tests ne couvrent pas** : les microservices M2, M3, M5, M6 et M7 ne sont pas lancés (contrats simulés) ; le broker n'est pas arrêté/redémarré en cours de test (la reprise est testée en arrêtant le consommateur, pas le conteneur RabbitMQ) ; aucune charge de performance ; les images Docker de M1 n'ont pas été reconstruites par les tests (le `Dockerfile` n'est vérifié que par la compilation du jar).

### 8.10 Écarts connus et limites

- **Kafka reste en place pour les autres microservices** (`order`, `return`, `ticketing`, `fulfillment`, `user`) : ils n'ont pas été touchés. Seul M1 est migré vers RabbitMQ ; il n'y a pas de double messagerie dans M1.
- **Anciens clients Feign** de `order-service` / `return-service` : ils pointent vers `catalog-service` / `inventory-service` (supprimés). Ils sont aujourd'hui du code mort derrière des stubs `501` ; M3 / M6 doivent appeler les contrats de §8.4. Aucun endpoint de compatibilité `/internal/...` n'a été recréé.
- **`ORDER_CANCELLED`** : sa charge utile n'étant pas définie par la présentation, M1 a fixé le contrat de §8.6 ; M3 doit s'y conformer (ou M1 s'adapter).
- **Prix fournisseur** : la présentation parle de `supplierPrice` ; M1 expose `variants[].wholesalePrice`.
- **Horodatage** : `timestamp` est en UTC avec suffixe `Z` (la présentation montre un horodatage local sans fuseau).
- **Incohérence de la présentation** : la page 22 attribue `deduct` à M3 ; la dernière page évoque aussi M6. M1 accepte les deux (rôle `SERVICE`).
- **Pas de transaction multi-documents** : l'atomicité repose sur des opérations conditionnelles mono-document (suffisant pour ne jamais survendre). Un crash au milieu d'une libération peut laisser temporairement du stock verrouillé ; la tâche planifiée le restitue. Une version de production visant l'exactitude comptable stricte utiliserait un replica set MongoDB et des transactions.
- **Réplication / HA** de MongoDB et RabbitMQ non configurée (un seul nœud, développement).
- **Rotation des identifiants Keycloak dev** et mappers `supplier_id` / `merchant_id` non provisionnés : par défaut l'identifiant métier est le `sub` du jeton.
- Les autres documents de `Documentation/` (hors les deux fiches annotées) décrivent encore l'ancien découpage B2C ; ils n'ont pas été réécrits.

## 9. M2 — Integration Service

> Responsable : Youssef Jaouani. Code : `Backend/m2-integration-service/` ([README](Backend/m2-integration-service/README.md)).
> Fiche : [`Documentation/Fiches/03-M2-integration-service.md`](Documentation/Fiches/03-M2-integration-service.md).

M2 reçoit les **webhooks de commande** des boutiques (Shopify, WooCommerce), vérifie leur **signature HMAC-SHA256**,
stocke le payload brut en **JSONB**, répond **202** puis, de façon asynchrone, normalise la commande (un adaptateur par
plateforme), **vérifie chaque SKU auprès de M1** (`GET /api/products/sku/{sku}`, OpenFeign par nom Eureka, jeton
`SERVICE`, circuit breaker) et publie **`EXTERNAL_ORDER_IMPORTED`** pour M3. M2 ne possède pas la commande (M3) et ne
touche pas au stock (M3 décrémente auprès de M1 après confirmation).

|Pair|Interaction avec M2|Mode|
|--|--|--|
|Boutiques|`POST /api/webhooks/{shopId}/orders` (signature HMAC, sans JWT) → `202`|REST via la Gateway|
|M1|`GET /api/products/sku/{sku}` : SKU connu, produit `ACTIVE`, `availableStock` suffisant ; le `productId` est recopié dans l'événement|REST (jeton `SERVICE`)|
|M3|`EXTERNAL_ORDER_IMPORTED` sur la file `m3.orders.imported` (clé `orders.imported`)|RabbitMQ|
|M7|`WEBHOOK_SYNC_FAILED` sur `m7.webhooks.sync-failed` (clé `webhooks.sync-failed`) ; `WEBHOOK_RECEIVED` (clé `webhooks.received`)|RabbitMQ|

- **RabbitMQ** : mêmes conventions que M1 (§8.6) — files durables avec DLQ sur `dropflow.events.dlx`, JSON plat
  (`eventId`, `event`, `source: "M2"`, `timestamp`, `correlationId`), publisher confirms + `mandatory`, noms dans
  `m2-integration-service.yml` (`dropflow.messaging.*`).
- **Fiabilité** : import idempotent (boutique + identifiant externe) ; en cas d'indisponibilité de M1, 3 essais
  (1 s, 2 s) puis dead-letter (`m2.webhooks.received.dlq`) et commande **en quarantaine**, rejouée par
  `POST /api/integrations/shops/{id}/sync`.
- **Sécurité** : webhooks publics à la Gateway mais signés ; gestion des boutiques réservée à `ADMIN`, `MERCHANT`
  (alias `ECOMMERCANT`), `SUPPORT`. Client Keycloak `m2-integration-service` (rôle `SERVICE`) ajouté à `dropwear-realm.json`.
- **Docker** : services `m2-db` (PostgreSQL, 5437) et `m2-integration-service` (8082) dans `docker-compose.yml`.
- **Sans Docker** : profil `local` (H2, sans Keycloak), broker AMQP embarqué `Backend/infrastructure/dev-broker` et
  simulateur du seul contrat M1 utilisé par M2 (`demo/M1ContractSimulator.java`) ; scripts `demo/start-local.sh`,
  `demo/demo.sh`, `demo/async-test.sh` (atelier RabbitMQ du chapitre 7 : consommateur M3 arrêté puis redémarré).
- **Tests** : `mvn -f Backend/m2-integration-service/pom.xml test` — 21 tests (signature, adaptateurs, import,
  contrat Feign M2 → M1, contrat HTTP) ; `order-service` : `ImportedOrderListenerTest` (3).
