package edu.comp301.ev.station.persistence;

import edu.comp301.ev.station.domain.Station;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface StationRepository extends JpaRepository<Station, Long> {
    @Query("SELECT DISTINCT s FROM Station s LEFT JOIN FETCH s.chargingPoints")
    List<Station> findAllWithPoints();

    @Query("SELECT s FROM Station s LEFT JOIN FETCH s.chargingPoints WHERE s.id = :id")
    Optional<Station> findByIdWithPoints(Long id);
}
