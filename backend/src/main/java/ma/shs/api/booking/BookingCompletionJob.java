package ma.shs.api.booking;

import java.time.LocalDate;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Tâche planifiée : les séjours acceptés dont le départ est atteint deviennent COMPLETED (avis possible). */
@Component
public class BookingCompletionJob {

    private static final Logger log = LoggerFactory.getLogger(BookingCompletionJob.class);

    private final BookingService service;

    public BookingCompletionJob(BookingService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 10 0 * * *", zone = "UTC")
    public void completeEndedBookings() {
        int count = service.completeEnded(LocalDate.now(ZoneOffset.UTC));
        log.info("Réservations passées à COMPLETED : {}", count);
    }
}