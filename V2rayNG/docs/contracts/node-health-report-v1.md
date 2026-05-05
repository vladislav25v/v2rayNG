# Node Health Report V1

## Goal

Define the backend contract for client-side diagnostics that identifies non-working backend nodes on a concrete device.

The payload is generated after diagnostics completes and is uploaded automatically if at least one failed node was discovered.

## Transport Expectations

- method: `POST`
- content type: `application/json`
- request body: `NodeHealthReportV1`
- response body: `NodeHealthDecisionV1`

Authentication and endpoint URL are deployment-specific and intentionally out of scope for this document.

Implementation status on client as of 2026-05-03:

- request body generation is implemented
- local pending queue is implemented
- immediate best-effort POST is implemented
- response parsing and response-driven actions are not implemented yet

## Client Upload Rule

The client uploads the report when:

- connect flow found a working node after one or more failed nodes
- or connect flow determined that all candidate nodes failed
- or user explicitly pressed `Send report` in diagnostics screen

The client does not upload this report when:

- there was no base internet before VPN start
- or the balancer path succeeded and no failed node was identified
- or diagnostics was manual and user did not explicitly request sending

## Request Shape

```json
{
  "schemaVersion": 1,
  "reportId": "2f1e8df7-4b31-4dd8-95b0-7f5d15a4d5b1",
  "createdAt": "2026-05-03T15:24:10.493Z",
  "appVersion": "2.1.4",
  "appVersionCode": 5072400,
  "distribution": "F-Droid",
  "device": {
    "manufacturer": "Google",
    "model": "Pixel 7",
    "androidVersion": "16",
    "sdkInt": 36
  },
  "network": {
    "type": "cellular",
    "isMetered": true,
    "hasValidatedInternet": true
  },
  "backendConfigVersion": 42,
  "selectedProfile": {
    "guid": "__backend_config_policy_group__",
    "remarks": "Least Ping",
    "configType": "POLICYGROUP"
  },
  "nodeIteration": {
    "triggered": true,
    "recoveredBySwitch": true,
    "workingNodeId": "fi-2",
    "workingNodeGuid": "backend_config_server_fi-2",
    "failedNodeIds": ["fi-1"],
    "attempts": [
      {
        "backendServerId": "fi-1",
        "localGuid": "backend_config_server_fi-1",
        "remarks": "Finland 1",
        "host": "fi-1.example.com",
        "port": 443,
        "success": false,
        "postVpnSuccessCount": 0,
        "realDelaySuccess": false,
        "errorCode": "UNREACHABLE",
        "errorStage": "after_vpn"
      },
      {
        "backendServerId": "fi-2",
        "localGuid": "backend_config_server_fi-2",
        "remarks": "Finland 2",
        "host": "fi-2.example.com",
        "port": 443,
        "success": true,
        "postVpnSuccessCount": 3,
        "realDelaySuccess": true,
        "errorCode": null,
        "errorStage": null
      }
    ]
  }
}
```

## Request Field Rules

### Top-Level

- `schemaVersion`: contract version, current value `1`
- `reportId`: stable UUID of the diagnostics run
- `createdAt`: RFC 3339 UTC timestamp
- `appVersion`, `appVersionCode`, `distribution`: app build metadata
- `backendConfigVersion`: backend config revision that produced the current node pool

### `selectedProfile`

Describes which profile was active at diagnostics start.

Required fields:

- `guid`
- `remarks`
- `configType`

### `nodeIteration`

Required fields:

- `triggered`
- `recoveredBySwitch`
- `workingNodeId`
- `workingNodeGuid`
- `failedNodeIds`
- `attempts`

Rules:

- `triggered = true` means balancer diagnostics failed completely and per-node iteration was started
- `recoveredBySwitch = true` means the client found a working node and switched to it
- `workingNodeId` and `workingNodeGuid` are `null` when all nodes failed
- `failedNodeIds` contains every backend node that failed in this run
- `attempts` contains one entry per tested node in iteration order

### `attempts[]`

Each attempt describes one concrete backend node.

Required fields:

- `backendServerId`
- `localGuid`
- `remarks`
- `host`
- `port`
- `success`
- `postVpnSuccessCount`
- `realDelaySuccess`
- `errorCode`
- `errorStage`

Rules:

- a node is working if `postVpnSuccessCount > 0` or `realDelaySuccess = true`
- a node is non-working if `postVpnSuccessCount = 0` and `realDelaySuccess = false`

### Optional `diagnosticsReport`

Manual diagnostics send may additionally include:

- `diagnosticsReport`

Rules:

- this field is optional
- it contains the full diagnostics report JSON model
- backend must accept payloads both with and without this field

## Backend Response Shape

```json
{
  "schemaVersion": 1,
  "decision": "accept",
  "replacementPolicy": {
    "mode": "append_servers",
    "serverIds": ["fi-3", "fi-4"]
  },
  "retryAfterSeconds": 0,
  "message": "Additional nodes prepared"
}
```

## Response Field Rules

- `schemaVersion`: contract version, current value `1`
- `decision`: one of:
  - `accept`
  - `ignore`
  - `request_full_resync`
- `replacementPolicy.mode`: one of:
  - `none`
  - `append_servers`
  - `replace_group`
- `replacementPolicy.serverIds`: backend ids of additional or replacement nodes
- `retryAfterSeconds`: optional client hint for delayed refresh
- `message`: optional backend diagnostic note

## Backend Semantics

The backend must not assume that a node is globally broken from a single client report.

Recommended behavior:

- treat reports as client-scoped evidence first
- aggregate repeated failures across clients before global eviction
- optionally return extra nodes for the reporting client
- optionally request a full backend-config refresh

## Client Semantics After Response

- `none`: keep current pool unchanged
- `append_servers`: fetch/apply additional nodes according to backend policy
- `replace_group`: refresh backend config and rebuild the backend-managed pool
- `request_full_resync`: perform full backend-config sync before next connect attempt

## Current Client Limitation

The current client does not yet consume this response.

That means:

- backend may already expose this response shape
- but the current client will only treat HTTP `2xx` as upload success
- response body is currently ignored

Until response handling is implemented, backend should not rely on immediate client-side execution of:

- `append_servers`
- `replace_group`
- `request_full_resync`

## Transport Requirements To Finalize

Before backend implementation is considered complete, the following must be defined:

- endpoint URL source for the client
- authentication scheme
- client identity field or header strategy
- idempotency strategy for repeated `reportId`
- retry semantics
- maximum accepted payload size
- server-side retention and aggregation rules
