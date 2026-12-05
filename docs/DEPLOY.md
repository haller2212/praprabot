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

- `APP_GAME_FIRST_EVENT_START` — ISO-8601 старт первого события, например
  `2026-12-10T18:00:00Z` (обязателен на пустой БД);
- `APP_GAME_TIMEZONE` — часовой пояс отображения, например `Europe/Samara`;
- `POSTGRES_PASSWORD` — смените пароль по умолчанию;
- `TELEGRAM_ENABLED=true`, `TELEGRAM_BOT_TOKEN`, `TELEGRAM_ADMIN_IDS` — для бота.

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

Важно: v1 рассчитана на **один экземпляр** приложения. Планировщик защищён
блокировками БД, но несколько экземпляров с одним ботом одновременно
нежелательны (конфликт long polling).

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
восстановление на тестовой базе.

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
