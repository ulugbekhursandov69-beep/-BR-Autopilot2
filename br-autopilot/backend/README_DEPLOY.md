# Развёртывание Backend / Relay — BR AUTOPILOT ULTIMATE

**SALAM_BRAT GAMES • Created by Улугбек Хурсандов • © 2026**

Backend обеспечивает HTTPS API, OpenAI Vision proxy и WSS-командный relay для Android.

> `OPENAI_API_KEY` хранится только в переменных окружения сервера. Не добавляйте реальные ключи и токены в GitHub, APK или логи.

## Переменные окружения

Скопируйте `.env.example` и задайте:

- `OPENAI_API_KEY` — ключ OpenAI API (необходим для `POST /api/analyze`).
- `APP_BACKEND_TOKEN` — Bearer-токен Android-клиента для `/api/analyze` и `/api/verify`.
- `RELAY_TOKEN` — Bearer-токен, которым Android авторизуется на WSS `/ws/device`.
- `RELAY_API_TOKEN` — отдельный Bearer-токен доверенного оркестратора для `/api/relay/status` и `/api/relay/command`.
- `PORT` — HTTP-порт (по умолчанию 8080).
- `DEFAULT_MODEL`, `ALLOWED_MODELS`, `RATE_LIMIT_PER_MIN`, `MAX_BODY_MB` — настройки модели и лимитов.

Используйте разные длинные случайные токены для `APP_BACKEND_TOKEN`, `RELAY_TOKEN` и `RELAY_API_TOKEN`.

## Развёртывание на VPS с Docker и Nginx

```bash
cd br-autopilot/backend
cp .env.example .env
# Заполните четыре секрета в .env
docker build -t br-autopilot-backend .
docker run -d --restart unless-stopped --env-file .env \
  -p 127.0.0.1:8080:8080 br-autopilot-backend
```

Настройте Nginx reverse proxy с HTTPS-сертификатом Let's Encrypt на `127.0.0.1:8080`. Для `/ws/device` включите WebSocket Upgrade/Connection headers. Не выставляйте порт Backend напрямую в интернет без TLS.

## Развёртывание на Render / Railway / Fly.io

Создайте Web Service из каталога `br-autopilot/backend`, используйте Dockerfile и задайте перечисленные выше переменные окружения в панели хостинга. После деплоя используйте HTTPS URL сервиса и WSS URL `wss://<домен>/ws/device`.

## Проверка

```bash
curl https://<домен>/health
```

Для relay API используйте заголовок `Authorization: Bearer <RELAY_API_TOKEN>`:

```bash
curl -H "Authorization: Bearer <RELAY_API_TOKEN>" \
  https://<домен>/api/relay/status
```

Android подключается к `wss://<домен>/ws/device` с `RELAY_TOKEN`. Команды, отправленные на `POST /api/relay/command`, ожидают коррелированный ответ устройства (таймаут 30 секунд).

## Проверки перед развёртыванием

```bash
npm install
npm run build
npm test
```

Backend integration tests проверяют health, авторизацию, отсутствие OpenAI-ключа, WSS-аутентификацию и передачу команды с возвратом результата.

## Важно

Backend не развёрнут автоматически и не содержит секретов. Без хостинга, TLS и настроенных переменных окружения удалённый ИИ и WSS relay работать не будут.
