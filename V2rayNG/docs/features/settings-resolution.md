# Settings Resolution

## Goal

Keep one deterministic source of truth for effective setting values while supporting:

- built-in app defaults
- backend-managed defaults
- user overrides
- backend forced values

## Layers

Each managed setting may have up to four logical layers:

1. `app_default`
2. `backend_default`
3. `user_override`
4. `backend_forced`

Effective precedence:

`backend_forced > user_override > backend_default > app_default`

## Storage Model

- `SettingRegistry`
  - owns the built-in app defaults
  - this is the only code-level source of default values
- user layer
  - stored in the existing `SETTING` MMKV space
  - written only by UI and other explicit local actions
- backend layer
  - stored separately from the user layer
  - contains `backend_default_*` and `backend_forced_*`

`pref_settings.xml` is UI metadata only.
It must not define business defaults.

## Runtime Rules

### Non-force backend update

- writes a new value into `backend_default`
- does not touch `user_override`
- changes the effective value only if `user_override` is absent

### Force backend update

- writes a new value into `backend_forced`
- masks `user_override` and `backend_default`
- does not delete `user_override`

### User change

- writes a value into `user_override`
- becomes effective immediately unless a forced backend value is active

### Removing a force

- clears `backend_forced`
- effective value falls back to `user_override`, then `backend_default`, then `app_default`

## Migration From Legacy Storage

Legacy versions stored one flattened value in `SETTING` and separate backend metadata in `BACKEND_CONFIG`.

The migration performs a one-time normalization:

- if a stored value equals the built-in app default and no backend state exists, it is removed from the user layer
- if backend state exists and indicates a non-forced backend value, that value becomes `backend_default`
- if backend state exists and indicates a forced value, that value becomes `backend_forced`
- explicit user overrides are preserved when they can be determined from legacy metadata

Known limitation:

- if an old forced backend write had already overwritten a user value in the legacy flat model, the previous user value cannot be reconstructed during migration

## Effective Source Reporting

For diagnostics and backend state reporting, the app records one of:

- `app_default`
- `backend_default`
- `backend_override`
- `user`
- `backend_forced`

These labels are derived from the active layer, not from heuristics about the current value.
