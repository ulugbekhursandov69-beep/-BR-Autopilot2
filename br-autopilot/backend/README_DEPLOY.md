# Развёртывание Backend / Relay — BR AUTOPILOT ULTIMATE

**SALAM_BRAT GAMES • Created by Улугбек Хурсандов • © 2026**

Архитектура:
`Android (BR AUTOPILOT ULTIMATE) → HTTPS/WSS Backend → OpenAI API → Backend → Android`

> Ключ `OPENAI_API_KEY` **никогда** не хранится в APK или в GitHub. Он задаётся только в переменных окружения вашего сервера.

## Переменные окружения (`.env.example`)
- `OPENAI_API_KEY` — ваш ключ OpenAI API
- `APP_BACKEND_TOKEN` — случайный длинный Bearer-токен для авторизации Android-приложения
- `RELAY_TOKEN` — Bearer-токен, который использует Android при подключении к WSS `/ws/device`\n- `RELAY_API_TOKEN` — отдельный Bearer-токен для доверенного управляющего клиента (`/api/relay/status` и `/api/relay/command`)
- `DEFAULT_MODEL` — например `gpt-4.1-mini`
- `PORT` — порт HTTP-сервера (по умолчанию `8080`)

## Вариант 1: Render / Railway / Fly.io (самый простой)
1. Создайте новый Web Service из папки `br-autopilot/backend` (Dockerfile уже готов).
2. Добавьте переменные окружения `OPENAI_API_KEY` и `APP_BACKEND_TOKEN`.
3. После деплоя получите HTTPS URL вида `https://your-service.onrender.com`.
4. В приложении BR AUTOPILOT ULTIMATE откройте вкладку **«Настр.»**:
   - Вставьте HTTPS URL backend.
   - Вставьте тот же `APP_BACKEND_TOKEN` (он сохранится в Android Keystore).
   - Нажмите **«Сохранить настройки»**.
5. Откройте вкладку **«Диагн.»** и нажмите **«Повторить полную проверку»** — пункты *Backend / Relay* и *OpenAI API* должны показать **«Работает»**.

## Вариант 2: Свой VPS + Docker + Nginx (TLS)
```bash
cd br-autopilot/backend
cp .env.example .env
# Заполните OPENAI_API_KEY и APP_BACKEND_TOKEN в .env
docker build -t br-autopilot-backend .
docker run -d --restart unless-stopped --env-file .env -p 127.0.0.1:8080:8080 br-autopilot-backend
```
Настройте Nginx reverse proxy с HTTPS-сертификатом Let's Encrypt на `127.0.0.1:8080` и поддержкой заголовков `Upgrade` / `Connection` для `/ws/device`.

## Проверка работоспособности
```bash
curl https://your-service.onrender.com/health
```
Ожидаемый ответ:
```json
{"status":"ok","service":"BR AUTOPILOT ULTIMATE Backend","openaiConfigured":true,...}
```

## Примечание
Этот backend не развёрнут автоматически и не содержит ключей. Хостинг и ключ OpenAI API принадлежат владельцу приложения.
