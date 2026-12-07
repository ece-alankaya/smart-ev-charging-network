package edu.comp301.ev.station.persistence;

import edu.comp301.ev.station.domain.ChargingPoint;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChargingPointRepository extends JpaRepository<ChargingPoint, Long> {
}
