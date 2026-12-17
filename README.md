[![Скачать APK](https://img.shields.io/badge/Скачать_APK-v1.0.0-2855BD?style=for-the-badge&logo=android&logoColor=white)](https://github.com/bubus1kk/SoundScape/releases/latest)

# SoundScape

**Музыка, связанная с местом**

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Supabase](https://img.shields.io/badge/Backend-Supabase-3ECF8E?logo=supabase&logoColor=white)

[Возможности](#возможности) · [Скриншоты](#скриншоты) · [Архитектура](#архитектура) · [Запуск](#запуск) · [Документация](#документация)

## О проекте

**SoundScape** — мобильное Android-приложение для исследования музыки через интерактивную карту мира. Оно объединяет музыкальный каталог, редакционные подборки городов, генерацию плейлистов с помощью ИИ, музыкальные путешествия и личный дневник.

В отличие от традиционного поиска по жанрам и исполнителям, SoundScape позволяет открывать музыку через географический контекст, атмосферу городов и собственные воспоминания. Для знакомства с музыкальными местами не обязательно путешествовать физически.

Проект создан в рамках учебной разработки в Нижегородском губернском колледже, 2026 год.

## Возможности

| Раздел | Что можно делать |
| --- | --- |
| Музыкальная карта | Исследовать города и музыкальные отметки, открывать связанные композиции, находить места поблизости. |
| Shake Discovery | Встряхнуть телефон, чтобы открыть случайное публичное музыкальное место; музыка запускается только по явной команде. |
| Музыка | Искать композиции и исполнителей, слушать музыку через встроенный плеер, управлять очередью, избранным и плейлистами. |
| ИИ-генерация | Создавать подборки по текстовому запросу, расширенным фильтрам, месту или маршруту. GigaChat выбирает из реальных кандидатов каталога. |
| Музыкальные путешествия | Объединять несколько мест в упорядоченный маршрут и связывать его с плейлистом; длительность выражается временем прослушивания, а не расстоянием. |
| Музыкальные отметки и дневник | Привязывать музыку, описания и фотографии к местам; сохранять личные события и воспоминания. |
| Аккаунт | Регистрация по электронной почте, подтверждение кодом, вход, восстановление пароля и гостевой режим. |
| Офлайн-сценарии | Локальная история и черновики, разрешённый аудиокеш; экспорт MP3 только для источников с подтверждёнными правами. |

Публичные материалы доступны гостям. Для личного контента требуется авторизация. Доступ регулируется режимами `PUBLIC`, `UNLISTED` (по действительной ссылке) и `PRIVATE`.

## Скриншоты

Реальные экраны Android-приложения.

<table>
  <tr>
    <th>Музыкальная главная</th>
    <th>Генератор плейлистов</th>
    <th>Результат генерации</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/home.png" width="230" alt="Музыкальная главная SoundScape" /></td>
    <td align="center"><img src="docs/screenshots/generation-form.png" width="230" alt="Четыре режима генерации плейлистов" /></td>
    <td align="center"><img src="docs/screenshots/generation-result.png" width="230" alt="Результат генерации музыкального путешествия" /></td>
  </tr>
  <tr>
    <th>Музыкальное путешествие</th>
    <th>Запись дневника</th>
    <th>Вход в аккаунт</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/journey.png" width="230" alt="Карта музыкального путешествия" /></td>
    <td align="center"><img src="docs/screenshots/diary.png" width="230" alt="Запись музыкального дневника" /></td>
    <td align="center"><img src="docs/screenshots/sign-in.png" width="230" alt="Экран авторизации" /></td>
  </tr>
  <tr>
    <th colspan="3">Восстановление пароля по одноразовому коду</th>
  </tr>
  <tr>
    <td colspan="3" align="center"><img src="docs/screenshots/password-recovery.png" width="230" alt="Подтверждение восстановления пароля" /></td>
  </tr>
</table>

## Технологический стек

| Подсистема | Технологии |
| --- | --- |
| Android | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Архитектура | Clean Architecture, MVVM, SOLID, Hilt, Coroutines, Flow, StateFlow |
| Локальное хранение | Room, DataStore, Media3 Cache |
| Сетевой слой | Retrofit, OkHttp, Kotlinx Serialization |
| Воспроизведение | AndroidX Media3, ExoPlayer, MediaSessionService |
| Геолокация и карта | MapLibre, MapTiler, Fused Location Provider, SensorManager, PostGIS |
| Изображения | Coil |
| Backend | Supabase Auth, PostgreSQL, PostgREST RPC, Storage, Edge Functions (TypeScript / Deno) |
| Музыка и ИИ | Audius, GigaChat |
| Контроль качества | JUnit, Android Instrumentation, Compose UI Test, Kover, Detekt, Android Lint, pgTAP, Deno, GitHub Actions |

## Архитектура

Приложение построено на принципах **Clean Architecture**, **MVVM** и **SOLID**. Domain содержит чистые Kotlin-модели, бизнес-правила и интерфейсы; Presentation и Data зависят от Domain. Конкретные реализации подключаются через Hilt.

```mermaid
flowchart LR
    P[Presentation] --> D[Domain]
    A[Data] --> D
    A --> N[Network]
    A --> R[Database]
    APP[App / Hilt] --> P
    APP --> A
    P --> DS[Design system]
```

### Структура репозитория

```text
SoundScape/
├── SoundScapeApp/
│   ├── app/                 # Навигация, DI, Media3, платформенные адаптеры
│   ├── presentation/        # Экраны, ViewModel и UI-состояния
│   └── core/
│       ├── domain/          # Бизнес-логика, модели, use cases, контракты
│       ├── data/            # Репозитории, мапперы и кеширование
│       ├── network/         # HTTP API и DTO
│       ├── database/        # Room, DAO, миграции локальной БД
│       └── designsystem/    # Темы, токены и общие UI-компоненты
├── backend/                 # OpenAPI, SQL, Edge Functions, серверные тесты
├── docs/                    # Документация, диаграммы и дизайн
└── .github/workflows/       # Автоматические проверки Android и backend
```

### Серверные интеграции

```mermaid
flowchart LR
    APP[Android] -->|HTTPS| API[Supabase Auth / REST / RPC]
    API --> DB[(PostgreSQL / PostGIS)]
    APP -->|HTTPS| EDGE[Edge Functions]
    EDGE --> DB
    EDGE --> AI[GigaChat]
    EDGE --> MUSIC[Audius API]
    APP -->|Разрешённый аудиопоток| AUDIO[Audius / CDN]
    APP -->|Тайлы карты| MAP[MapTiler]
    APP -->|Контролируемый доступ| STORAGE[Supabase Storage]
```

Клиент не подключается напрямую к PostgreSQL. Сервер проверяет сессию, видимость и права доступа через RLS. Ключи внешних сервисов хранятся на сервере. Треки `IN_APP` воспроизводятся встроенным плеером; `EXTERNAL_ONLY` открываются по проверенной внешней ссылке.

## Запуск

### Требования

- Android Studio с поддержкой Android Gradle Plugin 9.3.3.
- JDK 25 для Gradle; Gradle Wrapper 9.5.0 входит в репозиторий.
- Android SDK 37 (`platforms;android-37.0`) и Build Tools 36.0.0, как в CI проекта.
- Эмулятор или физическое устройство с Android 8.0 (API 26) и выше. Для сценариев геолокации рекомендуется устройство с Google Play Services.
- Доступ к настроенному экземпляру backend SoundScape и его Supabase publishable key. Пустой Supabase-проект не содержит необходимых таблиц, RPC, функций и контента.

### 1. Клонирование

```bash
git clone https://github.com/bubus1kk/SoundScape.git
cd SoundScape/SoundScapeApp
```

### 2. Конфигурация

Откройте каталог `SoundScapeApp` в Android Studio. В пользовательском файле `~/.gradle/gradle.properties` (Windows: `%USERPROFILE%\.gradle\gradle.properties`) добавьте:

```properties
soundscape.supabaseUrl=https://YOUR_PROJECT_REF.supabase.co
soundscape.supabasePublishableKey=sb_publishable_YOUR_KEY
soundscape.maptilerApiKey=YOUR_MAPTILER_KEY
```

Первые два параметра можно также задать в `SoundScapeApp/local.properties`. Ключ MapTiler задаётся через Gradle properties либо переменную окружения `SOUNDSCAPE_MAPTILER_API_KEY`. Для карты с онлайн-тайлами нужен действительный ключ. Supabase URL должен использовать HTTPS, а ключ — начинаться с `sb_publishable_` (проверяется при упаковке Debug APK).

Вместо Gradle properties поддерживаются переменные окружения `SOUNDSCAPE_SUPABASE_URL`, `SOUNDSCAPE_SUPABASE_PUBLISHABLE_KEY`, `SOUNDSCAPE_MAPTILER_API_KEY`.

> Используйте только клиентский publishable key. Никогда не помещайте `service_role`, ключи GigaChat/Audius и другие серверные секреты в приложение или Git. Для доступа к настроенному backend обратитесь к владельцу проекта. Самостоятельное развёртывание требует миграций, Edge Functions, настройки Auth/почты, Storage, прав и наполнения каталога.

### 3. Сборка и запуск

В Android Studio выполните **Sync Project with Gradle Files**, выберите конфигурацию `app`, устройство или эмулятор и нажмите **Run**.

Из терминала в каталоге `SoundScapeApp` (Windows PowerShell):

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:installDebug
```

Linux / macOS:

```bash
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

`installDebug` требует подключённое устройство или запущенный эмулятор. APK после сборки находится в `SoundScapeApp/app/build/outputs/apk/debug/app-debug.apk` (путь относительно корня репозитория).

## Тестирование

Из каталога `SoundScapeApp`:

```bash
# Domain и остальные основные JVM-наборы
./gradlew :core:domain:test :presentation:testDebugUnitTest :app:testDebugUnitTest

# Отчёты покрытия
./gradlew :core:domain:koverHtmlReport :presentation:koverHtmlReportDebug

# Статический анализ и Android Lint
./gradlew detekt :app:lintDebug

# Instrumentation (нужно Android-устройство/эмулятор)
./gradlew :app:connectedDebugAndroidTest
```

В Windows используйте `./gradlew.bat` вместо `./gradlew`.

В GitHub Actions выполняются отдельные проверки Android и сервера. Некоторые сквозные сценарии требуют подготовленной тестовой среды, доступных провайдеров и дополнительной конфигурации.

[Android CI](.github/workflows/soundscape-android.yml) · [Server CI](.github/workflows/soundscape-server-tests.yml) · [История запусков](https://github.com/bubus1kk/SoundScape/actions)

## Документация

| Документ | Ссылка |
| --- | --- |
| Концепция и актуальность | [01-idea.docx](docs/01-idea.docx) |
| Техническое задание | [02-tz.docx](docs/02-tz.docx) |
| Технологический стек | [03-stack.docx](docs/03-stack.docx) |
| Архитектура | [04-architecrute.docx](docs/04-architecrute.docx) |
| Дизайн-система | [05-design-system.docx](docs/05-design-system.docx) |
| Серверная часть | [08-backend.docx](docs/08-backend.docx) |
| Серверное тестирование | [11-server-testing.docx](docs/11-server-testing.docx) |
| Макеты экранов | [docs/design](docs/design/) |
| UML- и ER-диаграммы | [docs/diagrams](docs/diagrams/) |
| Спецификация HTTP API | [OpenAPI](backend/openapi.yaml) |
| Коллекция API-запросов | [Postman collection](backend/SoundScape_Production_Practice10.postman_collection.json) |
| История изменений | [CHANGELOG.md](CHANGELOG.md) |

**Figma:** [Дизайн-система и макеты SoundScape](https://www.figma.com/design/bFo6cwbGgAKd07sJ9Tt2gB/SoundScape) · [Интерактивный прототип](https://www.figma.com/design/bFo6cwbGgAKd07sJ9Tt2gB/SoundScape-%E2%80%94-Design-System-%C2%B7-Practice-05?node-id=359-4076)
