# Project Context

## Purpose

This file is the entry point for restoring project context in VS Code.

The fork goal is:

- turn `v2rayNG` into a one-button client
- move node delivery and most product behavior under backend control
- use backend as a control plane above Remnawave
- keep the client thin: receive config, connect, diagnose, report

The backend is intended to:

- manage client config delivery
- manage client access lifecycle
- provision and revoke VPN access through Remnawave API
- collect diagnostics and node-health reports
- detect bad nodes on concrete clients
- issue updated node pools, priorities, and replacements

## Current State

The client already contains the main architectural pieces for this model:

- backend-driven `backend-config`
- backend-managed settings layers
- simplified main screen and menu
- manual diagnostics screen
- node-health diagnostics with per-node iteration
- node-health upload payload generation
- geo downloader separated from generic asset management
- validator hard limits for `backend-config`

Client auth is not implemented yet.

Backend is not implemented yet.

## Key Documents

Open these first:

1. [docs/features/backend-config.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/backend-config.md)
2. [docs/contracts/backend-config.schema.json](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/contracts/backend-config.schema.json)
3. [docs/features/backend-config-validation-limits.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/backend-config-validation-limits.md)
4. [docs/features/settings-resolution.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/settings-resolution.md)
5. [docs/features/network-diagnostics.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/network-diagnostics.md)
6. [docs/features/node-health-diagnostics.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/node-health-diagnostics.md)
7. [docs/contracts/node-health-report-v1.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/contracts/node-health-report-v1.md)
8. [docs/contracts/node-health-backend-requirements.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/contracts/node-health-backend-requirements.md)
9. [docs/features/node-health-implementation-status.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/node-health-implementation-status.md)
10. [docs/features/geo-downloader.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/geo-downloader.md)

Secondary UI docs:

- [docs/features/interface.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/interface.md)
- [docs/features/menu.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/menu.md)
- [docs/features/diagnostics.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/diagnostics.md)

## Client Architecture Summary

### 1. Backend Config

`backend-config` is the primary client control contract.

It drives:

- delivered servers
- policy-group creation
- geo source selection
- backend defaults and forced settings
- feature flags for simplified UI

Main code areas:

- `app/src/main/java/com/v2ray/ang/backendconfig/`
- `app/src/main/java/com/v2ray/ang/settings/`

Important rule:

- config apply is atomic
- invalid config must be rejected fully
- no partial apply is allowed

### 2. Settings Resolution

Managed settings resolve through layers:

1. `app_default`
2. `backend_default`
3. `user_override`
4. `backend_forced`

This is already implemented on the client and documented.

### 3. Diagnostics

There are two related diagnostics flows:

- general network diagnostics
- node-health diagnostics

General diagnostics:

- can run before and after VPN
- produce local JSON report
- expose copy/send actions

Node-health diagnostics:

- run only under concrete conditions
- detect broken balancer path
- iterate backend nodes one-by-one
- stop on first working node
- record failed nodes into report

### 4. Report Upload

Current client behavior:

- auto upload is limited to connect flow
- manual diagnostics screen can explicitly send report
- pending payloads are stored locally if upload fails
- no background retry worker yet

### 5. Geo Downloader

Geo asset management is now geo-only, backend-driven for source selection, but download integrity is still weak.

Current gap:

- geo files are downloaded from GitHub-like sources without checksum or signature verification

This is a known future hardening task.

## Important Implemented Files

Main implementation areas already changed in this fork:

- `app/src/main/java/com/v2ray/ang/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/v2ray/ang/viewmodel/DiagnosticsViewModel.kt`
- `app/src/main/java/com/v2ray/ang/diagnostics/NodeHealthDiagnosticsRunner.kt`
- `app/src/main/java/com/v2ray/ang/backendconfig/BackendConfigRepository.kt`
- `app/src/main/java/com/v2ray/ang/backendconfig/apply/BackendConfigApplier.kt`
- `app/src/main/java/com/v2ray/ang/backendconfig/validation/BackendConfigValidator.kt`
- `app/src/main/java/com/v2ray/ang/geodownloader/GeoDownloaderRepository.kt`
- `app/src/main/java/com/v2ray/ang/settings/SettingsResolver.kt`
- `app/src/main/java/com/v2ray/ang/settings/SettingsLayerStore.kt`

## Backend Role

Backend is not just a config host.

It should become the control plane for:

- user lifecycle
- activation / auth
- device binding
- config generation
- Remnawave integration
- diagnostics ingest
- node-health decisioning
- per-client node assignment and overrides

Remnawave should remain the infrastructure-side VPN control layer, not the direct client backend.

## Recommended Backend Architecture

