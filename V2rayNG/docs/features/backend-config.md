# Backend Config V1

## Goal

Define one typed backend configuration contract that can safely drive:

- UI placeholders and product labels
- server delivery from backend
- automatic `least ping` group creation when multiple servers are present
- geo file sources
- backend-managed app defaults
- backend-managed setting overrides
- feature flags for the simplified fork UI

Client-side diagnostics and failed-node reporting back to backend are documented separately in:

- `docs/features/node-health-diagnostics.md`
- `docs/contracts/node-health-report-v1.md`

The backend must not send raw MMKV keys as its public API. The app must keep using the current `v2rayNG` storage and runtime logic through one mapping layer.

## Atomic Apply Rule

Backend config v1 is all-or-nothing.

- the JSON must pass schema validation
- the JSON must pass semantic validation
- the JSON must be fully mappable into current app state
- if any section is invalid, the whole config is rejected
- no partial apply is allowed
- the previous valid config and current working app state remain active on failure

## Settings Priority Policy

Backend-managed settings are resolved from explicit layers, not by mutating one flat MMKV value:

1. `app_default`
2. `backend_default`
3. `user_override`
4. `backend_forced`

Short form:

- `backend_forced > user_override > backend_default > app_default`
- non-force backend updates only rewrite `backend_default`
- force backend updates only rewrite `backend_forced`

Practical meaning:

- the app always has one built-in default baseline
- backend may refresh its recommended baseline without touching the user layer
- a user-changed value survives all non-force backend syncs
- a forced backend value masks the user layer but does not destroy it
- when force is removed on a later backend sync, the previous user override becomes effective again

This policy is required to keep the app predictable for the user and to avoid silent resets after backend sync.

## Validation Limits

Backend config v1 must also be protected by hard client-side resource limits.

These limits are defined separately in:

- [docs/features/backend-config-validation-limits.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/backend-config-validation-limits.md)

That document defines:

- pre-parse raw JSON size limits
- maximum server count
- maximum per-server payload length
- maximum geo file count
- safe geo file name rules
- bounded string lengths for UI and settings fields

## Top-Level Sections

The backend payload is split into these required sections:

- `version`
- `schemaVersion`
- `ui`
- `servers`
- `serverGroup`
- `geo`
- `settingsDefaults`
- `settingsOverrides`
- `feature`

## Config Shape

```json
{
  "version": 15,
  "schemaVersion": 1,
  "ui": {
    "subscriptionExpiresAt": "2026-12-31T00:00:00Z",
    "appVersionLabel": "2.1.4"
  },
  "servers": [
    {
      "id": "fi-1",
      "remarks": "Finland 1",
      "importFormat": "xray_uri",
      "payload": "vless://...",
      "enabled": true
    },
    {
      "id": "fi-2",
      "remarks": "Finland 2",
      "importFormat": "xray_uri",
      "payload": "vless://...",
      "enabled": true
    }
  ],
  "serverGroup": {
    "id": "main",
    "remarks": "Main group",
    "strategy": "least_ping",
    "syncPolicy": "replace_all",
    "createWhenCountAtLeast": 2,
    "enabled": true
  },
  "geo": {
    "sourcePreset": "runetfreedom",
    "sourceAddress": "https://github.com/runetfreedom/russia-v2ray-rules-dat",
    "requiredFiles": [
      "geoip.dat",
      "geosite.dat",
      "geoip-only-cn-private.dat"
    ]
  },
  "settingsDefaults": {
    "speedDisplayEnabled": false,
    "ipv6Enabled": false,
    "preferIpv6": false,
    "localDnsEnabled": false,
    "fakeDnsEnabled": false,
    "appendHttpProxyToVpn": false,
    "vpnDns": "1.1.1.1",
    "vpnBypassLanMode": "bypass",
    "vpnInterfaceAddressProfile": "10.10.14.x",
    "vpnMtu": 1500,
    "hevTunEnabled": false,
    "hevTunLogLevel": "warn",
    "hevTunRwTimeout": "300,60",
    "sniffingEnabled": true,
    "routeOnlyEnabled": false,
    "allowInsecure": false,
    "localProxyEnabled": true,
    "dynamicLocalProxyPort": false,
    "socksUdpEnabled": true,
    "remoteDns": ["1.1.1.1"],
    "domesticDns": ["223.5.5.5"],
    "dnsHosts": [],
    "coreLogLevel": "warning",
    "outboundDomainResolveMethod": "add_to_dns_hosts",
    "muxEnabled": false,
    "muxTcpConcurrency": 8,
    "muxXudpConcurrency": 8,
    "muxXudpQuic": "reject",
    "fragmentEnabled": false,
    "fragmentLength": "50-100",
    "fragmentInterval": "10-20",
    "fragmentPackets": "tlshello",
    "delayTestUrl": "https://www.gstatic.com/generate_204",
    "ipInfoUrl": "https://api.ip.sb/geoip",
    "mode": "vpn"
  },
  "settingsOverrides": {
    "routeOnlyEnabled": {
      "value": true,
      "locked": false
    },
    "mode": {
      "value": "vpn",
      "locked": true
    }
  },
  "feature": {
    "simplifiedMainScreenEnabled": true,
    "routingMenuEnabled": true,
    "autostartMenuEnabled": true,
    "manualConnectionCheckEnabled": true,
    "reportUploadEnabled": true,
    "updateCheckEnabled": false,
    "subscriptionExpiryEnabled": true
  }
}
```

