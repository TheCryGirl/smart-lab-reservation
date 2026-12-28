CREATE TABLE IF NOT EXISTS booking_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    booking_id BIGINT NOT NULL,
    version INT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    body TEXT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_booking_version (booking_id, version),
    CONSTRAINT fk_event_booking FOREIGN KEY (booking_id) REFERENCES booking(id),
    CONSTRAINT ck_event_kind CHECK (kind IN ('CREATED', 'MOVED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS inbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    read_at DATETIME(3) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_inbox_event (event_id),
    KEY ix_inbox_user (user_id, id),
    CONSTRAINT fk_msg_event FOREIGN KEY (event_id) REFERENCES booking_event(id),
    CONSTRAINT fk_msg_user FOREIGN KEY (user_id) REFERENCES account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
