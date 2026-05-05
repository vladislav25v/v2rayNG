# Node Health Backend Requirements

## Purpose

This document is a backend preparation checklist derived from the current client implementation.

It is intended to help design backend architecture and response logic without guessing what the client can and cannot do today.

## 1. Request Ingress

Backend must provide an HTTP endpoint that accepts:

- method: `POST`
- content type: `application/json`
- body shape: `NodeHealthReportV1`

Recommended properties:

- idempotent processing by `reportId`
- request size limit comfortably above expected node attempt payloads
- explicit `2xx` on accepted ingestion

## 2. Authentication

This is not defined yet on the client contract side.

Backend architecture must decide one of:

- bearer token
- static app token
- signed request with shared secret
- anonymous ingest with rate limits
- mTLS or gateway-authenticated ingest

Current client implication:

- client transport must later be extended to attach auth material

## 3. Client Identity

Current payload does not include explicit client identity.

Backend must decide whether to add:

- `clientId`
- `installationId`
- anonymized device hash
- account/user id if applicable

If backend needs per-client replacement logic, one of these identifiers becomes mandatory.

## 4. Idempotency

Backend must treat `reportId` as the primary idempotency key.

Recommended rule:

- same `reportId` received multiple times -> process once, return same semantic result

This is important because client may retry uploads from pending queue.

## 5. Persistence Model

Backend should store:

- raw report payload
- normalized node attempt records
- ingestion timestamp
- processing status
- optional aggregation metadata

Recommended split:

- immutable raw event store
- derived health/aggregation tables

## 6. Decision Engine Inputs

Backend decision logic can use:

- `backendConfigVersion`
- `selectedProfile`
- `network.type`
- device metadata
- list of failed node ids
- working node id if recovery happened
- per-node `errorCode` / `errorStage`

## 7. Decision Engine Outputs

Documented response contract currently allows:

- `decision = accept`
- `decision = ignore`
- `decision = request_full_resync`

And replacement policy:

- `none`
- `append_servers`
- `replace_group`

## 8. Important Current Constraint

The client currently ignores response body.

Practical consequence:

- backend can already compute decisions
- but those decisions will not alter live client behavior until response handling is implemented on the client

For phase 1 backend work, treat the endpoint as:

- ingest + store + analyze

Not yet as:

- ingest + drive immediate client remediation

## 9. Recommended Backend Phases

### Phase 1

- implement ingest endpoint
- validate payload schema
- persist raw reports
- deduplicate by `reportId`
- expose internal monitoring

### Phase 2

- aggregate node failures across reports
- build per-node and per-client health scoring
- identify repeated failures by region/network/client segment

### Phase 3

- define replacement strategy
- define response payload semantics
- align response handling with future client implementation

### Phase 4

- wire backend-triggered remediation:
  - append additional servers
  - request full resync
  - replace group composition

## 10. Open Questions To Resolve

1. Should reports be accepted anonymously or tied to client identity?
2. Should backend return a response synchronously now, or can response be deferred until client support exists?
3. Is node replacement client-specific or global?
4. Should backend maintain region-specific fallback pools?
5. What threshold marks a node as globally degraded versus client-locally degraded?
6. Should backend trigger immediate config resync after ingest, or wait for next regular sync?

## 11. Source Documents

- `docs/features/node-health-diagnostics.md`
- `docs/features/node-health-implementation-status.md`
- `docs/contracts/node-health-report-v1.md`
