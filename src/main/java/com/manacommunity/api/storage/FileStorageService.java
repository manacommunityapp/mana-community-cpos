package com.manacommunity.api.storage;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
public class FileStorageService {
    public StoredFileDto store(MultipartFile file, Long userId, String customPath) {
        String original = file != null && file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.bin";
        String key = (customPath != null ? customPath : "crm") + "/" + UUID.randomUUID() + "-" + original;
        long size = file != null ? file.getSize() : 0L;
        String ct = file != null && file.getContentType() != null ? file.getContentType() : "application/octet-stream";
        return new StoredFileDto(key, "/api/media/files/" + key, original, size, ct);
    }
}
