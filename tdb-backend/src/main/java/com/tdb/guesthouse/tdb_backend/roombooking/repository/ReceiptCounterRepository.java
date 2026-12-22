package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.tdb.guesthouse.tdb_backend.roombooking.model.ReceiptCounter;
import com.tdb.guesthouse.tdb_backend.roombooking.model.ReceiptCounterId;

public interface ReceiptCounterRepository extends JpaRepository<ReceiptCounter, ReceiptCounterId> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
			select counter from ReceiptCounter counter
			where counter.id.guestHouseId = :guestHouseId
			  and counter.id.financialYearStart = :financialYearStart
			""")
	Optional<ReceiptCounter> findForUpdate(
			@Param("guestHouseId") UUID guestHouseId,
			@Param("financialYearStart") int financialYearStart);
}
