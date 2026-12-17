# Activité Pratique N°4 : CQRS et Event Sourcing avec Axon Framework et Spring Boot

**Module :** Systèmes Distribués et DevOps 2026 · Master SDIA, ENSET
**Encadrant :** Pr. Mohamed YOUSSFI
**Réalisé par :** Badr Eddine Toubani

Ce dépôt implémente une petite banque (comptes, crédits, débits, changements d'état) en appliquant deux patrons d'architecture : **CQRS** (séparation stricte entre l'écriture et la lecture) et **Event Sourcing** (l'état d'un compte n'est jamais stocké directement, il est reconstruit à partir de la suite de ses événements). Le tout repose sur **Axon Framework 4.13** intégré à **Spring Boot 4.1**.

## Sommaire

1. [Rappel des concepts](#1-rappel-des-concepts)
2. [Architecture](#2-architecture)
3. [Stack technique](#3-stack-technique)
4. [Organisation du code](#4-organisation-du-code)
5. [Modèle du domaine](#5-modèle-du-domaine)
6. [Côté écriture (Command side)](#6-côté-écriture-command-side)
7. [Côté lecture (Query side)](#7-côté-lecture-query-side)
8. [API REST](#8-api-rest)
9. [Profils d'exécution et lancement](#9-profils-dexécution-et-lancement)
10. [Démonstration et captures](#10-démonstration-et-captures)
11. [Choix de conception](#11-choix-de-conception)
12. [Limites et pistes d'amélioration](#12-limites-et-pistes-damélioration)

## 1. Rappel des concepts

**CQRS (Command Query Responsibility Segregation).** Les opérations qui modifient l'état (commandes) et celles qui le consultent (requêtes) passent par deux modèles différents. Le modèle d'écriture se concentre sur les règles métier ; le modèle de lecture est une vue dénormalisée, optimisée pour l'affichage. Chacun peut évoluer et être mis à l'échelle séparément.

**Event Sourcing.** Au lieu de sauvegarder le solde courant, on enregistre chaque fait qui s'est produit (`Opened`, `Posted`, `Changed`...) dans un journal en ajout seul, l'**event store**. L'état d'un compte s'obtient en rejouant ses événements dans l'ordre. On gagne un historique complet et auditable, et la possibilité de reconstruire n'importe quelle vue en rejouant le journal.

**Axon Framework** fournit les briques : bus de commandes et de requêtes, agrégats event-sourcés, event store, processeurs d'événements, requêtes par abonnement. **Axon Server** peut jouer le rôle d'event store et de routeur de messages en mode distribué.

## 2. Architecture

```mermaid
flowchart LR
    C[Client REST] -->|POST /commands/...| CC[Commands<br/>contrôleur]
    CC -->|CommandGateway| CB((Command Bus))
    CB --> AG[Agrégat Account<br/>règles métier]
    AG -->|apply| ES[(Event Store)]
    ES -->|rejeu| AG
    ES -->|événements| PR[Projection<br/>groupe statements]
    PR --> RM[(Modèle de lecture JPA<br/>Balance, Movement)]
    PR -->|emit| QU((Query Bus))
    C -->|GET /query/...| QC[Queries<br/>contrôleur]
    QC -->|QueryGateway| QU
    QU --> QH[Query handlers]
    QH --> RM
    QC -->|SSE| C
```

Le flux d'une opération de crédit :

1. `POST /commands/accounts/credit` construit une commande `Post` et l'envoie sur le bus avec `sendAndWait`.
2. Axon charge l'agrégat `Account` en rejouant ses événements depuis l'event store, puis appelle son `@CommandHandler`.
3. L'agrégat vérifie les règles (montant, devise, état, solde) et, si tout est valide, émet l'événement `Posted`.
4. L'événement est ajouté à l'event store, puis transmis à la projection `statements`.
5. La projection met à jour le solde dans la table `Balance`, ajoute une ligne dans `Movement` et pousse la mise à jour aux abonnés SSE.
6. Les requêtes `GET /query/...` lisent uniquement le modèle de lecture, jamais l'agrégat.

## 3. Stack technique

| Élément | Version / rôle |
|---|---|
| Java | 21 (exécuté avec Temurin 25 en local) |
| Spring Boot | 4.1.2 (Web MVC, Data JPA) |
| Axon Framework | 4.13.2 (`axon-spring-boot-starter`), sérialisation Jackson 3 |
| Reactor | flux SSE pour les requêtes par abonnement |
| springdoc-openapi | 3.2.0, interface Swagger |
| H2 | base en mémoire du profil par défaut |
| PostgreSQL 16 + Axon Server | profil `distributed` (Docker Compose), pgAdmin en option |

## 4. Organisation du code

Tout le code tient dans le paquetage `com.badhacker.demo` :

| Fichier | Rôle |
|---|---|
| `Ledger.java` | Contrat du domaine : états, types de mouvement, **commandes** (`Open`, `Post`, `Change`) et **événements** (`Opened`, `Activated`, `Posted`, `Changed`) sous forme de `record` |
| `Account.java` | **Agrégat** event-sourcé : handlers de commandes (règles métier) et `@EventSourcingHandler` qui reconstruisent l'état |
| `Commands.java` | Contrôleur REST d'écriture et lecture brute de l'event store |
| `Views.java` | **Modèle de lecture** : entités JPA `Balance` et `Movement`, objets de requête, dépôts Spring Data |
| `Projection.java` | **Processeur d'événements** qui alimente le modèle de lecture et notifie les abonnés |
| `Queries.java` | `@QueryHandler` et contrôleur REST de lecture, dont le flux SSE |
| `BankApplication.java` | Point d'entrée Spring Boot |
| `scripts/verify.mjs` | Test de bout en bout (Node.js) contre l'application lancée |
| `compose.yml` | PostgreSQL, Axon Server et pgAdmin pour le mode distribué |

## 5. Modèle du domaine

**États d'un compte :** `CREATED`, `ACTIVATED`, `SUSPENDED`, `BLOCKED`. **Sens d'un mouvement :** `CREDIT`, `DEBIT`.

| Commande | Événement(s) émis | Effet sur l'état |
|---|---|---|
| `Open(id, initialBalance, currency)` | `Opened` puis `Activated` | compte créé avec son solde initial, puis activé |
| `Post(id, kind, amount, currency)` | `Posted` | solde + montant (crédit) ou − montant (débit) |
| `Change(id, status)` | `Changed` | nouvel état |

**Règles métier appliquées par l'agrégat :**

| Règle | Rejet |
|---|---|
| Montant strictement positif | `amount ≤ 0` |
| Nombre de décimales compatible avec la devise ISO 4217 (2 pour le MAD) | ex. `10.123 MAD` |
| Au plus 15 chiffres avant la virgule | montants démesurés |
| Opération uniquement sur un compte `ACTIVATED` | compte suspendu ou bloqué |
| Devise de l'opération = devise du compte | crédit en EUR sur un compte MAD |
| Débit ≤ solde | solde insuffisant |
| Transition d'état valide | retour vers `CREATED`, ou même état que l'actuel |

Toute violation lève une `IllegalArgumentException`, traduite par le contrôleur en **HTTP 400** `Invalid account operation`.

## 6. Côté écriture (Command side)

`Account` est annoté `@Aggregate` ; son identifiant `@AggregateIdentifier` est l'UUID du compte. Les commandes `Post` et `Change` portent `@TargetAggregateIdentifier` pour qu'Axon les route vers la bonne instance.

- Le **constructeur** annoté `@CommandHandler` traite `Open` : il valide le solde initial puis applique deux événements, `Opened` et `Activated`. Un compte est donc ouvert puis activé dans la même transaction.
- `post(Post)` et `change(Change)` appliquent les règles de la section 5 avant d'émettre `Posted` ou `Changed`.
- Les méthodes `@EventSourcingHandler` sont les **seuls** endroits où l'état change. Les handlers de commande ne modifient jamais les champs directement : ils décident, puis `apply()` un fait. Au chargement suivant, Axon rejoue ces mêmes handlers pour reconstruire `state`, `balance` et `currency`.

`Posted` porte une méthode `delta()` qui renvoie le montant signé, ce qui évite de dupliquer la logique crédit/débit entre l'agrégat et la projection.

## 7. Côté lecture (Query side)

**Projection.** `Projection` appartient au groupe de traitement `statements`. Pour chaque événement :

- `Opened` crée une ligne `Balance` (solde initial, devise, état `CREATED`) ;
- `Activated` et `Changed` mettent à jour l'état ;
- `Posted` ajuste le solde et insère un `Movement` dont la clé est **l'identifiant de l'événement**, ce qui rend l'insertion idempotente en cas de rejeu.

Le solde courant (`Balance`) et les lignes du relevé (`Movement`) sont deux tables séparées : la lecture du solde ne parcourt pas l'historique.

**Rejeu.** Un `@ResetHandler` vide les deux tables avant un rejeu complet du journal, et `ReplayToken.isReplay(message)` empêche de renvoyer d'anciennes notifications aux abonnés pendant ce rejeu. Toute la vue peut donc être reconstruite depuis l'event store.

**Requêtes.** `Queries` déclare trois `@QueryHandler` (`ListAccounts`, `Statement`, `Watch`). Les endpoints REST passent par le `QueryGateway` plutôt que d'appeler les dépôts directement, ce qui garde la séparation CQRS même dans un seul processus.

**Requête par abonnement (temps réel).** `GET /query/accounts/watch/{id}` ouvre une `subscriptionQuery` : le client reçoit d'abord l'état courant du compte, puis chaque nouveau mouvement dès que la projection l'émet via `QueryUpdateEmitter`, filtré sur l'identifiant du compte. Le flux est exposé en **Server-Sent Events** grâce à Reactor, et l'abonnement est fermé proprement à la déconnexion (`Flux.using`).

## 8. API REST

| Méthode | Route | Corps / rôle |
|---|---|---|
| POST | `/commands/accounts/add` | `{"initialBalance":5000,"currency":"MAD"}` → renvoie l'UUID du compte |
| POST | `/commands/accounts/credit` | `{"accountId":"…","amount":1200,"currency":"MAD"}` |
| POST | `/commands/accounts/debit` | `{"accountId":"…","amount":700,"currency":"MAD"}` |
| POST | `/commands/accounts/changeStatus` | `{"accountId":"…","status":"SUSPENDED"}` |
| GET | `/commands/event-store/{id}` | événements bruts de l'agrégat (séquence, type, horodatage, données) |
| GET | `/query/accounts/all` | liste des comptes du modèle de lecture |
| GET | `/query/accounts/{id}/statement` | relevé : compte + mouvements triés par date |
| GET | `/query/accounts/watch/{id}` | flux SSE de l'état puis des nouveaux mouvements |

La documentation interactive est disponible sur `/swagger-ui/index.html`.

## 9. Profils d'exécution et lancement

| Profil | Event store et bus | Modèle de lecture | Usage |
|---|---|---|---|
| par défaut | Axon embarqué (Axon Server désactivé), journal stocké via JPA dans H2 | H2 en mémoire | développement, démonstration, tests |
| `distributed` | Axon Server (`127.0.0.1:8124`) | PostgreSQL `sdia` | architecture distribuée |

**Profil par défaut**

```bash
mvn package -DskipTests
java -jar target/demo-1.0.0.jar            # port 8066
PORT=8066 node scripts/verify.mjs          # test de bout en bout
```

**Profil distribué**

```bash
export POSTGRES_PASSWORD=...                # obligatoire, jamais versionné
docker compose up -d                        # PostgreSQL + Axon Server
docker compose --profile admin up -d        # optionnel : pgAdmin sur :8090
SPRING_PROFILES_ACTIVE=distributed java -jar target/demo-1.0.0.jar
```

Le tableau de bord d'Axon Server est alors disponible sur http://127.0.0.1:8024.

## 10. Démonstration et captures

Les captures ci-dessous proviennent d'une exécution réelle le 17/12/2026 sur MacBook (macOS, Apple Silicon), profil par défaut, application lancée sur le port **8077** (`java -jar target/demo-1.0.0.jar --server.port=8077`).

### 10.1 Test de bout en bout

Le script `scripts/verify.mjs` ouvre un compte de 2 750 MAD, s'abonne au flux SSE, crédite 825 MAD et débite 450 MAD en vérifiant que chaque mouvement arrive en direct, tente un débit de 4 000 MAD (refusé), suspend le compte, tente un crédit (refusé), le réactive, puis contrôle l'event store (6 événements) et le relevé : 2 750 + 825 − 450 = **3 125 MAD**.

![Test de bout en bout](captures/01-verification.png)

### 10.2 Commandes et règles métier

Scénario sur un nouveau compte : ouverture à 5 000 MAD, crédit de 1 200, débit de 700. Viennent ensuite trois commandes refusées par l'agrégat (débit supérieur au solde, devise EUR sur un compte MAD, montant négatif). Le compte est enfin suspendu : le crédit est alors refusé, puis le compte est réactivé.

![Commandes et refus](captures/02-commandes-et-refus.png)

Les commandes refusées ne produisent **aucun événement** : l'agrégat lève l'exception avant `apply()`, et rien n'est écrit dans le journal.

### 10.3 Notifications en temps réel (SSE)

Le client abonné reçoit l'état courant (5 500 MAD), puis le crédit de 300 MAD effectué en parallèle, sans avoir à interroger à nouveau le serveur.

![Flux SSE](captures/03-sse-temps-reel.png)

### 10.4 Interface Swagger

Les deux contrôleurs apparaissent séparément : `commands` pour l'écriture, `queries` pour la lecture.

![Swagger](captures/04-swagger.png)

### 10.5 Event store

Le journal du compte contient 7 événements numérotés de 0 à 6 : ouverture, activation, crédit, débit, suspension, réactivation, crédit SSE. Les trois commandes refusées n'y figurent pas.

![Event store](captures/05-event-store.png)

### 10.6 Relevé projeté

Le modèle de lecture donne le même résultat que le rejeu du journal : 5 000 + 1 200 − 700 + 300 = **5 800 MAD**, avec les trois mouvements dans l'ordre chronologique.

![Relevé](captures/06-releve.png)

### 10.7 Liste des comptes

Trois comptes figurent dans la vue : celui du script de vérification (3 125 MAD), un compte ouvert par le script de démonstration sans opération (5 000 MAD) et le compte du scénario (5 800 MAD).

![Comptes](captures/07-comptes.png)

## 11. Choix de conception

- **`BigDecimal` pour l'argent** plutôt que `double`, afin d'éviter les erreurs d'arrondi, avec un contrôle des décimales selon la devise.
- **Un seul événement `Posted` typé par `Kind`** plutôt que deux événements crédit/débit : la projection et l'agrégat partagent `delta()`.
- **Ouverture = `Opened` + `Activated`** : l'activation reste un fait distinct dans l'historique, comme dans le cycle de vie d'un vrai compte.
- **Records Java** pour les commandes, événements et requêtes : immuables, concis et sérialisables avec Jackson 3.
- **Lecture via le `QueryGateway`** même en monolithe, pour pouvoir séparer le service de lecture sans toucher aux contrôleurs.
- **Clé de `Movement` = identifiant de l'événement**, ce qui rend la projection idempotente.
- **Secrets hors du dépôt** : le mot de passe PostgreSQL est fourni par la variable `POSTGRES_PASSWORD`.

## 12. Limites et pistes d'amélioration

- En profil par défaut, l'event store est dans H2 en mémoire : il disparaît à l'arrêt. Le profil `distributed` le rend persistant via Axon Server.
- Les captures ont été réalisées en profil par défaut ; le mode distribué (Axon Server + PostgreSQL) est configuré mais n'apparaît pas dans ces captures.
- Les tests sont un script de bout en bout ; des tests unitaires de l'agrégat avec `AggregateTestFixture` (given/when/expect) compléteraient la couverture.
- Les erreurs sont volontairement génériques (`Invalid account operation`) ; un code d'erreur par règle aiderait le client.
- Pour des comptes très actifs, des **snapshots** d'agrégat réduiraient le temps de rejeu.
- La séparation physique en deux microservices (écriture / lecture) reliés par Axon Server serait l'étape suivante.

## Références

- Axon Framework : https://docs.axoniq.io
- Martin Fowler, *CQRS* : https://martinfowler.com/bliki/CQRS.html
- Martin Fowler, *Event Sourcing* : https://martinfowler.com/eaaDev/EventSourcing.html