Recommended stack for the first backend version:

- language: `Go`
- API: `chi`
- DB: `PostgreSQL`
- DB access: `pgx` or `sqlc + pgx`
- migrations: `golang-migrate`
- logs: `slog`
- cache / coordination: `Redis`
- deploy: `Docker Compose`
- reverse proxy: `Caddy` or `Nginx`

Recommended services:

1. `API`
- client auth
- config delivery
- diagnostics ingest
- admin API

2. `Worker`
- Remnawave provisioning and revoke
- subscription/access sync
- config generation
- report processing
- retry and reconciliation jobs

3. `PostgreSQL`
- source of truth for backend state

4. `Admin UI`
- separate from Remnawave panel

## Recommended Backend Boundaries

### Client <-> Backend

Client should talk only to the custom backend.

Backend should provide:

- auth
- config
- reports
- settings and feature control

### Backend <-> Remnawave

Backend should:

- create user in Remnawave
- disable/revoke user in Remnawave
- fetch subscription/access data
- map Remnawave user and nodes into internal backend state

### Remnawave <-> Nodes

Remnawave should continue handling:

- VPN user rollout to nodes
- node-side access state
- infrastructure operations

## Planned User Lifecycle

Target flow:

1. backend creates user
2. backend creates activation code
3. client enters code
4. backend creates session and device record
5. backend provisions or syncs user in Remnawave
6. backend receives access/subscription data
7. backend builds normalized `backend-config`
8. client receives tokens and config

Revoke flow:

1. backend disables user and tokens
2. worker revokes user in Remnawave
3. backend marks state reconciled

## Planned Backend Data Model

Minimum tables/entities:

- `users`
- `activation_codes`
- `devices`
- `sessions`
- `remnawave_users`
- `servers`
- `server_groups`
- `group_members`
- `backend_config_versions`
- `client_config_assignments`
- `diagnostics_reports`
- `node_health_reports`
- `node_health_attempts`
- `client_overrides`
- `geo_assets`
- `outbox_jobs`

## Security Posture and Known Gaps

These are the main known security/robustness gaps in the current client model:

1. no client auth yet
2. backend transport is not hardened yet
3. geo files have no checksum/signature verification
4. cleartext and user certificate trust posture is currently permissive
5. backend is trusted by design, but control channel hardening is still required

Already improved:

- `backend-config` validation limits
- path traversal prevention in `geo.requiredFiles`
- limits on server count, payload size, string lengths, and list sizes

## Open Questions

These decisions are still open and should be fixed before backend implementation goes too far.

### Auth

- what is the first auth flow: one-time activation code, invite link, or something else?
- what is `client_id`: installation id, device id, or both?
- how many devices are allowed per user?
- what is the refresh token rotation model?

### Remnawave Integration

- does backend fetch raw subscription URL or structured access data?
- is Remnawave the only source of node truth?
- how should reconciliation work after partial failure?

### Config Delivery

- should every client get the same pool or per-client pool?
- should node assignment be region-aware?
- how often should config refresh happen?
- should backend push exact server payloads or normalized internal model only?

### Node Health Decisioning

- when to treat node as locally bad vs globally degraded?
- what thresholds should trigger priority reduction?
- when to add reserve nodes vs replace nodes?
- does backend respond synchronously to report ingest or only async on next config refresh?

### Geo Integrity

- should backend provide per-file `sha256` first?
- should the project later move to signed manifest?
- should geo source remain GitHub-backed or be mirrored?

### Documentation Split

- which backend docs stay public?
- which operational/security docs move to private storage?

## Recommended Next Steps

### Phase 1

- write backend architecture document
- write auth API contract
- write Remnawave integration contract
- write backend DB schema draft
- write config generation pipeline doc

### Phase 2

- implement backend MVP
- user activation by code
- config delivery endpoint
- node-health ingest endpoint
- Remnawave user provisioning adapter

### Phase 3

- admin panel
- node override logic
- decision engine
- geo integrity verification

## What To Read Before Coding Backend

If the next work session is backend-focused, the recommended reading order is:

1. `docs/project-context.md`
2. `docs/features/backend-config.md`
3. `docs/contracts/backend-config.schema.json`
4. `docs/features/backend-config-validation-limits.md`
5. `docs/features/node-health-diagnostics.md`
6. `docs/contracts/node-health-report-v1.md`
7. `docs/contracts/node-health-backend-requirements.md`

## Notes

- `agent.md` contains a more implementation-task-oriented note set, but this file should be treated as the main high-level transfer document.
- Some older docs contain encoding damage in UI labels; this does not affect the actual implemented logic, but those docs may need cleanup later.
