[![CI](https://github.com/haller2212/praprabot/actions/workflows/ci.yml/badge.svg)](https://github.com/haller2212/praprabot/actions/workflows/ci.yml)

# Telegram-бот «Тайная дружба»

Автоматически организует повторяющиеся двухнедельные события «Тайная дружба»:
регистрация, предпочтения, подбор пар, подтверждение участия и повторное
распределение после отказов.

Требования: [ТЗ v1.0](docs/TZ_clean.md). План этапов: [ROADMAP.md](docs/ROADMAP.md).
Принятые решения: [DECISIONS.md](docs/DECISIONS.md). Деплой: [DEPLOY.md](docs/DEPLOY.md).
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
   `2026-12-10T18:00:00Z`) — это старт первого события. Для реального бота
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
| `APP_GAME_EARLY_MATCHING_ENABLED` | Досрочный подбор после сбора всех предпочтений | `false` |
| `APP_SCHEDULER_TICK_INTERVAL_MS` | Период проверки этапов, мс | `20000` |
| `APP_PORT` | Порт приложения в docker compose | `8080` |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | Подключение к PostgreSQL | localhost / praprabot |
| `TELEGRAM_ENABLED` | Включить интеграцию с Telegram | `false` |
| `TELEGRAM_BOT_TOKEN` | Токен бота | — |
| `TELEGRAM_API_URL` | Базовый URL Bot API | `https://api.telegram.org` |
| `TELEGRAM_POLLING_ENABLED` | Включить long polling | `true` |
| `TELEGRAM_POLL_INTERVAL_MS` | Пауза между getUpdates, мс | `1000` |
| `TELEGRAM_ADMIN_IDS` | ID администраторов через запятую | — |

Секреты хранятся только в переменных окружения; `.env` исключён из Git.

## Структура проекта

```
src/main/java/seraphim/dev/praprabot/
├── common/       конфигурация, время, доменные исключения
├── user/         профили пользователей Telegram
├── event/        события, расписание, этапы, идемпотентность задач
├── registration/ регистрация и участие
├── preference/   предпочтения участников
├── pair/         пары, подтверждения, жёсткие запреты
├── matching/     алгоритм подбора, сохранение пар и повторный подбор
├── confirmation/ подтверждение, отказы, жёсткие запреты
├── notification/ outbox: надёжная отправка с ретраями
├── telegram/     интеграция с Bot API и идемпотентность updates (этап M7)
├── admin/        административные команды (этап M8)
└── scheduler/    периодические задачи (этап M6)
```

Бизнес-логика не зависит от Telegram API: обработчики команд будут вызывать
сервисы, а сервисы — работать с репозиториями и доменными объектами.

## Текущий прогресс

- **M0–M3** — каркас, схема БД, жизненный цикл событий, регистрация и
  предпочтения.
- **M4** — точный алгоритм подбора пар (Blossom V) с лексикографической
  оптимизацией и тестами, включая сравнение с полным перебором.
- **M5** — подтверждение обоими участниками, отказ с роспуском пары, взаимные
  жёсткие запреты, мгновенный повторный подбор свободных и закрытие окна на
  отметке 48 часов с приоритетами.
- **M6** — планировщик временных этапов с блокировкой события, идемпотентные
  задачи и outbox с ретраями и переходом в `FAILED`.
- **M7** — Telegram Bot API: long polling, идемпотентность по `update_id`,
  команды и кнопки, предпочтения, подтверждение/отказ, список участников,
  уведомления через outbox, тексты в `messages.properties`.
- **M8** — админ-панель: состояние события, участники, пары, статистика,
  история, аварийная отмена и алерты о критических сбоях.
- **M9** — Dockerfile, docker compose с приложением, инструкция по деплою и
  приёмочный чек-лист по ТЗ §16.

## Команды и кнопки

- `/start` — знакомство и главное меню.
- `/menu` — главное меню, `/help` — краткая справка.
- Кнопки: «Записаться», «Отменить регистрацию», «Мои предпочтения»,
  «Моя пара», «Список участников».
- Предпочтения: у каждого участника две кнопки — добавить в желаемые или
  нежелательные; выбор сохраняется сразу, лимиты берутся из конфигурации.
- При назначении пары оба участника получают сообщение с кнопками
  «Подтвердить» и «Отказаться».
- Администратор (`TELEGRAM_ADMIN_IDS`): `/admin` → состояние, участники, пары,
  статистика, история и аварийная отмена события. Критические сбои фоновых
  задач отправляются администратору.

## Правила игры (кратко)

- Событие длится ровно 14 суток; следующее начинается сразу после предыдущего.
- Регистрация открывается за 72 часа до старта и закрывается в момент старта.
- Первые 24 часа — предпочтения, затем первичный подбор.
- До 48 часов — подтверждение пар и повторный подбор свободных участников.
- После 48 часов подбор закрыт, неподтверждённые пары распускаются, оставшиеся
  без пары получают приоритет на следующее событие.

## Лицензия

Проект распространяется по лицензии MIT — см. [LICENSE](LICENSE).
