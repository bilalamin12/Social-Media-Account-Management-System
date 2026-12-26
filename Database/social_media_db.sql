CREATE DATABASE IF NOT EXISTS social_media_db
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE social_media_db;

CREATE TABLE IF NOT EXISTS profiles (
    username VARCHAR(30) PRIMARY KEY,
    display_name VARCHAR(50) NOT NULL,
    bio VARCHAR(500) NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    snapshot LONGTEXT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS posts (
    username VARCHAR(30) NOT NULL,
    post_id INT NOT NULL,
    created_at BIGINT NOT NULL,
    content TEXT NOT NULL,
    PRIMARY KEY (username, post_id),
    CONSTRAINT fk_posts_profile FOREIGN KEY (username) REFERENCES profiles(username) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS followers (
    username VARCHAR(30) NOT NULL,
    handle VARCHAR(30) NOT NULL,
    since_at BIGINT NOT NULL,
    PRIMARY KEY (username, handle),
    CONSTRAINT fk_followers_profile FOREIGN KEY (username) REFERENCES profiles(username) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS requests (
    username VARCHAR(30) NOT NULL,
    request_id INT NOT NULL,
    sender VARCHAR(100) NOT NULL,
    request_type VARCHAR(20) NOT NULL,
    detail TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (username, request_id),
    CONSTRAINT fk_requests_profile FOREIGN KEY (username) REFERENCES profiles(username) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS processed_requests (
    username VARCHAR(30) NOT NULL,
    request_id INT NOT NULL,
    sender VARCHAR(100) NOT NULL,
    request_type VARCHAR(20) NOT NULL,
    detail TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    processed_at BIGINT NOT NULL,
    PRIMARY KEY (username, request_id),
    CONSTRAINT fk_processed_profile FOREIGN KEY (username) REFERENCES profiles(username) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS activity_history (
    activity_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(30) NOT NULL,
    event_time BIGINT NOT NULL,
    activity_kind VARCHAR(30) NOT NULL,
    description TEXT NOT NULL,
    INDEX idx_activity_user_time (username, event_time),
    CONSTRAINT fk_activity_profile FOREIGN KEY (username) REFERENCES profiles(username) ON DELETE CASCADE
) ENGINE=InnoDB;
