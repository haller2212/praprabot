package seraphim.dev.praprabot.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import seraphim.dev.praprabot.admin.AdminAlertService;
import seraphim.dev.praprabot.event.EventLifecycleService;
import seraphim.dev.praprabot.event.EventScheduleService;
import seraphim.dev.praprabot.notification.OutboxService;

/**
 * Единый тик приложения: поддержание расписания, обработка этапов и отправка
 * исходящих сообщений. Каждый блок изолирован, чтобы сбой одного не останавливал
 * остальные.
 */
@Component
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class GameScheduler {

    private final EventScheduleService scheduleService;
    private final EventLifecycleService lifecycleService;
    private final OutboxService outboxService;
    private final AdminAlertService adminAlertService;

    @Scheduled(fixedDelayString = "${app.scheduler.tick-interval-ms:20000}", initialDelayString = "5000")
    public void tick() {
        try {
            scheduleService.ensureSchedule();
        } catch (RuntimeException e) {
            log.error("Не удалось синхронизировать расписание событий", e);
            adminAlertService.alert("Синхронизация расписания: " + e.getMessage());
        }
        try {
            lifecycleService.processDueEvents();
        } catch (RuntimeException e) {
            log.error("Не удалось обработать этапы событий", e);
            adminAlertService.alert("Обработка этапов: " + e.getMessage());
        }
        try {
            outboxService.dispatchDue();
        } catch (RuntimeException e) {
            log.error("Не удалось отправить сообщения из outbox", e);
            adminAlertService.alert("Отправка outbox: " + e.getMessage());
        }
    }
}
