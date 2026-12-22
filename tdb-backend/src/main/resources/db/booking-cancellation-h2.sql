ALTER TABLE room_bookings ADD COLUMN IF NOT EXISTS status VARCHAR(9) DEFAULT 'CONFIRMED' NOT NULL;
ALTER TABLE room_bookings ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE room_bookings ADD CONSTRAINT IF NOT EXISTS ck_booking_cancellation CHECK (
    (status = 'CONFIRMED' AND cancelled_at IS NULL)
    OR (status = 'CANCELLED' AND cancelled_at IS NOT NULL)
);
