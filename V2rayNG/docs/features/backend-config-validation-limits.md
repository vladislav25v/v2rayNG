# Backend Config Validation Limits

## Goal

Define the minimal hard limits and validation flow for `backend-config` so the client:

- rejects obviously unsafe or oversized payloads early
- stays resilient to backend rollout mistakes
- avoids mobile-side DoS from huge JSON or too many nodes
- does not introduce an overengineered generic validation framework

This document is implementation-focused and supplements:

- [docs/features/backend-config.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/backend-config.md)
- [docs/contracts/backend-config.schema.json](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/contracts/backend-config.schema.json)

## Scope

This validation layer protects the client from:

- excessive raw JSON size
- too many servers
- oversized per-server payloads
- too many geo files
- unsafe geo file names
- oversized string fields in UI/settings sections

It is not intended to fully validate all semantics of imported Xray payloads beyond the existing parse/apply pipeline.

## Validation Layers

Validation must remain split into three explicit stages.

### 1. Pre-Parse Guard

Run before JSON deserialization.

Checks:

- raw config string is not blank
- raw config byte size does not exceed `MAX_CONFIG_BYTES`

If this stage fails:

- do not call `JsonUtil.parseString(...)`
- do not call `JsonUtil.fromJson(...)`
- reject the whole config with a dedicated error code

### 2. Structural and Semantic Validation

Keep the current `BackendConfigValidator` responsibilities:

- required top-level sections
- supported `schemaVersion`
- required server/serverGroup/geo/settings/feature fields
- enum-like value restrictions
- settings dependency checks

This stage must remain all-or-nothing.

### 3. Resource Limits Validation

Run after DTO parse and before mapping/apply.

Checks:

- top-level collection counts
- per-server field lengths
- geo file name safety
- selected UI/settings string lengths

This stage must also reject the whole config atomically.

## Hard Limits For V1

The client must enforce these constants:

- `MAX_CONFIG_BYTES = 262144`
- `MAX_SERVERS = 32`
- `MAX_ENABLED_SERVERS = 32`
- `MAX_SERVER_ID_LENGTH = 64`
- `MAX_SERVER_REMARKS_LENGTH = 128`
- `MAX_SERVER_PAYLOAD_LENGTH = 16384`
- `MAX_SERVER_GROUP_ID_LENGTH = 64`
- `MAX_SERVER_GROUP_REMARKS_LENGTH = 128`
- `MAX_UI_LABEL_LENGTH = 64`
- `MAX_REQUIRED_GEO_FILES = 8`
- `MAX_GEO_FILE_NAME_LENGTH = 64`
- `MAX_DNS_LIST_SIZE = 8`
- `MAX_DNS_ENTRY_LENGTH = 128`
- `MAX_DNS_HOSTS_LIST_SIZE = 64`
- `MAX_DNS_HOSTS_ENTRY_LENGTH = 256`
- `MAX_SETTING_STRING_LENGTH = 512`

These are hard client-side safety limits, not backend recommendations.

## Geo File Name Policy

The client must not accept arbitrary file names in `geo.requiredFiles`.

### Required Safety Rule

Every entry in `geo.requiredFiles` must satisfy all of the following:

