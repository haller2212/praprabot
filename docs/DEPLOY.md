# Развёртывание на Linux VPS

Приложение и PostgreSQL запускаются через Docker Compose. Telegram работает
через long polling, поэтому публичный HTTPS и домен не требуются.

## 1. Подготовка сервера

```bash
sudo apt update && sudo apt install -y docker.io docker-compose-plugin git
sudo systemctl enable --now docker
```

Рекомендуется: 2 vCPU, 2 ГБ RAM, 20 ГБ диска. Открывать наружу нужно только
SSH; порт приложения (по умолчанию 8080) можно не публиковать, если он не нужен.

## 2. Получение кода и настройка

```bash
git clone <repository-url> praprabot
cd praprabot
cp .env.example .env
```

Заполните `.env`:

- `APP_GAME_FIRST_EVENT_START` — ISO-8601 старт первого события; для цикла
  **26.12.2026 00:00 МСК** это `2026-12-25T21:00:00Z` (обязателен на пустой БД);
- `APP_GAME_TIMEZONE=Europe/Moscow` — часовой пояс отображения;
- `POSTGRES_PASSWORD` — смените пароль по умолчанию;
- `TELEGRAM_ENABLED=true`, `TELEGRAM_BOT_TOKEN` — для бота;
- `TELEGRAM_OWNER_ID` — Telegram ID владельца (он же суперадминистратор);
- `TELEGRAM_ADMIN_IDS` — ID администраторов через запятую (роль `ADMIN`);
- при необходимости `APP_MATCHING_*` — веса алгоритма подбора (см.
  [MATCHING_V2.md](v2/MATCHING_V2.md)).

Секреты хранятся только в `.env`; файл исключён из Git.

## 3. Запуск

```bash
docker compose up -d --build
docker compose ps
docker compose logs -f app
```

Проверка:

```bash
curl -fsS http://localhost:8080/actuator/health
# {"status":"UP"}
```

Схема БД накатывается Flyway при старте. Первое событие создаётся из
`APP_GAME_FIRST_EVENT_START`; далее события идут цепочкой по 14 суток.

## 4. Эксплуатация

Обновление версии:

```bash
git pull
docker compose up -d --build
```

Логи и состояние:

```bash
docker compose logs --tail=200 app
docker compose exec postgres pg_isready -U praprabot
docker compose exec app sh -c 'echo ok'
```

Остановка без удаления данных:

```bash
docker compose down
```

Полное удаление вместе с базой (необратимо):

```bash
docker compose down -v
```

Важно: версия 2.0 рассчитана на **один экземпляр** приложения. Планировщик
защищён блокировками БД, но несколько экземпляров с одним ботом одновременно
нежелательны (конфликт long polling).

### Обновление с v1

Миграция V4 пересоздаёт таблицы участия, предпочтений и пар под реальных
участников. Старые тестовые данные v1 не переносятся. Перед обновлением
сделайте резервную копию; для тестового стенда проще пересоздать базу:

```bash
docker compose down -v
docker compose up -d --build
```

После запуска владелец и администраторы создаются из `TELEGRAM_OWNER_ID` и
`TELEGRAM_ADMIN_IDS`. Участники заново добавляются через мастера в боте.

## 5. Резервное копирование

Ежедневный дамп:

```bash
mkdir -p backups
docker compose exec -T postgres \
  pg_dump -U praprabot -d praprabot -Fc > "backups/praprabot-$(date +%F).dump"
```

Восстановление:

```bash
docker compose stop app
docker compose exec -T postgres \
  pg_restore -U praprabot -d praprabot --clean --if-exists < backups/praprabot-2026-12-10.dump
docker compose start app
```

Храните дампы вне сервера (например, в объектном хранилище) и проверяйте
восстановление на тестовой базе. Помните: удалённые через бота данные могут
оставаться в старых резервных копиях; срок их хранения задаётся политикой
эксплуатации. Автоматической очистки дампов и технических журналов в v2.0 нет.

## 6. Обновление секретов

После смены `TELEGRAM_BOT_TOKEN` или пароля БД:

```bash
docker compose up -d --force-recreate app
```

Если менялся пароль PostgreSQL, обновите `POSTGRES_PASSWORD` и `DB_PASSWORD`
согласованно: пароль уже созданной базы сам не изменится, потребуется
`ALTER USER` или пересоздание тома.

## 7. Диагностика

- Приложение не стартует: проверьте `docker compose logs app`; типичная причина —
  пустой `APP_GAME_FIRST_EVENT_START` на пустой БД.
- Бот молчит: проверьте `TELEGRAM_ENABLED`, токен и логи на ошибки getUpdates.
- Нет уведомлений: проверьте `app.telegram.enabled`, записи `outbox_messages`
  со статусом `PENDING/FAILED` и алерты администратору.
- Часовой пояс: все timestamp хранятся в UTC, отображение — в
  `APP_GAME_TIMEZONE`.

## 8. Первый цикл и приёмка

- Старт первого условия: **суббота 26.12.2026 00:00 МСК**.
- Регистрация: 18.12.2026 20:00 — 25.12.2026 20:00 МСК.
- Проверка: [ACCEPTANCE.md](ACCEPTANCE.md), правила данных — [v2/PRIVACY.md](v2/PRIVACY.md),
  администрирование — [v2/ADMIN.md](v2/ADMIN.md).
