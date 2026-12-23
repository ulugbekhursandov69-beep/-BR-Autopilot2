# BR Autopilot — Android Hands & Eyes for External AI

Нативное Android-приложение на **Kotlin + Jetpack Compose** (Android 10–15, с рекомендациями под **TECNO Spark 40 Pro / HiOS**), выполняющее роль защищённого исполнителя («глаз и рук») для внешнего ИИ (например, ChatGPT через внешний HTTPS/WSS relay-сервер).

> **Важно:** приложение не подключено напрямую к чату ChatGPT само по себе и не подменяет ИИ локальной моделью. Оно предоставляет документированный локальный API и исходящий TLS/WSS-клиент для подключения к вашему relay-серверу.

## Локальное зрение (этап 1)

В Android-приложение добавлен bundled Google ML Kit Text Recognition (Latin):
- распознавание текста выполняется на устройстве из JPEG-кадров MediaProjection;
- модель включена в APK, для OCR не нужен OPENAI_API_KEY, backend, интернет или загрузка модели при запуске;
- обработка ограничена одним кадром примерно раз в 1,5 секунды, чтобы не перегружать Helio G100;
- диагностика показывает последний реально обработанный frame ID, число текстовых блоков и ошибки.

**Ограничение:** используемая bundled-модель распознаёт Latin script и цифры, но не является русским/Cyrillic OCR. Наличие OCR не означает, что в приложении уже есть локальная LLM или полноценный локальный игровой агент. Автономный цикл принятия решений в этой версии всё ещё использует BackendAiClient; локальная LLM и независимый от backend цикл пока не реализованы. Память правил/прогресса не является обучением нейросети.

## Возможности

- **Захват экрана (`MediaProjection`)** — Foreground Service (`foregroundServiceType="mediaProjection"`), регистрация `MediaProjection.Callback` до `createVirtualDisplay()` (обязательно для Android 14/15), автоматическая переконфигурация `VirtualDisplay` при смене ориентации (портрет ↔ альбомный режим игры), JPEG-сжатие с SHA-256 хэшем для проверки изменений экрана.
- **Управление жестами (`AccessibilityService`)** — `tap`, `multi_tap`, `swipe`, `drag`, `hold`, `back`, `wait`, `sequence`. Все координаты нормализованы к диапазону `[0.0, 1.0]`.
- **Локальный защищённый API (`Ktor CIO`)** — слушает строго `127.0.0.1:8765` (REST + WebSocket `/v1/ws`), авторизация по `Authorization: Bearer <token>` с постоянным по времени сравнением (`MessageDigest.isEqual`).
- **Связь через интернет (`WSS Relay`)** — исходящее TLS-соединение `wss://` (без открытия входящих портов на телефоне), экспоненциальный backoff при переподключении, ping/pong каждые 20 секунд.
- **Защищённый цикл выполнения** — `СКРИНШОТ → ВНЕШНИЙ ИИ → КОМАНДА → ВЫПОЛНЕНИЕ → ПРОВЕРКА`, сериализация команд через `Mutex`, таймаут шага, 1 повтор при временном сбое жеста, лимит частоты, обнаружение зависания экрана, ручное подтверждение для `riskLevel: "dangerous"`, аварийная остановка в UI и в уведомлении.
- **Хранение секретов** — шифрование API-токена и relay-токена ключом AES-256-GCM внутри **Android Keystore**. Бэкап секретов отключён (`allowBackup="false"`, `backup_rules.xml`, `data_extraction_rules.xml`).
- **Расширяемая база правил Black Russia** — категории `MOVEMENT`, `VEHICLE`, `GPS_MAP`, `JOBS`, `MENUS`, `NPC_DIALOG`, `TRADING`, `QUESTS`, `OTHER`. В проекте намеренно нет выдуманных координат — добавляются только проверенные правила.

## Структура проекта

```text
br-autopilot/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/gradle-wrapper.properties
├── docs/
│   ├── API.md
│   └── CHATGPT_INTEGRATION.md
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/ ...
        │   └── java/com/brautopilot/app/
        │       ├── core/ (model, security, logging, geometry, rules)
        │       ├── service/ (capture, accessibility, loop, network)
        │       ├── ui/ (theme, MainViewModel, AutopilotScreen, components)
        │       └── util/ (DeviceCompatibility, TimeProvider)
        └── test/java/com/brautopilot/app/ (JVM unit tests)
```

## Открытие и сборка в Android Studio

1. Откройте папку `br-autopilot/` в **Android Studio** (Ladybug / Meerkat или новее) с **JDK 17** и **Android SDK 35**.
2. Дождитесь синхронизации Gradle.
3. Проверьте unit-тесты:
   ```bash
   gradle testDebugUnitTest
   ```
   *(или через Gradle Wrapper после генерации `gradlew` в Android Studio).*
4. Соберите debug APK:
   ```bash
   gradle assembleDebug
   ```
   Готовый APK появится по пути: `app/build/outputs/apk/debug/app-debug.apk`.

## Настройка на TECNO Spark 40 Pro (Android 15 / HiOS)

1. Установите APK и разрешите уведомления (`POST_NOTIFICATIONS`).
2. Откройте **Пульт → Батарея** и отключите оптимизацию батареи.
3. В настройках **HiOS** разрешите работу в фоне, отключите автозаморозку для BR Autopilot и закрепите приложение в меню недавних.
4. Нажмите **Жесты (Настр.)** и вручную включите `BR Autopilot Gestures` в Спец. возможностях.
5. Нажмите **Захват экрана** и подтвердите системный диалог `MediaProjection` (на Android 15 это требуется для каждой новой сессии захвата).
6. Для немедленной остановки в любой момент используйте красную кнопку **ЭКСТРЕННЫЙ СТОП** в приложении или кнопку **СТОП** прямо в уведомлении.

## Проверка сборки и CI

Проект проверяется в GitHub Actions. Workflow запускает Android unit-тесты и сборки Debug APK, Release APK и AAB, а также TypeScript build и Backend integration tests. Проверяйте актуальный статус, конкретный SHA и опубликованные assets во вкладке Actions/Releases репозитория.

Локальная сборка из каталога `br-autopilot/`:

```bash
gradle testDebugUnitTest assembleDebug assembleRelease bundleRelease
```

Backend проверяется отдельно из `br-autopilot/backend/`:

```bash
npm install
npm run build
npm test
```

Release APK/AAB требуют полного комплекта GitHub Secrets для подписи: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`. Без них CI собирает неподписанные Release APK/AAB; Debug APK подписывается debug-ключом и предназначен для тестовой установки. Неподписанный AAB нельзя загружать в Google Play.

## Ограничения среды

Сборка в GitHub Actions не заменяет проверку на физическом устройстве или эмуляторе. MediaProjection, AccessibilityService, Android 15/HiOS поведение, фоновые ограничения и реальное управление игрой требуют отдельного runtime-тестирования.
