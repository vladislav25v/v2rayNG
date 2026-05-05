# Main Screen Interface

## Goal

Redesign the main screen so it focuses on the primary user flow:

1. Start VPN.
2. See current VPN state.
3. Stop VPN.
4. Manually verify connection after VPN is connected.

The main screen must remove server and group management from the primary view and replace it with a compact state-driven interface.

## Non-Goals

- Do not expose server list on the main screen.
- Do not expose server groups on the main screen.
- Do not show detailed diagnostics results on the main screen.
- Do not show per-resource availability to the user.
- Do not move low-level VPN logic into UI.

## Main Screen Composition

The main screen should contain only these primary elements:

- Menu button
- Central circular status block
- Main action button
- Secondary `Проверить соединение` button only when VPN is connected
- Subscription expiration date

## Main Screen Layout

### 1. Menu Button

- Located at the top area of the screen.
- Opens navigation/settings/actions that are no longer shown directly on the main screen.

### 2. Central Circular Status Block

The main visual element of the screen.

Requirements:

- Fixed size
- Fixed position on screen
- Must not resize depending on text length
- Must remain visually stable across all states
- Acts as both status indicator and progress/error container

Purpose:

- Show VPN status
- Show launch progress
- Show connection check progress
- Show success state
- Show error state
- Show ping after successful verification

### 3. Main Action Button

One primary CTA that changes by state:

- `Подключить VPN`
- `Отключить`

Implementation note:

- Reuse the existing FAB interaction model if practical
- Restyle it so it matches the new interface and does not look like legacy UI

### 4. Secondary Connection Check Button

Visible only when VPN is connected.

Label:

- `Проверить соединение`

Purpose:

- Runs post-VPN connectivity verification
- Shows only short user-facing result
- Detailed per-resource results remain only in the diagnostics report

### 5. Subscription Expiration Date

- Shown on the main screen as a separate informational field
- Source will later be backend data
- For now use placeholder/mock data

## Central Circular Status Block

## Visual Behavior

The circle is state-driven.

Color rules:

- Red: VPN is off, launch failed, or connection check failed
- Green: VPN is connected or connection is confirmed
- Neutral/animated state: network check in progress, VPN starting, or connection verification in progress

Animation:

- Minimal animation only
- Used only during transient states
- Should communicate activity without distracting motion

Examples:

- soft pulse
- subtle spinner/ring progress
- low-amplitude animated stroke

## Text Rules

The circle contains the main state text.

Text should be short and centered.

Possible primary texts:

- `Отключено`
- `Проверка сети`
- `Запуск VPN`
- `VPN запущен`
- `Проверка соединения`
- `Соединение установлено`
- `Соединение отсутствует`
- `Нет подключения к интернету`
- `Не удалось запустить VPN`
- `Активен другой VPN`

### Ping Display

Ping is shown only after VPN start and successful connection verification.

Text format inside the circle:

- first line: `Соединение установлено`
- second line: `Пинг XX мс`

If ping is unavailable but at least one target responded:

- show only `Соединение установлено`

If no targets responded:

- show `Соединение отсутствует`

## Main Screen States

### 1. Disconnected

Circle:

- color: red
- text: `Отключено`

Buttons:

- show `Подключить VPN`
- hide `Проверить соединение`

### 2. Precheck Running

Triggered automatically every time user starts VPN.

Circle:

- color: neutral/animated
- text: `Проверка сети`

Buttons:

- main button disabled
- `Проверить соединение` hidden

Behavior:

- diagnostics before launch is mandatory
- if precheck fails, VPN launch is stopped

### 3. Launch Blocked By Error

Examples:

- no base network
- another VPN is active
- VPN start failed

Circle:

- color: red
- text shows the normalized user-facing error

Possible texts:

- `Нет подключения к интернету`
- `Не удалось запустить VPN`
- `Активен другой VPN`

Buttons:

