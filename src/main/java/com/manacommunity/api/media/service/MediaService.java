package com.manacommunity.api.media.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Service
public class MediaService {

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    public record MediaMeta(Long fileSize, String originalFileName) {
        public Long getFileSize() { return fileSize; }
        public String getOriginalFileName() { return originalFileName; }
    }

    public MediaMeta getById(UUID mediaId, Long communityId) {
        if (jdbcTemplate != null && mediaId != null) {
            try {
                Map<String, Object> row = jdbcTemplate.queryForMap(
                        "SELECT file_size, original_file_name FROM media_file WHERE id = ? AND community_id = ?",
                        mediaId.toString(), communityId);
                Long size = row.get("file_size") != null ? ((Number) row.get("file_size")).longValue() : null;
                String name = row.get("original_file_name") != null ? String.valueOf(row.get("original_file_name")) : null;
                return new MediaMeta(size, name);
            } catch (Exception ignored) {
            }
        }
        return new MediaMeta(null, null);
    }
}
