CREATE TABLE IF NOT EXISTS account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(48) NOT NULL,
    name VARCHAR(60) NOT NULL,
    role VARCHAR(12) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    can_book TINYINT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uq_account_username (username),
    CONSTRAINT ck_account_role CHECK (role IN ('ADMIN','TEACHER','STUDENT')),
    CONSTRAINT ck_account_grant CHECK (enabled IN (0,1) AND can_book IN (0,1)
        AND (role <> 'ADMIN' OR can_book = 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_id BIGINT NOT NULL,
    detail VARCHAR(500) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY ix_log_target (action,target_id,created_at),
    CONSTRAINT fk_log_actor FOREIGN KEY (actor_id) REFERENCES account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lab (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    location VARCHAR(120) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uq_lab_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS device (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL,
    lab_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uq_device_code (code),
    KEY ix_device_lab (lab_id),
    CONSTRAINT fk_device_lab FOREIGN KEY (lab_id) REFERENCES lab(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS course (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    PRIMARY KEY (id),
    UNIQUE KEY uq_course_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lab_course (
    lab_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    PRIMARY KEY (lab_id,course_id),
    KEY ix_course_lab (course_id,lab_id),
    CONSTRAINT fk_lab_course_lab FOREIGN KEY (lab_id) REFERENCES lab(id),
    CONSTRAINT fk_lab_course_course FOREIGN KEY (course_id) REFERENCES course(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS material (
    id BIGINT NOT NULL AUTO_INCREMENT,
    lab_id BIGINT NOT NULL,
    type VARCHAR(12) NOT NULL,
    title VARCHAR(120) NOT NULL,
    content TEXT NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_material_title (lab_id,type,title),
    CONSTRAINT fk_material_lab FOREIGN KEY (lab_id) REFERENCES lab(id),
    CONSTRAINT ck_material_type CHECK (type IN ('MANUAL','RULE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