## Section Contract

### `schemaVersion`

- integer
- v1 must be `1`
- unsupported version rejects the whole config

### `version`

Purpose:

- monotonically increasing backend config revision

Rules:

- integer
- increases after every backend change
- app compares local and remote `version`
- if `version` is unchanged, config apply is skipped
- if `version` increased, the app performs full `fetch -> validate -> replace/apply`

### `ui`

Purpose:

- data for simplified main screen and menu placeholders

Fields:

- `subscriptionExpiresAt`: RFC 3339 UTC string or `null`
- `appVersionLabel`: string or `null`

### `servers`

Purpose:

- deliver one or more server configs from backend

V1 server item:

- `id`: stable backend identifier
- `remarks`: display name
- `importFormat`: `xray_uri` or `xray_json`
- `payload`: raw import payload
- `enabled`: boolean

App behavior:

- if exactly one enabled server is present, import one normal profile
- if two or more enabled servers are present, import them all and create one policy group with strategy `least ping`
- server sync policy for v1 is `replace_all`
- each new valid backend config fully replaces the backend-managed server set
- old backend-managed servers are removed before the new set is committed
- the client may temporarily switch from policy-group selection to one concrete node after diagnostics recovery, but this does not mutate the backend-managed pool itself

### `serverGroup`

Purpose:

- define the policy-group that the app creates when multiple enabled servers are present

V1 fields:

- `id`
- `remarks`
- `strategy`
- `createWhenCountAtLeast`
- `enabled`

V1 restrictions:

- only `least_ping` is supported
- `createWhenCountAtLeast` must be `2`

### `geo`

Purpose:

- declare which existing geo source the app should use and which geo files are required

V1 fields:

- `sourcePreset`: backend-controlled source identifier
- `sourceAddress`: source URL/address for the existing downloader
- `requiredFiles`: list of required geo assets

Rules:

- backend config does not carry geo files themselves
- backend config does not download geo files itself
- the existing app geo update mechanism remains responsible for download
- backend may switch the selected geo source
- default source for the fork is `runetfreedom`
- on first launch `runetfreedom` should be selected and downloaded
- later geo updates should continue on schedule through the separate downloader flow

Semantic requirement:

- `requiredFiles` must contain `geoip.dat` and `geosite.dat`
- if routing requires `geoip-only-cn-private.dat`, it must also be present in `requiredFiles`

### `settingsDefaults`

Purpose:

- canonical product defaults
- replaces ambiguous or scattered upstream defaults with one backend-approved baseline

Rules:

- only settings marked `backend_default`, `backend_override_allowed`, or `backend_forced` may appear here
- all allowed fields are required in v1 so the backend always ships a complete default baseline

