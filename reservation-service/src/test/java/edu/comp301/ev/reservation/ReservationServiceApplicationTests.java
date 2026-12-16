package edu.comp301.ev.reservation;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "reservation.security.require-credentials=false")
class ReservationServiceApplicationTests {

	@Test
	void contextLoads() {
	}

}
