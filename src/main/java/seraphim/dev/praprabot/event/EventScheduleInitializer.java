package seraphim.dev.praprabot.event;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Гарантирует, что расписание событий существует и актуально уже к моменту
 * готовности приложения (в том числе после простоя).
 */
@Component
@RequiredArgsConstructor
public class EventScheduleInitializer implements ApplicationRunner {

    private final EventScheduleService scheduleService;

    @Override
    public void run(ApplicationArguments args) {
        scheduleService.ensureSchedule();
    }
}
