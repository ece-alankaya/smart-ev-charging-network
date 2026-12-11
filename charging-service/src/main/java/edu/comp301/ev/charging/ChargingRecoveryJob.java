package edu.comp301.ev.charging;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
class ChargingRecoveryJob {
    private final ChargingService charging;

    ChargingRecoveryJob(ChargingService charging) {
        this.charging = charging;
    }

    @Scheduled(fixedDelayString = "${charging.recovery.poll-ms:1000}", scheduler = "reservationRecoveryScheduler")
    void recover() {
        charging.recoverPending(10);
    }
}