### `settingsOverrides`

Purpose:

- selectively override backend defaults
- optionally lock individual values

Override object shape:

```json
{
  "value": true,
  "locked": false
}
```

Rules:

- only fields also allowed in `settingsDefaults` may appear here
- unknown override key invalidates the whole config
- `locked: true` means the fork UI must not let the user edit the setting
- `locked: false` does not override an already modified user value; it only updates the backend-side baseline

### `feature`

Purpose:

- enable or disable fork-specific UI capabilities without rewriting current app logic

V1 fields:

- `simplifiedMainScreenEnabled`
- `routingMenuEnabled`
- `autostartMenuEnabled`
- `manualConnectionCheckEnabled`
- `reportUploadEnabled`
- `updateCheckEnabled`
- `subscriptionExpiryEnabled`

## Semantic Validation Rules

Schema validation is not enough. The app must also enforce these semantic rules before apply:

1. `schemaVersion` must be supported by the app.
2. `servers` must contain at least one enabled server.
3. All `servers[].id` values must be unique.
4. Every `servers[].payload` must parse successfully into a supported profile.
5. If enabled server count is `>= 2`, `serverGroup.enabled` must be `true` and `serverGroup.strategy` must be `least_ping`.
6. `geo.requiredFiles` must contain required base assets `geoip.dat` and `geosite.dat`.
7. `geo.sourcePreset` and `geo.sourceAddress` must point to a supported downloader source.
8. `hevTunEnabled = true` requires `localProxyEnabled = true`.
9. `localProxyEnabled = false` requires `appendHttpProxyToVpn = false`.
10. `mode = proxy_only` means VPN-only settings remain stored but are inactive until mode changes back to `vpn`.
11. `dnsHosts` entries must be valid `domain:address` strings.
12. Unknown top-level section, unknown setting field, or unknown feature field invalidates the whole config.

## Effective Settings Merge Rules

For each managed setting the app stores and resolves explicit layers:

- `app_default`
- `backend_default`
- `user_override`
- `backend_forced`

Merge rules:

1. `local_only`
   - backend never writes any layer for the setting
   - effective value is `user_override` when present, otherwise `app_default`

2. `backend_default`
   - backend sync writes the latest non-force backend value into `backend_default`
   - if `user_override` is absent, effective value changes immediately
   - if `user_override` is present, effective value does not change

3. `backend_override_allowed`
   - behaves the same as `backend_default` at runtime
   - the distinction is contract-level: backend may update the baseline later

4. `backend_forced`
   - backend sync writes the force value into `backend_forced`
   - effective value becomes forced immediately
   - `user_override` is preserved underneath the forced layer

No runtime heuristic is allowed to guess whether “the user probably changed this setting”.
The presence of `user_override` is the only supported source of truth.

## Mapper Contract

Backend config is not allowed to write directly to MMKV keys.

Use one dedicated mapping layer:

- `BackendConfigDto`
- `BackendConfigValidator`
- `BackendConfigMapper`
- `BackendConfigApplier`
- `SettingRegistry`
- `SettingsResolver`
- `SettingsLayerStore`

Mapping direction:

- backend field name -> validated typed value -> backend layer update -> effective runtime value

The backend must not write directly into the user layer.
This keeps upstream rebases manageable because low-level core, VPN service, and existing settings logic stay intact.

## Runtime Storage Model

The fork keeps three physically separate concerns:

- `SettingRegistry`: the only built-in source of app defaults
- user layer: explicit user-edited values
- backend layer: `backend_default` and `backend_forced`

`pref_settings.xml` must not be treated as a source of business defaults.
Preference UI reads effective values through the resolver and writes only to the user layer.

See [docs/features/settings-resolution.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/settings-resolution.md) for the resolver and migration details.

## Out Of Scope For V1

These remain local runtime state and are not part of backend config v1:

- per-app selection list
- bypass/include app package list
- currently selected routing mode
- current diagnostics report payload
- latest local diagnostics error state
- geo file binary payload transfer through backend-config endpoint

## Settings Matrix

Legend:

