# Network Diagnostics

## Goal

Add an independent network diagnostics module to v2rayNG that can be run manually from UI, produce a local JSON report, normalize errors for UI, and be ready for later backend upload.

The module must not depend on low-level changes in `VPNService` or Xray unless a minimal integration point becomes strictly necessary.

Node-health recovery and backend node reporting are documented separately in:

- `docs/features/node-health-diagnostics.md`
- `docs/contracts/node-health-report-v1.md`

## Non-Goals

- Do not log personal user traffic.
- Do not collect browsing history.
- Do not include DNS contents except fixed test domains used by diagnostics.
- Do not store secret keys in reports.
- Do not include UUID, VLESS credentials, passwords, private keys, or subscription secrets in reports.
- Do not replace existing ping or server test flows.

## Modes

### 1. Post-VPN Diagnostics

Manual diagnostics mode that runs only after VPN is already enabled and performs only post-VPN checks.

Use case:

- User connects VPN normally.
- User manually starts diagnostics.
- Diagnostics checks resource reachability after VPN.

### 2. Enable With Full Diagnostics

Manual diagnostics mode that starts only when v2rayNG VPN is currently disabled.

Flow:

1. Validate environment.
2. Run base network and pre-VPN checks.
3. Start v2rayNG VPN.
4. Wait for connected, failure, or timeout.
5. Run post-VPN checks.
6. Optionally run node iteration when balancer-based access fails completely.
7. Build and save JSON report.
8. Show normalized user result.

## User-Facing Rules

- Diagnostics starts only manually.
- All tests must have timeouts.
- App must not hang on network errors.
- Report must be formed as JSON.
- Report must be saved locally.
- Report must be copyable from UI.
- Report must not contain VPN secrets.
- Diagnostics must not break the current v2rayNG connection flow.

## Preconditions And Blocking Conditions

### Common

- Diagnostics is user-triggered only.
- Existing VPN connection must remain stable while diagnostics is running.

### Post-VPN Diagnostics

- v2rayNG VPN must already be connected.

If not connected:

- Finish immediately with normalized error `VPN_NOT_RUNNING`.

### Enable With Full Diagnostics

- Full mode must not start when v2rayNG VPN is already enabled.
- Full mode must not start when another VPN is active on the device.

If v2rayNG VPN is already enabled:

- Finish immediately with normalized error `FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON`.

If another VPN is active:

- Finish immediately with normalized error `OTHER_VPN_ACTIVE`.

If no active base network is available:

- Finish immediately with normalized error `NO_BASE_NETWORK`.
- UI must show the message `Нет подключения к интернету`.

## High-Level Flows

### Post-VPN Diagnostics

1. User taps `Проверить соединение после VPN`.
2. Module validates that v2rayNG VPN is running.
3. Module runs post-VPN resource diagnostics.
4. Module builds summary and report.
5. Module saves report locally.
6. UI shows `humanMessage`, `Скопировать отчёт`, and `Отправить отчёт`.

### Enable With Full Diagnostics

1. User taps `Включить с полной диагностикой`.
2. Module checks that:
   - v2rayNG VPN is not already active.
   - another VPN is not active.
   - base network exists.
3. Module runs pre-VPN diagnostics for base resources.
4. If pre-VPN checks partially fail, that failure is recorded but does not block VPN start.
5. Module starts v2rayNG VPN using the existing application flow.
6. Module waits for:
   - `connected`
   - `start failed`
   - `timeout`
7. If VPN startup fails, finish with `START_FAILED` or `VPN_CONNECT_TIMEOUT`.
8. If VPN connects successfully, run post-VPN diagnostics.
9. Build JSON report and summary.
10. Save report locally.
11. Show final user message and actions.

VPN should remain enabled after full diagnostics completes.

If node iteration finds a working concrete node, that node becomes the current selected server and remains active.

## Diagnostic Pipeline

Each resource check must use the same staged cascade:

1. DNS
2. TCP connect to port `443`
3. TLS handshake
4. Lightweight HTTP probe

This is required because a resource may fail at different layers:

- DNS blocked
- TCP blocked
- TLS broken
- HTTP blocked or rate-limited

The report must preserve the exact failing stage so UI and backend can distinguish failure type.

## Resource Sets

### Pre-VPN Resources

Use these resources before VPN start:

- Yandex
- VK
- Google

Purpose:

- confirm that base internet exists;
- detect partial reachability issues before VPN start;
- preserve these issues in final report and final UI result.

### Post-VPN Resources

Use these resources after VPN start:

- YouTube
- Telegram
- WhatsApp
- Instagram

Purpose:

- confirm whether VPN improves resource availability;
- preserve exact failure stage when access is still broken.

## Endpoint Selection Requirements

Concrete URLs must be chosen with these rules:

- prefer official domains;
- prefer lightweight endpoints;
- avoid heavy homepages where possible;
- avoid login-required endpoints;
- avoid user-specific endpoints;
- avoid media downloads;
- avoid endpoints likely to trigger anti-bot protections;
- allow `200`, `204`, and explicitly approved redirects as success depending on endpoint behavior.