- show `Подключить VPN`
- hide `Проверить соединение`

### 4. VPN Starting

Circle:

- color: neutral/animated
- text: `Запуск VPN`

Buttons:

- main button disabled
- `Проверить соединение` hidden

### 5. Connected, Not Yet Manually Checked

Circle:

- color: green
- text: `VPN запущен`

Buttons:

- show `Отключить`
- show `Проверить соединение`

### 6. Connection Check Running

Circle:

- color: neutral/animated
- text: `Проверка соединения`

Buttons:

- show `Отключить`
- disable `Проверить соединение`

### 7. Connection Confirmed

Condition:

- at least one of the post-VPN test resources responded

Circle:

- color: green
- text:
  - line 1: `Соединение установлено`
  - line 2: `Пинг XX мс` if ping data exists

Buttons:

- show `Отключить`
- show `Проверить соединение`

User-facing rule:

- do not show which exact resources are reachable

### 8. Connection Failed

Condition:

- none of the post-VPN test resources responded

Circle:

- color: red
- text: `Соединение отсутствует`

Buttons:

- show `Отключить`
- show `Проверить соединение`

User-facing rule:

- do not show which exact resources failed

## Diagnostics Integration Rules

## Before VPN Start

Every VPN launch must run diagnostics before actual startup.

Flow:

1. User taps `Подключить VPN`
2. App runs pre-launch diagnostics automatically
3. If diagnostics fails, launch is stopped
4. Error is shown inside the circle
5. If diagnostics succeeds, app proceeds to start VPN

Launch-time diagnostics replaces the separate `start with full diagnostics` button on the main screen.

## After VPN Start

Manual button:

- `Проверить соединение`

Flow:

1. User taps `Проверить соединение`
2. App runs post-VPN diagnostics
3. Result is simplified for UI
4. Detailed target-level results go only to report/backend

User-facing success rule:

- if any one of the four post-VPN resources responds, show `Соединение установлено`

User-facing failure rule:

- if none of the resources respond, show `Соединение отсутствует`

## Ping Rules

Ping on the main screen must use the existing ping mechanism already present in the application.

Requirements:

- do not invent a second independent ping system for UI
- use existing ping result if available from the current app flow
- show ping only after VPN is connected and the post-VPN check has been completed

## Hidden Information

The following must not be shown on the main screen:

- exact failed resources
- exact successful resources
- raw diagnostics errors
- report JSON
- server/group management blocks
- technical routing details

This information may still be captured in diagnostics reports for backend or internal use.

## Data Requirements

### VPN State

The screen needs a stable app-level VPN state model:

- off
- precheck running
- starting
- connected
- checking
- error

### Subscription Expiration Date

Need a UI field for:

- active until date
- placeholder value before backend integration

### Diagnostics Summary

The screen needs a simplified diagnostics result:

- success if any target responded
- failure if none responded
- normalized message for launch-blocking errors

### Ping

Need access to:

- existing ping value already produced by the app
- optional absence of ping value

## Implementation Notes

- Keep the circle dimension fixed in layout and style resources
- Avoid layout jumps between states
- Do not let longer texts move surrounding UI
- Preserve a single centered visual hierarchy
- Prefer a dedicated state model for the main screen instead of deriving UI directly from scattered booleans

## Recommended UI State Model

Suggested states:

- `Disconnected`
- `PrecheckRunning`
- `LaunchError`
- `Starting`
- `ConnectedIdle`
- `CheckingConnection`
- `ConnectedVerified`
- `ConnectedNoInternet`

Each state should map to:

- circle color
- circle text
- optional ping line
- primary button label
- secondary button visibility
- control enabled/disabled state

## Open Points

- Final visual size of the circle on phone and tablet layouts
- Exact animation implementation for transient states
- Placement of subscription date relative to the circle and buttons
- Whether the menu opens as drawer, sheet, or separate screen
- Final typography and spacing system for the new main screen
