package com.a3.multi_agent_backend.service;

import java.nio.file.Path;

public interface OssStorageService {

    boolean enabled();

    String upload(Path filePath, String objectKey, String contentType);

    boolean managesHost(String host);

    void delete(String objectKey);
}