Because not every service provides an official connectivity endpoint, diagnostics must not rely on HTTP alone. The staged cascade is the source of truth.

## Timeout Policy

All values below are initial defaults and may be tuned.

- DNS timeout: `3s`
- TCP connect timeout: `5s`
- TLS handshake timeout: `5s`
- HTTP probe timeout: `5s`
- VPN startup wait timeout: `20s`
- Whole diagnostics scenario timeout:
  - post-VPN mode: `30s`
  - full mode: `60s`

Timeout must always produce a normalized error code and must never block UI indefinitely.

## Error Normalization

Diagnostics must normalize errors for both machine processing and UI.

Each failure should produce:

- `errorCode`: stable enum for report/backend
- `errorStage`: where failure happened
- `humanMessage`: localized short message for UI

### Error Codes

- `NO_BASE_NETWORK`
- `OTHER_VPN_ACTIVE`
- `FULL_MODE_NOT_ALLOWED_WHILE_VPN_ON`
- `VPN_NOT_RUNNING`
- `START_FAILED`
- `VPN_CONNECT_TIMEOUT`
- `DNS_FAILURE`
- `TCP_CONNECT_FAILURE`
- `TLS_FAILURE`
- `HTTP_FAILURE`
- `HTTP_RATE_LIMIT`
- `RESOURCE_BLOCKED`
- `UNREACHABLE`
- `UNKNOWN`

### Error Stages

- `environment`
- `before_vpn`
- `vpn_start`
- `after_vpn`
- `dns`
- `tcp`
- `tls`
- `http`
- `report_build`
- `report_save`

### UI Messaging Rules

Examples:

- `NO_BASE_NETWORK` -> `Нет подключения к интернету`
- `OTHER_VPN_ACTIVE` -> `На устройстве уже включён другой VPN. Отключите его и повторите попытку`
- `START_FAILED` -> `Не удалось запустить VPN`
- `VPN_CONNECT_TIMEOUT` -> `Превышено время ожидания подключения VPN`
- `DNS_FAILURE` -> `Ресурс недоступен на этапе DNS`
- `TLS_FAILURE` -> `Не удалось установить защищённое соединение`

The final localized strings should be added to Android string resources.

## Partial Failure Rules

### Before-VPN Partial Failure

If one or more pre-VPN resources fail but base network exists:

- continue the flow;
- still start VPN;
- preserve pre-VPN failures in report;
- show this as part of final summary after diagnostics completes.

Example:

- Google reachable
- Yandex reachable
- VK failed at TLS

This is not `NO_BASE_NETWORK`, but it is a degraded pre-VPN state and must appear in the final result.

### After-VPN Partial Failure

If one or more post-VPN resources fail:

- diagnostics still completes successfully as a scenario;
- report summary must indicate service-level problems;
- final `success` can be `false` even though report generation succeeded.

## JSON Report

Report must be stored as JSON and ready for later backend upload.

### Required Top-Level Fields

- `schemaVersion`
- `reportId`
- `createdAt`
- `mode`
- `manualTrigger`
- `reportStatus`
- `app`
- `device`
- `network`
- `vpn`
- `config`
- `tests`
- `summary`
- `redacted`

### Suggested Report Shape

```json
{
  "schemaVersion": 1,
  "reportId": "550e8400-e29b-41d4-a716-446655440000",
  "createdAt": "2026-05-01T12:00:00Z",
  "mode": "enable_with_full_diagnostics",
  "manualTrigger": true,
  "reportStatus": "completed",
  "redacted": true,
  "app": {
    "version": "2.1.4",
    "versionCode": 724,
    "distribution": "fdroid"
  },
  "device": {
    "manufacturer": "Samsung",
    "model": "A52",
    "androidVersion": "13",
    "sdkInt": 33
  },
  "network": {
    "type": "wifi",
    "isConnected": true,
    "isMetered": false,
    "hasValidatedInternet": true
  },
  "vpn": {
    "initialState": "disconnected",
    "finalState": "connected",
    "alwaysOn": true,
    "lockdown": false,
    "vpnMode": true,
    "serverRef": "node_fi_1"
  },
  "config": {
    "updateMode": "auto"
  },
  "tests": {
    "beforeVpn": [
      {
        "id": "google_check",
        "resource": "google",
        "stage": "before_vpn",
        "target": "https://www.google.com/generate_204",
        "success": true,
        "dnsResolved": true,
        "tcpConnected": true,
        "tlsSucceeded": true,
        "httpStatus": 204,
        "latencyMs": 80,
        "durationMs": 82
      }
    ],
    "afterVpn": [
      {
        "id": "youtube_check",
        "resource": "youtube",
        "stage": "after_vpn",
        "target": "https://www.youtube.com/",
        "success": false,
        "dnsResolved": true,
        "tcpConnected": true,
        "tlsSucceeded": true,
        "errorCode": "HTTP_FAILURE",
        "errorStage": "http",
        "httpStatus": 403,
        "durationMs": 5000
      }
    ]
  },
  "summary": {
    "success": false,
    "failedStage": "after_vpn",
    "probableReasonCode": "RESOURCE_BLOCKED",
    "humanMessage": "VPN подключён, но YouTube недоступен",
    "beforeVpnPartialFailure": false
  }
}
```

