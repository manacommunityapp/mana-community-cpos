package com.manacommunity.api.storage;

public record StoredFileDto(String key, String url, String originalName, long sizeBytes, String contentType) {
}
