# Приёмка v2.0 «Молитвенные Друзья»

Проверка выполнена на ветке `prayer-friends` (PostgreSQL 16, Java 21, Docker).
Автоматические тесты:

```bash
./mvnw verify                  # 90 unit-тестов
./mvnw verify -Pintegration    # + 33 интеграционных теста на PostgreSQL
```

Для окружений без доступа к Docker Hub:

```bash
TESTCONTAINERS_RYUK_DISABLED=true ./mvnw verify -Pintegration
```

## Критерии готовности v2.0

| Критерий | Реализация | Автоматическая проверка |
|---|---|---|
| Участник — реальный человек, а не Telegram-аккаунт | `Participant`, миграция V4, `ParticipantService` | `TelegramUpdateHandlerTest`, `PersistenceIntegrationTest`, `WithdrawalIntegrationTest` |
| Несколько участников и представителей на один Telegram-аккаунт | меню «Мои участники», мастер, `representative`/`telegram_account` | `TelegramUpdateHandlerTest`, `PersistenceIntegrationTest` |
| Дубликаты ФИО и различающее примечание | мастер, `duplicateCandidates`, `distinguishingNote` | ручная проверка + `TelegramUpdateHandlerTest` |
| Регионы и межрегиональное согласие | `regions`, `cross_region_consent`, `cross_region_enabled` | `PrayerMatchingSolverTest`, `AdminFeaturesIntegrationTest` |
| Календарь v2: пятница 20:00, суббота 15:00, воскресенье 11:00/15:00 | `EventTimeline`, `EventTask`, `EventLifecycleProcessor` | `EventTimelineTest`, `EventScheduleServiceTest`, `LifecycleIntegrationTest` |
| Регистрация, отмена и повторная запись | `RegistrationService`, идемпотентные окна | `RegistrationServiceTest`, `PersistenceIntegrationTest` |
| Персональные нумерованные списки и версии | `ListService`, V5, рассылка из `NotificationService` | `LifecycleIntegrationTest`, `WithdrawalIntegrationTest`, `DeletionIntegrationTest` |
| Tri-state предпочтения и отказ от указания | кнопки «Хочу / Всё равно / Не хочу», очистка | `PreferenceServiceTest`, `TelegramUpdateHandlerTest` |
| Отказ от участия и обновление списка | `WithdrawalService`, статус `WITHDRAWN` | `WithdrawalIntegrationTest` |
| Подбор v2: регион, взаимные/односторонние предпочтения, «Не хочу» | `PrayerMatchingSolver`, веса `app.matching.*` | `PrayerMatchingSolverTest` |
| История пар, новички/опытные, приоритеты | `confirmed_pairs`, `waiting_priority`, `temporary_priority` | `PrayerMatchingSolverTest` |
| Подтверждение только обоими, отказ, дедлайн | `ConfirmationService`, `pair_confirmations` | `ConfirmationServiceTest`, `ConfirmationIntegrationTest` |
| Контакт после взаимного согласия | `NotificationService.pairConfirmed`, сообщения с контактом | `ConfirmationServiceTest` + ручная проверка |
| Напоминания, отсутствие новых пар после 11:00 | `EventTask.REMINDER`, `LAST_MATCHING`, `WEEK_REMINDER` | `EventTimelineTest`, `LifecycleIntegrationTest` |
| Обращения, жалобы, вопросы, отзывы | `ReportFlow`, `ReportService`, `/reports` | `AdminFeaturesIntegrationTest` + ручная проверка |
| Отзывы доступны только владельцу/суперадмину | фильтр `ReportService.recentReports(false)`, проверка в `AdminCommandHandler` | `AdminFeaturesIntegrationTest` |
| Роли владельца/суперадмина/администратора | `AdministratorService`, bootstrap из `.env` | `AdminFeaturesIntegrationTest` |
| Управление регионами, поиск/редактирование участников | `RegionService`, команды `/regions`, `/find`, `/set_*` | `AdminFeaturesIntegrationTest` |
| Ручные пары, предупреждения, переключатель региона | `AdminService` | `AdminFeaturesIntegrationTest` |
| Журнал аудита действий | `AuditService`, `audit_log` | `AdminFeaturesIntegrationTest` |
| Три пропуска подряд и автоудаление | `DeletionService.processMisses`, `MISSES_PROCESSED` | `DeletionIntegrationTest` |
| Самостоятельное удаление и отложенное удаление | кнопка «Удалить мои данные», `deletion_due_at` | `DeletionIntegrationTest` |
| Отмена отложенного удаления новой регистрацией | `RegistrationService` | `DeletionIntegrationTest` |
| Обезличивание и сохранение технической истории | `Participant.anonymize`, очистка предпочтений | `DeletionIntegrationTest` |
| Перезапуск и повторные нажатия | `event_stage_executions`, `processed_updates`, outbox | `LifecycleIntegrationTest`, `OutboxIntegrationTest`, `TelegramPollerTest` |