- `backend_default`: backend ships the canonical default, user may still change it locally unless also overridden
- `backend_override_allowed`: backend may default it and may also override it later
- `backend_forced`: backend may lock it and UI should treat it as managed
- `local_only`: backend must not control it
- `hidden_from_ui`: backend contract should not expose it directly in v1

### UI Settings

| UI name                        | key                          | backend field         | type    | current app default | backend mode      | allowed values                                                            |
|--------------------------------|------------------------------|-----------------------|---------|---------------------|-------------------|---------------------------------------------------------------------------|
| `Enable speed display`         | `pref_speed_enabled`         | `speedDisplayEnabled` | boolean | `false`             | `backend_default` | `true`, `false`                                                           |
| `Delete config confirmation`   | `pref_confirm_remove`        | `-`                   | boolean | `false`             | `local_only`      | `true`, `false`                                                           |
| `Start scanning immediately`   | `pref_start_scan_immediate`  | `-`                   | boolean | `false`             | `local_only`      | `true`, `false`                                                           |
| `Enable double column display` | `pref_double_column_display` | `-`                   | boolean | `false`             | `local_only`      | `true`, `false`                                                           |
| `Enable show all groups`       | `pref_group_all_display`     | `-`                   | boolean | `false`             | `hidden_from_ui`  | `true`, `false`                                                           |
| `Language`                     | `pref_language`              | `-`                   | enum    | `ru`                | `local_only`      | `auto`, `en`, `zh-rCN`, `zh-rTW`, `vi`, `ru`, `fa`, `ar`, `bn`, `bqi-rIR` |
| `UI mode settings`             | `pref_ui_mode_night`         | `-`                   | enum    | `0`                 | `local_only`      | `0=follow_system`, `1=light`, `2=dark`                                    |

### VPN Settings

| UI name                                                         | key                                       | backend field                | type    | current app default                    | backend mode               | allowed values                                                                                  |
|-----------------------------------------------------------------|-------------------------------------------|------------------------------|---------|----------------------------------------|----------------------------|-------------------------------------------------------------------------------------------------|
| `Enable IPv6`                                                   | `pref_ipv6_enabled`                       | `ipv6Enabled`                | boolean | `false`                                | `backend_default`          | `true`, `false`                                                                                 |
| `Prefer IPv6`                                                   | `pref_prefer_ipv6`                        | `preferIpv6`                 | boolean | `false`                                | `backend_default`          | `true`, `false`                                                                                 |
| `Enable local DNS`                                              | `pref_local_dns_enabled`                  | `localDnsEnabled`            | boolean | `true`                                 | `backend_override_allowed` | `true`, `false`                                                                                 |
| `Enable fake DNS`                                               | `pref_fake_dns_enabled`                   | `fakeDnsEnabled`             | boolean | `true`                                 | `backend_override_allowed` | `true`, `false`                                                                                 |
| `Append HTTP Proxy to VPN`                                      | `pref_append_http_proxy`                  | `appendHttpProxyToVpn`       | boolean | `false`                                | `backend_override_allowed` | `true`, `false`                                                                                 |
| `VPN DNS`                                                       | `pref_vpn_dns`                            | `vpnDns`                     | string  | `https://cloudflare-dns.com/dns-query` | `backend_default`          | non-empty DNS endpoint string                                                                   |
| `Does VPN bypass LAN`                                           | `pref_vpn_bypass_lan`                     | `vpnBypassLanMode`           | enum    | `1`                                    | `backend_override_allowed` | `follow_config`, `bypass`, `not_bypass`                                                         |
| `VPN Interface Address`                                         | `pref_vpn_interface_address_config_index` | `vpnInterfaceAddressProfile` | enum    | `10.10.14.x`                                    | `backend_default`          | `10.10.14.x`, `10.1.0.x`, `10.0.0.x`, `172.31.0.x`, `172.20.0.x`, `172.16.0.x`, `192.168.100.x` |
| `VPN MTU (default 1500)`                                        | `pref_vpn_mtu`                            | `vpnMtu`                     | integer | `1440`                                 | `backend_default`          | integer `>= 576`                                                                                |
| `Enable Hev TUN Feature`                                        | `pref_use_hev_tunnel_v2`                  | `hevTunEnabled`              | boolean | `false`                                | `backend_override_allowed` | `true`, `false`                                                                                 |
| `Hev Tun Log Level`                                             | `pref_hev_tunnel_loglevel`                | `hevTunLogLevel`             | enum    | `warn`                                 | `backend_default`          | `error`, `warn`, `info`, `debug`                                                                |
| `Hev Tun read/write timeout (seconds) (tcp,udp default 300,60)` | `pref_hev_tunnel_rw_timeout_v2`           | `hevTunRwTimeout`            | string  | `300,60`                               | `backend_default`          | `tcpSeconds,udpSeconds`                                                                         |

