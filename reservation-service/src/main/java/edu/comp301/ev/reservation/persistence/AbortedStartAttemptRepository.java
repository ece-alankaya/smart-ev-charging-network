package edu.comp301.ev.reservation.persistence;

import edu.comp301.ev.reservation.domain.AbortedStartAttempt;
import edu.comp301.ev.reservation.domain.AbortedStartAttemptId;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AbortedStartAttemptRepository
        extends JpaRepository<AbortedStartAttempt, AbortedStartAttemptId> {

}