CREATE TABLE fuel_station_document (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id VARCHAR(30) NOT NULL,
    kind VARCHAR(10) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    media_type VARCHAR(100) NOT NULL,
    content_bytes MEDIUMBLOB NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    points_json LONGTEXT,
    uploaded_at TIMESTAMP(6) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL
);

CREATE TABLE fuel_station_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id VARCHAR(30) NOT NULL,
    status VARCHAR(24) NOT NULL,
    version INT NOT NULL,
    name VARCHAR(40),
    proposal_json LONGTEXT NOT NULL,
    image_file_id BIGINT,
    barem_file_id BIGINT,
    latest_revision_id BIGINT,
    latest_revision_hash VARCHAR(64),
    official_station_id BIGINT,
    reason VARCHAR(1000),
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    INDEX fuel_request_list (status, updated_at, id),
    INDEX fuel_request_image (image_file_id),
    INDEX fuel_request_barem (barem_file_id)
);

CREATE TABLE fuel_station_revision (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    revision_no INT NOT NULL,
    proposal_json LONGTEXT NOT NULL,
    revision_hash VARCHAR(64) NOT NULL,
    submitted_at TIMESTAMP(6) NOT NULL,
    UNIQUE (request_id, revision_no)
);

CREATE TABLE fuel_station_activity (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    actor_id VARCHAR(30) NOT NULL,
    action_name VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    reason VARCHAR(1000),
    occurred_at TIMESTAMP(6) NOT NULL,
    INDEX fuel_activity_request (request_id, id)
);

CREATE TABLE fuel_station_code_sequence (
    branch_code VARCHAR(12) NOT NULL PRIMARY KEY,
    `last_value` INT NOT NULL
);

INSERT INTO fuel_station_code_sequence (branch_code, `last_value`) VALUES ('DEMO', 0);

CREATE TABLE internal_fuel_station (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_request_id BIGINT NOT NULL UNIQUE,
    code VARCHAR(30) NOT NULL UNIQUE,
    status VARCHAR(24) NOT NULL,
    name VARCHAR(40) NOT NULL,
    address VARCHAR(500) NOT NULL,
    representative_id BIGINT NOT NULL,
    image_file_id BIGINT,
    sensor_external_id VARCHAR(80) NOT NULL UNIQUE,
    capacity_liters DECIMAL(18,6) NOT NULL,
    current_liters DECIMAL(18,6) NOT NULL,
    minimum_pump_liters DECIMAL(18,6) NOT NULL,
    po_trigger_liters DECIMAL(18,6) NOT NULL,
    proposal_json LONGTEXT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    INDEX fuel_station_list (status, updated_at, id)
);
