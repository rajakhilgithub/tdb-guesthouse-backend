package com.tdb.guesthouse.tdb_backend.roombooking.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.tdb.guesthouse.tdb_backend.roombooking.model.GuestHouse;

public interface GuestHouseRepository extends JpaRepository<GuestHouse, UUID> {
}
