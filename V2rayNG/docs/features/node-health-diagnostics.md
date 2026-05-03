# Node Health Diagnostics

## Goal

Detect non-working backend nodes on a concrete client device and report them back to backend without mutating the delivered pool permanently on the client.

The module must:

- distinguish `no base internet` from `broken backend node`
- validate VPN access first through the selected profile or policy-group
- when a balancer-based connection fails, iterate every backend node one-by-one
- stop on the first working node and keep it selected
- include every failed node in the final report
- upload the report automatically when at least one failed node is detected

## Scope

This module applies to:

- manual full diagnostics
- manual post-VPN diagnostics
- connect flow from the main screen after successful precheck
- backend-managed policy-group selections such as `Least Ping`

This module does not:

- disable nodes permanently on the client
- remove nodes from the backend-delivered pool
- skip nodes on the next diagnostics run because they failed once before

Every new diagnostics run must re-use the full server set currently present on the device.

## Core Rule

A node is considered working if:

- at least one post-VPN resource succeeds
- or `real delay` succeeds

A node is considered non-working only if:

- base internet was confirmed before VPN
- all post-VPN resources failed
- and `real delay` failed

## High-Level Flow

### 1. Base Network Precheck

Before VPN startup the app checks base internet without VPN.

If base internet is unavailable:

- diagnostics finishes immediately
- VPN core is not started
- result is `NO_BASE_NETWORK`
- node iteration is not started

### 2. Balancer Or Selected Profile Check

If base internet exists:

- start VPN using the currently selected profile
- if selected profile is a policy-group, keep the current balancer strategy
- run post-VPN diagnostics
- run `real delay`

If post-VPN diagnostics succeeds:

- diagnostics finishes successfully
- node iteration is not started

If post-VPN diagnostics fails completely:

- start node iteration

Complete balancer failure means:

- none of the post-VPN resources succeeded
- and `real delay` did not succeed

### 3. Node Iteration

Node iteration is enabled only for policy-group based selections.

The client must:

- resolve the current node pool from the policy-group subscription
- ignore the policy-group profile itself
- iterate backend nodes one by one
- for each node:
  - select that node directly
  - start VPN
  - run post-VPN diagnostics
  - run `real delay`
  - classify the node as working or non-working

If a node is non-working:

- add it to the report
- continue with the next node

If a node is working:

- make it the selected server
- keep it active
- stop iteration
- finish diagnostics successfully

If all nodes are non-working:

- finish diagnostics with failure
- include the full failed-node set in the report

## Client State Policy

The client must not mark nodes as permanently disabled.

Allowed client-side effects:

- change the currently selected server at the end of a successful node iteration
- record per-run diagnostics outcomes in the report
- optionally store volatile node-health metadata for UI or telemetry

Forbidden client-side effects:

- removing failed nodes from the server pool
- rewriting backend config to exclude failed nodes
- skipping nodes in the next run only because they failed in a previous run

## Reporting Rules

The report must be uploaded automatically if at least one failed node was detected during node iteration.

Upload must happen when:

- a working replacement node was found
- or all nodes failed

Upload is not required when:

- base network was absent before VPN
- no node iteration happened
- the balancer path succeeded and no failed node was identified

If upload fails:

- keep the local report
- mark it as pending for later retry

## Required Data In Report

The report must include:

- selected profile at diagnostics start
- whether policy-group mode was active
- whether node iteration was triggered
- whether the run recovered by switching to a concrete node
- the final selected node
- the list of all failed nodes discovered in this run
- per-node attempt results

Each node attempt must contain:

- backend server id
- local guid
- remarks
- host
- port
- post-VPN success count
- real delay success
- normalized error summary

## Suggested Module Split

### `ConnectivityPrecheck`

Responsibility:

- confirm base internet before VPN start

### `BalancerDiagnosticsRunner`

Responsibility:

- run diagnostics against the currently selected profile
- decide whether node iteration is needed

### `NodeIsolationRunner`

Responsibility:

- resolve node candidates from the current policy-group
- run sequential per-node checks
- stop on first working node
- collect failed-node results

### `DiagnosticsReportUploader`

Responsibility:

- upload the final report to backend
- persist failed uploads for retry

## Candidate Resolution

For backend-managed policy groups the node pool is resolved from the policy-group subscription.

Current implementation constraints in app:

- backend servers are stored with deterministic local guids
- a backend-managed policy-group points to its backend subscription
- the policy-group profile itself must be excluded from direct node iteration

The iteration list must therefore contain only concrete backend nodes.

## Result States

The module should finish in one of these states:

- `NO_BASE_NETWORK`
- `BALANCER_OK`
- `RECOVERED_WITH_NODE_SWITCH`
- `ALL_NODES_FAILED`
- `UPLOAD_PENDING`

`UPLOAD_PENDING` is an additional transport state and may coexist with a completed diagnostics outcome.

## Implementation Notes

Current client implementation details:

- node iteration is integrated into both `DiagnosticsViewModel` and `MainViewModel`
- diagnostics-triggered node switching keeps the first working node active
- all-node failure stops VPN and restores the original selected policy-group guid
- payload upload is best-effort and queued locally

Current limitations:

- backend response is not yet applied on client
- upload endpoint and authentication are not part of backend-config schema yet
- pending uploads are retried only on later enqueue attempts, not by dedicated background worker

See also:

- `docs/features/node-health-implementation-status.md`
