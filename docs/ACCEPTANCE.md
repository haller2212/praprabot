# Приёмка v1.0 по ТЗ §16

Проверка выполнена на коммите с M8; PostgreSQL 16, Java 21. Автоматические
тесты запускаются командами:

```bash
./mvnw verify                  # 79 unit-тестов
./mvnw verify -Pintegration    # + 20 интеграционных тестов на PostgreSQL
```

Для окружений без доступа к Docker Hub:

```bash
TESTCONTAINERS_RYUK_DISABLED=true ./mvnw verify -Pintegration
```

## Критерии готовности

| Критерий ТЗ §16 | Реализация | Проверка |
|---|---|---|
| Пользователь начинает работу с ботом и регистрируется | `/start`, кнопка «Записаться», `RegistrationService` | `TelegramUpdateHandlerTest`, `RegistrationServiceTest`, `PersistenceIntegrationTest` |
| Повторная регистрация не создаёт дубликат; отмена доступна до старта | идемпотентная запись, отмена в открытом окне, уникальный индекс | `RegistrationServiceTest`, схема БД |
| В первый день участники получают список и задают предпочтения | `EVENT_STARTED`-уведомление, экран предпочтений с сохранением по кнопке | `TelegramUpdateHandlerTest`, `PreferenceServiceTest`, `LifecycleIntegrationTest` |
| Алгоритм формирует пары с приоритетами и запретами | Blossom V, лексикографические веса, `pair_restrictions` | `MatchingSolverTest` (включая сравнение с перебором), `ConfirmationIntegrationTest` |
| Участник видит только свою пару | экран «Моя пара», `PairViewService`, уведомления только своим получателям | `TelegramUpdateHandlerTest`, ручная проверка приватности |
| Пара подтверждается только обоими | `pair_confirmations`, `ConfirmationService.confirm` | `ConfirmationServiceTest`, `ConfirmationIntegrationTest` |
| Отказ распускает пару, создаёт запрет и запускает повторный подбор | `decline`, `PairRestriction`, `rematchFreeParticipants` | `ConfirmationServiceTest`, `ConfirmationIntegrationTest` |
| На третий день подбор закрыт, пары распущены, оставшиеся с приоритетом | `closeConfirmationWindow`, `start_at + 48 ч` | `ConfirmationServiceTest`, `ConfirmationIntegrationTest` |
| Следующее событие и регистрация запускаются автоматически | `EventScheduleService`, `EventLifecycleProcessor`, `GameScheduler` | `EventScheduleServiceTest`, `LifecycleIntegrationTest` |
| После рестарта данные и этапы восстанавливаются | timestamp в БД, `event_stage_executions`, offset из `processed_updates`, outbox | `LifecycleIntegrationTest`, `OutboxIntegrationTest`, `TelegramPollerTest` |
| Администратор видит состояние и получает алерт о сбое | `/admin`, `AdminService`, `AdminAlertService` | `AdminCommandHandlerTest`, `AdminAlertServiceTest`, `AdminIntegrationTest` |

## Ручной smoke-тест бота

Требуется реальный токен (`TELEGRAM_BOT_TOKEN`) и два Telegram-аккаунта.

1. Задать `APP_GAME_FIRST_EVENT_START` на ближайшее будущее (например, +10 минут)
   и `TELEGRAM_ADMIN_IDS` — ID администратора.
2. Запустить приложение (`docker compose up -d --build` или `./mvnw spring-boot:run`).
3. Оба аккаунта: `/start` → «Записаться». Проверить, что повторное нажатие не
   создаёт дубликат, а «Отменить регистрацию» работает до старта.
4. После старта события: проверить список участников и предпочтения у обоих.
5. Через 24 часа (или сдвинув `events.start_at` в БД для тестового стенда)
   проверить получение пары, кнопки «Подтвердить»/«Отказаться».
6. Проверить: один подтвердил — пара ждёт; второй подтвердил — оба получили
   уведомление. В другой паре отказаться и убедиться, что создан запрет и
   выполнен повторный подбор.
7. Администратор: `/admin` → состояние, участники, пары, статистика, история.
8. Проверить, что посторонний не видит чужие пары и предпочтения.

## Что не проверено в этом окружении

- **Живой Bot API**: нет боевого токена. HTTP-клиент, модели обновлений и
  polling-логика покрыты unit-тестами; перед запуском в бой нужен ручной
  smoke-тест по чек-листу выше.
- **Фактический VPS**: инструкция в [DEPLOY.md](DEPLOY.md) готова, но стенд не
  выделялся. Docker-образ требует доступа к Docker Hub для базовых образов.
- **Один экземпляр**: v1 рассчитана на одно приложение; планировщик защищён
  блокировками БД, но два polling-процесса с одним токеном конфликтуют.
