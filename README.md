[![CI](https://github.com/haller2212/praprabot/actions/workflows/ci.yml/badge.svg)](https://github.com/haller2212/praprabot/actions/workflows/ci.yml)

# Telegram-бот «Молитвенные Друзья»

Telegram-бот для организации молитвенных пар в церковном сообществе. Версия 2.0:
регистрация, предпочтения, подбор пар, подтверждение участия и повторное
распределение после отказов.

Требования: [ТЗ v2.0](docs/v2/TZ_Molitvennye_Druzya_v2.0.pdf) (текст: [TXT](docs/v2/TZ_Molitvennye_Druzya_v2.0.txt)), [ТЗ v1.0](docs/TZ_clean.md). План этапов: [ROADMAP_V2.md](docs/v2/ROADMAP_V2.md).
Подбор: [MATCHING_V2.md](docs/v2/MATCHING_V2.md). Деплой: [DEPLOY.md](docs/DEPLOY.md).
Приёмка: [ACCEPTANCE.md](docs/ACCEPTANCE.md).

## Стек

- Java 21, Spring Boot 3.5.16, Maven
- PostgreSQL 16, Spring Data JPA / Hibernate, Flyway
- Telegram Bot API (long polling) через Spring `RestClient`
- JUnit 5, Mockito, Testcontainers, Docker Compose

## Быстрый старт

```bash
git clone https://github.com/haller2212/praprabot.git
cd praprabot
```

1. Скопируйте конфигурацию и заполните значения:

   ```bash
   cp .env.example .env
   ```

   Обязательно задайте `APP_GAME_FIRST_EVENT_START` (ISO-8601, например
   `2026-12-25T21:00:00Z` для старта 26.12.2026 00:00 МСК) — это старт первого события. Для реального бота
   включите `TELEGRAM_ENABLED=true` и укажите `TELEGRAM_BOT_TOKEN`,
   `TELEGRAM_ADMIN_IDS`.

2. Поднимите PostgreSQL:

   ```bash
   docker compose up -d postgres
   ```

3. Загрузите переменные окружения и запустите приложение:

   ```bash
   set -a && source .env && set +a
   ./mvnw spring-boot:run
   ```

4. Проверка: <http://localhost:8080/actuator/health> → `{"status":"UP"}`.

Всё вместе в Docker (приложение + PostgreSQL):

```bash
cp .env.example .env   # заполнить APP_GAME_FIRST_EVENT_START и Telegram
docker compose up -d --build
docker compose logs -f app
```

Подробнее: [docs/DEPLOY.md](docs/DEPLOY.md).

Схема БД накатывается Flyway при старте; Hibernate работает в режиме
`validate` и не меняет схему самостоятельно.

## Сборка и тесты

```bash
./mvnw verify                 # unit-тесты и сборка, Docker не нужен
./mvnw verify -Pintegration   # + интеграционные тесты на PostgreSQL (Testcontainers)
```

Интеграционные тесты (`*IntegrationTest`) вынесены в профиль `integration` и
автоматически пропускаются, если Docker-демон недоступен. Если Docker Hub
недоступен и Testcontainers не может скачать служебный образ Ryuk, разрешено
запустить без него:

```bash
TESTCONTAINERS_RYUK_DISABLED=true ./mvnw verify -Pintegration
```

## Конфигурация

| Переменная | Назначение | По умолчанию |
|------------|-----------|--------------|
| `APP_GAME_FIRST_EVENT_START` | Старт первого события (ISO-8601 instant) | — (обязателен на пустой БД) |
| `APP_GAME_TIMEZONE` | Зона отображения дат | `Europe/Moscow` |
| `APP_GAME_MAX_POSITIVE_PREFERENCES` | Лимит положительных предпочтений | `3` |
| `APP_GAME_MAX_NEGATIVE_PREFERENCES` | Лимит отрицательных предпочтений | `3` |
| `APP_SCHEDULER_TICK_INTERVAL_MS` | Период проверки этапов, мс | `20000` |
| `APP_PORT` | Порт приложения в docker compose | `8080` |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | Подключение к PostgreSQL | localhost / praprabot |
| `TELEGRAM_ENABLED` | Включить интеграцию с Telegram | `false` |
| `TELEGRAM_BOT_TOKEN` | Токен бота | — |
| `TELEGRAM_API_URL` | Базовый URL Bot API | `https://api.telegram.org` |
| `TELEGRAM_POLLING_ENABLED` | Включить long polling | `true` |
| `TELEGRAM_POLL_INTERVAL_MS` | Пауза между getUpdates, мс | `1000` |
| `TELEGRAM_ADMIN_IDS` | ID администраторов через запятую | — |
| `TELEGRAM_OWNER_ID` | Telegram ID владельца (он же суперадминистратор) | — |

Секреты хранятся только в переменных окружения; `.env` исключён из Git.
Первый цикл — **26.12.2026 00:00 МСК** (`APP_GAME_FIRST_EVENT_START=2026-12-25T21:00:00Z`).
Перед запуском после обновления с v1 пересоздайте тестовую БД; подробности —
в [DEPLOY.md](docs/DEPLOY.md).

## Структура проекта

```
src/main/java/seraphim/dev/praprabot/
├── common/       конфигурация, время, доменные исключения
├── user/         профили пользователей Telegram
├── event/        события, расписание, этапы, идемпотентность задач
├── participant/  реальные участники, представители, мастер ввода
├── region/       регионы и их справочник
├── registration/ регистрация и участие
├── preference/   tri-state предпочтения
├── listing/      персональные нумерованные списки и версии
├── pair/         пары и подтверждения
├── matching/     алгоритм подбора v2 (регионы, история, приоритеты)
├── confirmation/ подтверждение, отказы, отказ от участия
├── notification/ outbox: надёжная отправка с ретраями
├── report/       обращения, жалобы, вопросы и отзывы
├── audit/        журнал действий
├── telegram/     интеграция с Bot API, мастера и идемпотентность updates
├── admin/        роли, админ-панель и управление
└── scheduler/    периодические задачи
```

Бизнес-логика не зависит от Telegram API: обработчики команд будут вызывать
сервисы, а сервисы — работать с репозиториями и доменными объектами.

## Текущий прогресс

Миграция на ТЗ v2.0 выполнена по этапам:

- [x] участники и представители, мастер добавления, проверка дублей;
- [x] календарь v2, регистрация, версионируемые персональные списки;
- [x] tri-state предпочтения, отказ от участия, обновление списков;
- [x] подбор v2: регионы, взаимные/односторонние предпочтения, история,
  новички/опытные, приоритеты ожидания и отказов;
- [x] обращения, жалобы, вопросы, отзывы, ответы администратора и аудит;
- [x] роли владельца/суперадминистратора/администратора, регионы, поиск и
  редактирование участников, ручные пары, предупреждения;
- [x] удаление после трёх пропусков, самостоятельное и отложенное удаление;
- [x] обезличивание данных, аудит удалений, документация PRIVACY.md;
- [x] финальная приёмка, обновление DEPLOY.md/ACCEPTANCE.md, проверка на чистой БД.

Подробности — в [ROADMAP_V2.md](docs/v2/ROADMAP_V2.md), правила данных — в [PRIVACY.md](docs/v2/PRIVACY.md).

## Команды и кнопки

- `/start` — знакомство и главное меню, `/menu` — меню, `/help` — справка.
- «Мои участники» / «Добавить участника» — несколько реальных участников на
  один Telegram-аккаунт, включая представителя.
- «Записаться на событие» сначала показывает даты и кнопки подтверждения;
  регистрация создаётся только после подтверждения.
- «Мои предпочтения» — кнопки «Хочу / Всё равно / Не хочу» и отказ от
  указания предпочтений.
- «Моя пара» — подтверждение или отказ; после взаимного согласия партнёры
  получают контакт друг друга.
- «Отказаться от участия» — доступно до субботы 15:00, с подтверждением.
- «Сообщить администратору» — отзыв, вопрос, жалоба или техническая проблема.

### Администрирование

Администраторы определяются по роли в БД; владелец задаётся `TELEGRAM_OWNER_ID`,
администраторы из `TELEGRAM_ADMIN_IDS` получают роль `ADMIN`.

- `/admin` — панель: состояние, участники, пары, статистика, история, обращения,
  регионы, аудит, администраторы.
- `/reports` — последние обращения; `/report_take <id>`,
  `/report_answer <id> <текст>`, `/report_close <id>`.
- `/admins`, `/grant <telegramId> <ADMIN|SUPERADMIN>`, `/revoke <telegramId>` —
  только владелец.
- `/regions`, `/region_add <название>`, `/region_rename <id> <название>`,
  `/region_off <id>` — владелец и суперадминистратор.
- `/find <запрос>`, `/show <participantId>`, `/set_contact`,
  `/set_region`, `/set_cross` — поиск и редактирование участников.
- `/pair <participantId1> <participantId2>`, `/unpair <pairId>` — ручные пары.
- `/warn <participantId> <текст>`, `/event_cross <eventId> <on|off>`.
- `/audit` — журнал действий (владелец и суперадминистратор).

Подробнее: [docs/v2/ADMIN.md](docs/v2/ADMIN.md).

## Правила игры (кратко)

- Условие длится 14 суток, старт — в субботу 00:00 МСК, следующее начинается
  сразу после предыдущего.
- Регистрация — с пятницы 20:00 за неделю до старта до пятницы 20:00 перед
  стартом.
- Пятница 20:00 — суббота 15:00: персональные списки, предпочтения, отказ от
  участия.
- Суббота 15:00 — первое распределение; суббота 20:00 и воскресенье 11:00 —
  раунды подбора оставшихся без пары; после 11:00 новые предложения не
  формируются.
- Воскресенье 15:00 — окончательный срок подтверждения; неподтверждённые пары
  распускаются.
- Учитываются регион, взаимные и односторонние предпочтения, история пар,
  новички/опытные и приоритеты; подробности — в MATCHING_V2.md.

## Лицензия

Проект распространяется по лицензии MIT — см. [LICENSE](LICENSE).