### Core Settings

| UI name                                  | key                                   | backend field                 | type    | current app default                     | backend mode               | allowed values                                         |
|------------------------------------------|---------------------------------------|-------------------------------|---------|-----------------------------------------|----------------------------|--------------------------------------------------------|
| `Enable Sniffing`                        | `pref_sniffing_enabled`               | `sniffingEnabled`             | boolean | `true`                                  | `backend_override_allowed` | `true`, `false`                                        |
| `Enable routeOnly`                       | `pref_route_only_enabled`             | `routeOnlyEnabled`            | boolean | `false`                                 | `backend_override_allowed` | `true`, `false`                                        |
| `allowInsecure`                          | `pref_allow_insecure`                 | `allowInsecure`               | boolean | `false`                                 | `backend_forced`           | `true`, `false`                                        |
| `Enable local proxy`                     | `pref_enable_local_proxy`             | `localProxyEnabled`           | boolean | `true`                                  | `backend_override_allowed` | `true`, `false`                                        |
| `Allow connections from the LAN`         | `pref_proxy_sharing_enabled`          | `-`                           | boolean | `false`                                 | `local_only`               | `true`, `false`                                        |
| `Local proxy port`                       | `pref_socks_port`                     | `-`                           | integer | `10808`                                 | `hidden_from_ui`           | integer `1-65535`                                      |
| `Enable dynamic local proxy port`        | `pref_dynamic_socks_port`             | `dynamicLocalProxyPort`       | boolean | `false`                                 | `backend_default`          | `true`, `false`                                        |
| `Local proxy username (optional)`        | `pref_socks_username`                 | `-`                           | string  | empty or app-generated                  | `hidden_from_ui`           | ASCII username                                         |
| `Local proxy password (optional)`        | `pref_socks_password`                 | `-`                           | string  | empty or app-generated                  | `hidden_from_ui`           | random secret string                                   |
| `SOCKS5 UDP`                             | `pref_socks_enable_udp`               | `socksUdpEnabled`             | boolean | `true`                                  | `backend_override_allowed` | `true`, `false`                                        |
| `Remote DNS`                             | `pref_remote_dns`                     | `remoteDns`                   | array   | `["https://dns10.quad9.net/dns-query"]` | `backend_default`          | non-empty list of DNS endpoint strings                 |
| `Domestic DNS (Optional)`                | `pref_domestic_dns`                   | `domesticDns`                 | array   | `["https://dns.google"]`                | `backend_default`          | non-empty list of DNS endpoint strings                 |
| `DNS hosts (Format: domain:address,...)` | `pref_dns_hosts`                      | `dnsHosts`                    | array   | `[]`                                    | `backend_override_allowed` | list of `domain:address` strings                       |
| `Log Level`                              | `pref_core_loglevel`                  | `coreLogLevel`                | enum    | `warning`                               | `backend_default`          | `debug`, `info`, `warning`, `error`, `none`            |
| `Outbound domain pre-resolve method`     | `pref_outbound_domain_resolve_method` | `outboundDomainResolveMethod` | enum    | `1`                                     | `backend_override_allowed` | `do_not_resolve`, `add_to_dns_hosts`, `replace_domain` |

### Mux Settings

