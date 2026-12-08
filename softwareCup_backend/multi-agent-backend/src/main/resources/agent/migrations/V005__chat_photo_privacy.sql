CREATE TABLE IF NOT EXISTS chat_photo_image (
    image_id VARCHAR(32) NOT NULL,
    session_id VARCHAR(32) NOT NULL,
    user_id VARCHAR(32) NOT NULL,
    content_type VARCHAR(24) NOT NULL,
    image_bytes MEDIUMBLOB NOT NULL,
    PRIMARY KEY (image_id),
    KEY idx_chat_photo_session (session_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS chat_photo_legacy_image (
    file_name VARCHAR(40) NOT NULL,
    object_host VARCHAR(255),
    object_key VARCHAR(128),
    cleanup_after DATETIME,
    PRIMARY KEY (file_name),
    KEY idx_chat_photo_legacy_cleanup (cleanup_after)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
