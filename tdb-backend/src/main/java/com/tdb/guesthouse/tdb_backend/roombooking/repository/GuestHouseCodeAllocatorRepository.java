package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouseCodeAllocator;

public interface GuestHouseCodeAllocatorRepository extends JpaRepository<GuestHouseCodeAllocator, Integer> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select allocator from GuestHouseCodeAllocator allocator where allocator.id = 1")
	Optional<GuestHouseCodeAllocator> findForUpdate();
}
