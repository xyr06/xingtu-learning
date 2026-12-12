package com.a3.multi_agent_backend.service.impl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AliyunOssStorageServiceImplTest {
    @Test
    void invalidCredentialErrorDoesNotExposeCloudXml() {
        var failure = AliyunOssStorageServiceImpl.storageFailure("上传", 403,
                "<Error><Code>InvalidAccessKeyId</Code><OSSAccessKeyId>private-fixture-id</OSSAccessKeyId>"
                        + "<StringToSign>private-fixture-signature</StringToSign></Error>");
        assertThat(failure.getMessage()).contains("AccessKey ID", "请部署者检查")
                .doesNotContain("private-fixture", "<Error>", "StringToSign");
    }

    @Test
    void permissionAndServerFailuresHaveReadableSafeMessages() {
        assertThat(AliyunOssStorageServiceImpl.storageFailure("上传", 403, "private fixture").getMessage())
                .contains("存储桶权限").doesNotContain("private fixture");
        assertThat(AliyunOssStorageServiceImpl.storageFailure("删除", 503, "private fixture").getMessage())
                .contains("删除", "503").doesNotContain("private fixture");
    }
}
