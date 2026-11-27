-- MySQL 8 / H2(MODE=MySQL) 공용 스키마. spring.sql.init.mode=always 로 기동 시 생성한다.

CREATE TABLE IF NOT EXISTS member (
    member_id     BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email         VARCHAR(100) NOT NULL UNIQUE,
    name          VARCHAR(50)  NOT NULL,
    home_address  VARCHAR(200),
    home_lat      DOUBLE,
    home_lng      DOUBLE,
    preferences   VARCHAR(500),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS planner_session (
    session_id        VARCHAR(36) NOT NULL PRIMARY KEY,
    member_id         BIGINT,
    constraints_json  TEXT        NOT NULL,
    itinerary_json    TEXT,
    last_display_no   INT         NOT NULL DEFAULT 0,
    created_at        TIMESTAMP   NOT NULL,
    updated_at        TIMESTAMP   NOT NULL,
    CONSTRAINT fk_session_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE SET NULL
);

CREATE TABLE IF NOT EXISTS planner_message (
    message_id          VARCHAR(36) NOT NULL PRIMARY KEY,
    session_id          VARCHAR(36) NOT NULL,
    role                VARCHAR(16) NOT NULL,
    text                TEXT        NOT NULL,
    candidate_ids_json  TEXT        NOT NULL,
    created_at          TIMESTAMP(3) NOT NULL,
    CONSTRAINT fk_message_session FOREIGN KEY (session_id) REFERENCES planner_session (session_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS planner_candidate (
    session_id    VARCHAR(36) NOT NULL,
    candidate_id  VARCHAR(80) NOT NULL,
    category      VARCHAR(16) NOT NULL,
    status        VARCHAR(16) NOT NULL,
    display_no    INT         NOT NULL,
    data_json     TEXT        NOT NULL,
    opening_json  TEXT,
    version       BIGINT      NOT NULL,
    updated_at    TIMESTAMP   NOT NULL,
    PRIMARY KEY (session_id, candidate_id),
    CONSTRAINT fk_candidate_session FOREIGN KEY (session_id) REFERENCES planner_session (session_id) ON DELETE CASCADE
);
