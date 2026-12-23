# Подключение внешнего ИИ к BR AUTOPILOT ULTIMATE

> **Честный статус:** приложение не подключено напрямую к текущему чату ChatGPT. Для внешнего управления нужен развёрнутый HTTPS/WSS Backend и доверенный оркестратор (например, собственный сервер или GPT Action). Сам Android-клиент не содержит ключ OpenAI.

## Архитектура

```text
[ChatGPT / доверенный оркестратор]
          │ HTTPS + RELAY_API_TOKEN
          ▼
[BR AUTOPILOT Backend]
          │ WSS /ws/device + RELAY_TOKEN
          ▼
[BR AUTOPILOT ULTIMATE на Android]
          │
          ├─ MediaProjection: кадры экрана
          └─ AccessibilityService: команды через SafetyGuard
```

Телефон устанавливает исходящее WSS-соединение и не открывает публичные входящие порты. Опасные действия должны быть подтверждены на самом устройстве; Backend не заменяет SafetyGuard.

## Маршруты Backend

| Маршрут | Авторизация | Назначение |
|---|---|---|
| `GET /health` | Нет | Состояние сервера и признак настройки OpenAI |
| `POST /api/analyze` | `APP_BACKEND_TOKEN` | Анализ кадра через серверный OpenAI API |
| `POST /api/verify` | `APP_BACKEND_TOKEN` | Приём отчёта проверки действия |
| `GET /api/relay/status` | `RELAY_API_TOKEN` | Статус подключённого Android-устройства |
| `POST /api/relay/command` | `RELAY_API_TOKEN` | Отправка команды устройству и ожидание результата |
| `WSS /ws/device` | `RELAY_TOKEN` | Защищённое соединение Android-клиента |

### Пример отправки команды

```http
POST /api/relay/command
Authorization: Bearer <RELAY_API_TOKEN>
Content-Type: application/json
```

```json
{
  "type": "get_screen"
}
```

Backend назначает идентификатор команды, отправляет её по WSS и ожидает результат с тем же `commandId`. Для `get_screen` кадр возвращается в `result.screen` (Base64). Для действий управления доступны `tap`, `multi_tap`, `swipe`, `drag`, `hold`, `back`, `wait`, `sequence` и `emergency_stop`. Проверку параметров и разрешение опасных действий выполняет Android SafetyGuard.

## Настройка

1. Разверните Backend из каталога `br-autopilot/backend`.
2. Задайте на сервере `OPENAI_API_KEY`, `APP_BACKEND_TOKEN`, `RELAY_TOKEN` и `RELAY_API_TOKEN`. Используйте разные случайные токены для Android и управляющего клиента.
3. Укажите в приложении URL Backend и `APP_BACKEND_TOKEN`; для WSS-подключения укажите `wss://<домен>/ws/device` и `RELAY_TOKEN`.
4. Подключите доверенный оркестратор к `/api/relay/status` и `/api/relay/command` с `RELAY_API_TOKEN`.

Все внешние маршруты должны быть доступны только через HTTPS/WSS. Не помещайте серверные токены в APK, репозиторий, клиентский JavaScript или логи.

## Локальная отладка Android API

Локальный API приложения работает отдельно на `127.0.0.1:8765`. Для USB/ADB:

```bash
adb forward tcp:8765 tcp:8765
curl -H "Authorization: Bearer <TOKEN_FROM_APP>" http://127.0.0.1:8765/v1/status
```

## Ограничения

- Backend не развёрнут автоматически: нужен хостинг и TLS.
- Без `OPENAI_API_KEY` маршрут `/api/analyze` возвращает HTTP 503.
- Этот Backend не предоставляет ChatGPT прямой доступ к телефону; для управления нужен доверенный оркестратор, который вызывает relay API.
