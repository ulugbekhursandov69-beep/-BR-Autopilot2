# BR Autopilot API Documentation (v1)

Локальный сервер слушает **строго loopback**: `http://127.0.0.1:8765` (REST) и `ws://127.0.0.1:8765/v1/ws` (WebSocket).  
Для доступа через интернет используется **исходящий WSS-клиент** приложения, подключающийся к вашему relay-серверу (`wss://...`).

## Аутентификация

Все эндпоинты `/v1/*` требуют заголовок:

```http
Authorization: Bearer <TOKEN_FROM_APP>
```

Токен генерируется криптографически стойким генератором (`bra_...`) и хранится в зашифрованном виде через Android Keystore (AES-256-GCM).

## Координаты

Все координаты передаются в **нормализованном формате `[0.0, 1.0]`**:
- `(0.0, 0.0)` — левый верхний угол.
- `(0.5, 0.5)` — центр экрана.
- `(1.0, 1.0)` — правый нижний угол.

---

## REST-эндпоинты

### `GET /health` (без авторизации)
Проверка доступности локального сервиса.

```json
{ "ok": true, "service": "br-autopilot", "bind": "127.0.0.1" }
```

### `GET /v1/status`
Возвращает текущее состояние подсистем, разрешение экрана, поворот, ID последнего кадра, фазу цикла и счётчики.

```json
{
  "captureActive": true,
  "accessibilityConnected": true,
  "screenWidth": 2400,
  "screenHeight": 1080,
  "rotationDegrees": 90,
  "lastFrameId": 42,
  "lastFrameAtMs": 1760000000000,
  "localServerRunning": true,
  "localBindAddress": "127.0.0.1",
  "localPort": 8765,
  "relayState": "LISTENING_LOCAL",
  "relayUrlConfigured": false,
  "loopPhase": "AWAITING_AI",
  "emergencyStopped": false,
  "totalCommandsExecuted": 5,
  "totalErrors": 0,
  "activeStepTimeoutMs": 12000
}
```

### `GET /v1/screen`
Возвращает актуальный скриншот в JSON (`imageBase64`, `width`, `height`, `sha256`, `frameId`).

### `GET /v1/screen.jpg`
Возвращает «сырой» JPEG с метаданными в заголовках `X-Frame-Id`, `X-Screen-Width`, `X-Screen-Height`, `X-Frame-Sha256`.

### `POST /v1/command`
Отправляет команду на выполнение.

#### Примеры команд

**tap(x, y)**
```json
{ "id": "cmd-1", "type": "tap", "x": 0.5, "y": 0.5, "expectedChange": true }
```

**multi_tap(x, y, count, intervalMs)**
```json
{ "id": "cmd-2", "type": "multi_tap", "x": 0.5, "y": 0.5, "count": 2, "intervalMs": 120 }
```

**swipe(x1, y1, x2, y2, durationMs)**
```json
{ "id": "cmd-3", "type": "swipe", "x1": 0.2, "y1": 0.7, "x2": 0.2, "y2": 0.3, "durationMs": 350 }
```

**hold(x, y, durationMs)**
```json
{ "id": "cmd-4", "type": "hold", "x": 0.8, "y": 0.8, "durationMs": 800 }
```

**drag(x1, y1, x2, y2, holdBeforeDragMs, durationMs)**
```json
{ "id": "cmd-9", "type": "drag", "x1": 0.2, "y1": 0.7, "x2": 0.8, "y2": 0.3, "holdBeforeDragMs": 260, "durationMs": 550 }
```

**sequence(steps)** — до 20 последовательных шагов; вложенные sequence и управляющие команды внутри sequence запрещены.
```json
{
  "id": "cmd-10",
  "type": "sequence",
  "steps": [
    { "id": "step-1", "type": "tap", "x": 0.5, "y": 0.5 },
    { "id": "step-2", "type": "wait", "durationMs": 500 }
  ]
}
```

**back()**
```json
{ "id": "cmd-5", "type": "back" }
```

**wait(durationMs)**
```json
{ "id": "cmd-6", "type": "wait", "durationMs": 1000 }
```

**get_screen() / get_status()**
```json
{ "id": "cmd-7", "type": "get_screen" }
```

**Опасное действие (требует ручного подтверждения в приложении)**
```json
{
  "id": "cmd-8",
  "type": "tap",
  "x": 0.6,
  "y": 0.7,
  "riskLevel": "dangerous",
  "note": "Подтверждение покупки"
}
```
Ответ: HTTP `202 Accepted` со статусом `"needs_confirmation"` до ручного одобрения пользователем.

#### Формат ответа `CommandResult`
```json
{
  "commandId": "cmd-1",
  "type": "tap",
  "status": "ok",
  "message": "Действие выполнено, изменение экрана подтверждено.",
  "executedAtMs": 1760000001000,
  "durationMs": 420,
  "pixelX": 1200.0,
  "pixelY": 540.0,
  "screenChanged": true,
  "statusSnapshot": { "..." : "..." }
}
```

### `POST /v1/emergency-stop`
Немедленно активирует аварийную остановку и блокирует все изменяющие команды до ручного сброса в приложении.

### `GET /v1/logs?limit=50`
Возвращает журнал команд, ошибок и системных событий.

### `GET /v1/rules` и `POST /v1/rules`
Чтение и сохранение проверенных правил Black Russia (координаты проверяются на `[0.0, 1.0]`).

---

## WebSocket API (`WS /v1/ws` и исходящий WSS Relay)

Входящие сообщения от сервера к приложению: `AgentCommand` или `RelayEnvelope { "event": "command", "command": { ... } }`.  
Исходящие сообщения от приложения: `RelayEnvelope { "event": "status" | "result", "result": ..., "status": ..., "timestampMs": ... }`.

Коды статусов `CommandStatus`: `ok`, `error`, `rejected`, `needs_confirmation`, `timeout`, `emergency_stopped`.
