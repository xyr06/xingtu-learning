package com.a3.multi_agent_backend.service;

import java.util.List;
import java.util.Optional;

public interface LibraryResourceService {

    List<LibraryResource> listResources(String category, String scope, String course, String keyword);

    Optional<LibraryResource> getResource(String resourceId);

    byte[] buildDownloadFile(LibraryResource resource, String format);

    String buildDownloadFileName(LibraryResource resource, String format);

    record LibraryResource(
            String id,
            String title,
            String category,
            String scope,
            String format,
            List<String> availableFormats,
            String sourceName,
            String agent,
            String displayTime,
            String updatedAt,
            String subject,
            String chapter,
            Integer questionCount,
            String difficulty,
            List<String> knowledgePoints,
            Boolean downloadable,
            String summary
    ) {
    }
}
