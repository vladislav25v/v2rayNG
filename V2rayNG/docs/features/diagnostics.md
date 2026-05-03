# Diagnostics

## Current Model

Diagnostics is exposed through a dedicated `Диагностика` drawer item.

The screen contains:

- `Проверить соединение`
- `Скопировать отчет`
- `Отправить отчет`
- result list for target resources

`Отправить отчет` is currently a stub.

## Flow

When the user starts diagnostics:

1. If VPN is already running, the app performs post-VPN checks.
2. If VPN is not running, the app temporarily starts VPN, runs diagnostics, then stops VPN after completion.
3. After VPN is available, the app also runs `Real delay config`.

If VPN was already active before diagnostics, it remains active.

If VPN was started only for diagnostics, it is stopped after the run finishes.

## Results

The screen shows separate results for:

- YouTube
- Instagram
- Telegram
- WhatsApp
- Real delay config

Each resource shows:

- availability
- short failure reason
- failure stage when available

## Error Mapping

Short reasons shown to the user:

- `Нет интернета`
- `Не отвечает DNS`
- `Не отвечает сервер`
- `Ошибка TLS`
- `Ошибка HTTP`
- `Таймаут`
- `Ресурс недоступен`

Stage details:

- `Этап: DNS`
- `Этап: TCP`
- `Этап: TLS`
- `Этап: HTTP`

## Reports

The latest diagnostics report is stored through `DiagnosticsReportStore`.

Screen actions:

- `Скопировать отчет` copies the latest saved report to clipboard
- `Отправить отчет` is kept as a placeholder for later backend integration

## Main Code Paths

- `app/src/main/java/com/v2ray/ang/ui/DiagnosticsActivity.kt`
- `app/src/main/java/com/v2ray/ang/viewmodel/DiagnosticsViewModel.kt`
- `app/src/main/java/com/v2ray/ang/diagnostics/DiagnosticsOrchestrator.kt`
- `app/src/main/java/com/v2ray/ang/diagnostics/DiagnosticsResourceChecker.kt`
- `app/src/main/java/com/v2ray/ang/diagnostics/DiagnosticsReportStore.kt`