- not blank
- length `<= MAX_GEO_FILE_NAME_LENGTH`
- contains no `/`
- contains no `\`
- contains no `..`
- matches `^[A-Za-z0-9._-]+$`

### Recommended V1 Policy

Prefer a strict whitelist:

- `geoip.dat`
- `geosite.dat`
- `geoip-only-cn-private.dat`

If the backend needs more files later, the whitelist may be extended intentionally in a future schema revision.

## Field Limit Rules

### Top-Level

- `servers.size` must be `1..MAX_SERVERS`
- enabled server count must be `1..MAX_ENABLED_SERVERS`
- `geo.requiredFiles.size` must be `2..MAX_REQUIRED_GEO_FILES`

### Per Server

For each `servers[]` item:

- `id.length <= MAX_SERVER_ID_LENGTH`
- `remarks.length <= MAX_SERVER_REMARKS_LENGTH`
- `payload.length <= MAX_SERVER_PAYLOAD_LENGTH`

### Server Group

- `serverGroup.id.length <= MAX_SERVER_GROUP_ID_LENGTH`
- `serverGroup.remarks.length <= MAX_SERVER_GROUP_REMARKS_LENGTH`

### UI Section

- if present, `ui.appVersionLabel.length <= MAX_UI_LABEL_LENGTH`
- if present, `ui.subscriptionExpiresAt.length <= MAX_SETTING_STRING_LENGTH`

### DNS Lists

- `settingsDefaults.remoteDns.size <= MAX_DNS_LIST_SIZE`
- `settingsDefaults.domesticDns.size <= MAX_DNS_LIST_SIZE`
- every DNS entry length `<= MAX_DNS_ENTRY_LENGTH`

### DNS Hosts

- `settingsDefaults.dnsHosts.size <= MAX_DNS_HOSTS_LIST_SIZE`
- every `dnsHosts` entry length `<= MAX_DNS_HOSTS_ENTRY_LENGTH`

### General String Settings

Every string-valued field in `settingsDefaults` and `settingsOverrides` must be bounded by `MAX_SETTING_STRING_LENGTH`, except fields with stricter dedicated limits above.

## Error Codes

Add these `BackendConfigErrorCode` values:

- `CONFIG_TOO_LARGE`
- `TOO_MANY_SERVERS`
- `TOO_MANY_ENABLED_SERVERS`
- `SERVER_PAYLOAD_TOO_LARGE`
- `TOO_MANY_GEO_FILES`
- `INVALID_GEO_FILE_NAME`
- `FIELD_TOO_LONG`

Existing structural/semantic errors should remain unchanged.

## Required Code Changes

### `BackendConfigValidator`

Add:

- `validateRawSize(rawJson: String): BackendConfigError?`
- `validateLimits(dto: BackendConfigDto): BackendConfigError?`

Update `parse(rawJson)` flow to:

1. call `validateRawSize(rawJson)`
2. parse JSON object
3. deserialize DTO
4. run structural/semantic validation
5. run `validateLimits(dto)`

### `requireGeo(...)`

Strengthen `requireGeo(...)` to validate every file name in `requiredFiles` against the safe-name policy above.

### `BackendConfigRepository`

No architectural rewrite is required.

The repository should continue to rely on validator rejection before mapping/apply.

### `GeoDownloaderRepository`

Do not trust `requiredFiles` as already safe.

Even after validator hardening, downloader code should remain defensive and only work with already-validated file names.

## Acceptance Criteria

The implementation is complete when all of the following are true:

1. A raw config larger than `MAX_CONFIG_BYTES` is rejected before deserialization.
2. A config with more than `MAX_SERVERS` servers is rejected.
3. A config with an oversized `servers[].payload` is rejected.
4. A config with more than `MAX_REQUIRED_GEO_FILES` is rejected.
5. A config with `../`, `/`, or `\` in `geo.requiredFiles` is rejected.
6. A config with oversized DNS/settings/UI strings is rejected.
7. Rejected configs do not partially mutate servers, settings, geo source, or feature state.
8. Existing valid configs within limits still apply successfully.

## Test Plan

Add targeted tests for:

- raw JSON larger than limit
- too many servers
- duplicate server ids plus limit edge cases
- too long server payload
- too many geo files
- unsafe geo file names
- too long DNS entry
- too long `appVersionLabel`
- valid config at exact limits

The tests should focus on validator behavior. They do not need full VPN/runtime integration coverage.

## Public vs Internal Sensitivity

This document is low-to-medium sensitivity.

Safe to keep public:

- the existence of hard limits
- field length/count ceilings
- validation stages
- acceptance criteria

Better kept internal if you later add them:

- anti-abuse heuristics
- backend rollout throttling rules
- telemetry-driven automatic reject logic
- security monitoring thresholds

At the current state, this document can remain in the public repository.
