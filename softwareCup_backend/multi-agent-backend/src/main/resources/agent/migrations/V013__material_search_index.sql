CREATE TABLE IF NOT EXISTS agent_material_search_state (
    material_id VARCHAR(40) NOT NULL PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    version INT NOT NULL,
    revision INT NOT NULL,
    segment_count INT NOT NULL,
    token_count BIGINT NOT NULL,
    CONSTRAINT fk_material_search_state FOREIGN KEY (material_id) REFERENCES agent_material(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_material_search_document (
    segment_id BIGINT NOT NULL PRIMARY KEY,
    token_count INT NOT NULL,
    CONSTRAINT fk_material_search_document FOREIGN KEY (segment_id)
        REFERENCES agent_material_segment(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_material_search_term (
    user_id VARCHAR(64) NOT NULL,
    term BINARY(32) NOT NULL,
    segment_id BIGINT NOT NULL,
    frequency INT NOT NULL,
    PRIMARY KEY (user_id, term, segment_id),
    CONSTRAINT fk_material_search_term FOREIGN KEY (segment_id)
        REFERENCES agent_material_search_document(segment_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
