# Подключение внешнего ИИ (ChatGPT) к BR Autopilot

> **Честный статус:** само Android-приложение **не подключено напрямую к этому чату** и не содержит локальной подмены модели. ChatGPT не может сам постучаться в закрытый телефон за NAT — поэтому для работы через интернет используется безопасный **HTTPS/WSS Relay-сервер**.

## Архитектура

```text
[ChatGPT / OpenAI API / Custom GPT Action]
                 │
                 ▼ HTTPS (Bearer API key)
     [Ваш Relay-сервер (Node.js / Python)]
                 ▲
                 │ Исходящий WSS (TLS + Bearer relayToken)
        [BR Autopilot на Android]
```

Преимущества схемы:
- Телефон **не открывает** публичных портов в интернет.
- Весь трафик шифруется TLS (`wss://` / `https://`).
- Приложение автоматически переподключается при смене Wi-Fi ↔ 4G/5G.
- Любая опасная команда (`riskLevel: "dangerous"`) останавливается на экране подтверждения на самом телефоне.

## Пошаговая интеграция

### 1. Поднимите HTTPS/WSS Relay-сервер
Разверните простой бэкенд (например, на Render / Railway / Fly.io / своём VPS за Nginx с Let's Encrypt), который:
1. Принимает WebSocket-соединение от телефона на `wss://your-domain.com/device` и проверяет `Authorization: Bearer <RELAY_TOKEN>`.
2. Хранит последний `status` и отвечает на запросы ИИ:
   - `GET /ai/status` → отправляет `{"type":"get_status"}` в WebSocket и возвращает ответ.
   - `GET /ai/screen` → отправляет `{"type":"get_screen"}` в WebSocket и возвращает JPEG/Base64.
   - `POST /ai/command` → пробрасывает `AgentCommand` в WebSocket и ждёт `RelayEnvelope.result` с тем же `commandId`.
3. Требует отдельный секретный ключ `AI_BRIDGE_TOKEN` для обращений со стороны ИИ/скрипта.

### 2. Настройте BR Autopilot на телефоне
1. Откройте вкладку **Связь**.
2. Введите:
   - **WSS адрес**: `wss://your-domain.com/device`
   - **Bearer-токен relay**: `<RELAY_TOKEN>`
3. Нажмите **Подключить** — статус должен измениться на `CONNECTED_RELAY`.

### 3. Подключите мозг ИИ
- **Вариант А (рекомендуемый для автономного цикла):** скрипт-оркестратор (Python/Node.js) на вашем сервере вызывает OpenAI Responses / Chat Completions API с vision-моделью:
  1. Запрашивает `get_screen`.
  2. Передаёт скриншот + цель + проверенные правила из `/v1/rules` в модель.
  3. Получает строго одну JSON-команду (`tap`, `swipe`, `hold`, `back`, `wait`).
  4. Отправляет команду в `POST /ai/command`.
  5. Проверяет `screenChanged` и повторяет цикл с лимитом шагов и времени.
- **Вариант Б (Custom GPT Actions):** опишите `/ai/status`, `/ai/screen`, `/ai/command` в OpenAPI-схеме вашего GPT Action с Bearer-аутентификацией.

### 4. Локальная отладка без интернета (USB / ADB)
Если нужно проверить локальный API с ПК напрямую по кабелю:
```bash
adb forward tcp:8765 tcp:8765
curl -H "Authorization: Bearer <TOKEN_FROM_APP>" http://127.0.0.1:8765/v1/status
```
В этом случае в интернет ничего не выставляется.
