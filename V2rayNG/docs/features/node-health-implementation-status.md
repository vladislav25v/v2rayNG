# Node Health Implementation Status

## Goal

This document records what is already implemented on the client and what is still missing before backend-side node health orchestration can be considered complete.

Date of status snapshot:

- 2026-05-03

## Implemented On Client

### Diagnostics Trigger Conditions

The client now runs node iteration only when all of the following are true:

- selected profile at diagnostics start is `POLICYGROUP`
- base internet is confirmed
- post-VPN diagnostics through the balancer produced zero successful resources
- `realDelay.success != true`

### Base Internet Gate

For full diagnostics and connect flow:

- `beforeVpn` runs before VPN start
- if `beforeVpn` has zero successful resources, VPN is not started
- node iteration is not started

For post-VPN diagnostics:

- base internet is inferred from current network state
- this is weaker than full diagnostics because VPN is already active

### Node Iteration Behavior

Implemented behavior:

1. Resolve candidates from the currently selected policy group.
2. Exclude the policy-group profile itself.
3. Keep only concrete backend nodes with deterministic backend-derived guid.
4. Iterate nodes sequentially.
5. For each node:
   - stop active VPN
   - select the node directly
   - start VPN
   - run post-VPN checks
   - run `real delay`
   - classify node as working or failed
6. Stop on the first working node.
7. Keep the working node selected and active.
8. If all nodes fail:
   - restore the original selected policy-group guid
   - stop VPN
   - finalize diagnostics with failure

### Working Node Rule

A node is treated as working if:

- at least one post-VPN resource succeeds
- or `real delay` succeeds

A node is treated as failed if:

- post-VPN success count is `0`
- and `realDelaySuccess = false`

### Reporting

Diagnostics report now includes:

- `backendConfigVersion`
- `selectedProfile`
- `nodeIteration`

`nodeIteration` includes:

- `triggered`
- `recoveredBySwitch`
- `workingNodeId`
- `workingNodeGuid`
- `failedNodeIds`
- `attempts[]`

### Upload Queue

Implemented behavior:

- node-health payload is built from diagnostics report
- payload is stored in `files/node-health-pending`
- upload is attempted immediately after enqueue only in connect flow after launch
- upload runs only if backend feature flag `reportUploadEnabled = true`
- upload runs only if `failedNodeIds` is not empty

Manual diagnostics behavior:

- manual diagnostics does not auto-upload
- Diagnostics screen `Send report` action triggers explicit upload
- manual send includes full diagnostics report together with node-health payload

### Transport

Implemented transport behavior:

- endpoint source: `BuildConfig.NODE_HEALTH_REPORT_URL`
- method: `POST`
- content type: `application/json`
- success criterion: HTTP `2xx`
- on success: pending file is deleted
- on failure: pending file is kept

## Not Yet Implemented

### Backend Response Handling

The client currently does not:

- parse backend response body
- apply `append_servers`
- apply `replace_group`
- honor `request_full_resync`
- honor `retryAfterSeconds`

At the moment the client behaves as fire-and-forget uploader with local persistence.

### Authentication

The client currently does not add:

- bearer token
- signed headers
- client identity headers
- request timestamp / nonce

Authentication scheme must be defined by backend architecture.

### Scheduled Retry

Pending payloads are persisted locally, but there is no dedicated background worker yet that flushes them independently of a new diagnostics run.

Current retry point:

- the next successful auto-upload attempt in connect flow
- or the next manual send attempt from diagnostics screen

### Explicit Client Identity

The payload currently does not include:

- stable client id
- install id
- anonymous device fingerprint

Backend must decide whether client correlation is needed and how it should be represented.

## Current Contract Reality

The client-side payload shape matches `docs/contracts/node-health-report-v1.md` for:

- top-level metadata
- `selectedProfile`
- `nodeIteration`
- per-node attempts

The client does not yet implement the response-side semantics described in that document.

Therefore:

- request contract is partially implemented
- response contract is documented but not yet wired into runtime behavior

## Backend Preparation Impact

Before backend implementation starts, the following decisions must be finalized:

1. Endpoint URL provisioning model
2. Authentication model
3. Client identity model
4. Idempotency strategy for repeated reports
5. Whether backend response must be synchronous or can be ignored by current client
6. Whether client should fetch full backend config after backend response or via separate sync trigger