## Report Storage

Reports must be saved locally.

Suggested storage:

- `files/diagnostics/<timestamp>_<reportId>.json`
- `files/diagnostics/latest_report.json`

Suggested retention:

- keep last `20` reports;
- delete older files automatically.

## Privacy And Redaction

The report must never include:

- UUID
- VLESS credentials
- VMess secrets
- Trojan passwords
- Shadowsocks passwords
- WireGuard private keys
- subscription secrets
- full raw outbound config
- user traffic data
- browsing history
- arbitrary DNS history

The report may include only sanitized configuration context:

- protocol type
- transport type
- safe server alias or internal reference
- app mode
- selected update mode
- VPN mode flags

If a field cannot be guaranteed safe, it must be omitted.

## UI Specification

### Entry Points

Add two explicit actions:

- `Проверить соединение после VPN`
- `Включить с полной диагностикой`

### Progress States

While running, show stage-specific progress:

- `Проверка сети...`
- `Проверка ресурсов до VPN...`
- `Запуск VPN...`
- `Проверка ресурсов после VPN...`
- `Формирование отчёта...`

Post-VPN mode may skip the before-VPN and start-VPN steps.

### Result State

After completion, show:

- short `humanMessage`
- `Скопировать отчёт`
- `Отправить отчёт`

`Отправить отчёт` is a stub in the first implementation.

## State Machine

- `Idle`
- `CheckingEnvironment`
- `CheckingBeforeVpn`
- `StartingVpn`
- `CheckingAfterVpn`
- `BuildingReport`
- `Completed`
- `Failed`

Only one diagnostics run may be active at a time.

## Android Integration Plan

Diagnostics must be implemented as a separate application layer, not inside VPN internals.

### Suggested Package

`com.v2ray.ang.diagnostics`

### Suggested Components

- `DiagnosticsMode`
- `DiagnosticsOrchestrator`
- `DiagnosticsRepository`
- `DiagnosticsReportStore`
- `DiagnosticsUploaderStub`
- `DiagnosticsErrorNormalizer`
- `BaseNetworkChecker`
- `VpnEnvironmentChecker`
- `ResourceAvailabilityChecker`
- `DiagnosticsReportBuilder`

### Existing Integration Points

Reuse these existing high-level signals where possible:

- UI entry in `MainActivity`
- observable state in `MainViewModel`
- service state broadcasts already emitted by app
- existing VPN start flow through `V2RayServiceManager`
- existing HTTP utility layer where appropriate

Avoid changing:

- `V2RayVpnService`
- Xray core integration
- low-level routing logic

unless a minimal contract is strictly required later.

## Suggested Android DTOs

- `DiagnosticsReport`
- `DiagnosticsAppInfo`
- `DiagnosticsDeviceInfo`
- `DiagnosticsNetworkInfo`
- `DiagnosticsVpnInfo`
- `DiagnosticsConfigInfo`
- `DiagnosticsTestGroup`
- `DiagnosticsTestResult`
- `DiagnosticsSummary`

## Send Report Stub

Initial implementation should prepare report data for future backend use but not require authentication.

First phase behavior:

- local save only;
- copy to clipboard;
- `Отправить отчёт` button shows stub action;
- uploader interface exists but can return `NotImplemented`.

## Testing Requirements

### Unit Tests

- error normalization
- redaction rules
- report serialization
- staged failure mapping
- timeout handling
- summary generation for partial pre-VPN failure

### Manual Tests

- no network at all
- other VPN active
- full mode while v2rayNG VPN already active
- VPN startup failure
- one pre-VPN resource unavailable
- one post-VPN resource unavailable
- all post-VPN resources unavailable
- successful end-to-end run

## Acceptance Criteria

1. Diagnostics can be launched manually from UI.
2. All checks are timeout-bound.
3. App does not hang during failures.
4. JSON report is generated.
5. Report is saved locally.
6. Report can be copied.
7. Report excludes secrets and credentials.
8. Existing v2rayNG connection flow is not broken.
9. Full mode cannot run when v2rayNG VPN is already enabled.
10. Diagnostics detects other active VPN before start.
11. Pre-VPN partial failures are preserved in final report and UI summary.
12. Post-VPN resource failures preserve exact failing stage.

## Open Items

- Final concrete URLs for Yandex, VK, YouTube, Telegram, WhatsApp, Instagram.
- Final mapping of HTTP status codes to success/failure per resource.
- Final timeout values after device testing.
- Final backend upload contract.
