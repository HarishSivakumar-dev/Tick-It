<div align="center">

# Tick-It

**Internal ticketing with project roles, priority queues, and a review trail for every decision.**

[Ticket lifecycle](#ticket-lifecycle) · [Features](#features) · [Services](#services) · [Local setup](#local-setup) · [API reference](#api-reference) · [Verification](#verification)

**Java 17** · **Spring Boot** · **Spring Cloud** · **Apache Kafka** · **Redis** · **MySQL**

</div>

A developer resolves a high-priority issue. Who verified the fix? What happens if it fails review? Tick-It keeps the work status and the review decision separate. A team lead can accept the resolution or send the ticket back to the queue, and the audit record keeps the reviewer, decision, and explanation together.

## Ticket lifecycle

```mermaid
flowchart LR
    O([Open]) take@--> I[In progress]
    I submit@--> P{"Resolved<br/>Pending review"}
    P -->|Approve| A([Approved])
    P -->|Return| R[Reopened]
    R -->|Reassign| I
    take@{ animation: slow }
    submit@{ animation: slow }
    classDef work fill:#E0F2FE,stroke:#0284C7,color:#0C4A6E
    classDef review fill:#FEF3C7,stroke:#D97706,color:#78350F
    classDef done fill:#D1FAE5,stroke:#059669,color:#064E3B
    class O,I work
    class P,R review
    class A done
```

| Action | Ticket state | What changes |
| --- | --- | --- |
| A team lead creates a ticket | `OPEN` | The ticket has a project, creator, description, and priority. It starts unassigned. |
| A team member takes ownership or a lead assigns it | `IN_PROGRESS` | The assignee's employee ID and name are recorded. |
| The assignee or project leadership resolves it | `RESOLVED` | The service sets the closure time and marks approval `PENDING`. |
| A team lead accepts the resolution | `RESOLVED` | Approval becomes `APPROVED`. The service records the review in the audit table. |
| A team lead rejects the resolution | `REOPENED` | The audit records `NOT_APPROVED`. The service clears the assignee, closure time, and current approval so the ticket can be reassigned. |

**Priority determines visibility.** The developer queue includes unassigned `OPEN` and `REOPENED` tickets with `LOW` or `MEDIUM` priority. Leads and project managers can use the project views to triage `HIGH` and `CRITICAL` work.

## Features

### Identity and sessions

- Register against an existing employee record using employee ID and email. Activation and duplicate-email checks protect the registration flow.
- Sign in with a username and BCrypt-verified password or use the Google OAuth2 integration. First-time Google sign-in uses the employee onboarding flow.
- Map employee designations to platform roles. The role hierarchy is `ROLE_ADMIN` → `ROLE_MANAGER` → `ROLE_USER`.
- Issue separately signed access and refresh JWTs tied to a login session. MySQL stores the employee, session ID, token identifiers, expiry, and revocation flag.
- Refresh an active session, blacklist the previous access token in Redis, sign out of one session, or revoke all sessions for an employee. An hourly job clears expired and revoked sessions.
- Apply Redis and Lua sliding-window rate limits to configured authentication paths. The gateway uses a ten-minute window and returns HTTP 429 when a limit is exceeded.

### Employee directory

- Provision a profile and an entry in the project staffing pool from registration events.
- Retrieve a full profile, a compact profile, or another employee's details. Search by name or email and filter by department and designation.
- Update contact information, biography, address, birth date, and gender. Upload, replace, and delete profile pictures through Cloudinary.
- Track profile creation, updates, and completion. Completion checks use the employee's name, contact number, biography, and profile picture.

### Projects and membership

- Create projects, update descriptions, and manage `NOT_STARTED`, `IN_PROGRESS`, `ON_HOLD`, `COMPLETED`, and `CANCELLED` states. Starting a project requires an active project manager or team lead.
- Find available employees, add members in batches, list project rosters, and look up memberships by project and employee. Memberships record assignment and release dates.
- Assign project-specific roles independently of platform access. Ticket checks use the project associated with the stored ticket.
- Submit a removal request with a reason, filter requests by status, and record the handler, handling date, and decision. Approval deactivates membership. Safeguards protect the only project manager or team lead.
- Release project members and record the end date when a project completes or is cancelled.

| Project role | Responsibilities in Tick-It |
| --- | --- |
| `PROJECT_MANAGER` | Manage staffing, request member removal, assign work, and oversee project tickets. |
| `TEAM_LEAD` | Create and assign tickets, review resolutions, and reopen work. |
| `DEVELOPER` | Browse available work, take tickets, and resolve assigned work. |
| `TESTER`, `DEVOPS` | Participate as project members. Ticket operations apply their own role checks. |

### Tickets, discussion, and notifications

- Browse personal, available, open, project-wide, and review queues. Combine project, status, priority, and approval filters.
- Assign or reassign work, resolve tickets, reopen them directly or through review, and delete tickets. Approval audits link the ticket to the reviewer, decision, and description.
- Post comments and threaded replies. Parent comments must belong to the same ticket. Authors can edit or soft-delete their comments. Reads return visible comments in chronological order.
- List notifications, count or fetch unread items, mark one or all as read, and soft-delete one or all. Individual updates check ownership.
- Consume ticket and comment events through Kafka. The current listeners log incoming events. Automatic inbox creation from these events and live WebSocket delivery remain unimplemented.

## Services

Tick-It runs as **eight Spring applications**. Five own business data. The gateway, registry, and configuration server support routing and startup.

| Application | Responsibility |
| --- | --- |
| [API Gateway](TickIt-Api-Gateway/) | Routes HTTP requests, validates bearer tokens, checks revocation, and limits requests. |
| [Authentication](TickIt-Backend/) | Owns employee activation, credentials, platform roles, OAuth2, JWTs, and sessions. |
| [User](Tick-It-User-Service/) | Owns profiles, directory search, profile completion, and Cloudinary integration. |
| [Project](Tick-It-Project-Service/) | Owns projects, staffing, membership checks, and removal decisions. |
| [Ticket](Tick-It-Ticket-Service/) | Owns work queues, assignments, comments, review decisions, and audit records. |
| [Notification](Tick-It-Notification-Service/) | Consumes Kafka events and serves the employee inbox API. |
| [Service Registry](Tick-It-service-registry/) | Provides Netflix Eureka registration and discovery. |
| [Config Server](TickIt-Config-Server/) | Serves external configuration through Spring Cloud Config. |

### How data moves

Ticket uses OpenFeign to look up employee details in Authentication and verify membership and project state in Project. The Feign interceptor forwards the caller's authorization header. Kafka handles the work that can happen asynchronously.

```mermaid
flowchart LR
    Auth[Authentication] --> UQ([user-creation-topic])
    Auth --> PQ([project-member-topic])
    UQ profile@--> U[User]
    PQ roster@--> P[Project]
    T[Ticket] --> TQ([Ticket-Events])
    T --> CQ([Ticket-Comments])
    TQ action@--> N[Notification]
    CQ comment@--> N
    profile@{ animation: slow }
    roster@{ animation: slow }
    action@{ animation: slow }
    comment@{ animation: slow }
    classDef topic fill:#EDE9FE,stroke:#8B5CF6,color:#4C1D95
    class UQ,PQ,TQ,CQ topic
```

| Kafka topic | Producer event | Consumer group |
| --- | --- | --- |
| `user-creation-topic` | Authentication publishes `ProfileCreationEvent` | `create-user` |
| `project-member-topic` | Authentication publishes `UserCreationEvent` | `member-info` |
| `Ticket-Events` | Ticket publishes `TicketActionEvent` on creation, status updates, and deletion | `tickit-debug` |
| `Ticket-Comments` | Ticket publishes `TicketCommentsEvent` on comment creation, edits, and deletion | `tickit-debug-comments` |

Ticket and comment events use the key `ProjectId:<id>`. Each consumer maps the producer's event type to its own local DTO.

**Storage.** Spring Data JPA persists business records in MySQL. Redis caches profiles, staffing lists, project lookups, and ticket queues for ten minutes. The services evict affected keys on writes. Token revocation and gateway rate limits use separate Redis keys.

## Local setup

Use JDK 17 or later, Docker Compose, MySQL, and Redis. Each application includes a Maven wrapper. The business services and registry use Spring Boot 4.0.x with Spring Cloud 2025.1.x. Config Server uses Spring Boot 3.5.x with Spring Cloud 2025.0.x.

### 1. Start Kafka

From the repository root, start the two Kafka 4.0.1 brokers in KRaft mode.

```bash
docker compose -f Tick-It-Infrastructure/docker-compose.yml up -d
docker compose -f Tick-It-Infrastructure/docker-compose.yml ps
```

The [Compose file](Tick-It-Infrastructure/docker-compose.yml) runs Kafka only. Its host listeners are `localhost:19092` and `localhost:19095`. Both Java producers currently use `localhost:19092`. Run the applications on the host for this setup.

### 2. Configure the applications

The repository includes [registry](Tick-It-service-registry/src/main/resources/application.example.properties), [gateway](TickIt-Api-Gateway/src/main/resources/application.example.yaml), [auth](TickIt-Backend/src/main/resources/application.example.properties), [user](Tick-It-User-Service/src/main/resources/application.example.properties), [project](Tick-It-Project-Service/src/main/resources/application.example.properties), and [ticket](Tick-It-Ticket-Service/src/main/resources/application.example.properties) examples. Use them as local configuration templates, substitute the placeholders, and supply the remaining settings through environment variables or an external configuration source. Keep credentials out of Git.

<details>
<summary><strong>Configuration checklist</strong></summary>

| Component | Required settings and conventions |
| --- | --- |
| Discovery | Give each app a unique `server.port` and set `spring.application.name`. Point Eureka clients at the registry using `eureka.client.service-url.defaultZone`, typically `http://localhost:8761/eureka/`. |
| Config Server | Supply a configuration repository through `spring.cloud.config.server.git.uri`, or use the `native` profile with `spring.cloud.config.server.native.search-locations`. Match the server's registered name to the clients' discovery service ID. |
| Config clients | Use `spring.config.import=configserver:` with discovery or a direct Config Server URL. Supply bootstrap settings before the remote configuration is loaded. |
| Gateway | Define `spring.cloud.gateway.server.webmvc.routes` for the controller prefixes below. Service names must match Eureka. Feign expects `Tick-It-Auth-Service`, `Tick-It-User-Service`, and `Tick-It-Project-Service`. |
| Business services | Configure one MySQL schema per service with `spring.datasource.url`, `username`, and `password`. Choose a schema initialization strategy for the local databases. Set `spring.data.redis.host` and `spring.data.redis.port` consistently. |
| Tokens | Share `jwt.secret` across access-token validators. Configure `jwt.refresh.secret` separately in Auth. Set `jwt.expiration` and `jwt.refresh.expiration` in milliseconds. |
| Employee onboarding | Seed `roles` with `ROLE_USER`, `ROLE_MANAGER`, and `ROLE_ADMIN`. Add an inactive employee to `employee_information` with a matching email, department, and designation before registration. |
| Google OAuth2 | Configure `spring.security.oauth2.client.registration.google.client-id` and `client-secret` in Auth. Register the callback URL for your environment. |
| Cloudinary | Supply `cloudinary.cloud-name`, `cloudinary.api-key`, and `cloudinary.api-secret` to User. |
| Notification | Supply its application name, port, database, Redis, discovery, JWT, and Kafka settings externally. The repository does not include a Notification configuration template. |

**Kafka consumers.** Set `spring.kafka.bootstrap-servers`, use `StringDeserializer` for keys and Spring Kafka's `JacksonJsonDeserializer` for values. Configure `spring.kafka.consumer.properties.spring.json.type.mapping` for each service and trust the corresponding local package via `spring.kafka.consumer.properties.spring.json.trusted.packages`.

| Service | Type mapping |
| --- | --- |
| User | `ProfileCreationEvent:com.harish.TickIt.UserService.dtos.UserProfileDto` |
| Project | `UserCreationEvent:com.harish.TickIt.ProjectService.dtos.UserProjectDto` |
| Notification | `TicketActionEvent:com.harish.tickit.notificationService.events.TicketActionEvent`, `TicketCommentsEvent:com.harish.tickit.notificationService.events.TicketCommentsEvent` |

</details>

### 3. Start the services

Start Eureka first, then Config Server. Once both respond, start Authentication, User, Project, Ticket, and Notification. Start the gateway last. Use a separate terminal for each application.

```bash
# Example from the repository root
cd Tick-It-service-registry
sh mvnw spring-boot:run
```

On Windows, use `mvnw.cmd spring-boot:run`. With the example registry port, open [the Eureka dashboard](http://localhost:8761/) and check that the seven clients register as `UP`.

> [!IMPORTANT]
> The public paths in the gateway and backend JWT filters differ from the Spring Security allowlists. Anonymous registration, login, and refresh can fail before reaching the controllers. Check both filters and the configured gateway routes when bringing up a local environment.

## API reference

The **54 routes** below use controller paths. A gateway can rewrite them. Protected requests use `Authorization: Bearer <access-token>`. Request bodies are JSON unless a form or file upload is specified.

### Example · Review a resolution

A team lead can accept a pending resolution for ticket `42` in project `7`. Set `TICKIT_URL` to the base URL that exposes the Ticket controller and `ACCESS_TOKEN` to the lead's access token.

```bash
curl -i -X POST "$TICKIT_URL/api/tickets/ticket/update/approval/status" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "projectId": 7,
    "ticketId": 42,
    "status": "APPROVED",
    "description": "Verified that retries create only one invoice."
  }'
```

Use `NOT_APPROVED` with a reason to return the work to the queue. The review endpoint expects a resolved ticket with a pending decision.


<details>
<summary><strong>Authentication and sessions · 6 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/auth/user/register` | Register with `employeeId`, `email`, `userName`, and `password`. |
| `POST` | `/api/auth/user/login` | Exchange `userName` and `password` for a text response containing both tokens, separated by `REFRESH: `. |
| `GET` | `/api/auth/user/get/details/{userId}` | Look up account details by employee ID. |
| `POST` | `/api/auth/user/refresh` | Supply `refreshToken` to obtain a new access token. |
| `POST` | `/api/auth/user/logout` | Revoke the current session. |
| `POST` | `/api/auth/user/logout/all` | Revoke all sessions for the signed-in employee. |

</details>

<details>
<summary><strong>Employee profiles · 10 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/v1/user-profile/getProfile` | Read your profile. |
| `POST` | `/api/v1/user-profile/createProfile` | Provision a profile directly. |
| `GET` | `/api/v1/user-profile/getBasicUserProfile` | Read your compact profile. |
| `GET` | `/api/v1/user-profile/user/details` | Check the platform manager designation using `projectManagerId`. |
| `POST` | `/api/v1/user-profile/updateProfile` | Submit profile changes as form data. |
| `PUT` | `/api/v1/user-profile/updateProfilePicture` | Upload a multipart file named `profilePictureUrl`. |
| `DELETE` | `/api/v1/user-profile/deleteProfilePicture` | Remove your current picture. |
| `GET` | `/api/v1/user-profile/profile/{employeeId}` | Look up an employee. |
| `GET` | `/api/v1/user-profile/profile/search` | Search using `query`. |
| `GET` | `/api/v1/user-profile/profile/search/filter` | Filter by both `department` and `designation`. |

</details>

<details>
<summary><strong>Projects and staffing · 7 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/app/projects/get` | List projects. |
| `POST` | `/app/projects/create` | Create a project. |
| `POST` | `/app/projects/update/details` | Update project details and state. |
| `POST` | `/app/projects/members/add` | Add a batch of members using the `projectId` query parameter. |
| `GET` | `/app/projects/members/get/{projectId}` | List the project roster. |
| `GET` | `/app/project/find` | Find a project by `projectId`. |
| `POST` | `/app/projects/members/manager/add/{projectId}` | Add members as a project manager. |

</details>

<details>
<summary><strong>Membership and removals · 9 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/app/projects/get/members` | Browse the staffing pool. |
| `POST` | `/app/projects/add/default` | Provision a staffing record directly. |
| `GET` | `/app/projects/myProjects/get` | List your projects. |
| `GET` | `/app/projects/get/{projectId}` | Check your membership and role. |
| `GET` | `/app/projects/get/{projectId}/{employeeId}` | Look up an employee's project membership. |
| `POST` | `/app/projects/handle/member/removal` | Submit `projectId`, `employeeId`, and a decision of `APPROVED` or `REJECTED` in `status`. |
| `GET` | `/app/projects/get/member/removal/requests` | List removal requests, optionally filtered by `status`. |
| `GET` | `/app/projects/get/removal` | List pending requests for administrators and managers. |
| `POST` | `/app/projects/member/removal/submit` | Request removal with `projectId`, `employeeId`, and `reason`. |

</details>

<details>
<summary><strong>Tickets and reviews · 11 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/tickets/create` | Create a project ticket. |
| `GET` | `/api/tickets/project/{projectId}` | List open, unassigned tickets. |
| `DELETE` | `/api/tickets/delete/{ticketId}/{projectId}` | Delete a project ticket. |
| `POST` | `/api/tickets/assign/user/ticket` | Assign a ticket using `ticketId` and `employeeId`. |
| `GET` | `/api/tickets/tickets/open/get/{projectId}` | Browse the developer queue. |
| `POST` | `/api/tickets/ticket/update/approval/status` | Approve or return a resolution. |
| `GET` | `/api/tickets/get/` | Supply `projectId` and optionally `status`, `priority`, and `appStat`. Keep the trailing slash. |
| `POST` | `/api/tickets/update/status` | Set `status` to `RESOLVED` or `REOPENED` for a given `projectId` and `ticketId`. |
| `GET` | `/api/tickets/get/my` | List your assigned tickets. |
| `GET` | `/api/tickets/get/all/{projectId}` | List all tickets for a project. |
| `GET` | `/api/tickets/get/all/unapproved/{projectId}` | Filter the review queue by `approval`. |

</details>

<details>
<summary><strong>Comments · 4 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/tickets/comment/{ticketId}/create` | Post a `message` with an optional `parentCommentId`. |
| `GET` | `/api/tickets/comment/get/{ticketId}` | Read the ticket discussion. |
| `PUT` | `/api/tickets/comment/edit/{commentId}` | Pass the replacement `message` as a query parameter. |
| `DELETE` | `/api/tickets/comment/delete/{commentId}` | Soft-delete a comment. |

</details>

<details>
<summary><strong>Notifications · 7 routes</strong></summary>

| Method | Path | Purpose |
| --- | --- | --- |
| `PATCH` | `/api/notifications/update` | Mark one item as read using `notificationId` in the body. |
| `PATCH` | `/api/notifications/update/all` | Mark all items as read. |
| `GET` | `/api/notifications/get/unread/count` | Count unread items. |
| `GET` | `/api/notifications/get/unread/all` | List unread items. |
| `GET` | `/api/notifications/get/all` | List your inbox. |
| `DELETE` | `/api/notifications/delete` | Soft-delete an item using `notificationId` in the body. |
| `DELETE` | `/api/notifications/delete/all` | Soft-delete all items. |

</details>

## Verification

Use a local project with a team lead and a developer. Check each result through the API before moving to the next step.

| Step | Expected result |
| --- | --- |
| Register a seeded employee | The profile and staffing entry appear after their Kafka consumers process registration. |
| Create a `MEDIUM` ticket as the lead | The developer sees the ticket in the available queue. |
| Assign it to the developer | The ticket moves from the available queue to the developer's personal queue. |
| Add a comment and reply | The discussion contains both messages. Notification logs show the comment events. |
| Resolve the ticket | It enters the pending review queue with a closure timestamp. |
| Reject the resolution | The ticket returns to the available queue without an assignee. The audit retains the rejected decision. |
| Reassign, resolve, and approve | The ticket remains `RESOLVED` with approval `APPROVED`. Both decisions remain in the audit history. |
| Refresh once, then log out | The previous access token should fail after refresh. The replacement should fail after logout. |

Stop the applications before shutting down the Kafka brokers.

```bash
docker compose -f Tick-It-Infrastructure/docker-compose.yml down
```

## License

Tick-It is distributed under the [Apache License 2.0](LICENSE).

[Back to top ↑](#tick-it)
