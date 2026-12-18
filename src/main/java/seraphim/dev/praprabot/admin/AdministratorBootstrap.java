package seraphim.dev.praprabot.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdministratorBootstrap implements ApplicationRunner {

    private final AdministratorService administratorService;

    @Override
    public void run(ApplicationArguments args) {
        administratorService.bootstrap();
    }
}