| UI name                          | key                         | backend field        | type    | current app default | backend mode      | allowed values            |
|----------------------------------|-----------------------------|----------------------|---------|---------------------|-------------------|---------------------------|
| `Enable Mux`                     | `pref_mux_enabled`          | `muxEnabled`         | boolean | `false`             | `backend_default` | `true`, `false`           |
| `TCP connections`                | `pref_mux_concurrency`      | `muxTcpConcurrency`  | integer | `8`                 | `backend_default` | integer `>= 1`            |
| `XUDP connections`               | `pref_mux_xudp_concurrency` | `muxXudpConcurrency` | integer | `8`                 | `backend_default` | integer `>= 0`            |
| `Handling of QUIC in mux tunnel` | `pref_mux_xudp_quic`        | `muxXudpQuic`        | enum    | `reject`            | `backend_default` | `reject`, `allow`, `skip` |

### Fragment Settings

| UI name                       | key                      | backend field      | type    | current app default | backend mode               | allowed values                  |  
|-------------------------------|--------------------------|--------------------|---------|---------------------|----------------------------|---------------------------------|
| `Enable Fragment`             | `pref_fragment_enabled`  | `fragmentEnabled`  | boolean | `false`             | `backend_override_allowed` | `true`, `false`                 |
| `Fragment Length (min-max)`   | `pref_fragment_length`   | `fragmentLength`   | string  | `50-100`            | `backend_override_allowed` | `min-max` numeric range         |
| `Fragment Interval (min-max)` | `pref_fragment_interval` | `fragmentInterval` | string  | `10-20`             | `backend_override_allowed` | `min-max` numeric range         |
| `Fragment Packets`            | `pref_fragment_packets`  | `fragmentPackets`  | enum    | `tlshello`          | `backend_override_allowed` | `tlshello`, `1-2`, `1-3`, `1-5` |

### Advanced Settings

| UI name                                    | key                                   | backend field  | type    | current app default                    | backend mode      | allowed values      |
|--------------------------------------------|---------------------------------------|----------------|---------|----------------------------------------|-------------------|---------------------|
| `Auto connect at startup`                  | `pref_is_booted`                      | `-`            | boolean | `true`                                 | `local_only`      | `true`, `false`     |
| `Auto delete invalid config after testing` | `pref_auto_remove_invalid_after_test` | `-`            | boolean | `false`                                | `hidden_from_ui`  | `true`, `false`     |
| `Auto sort after testing`                  | `pref_auto_sort_after_test`           | `-`            | boolean | `false`                                | `hidden_from_ui`  | `true`, `false`     |
| `True delay test url`                      | `pref_delay_test_url`                 | `delayTestUrl` | string  | `https://www.gstatic.com/generate_204` | `backend_default` | valid URL           |
| `Current connection info test url`         | `pref_ip_api_url`                     | `ipInfoUrl`    | string  | `https://api.ip.sb/geoip`              | `backend_default` | valid URL           |
| `Mode`                                     | `pref_mode`                           | `mode`         | enum    | `VPN`                                  | `backend_forced`  | `vpn`, `proxy_only` |

## Current Upstream Inconsistencies To Freeze In Backend Defaults

These are the cases where the backend contract should become the canonical source of truth:

1. `pref_mux_xudp_concurrency`
   - settings initialization writes `8`
   - one runtime fallback path still uses `16`
   - backend v1 should always send an explicit value

2. DNS-related string settings
   - runtime falls back to `AppConfig` constants when empty
   - backend v1 should always send explicit `vpnDns`, `remoteDns`, and `domesticDns`

3. Hidden app-managed local proxy fields
   - keep them outside backend v1 until a dedicated secure credential policy is approved

4. Geo downloads
   - backend-config only selects the source and required file list
   - actual geo download remains a separate scheduled downloader module

## Files

- contract doc: [docs/features/backend-config.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/backend-config.md)
- JSON schema: [docs/contracts/backend-config.schema.json](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/contracts/backend-config.schema.json)
- geo downloader spec: [docs/features/geo-downloader.md](/abs/path/C:/Users/vlad/StudioProjects/v2rayng/V2rayNG/docs/features/geo-downloader.md)