## Ручной smoke-тест бота

Нужен реальный токен и минимум два Telegram-аккаунта.

1. Пересоздать тестовую БД (`docker compose down -v`), задать
   `APP_GAME_FIRST_EVENT_START=2026-12-25T21:00:00Z` (26.12.2026 00:00 МСК),
   `TELEGRAM_ENABLED=true`, токен, `TELEGRAM_OWNER_ID` — ID владельца.
2. Запустить приложение, открыть `/actuator/health`.
3. `/start` → «Записаться» → «Я сам(а)»; проверить ФИО, регион, контакт,
   согласие на межрегиональную пару и появление в «Мои участники».
4. Добавить второго участника через «Другой человек»; проверить дубликат ФИО
   и несколько подопечных.
5. Зарегистрировать участника на условие: сначала показываются даты и
   подтверждение, затем запись.
6. В пятницу 20:00–субботу 15:00 проверить персональный список, нумерацию,
   кнопки «Хочу / Всё равно / Не хочу», отказ от участия и обновление списка.
7. После субботы 15:00 проверить предложения, подтверждение/отказ, контакт
   после взаимного согласия, отсутствие новых предложений после воскресенья
   11:00 и закрытие дедлайна в 15:00.
8. Отправить обращение/отзыв через «Сообщить администратору»; проверить
   `/reports`, ответ автору через `/report_answer`, `/report_close`.
9. Проверить роли: владелец назначает администратора, администратор не видит
   отзывы и не управляет администраторами; `/audit` содержит действия.
10. Проверить удаление: «Удалить мои данные» до пары и при подтверждённой паре,
    отмену отложенного удаления регистрацией на следующее условие, три пропуска.

## Smoke-проверка на чистой БД (19.12.2026)

- `docker compose down -v`, затем запуск приложения с `TELEGRAM_ENABLED=false`.
- Flyway применил миграции V1–V6.
- `/actuator/health` → `{"status":"UP"}`.
- Создано первое условие: старт 26.12.2026 00:00 МСК, окончание 09.01.2027,
  открытие регистрации 18.12.2026 20:00 МСК, статус `SCHEDULED`.

## Что не проверено в этом окружении

- **Живой Telegram Bot API**: реальный токен и сеть не использовались;
  HTTP-клиент, модели обновлений и polling покрыты unit-тестами, нужен ручной
  smoke-тест по чек-листу.
- **Фактический VPS**: инструкция в [DEPLOY.md](DEPLOY.md) подготовлена, но
  стенд не выделялся.
- **Реальное ожидание месяцев**: три пропуска и отложенное удаление проверены
  интеграционными тестами; нужен контроль на боевых условиях.
- **Внешние резервные копии**: срок хранения дампов и технических журналов
  задаётся политикой эксплуатации; автоматической очистки в v2.0 нет.
- **Один экземпляр**: long polling и планировщик рассчитаны на одно приложение.
