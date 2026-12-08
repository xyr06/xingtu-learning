package com.a3.multi_agent_backend.service;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@EnableScheduling
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class PhotoQuestionImageStorageService implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(PhotoQuestionImageStorageService.class);
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    private static final Pattern IMAGE_ID = Pattern.compile("[0-9a-f]{32}");
    private static final Pattern ARTIFACT_ID = Pattern.compile("ART[0-9A-F]{16}");
    private static final String FILE_PATTERN = "[0-9a-f]{32}\\.(?:jpg|jpeg|png|gif|webp)";
    private static final Pattern LEGACY_FILE_NAME = Pattern.compile(FILE_PATTERN);
    private static final Pattern LEGACY_LOCAL = Pattern.compile("/public/images/(" + FILE_PATTERN + ")$");
    private static final Pattern LEGACY_OSS = Pattern.compile("/(photo-qa/images/[0-9]{8}/(" + FILE_PATTERN + "))$");
    private static final String PHOTO_ARTIFACTS = "artifact_type IN ('photo_qa_image', 'photo_qa')";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final OssStorageService oss;
    private final Path legacyRoot;
    private volatile boolean registryReady;

    public PhotoQuestionImageStorageService(JdbcTemplate jdbc, ObjectMapper json, OssStorageService oss,
                                            @Value("${app.upload-dir:uploads}") String uploadDir) {
        this.jdbc = jdbc;
        this.json = json;
        this.oss = oss;
        this.legacyRoot = Path.of(uploadDir).toAbsolutePath().normalize().resolve("images");
    }

    @Override
    public void run(ApplicationArguments args) {
        String after = "";
        for (;;) {
            var rows = jdbc.query("""
                    SELECT artifact_id, payload_json FROM chat_artifact
                    WHERE artifact_id > ? AND
                    """ + PHOTO_ARTIFACTS + " ORDER BY artifact_id LIMIT 250",
                    (rs, row) -> new ArtifactPayload(rs.getString(1), rs.getString(2)), after);
            for (var row : rows) {
                var legacy = legacyReference(row.payload());
                if (legacy != null) register(legacy);
                after = row.id();
            }
            if (rows.size() < 250) break;
        }
        registryReady = true;
    }

    public Image readUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请选择题目图片");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "题目图片不能超过 10MB");
        }
        try (InputStream input = file.getInputStream()) {
            Image image = decode(input);
            if (image != null) return image;
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请上传有效的 JPG、PNG、GIF 或 WEBP 图片");
        } catch (IOException error) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "题目图片读取失败");
        }
    }

    /** The caller holds the owned session lock in its message and artifact transaction. */
    public String save(String user, String session, Image image) {
        String id = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("""
                INSERT INTO chat_photo_image(image_id, session_id, user_id, content_type, image_bytes)
                VALUES (?, ?, ?, ?, ?)
                """, id, session, user, image.contentType(), image.bytes());
        return id;
    }

    public Image readOwned(String user, String id) {
        if (IMAGE_ID.matcher(id).matches()) {
            return jdbc.query("""
                    SELECT p.image_bytes, p.content_type
                    FROM chat_photo_image p
                    JOIN chat_session s ON s.id = p.session_id COLLATE utf8mb4_bin AND s.user_id = ?
                    WHERE p.image_id = ? AND p.user_id = ?
                    """, rs -> rs.next() ? new Image(rs.getBytes(1), rs.getString(2)) : null, user, id, user);
        }
        if (!registryReady || !ARTIFACT_ID.matcher(id).matches()) return null;
        String payload = jdbc.query("""
                SELECT a.payload_json FROM chat_artifact a
                JOIN chat_session s ON s.id = a.session_id COLLATE utf8mb4_bin AND s.user_id = ?
                WHERE a.artifact_id = ? AND a.user_id = ? AND
                """ + PHOTO_ARTIFACTS, rs -> rs.next() ? rs.getString(1) : null, user, id, user);
        var legacy = legacyReference(payload);
        if (legacy == null) return null;
        Path file = legacyRoot.resolve(legacy.fileName());
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return decode(input);
        } catch (IOException error) {
            return null;
        }
    }

    public boolean blocksPublicImage(String fileName) {
        if (!registryReady) return true;
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM chat_photo_legacy_image WHERE file_name = ?",
                Integer.class, fileName);
        return count != null && count > 0;
    }

    /** Also keeps legacy filenames blocked after deleting their chat metadata. */
    public void deleteForSession(String user, String session) {
        jdbc.update("DELETE FROM chat_photo_image WHERE session_id = ? AND user_id = ?", session, user);
        List<String> payloads = jdbc.queryForList("""
                SELECT payload_json FROM chat_artifact WHERE session_id = ? AND user_id = ? AND
                """ + PHOTO_ARTIFACTS, String.class, session, user);
        for (String payload : payloads) {
            var legacy = legacyReference(payload);
            if (legacy != null) {
                register(legacy);
                jdbc.update("""
                        UPDATE chat_photo_legacy_image SET cleanup_after = CURRENT_TIMESTAMP WHERE file_name = ?
                        """, legacy.fileName());
            }
        }
    }

    @Scheduled(initialDelay = 30000, fixedDelay = 30000)
    public void cleanupDeletedLegacyImages() {
        if (!registryReady) return;
        var pending = jdbc.query("""
                SELECT file_name, object_host, object_key FROM chat_photo_legacy_image
                WHERE cleanup_after <= CURRENT_TIMESTAMP ORDER BY cleanup_after, file_name LIMIT 25
                """, (rs, row) -> new LegacyImage(rs.getString(1), rs.getString(2), rs.getString(3)));
        for (var image : pending) {
            if (!LEGACY_FILE_NAME.matcher(image.fileName()).matches()) {
                deferCleanup(image.fileName());
                continue;
            }
            try {
                Files.deleteIfExists(legacyRoot.resolve(image.fileName()));
                if (image.objectKey() != null) {
                    if (!oss.managesHost(image.objectHost())) {
                        deferCleanup(image.fileName());
                        continue;
                    }
                    oss.delete(image.objectKey());
                }
                jdbc.update("""
                        UPDATE chat_photo_legacy_image SET cleanup_after = NULL, object_host = NULL, object_key = NULL
                        WHERE file_name = ?
                        """, image.fileName());
            } catch (IOException | RuntimeException error) {
                deferCleanup(image.fileName());
                LOG.warn("Legacy photo cleanup will retry ({})", error.getClass().getSimpleName());
            }
        }
    }

    private void deferCleanup(String fileName) {
        jdbc.update("""
                UPDATE chat_photo_legacy_image SET cleanup_after = CURRENT_TIMESTAMP + INTERVAL 5 MINUTE
                WHERE file_name = ?
                """, fileName);
    }

    private void register(LegacyImage image) {
        jdbc.update("""
                INSERT INTO chat_photo_legacy_image(file_name, object_host, object_key)
                VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE file_name = file_name
                """, image.fileName(), image.objectHost(), image.objectKey());
    }

    private LegacyImage legacyReference(String payload) {
        if (payload == null) return null;
        try {
            var node = json.readTree(payload);
            if (node == null) return null;
            String url = node.path("imageUrl").asText();
            if (url.isBlank()) return null;
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (path == null) return null;
            var local = LEGACY_LOCAL.matcher(path);
            if (local.find()) return new LegacyImage(local.group(1), null, null);
            var remote = LEGACY_OSS.matcher(path);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && remote.find()) {
                return new LegacyImage(remote.group(2), uri.getHost().toLowerCase(Locale.ROOT), remote.group(1));
            }
        } catch (JsonProcessingException | IllegalArgumentException error) {
            // Ignore older, non-image payloads or locations outside the application's image storage.
        }
        return null;
    }

    private static Image decode(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_IMAGE_BYTES + 1);
        if (bytes.length < 12 || bytes.length > MAX_IMAGE_BYTES) return null;
        String header = HexFormat.of().formatHex(bytes, 0, 12);
        String mediaType;
        if (header.startsWith("ffd8ff")) {
            mediaType = "image/jpeg";
        } else if (header.startsWith("89504e470d0a1a0a")) {
            mediaType = "image/png";
        } else if (header.startsWith("474946383761") || header.startsWith("474946383961")) {
            mediaType = "image/gif";
        } else if (header.startsWith("52494646") && header.endsWith("57454250")) {
            mediaType = "image/webp";
        } else {
            return null;
        }
        return new Image(bytes, mediaType);
    }

    public record Image(byte[] bytes, String contentType) {
        public String dataUrl() {
            return "data:" + contentType + ";base64," + Base64.getEncoder().encodeToString(bytes);
        }
    }

    private record ArtifactPayload(String id, String payload) { }

    private record LegacyImage(String fileName, String objectHost, String objectKey) { }
}
