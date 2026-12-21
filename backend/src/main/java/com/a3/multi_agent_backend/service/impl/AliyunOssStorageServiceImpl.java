package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.OssStorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;

@Service
public class AliyunOssStorageServiceImpl implements OssStorageService {

    private final boolean enabled;
    private final String bucketName;
    private final String endpoint;
    private final String publicDomain;
    private final String accessKeyId;
    private final String accessKeySecret;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public AliyunOssStorageServiceImpl(
            @Value("${oss.enabled:true}") boolean enabled,
            @Value("${oss.bucket-name:}") String bucketName,
            @Value("${oss.endpoint:}") String endpoint,
            @Value("${oss.public-domain:}") String publicDomain,
            @Value("${oss.access-key-id:}") String accessKeyId,
            @Value("${oss.access-key-secret:}") String accessKeySecret
    ) {
        this.enabled = enabled;
        this.bucketName = bucketName;
        this.endpoint = endpoint;
        this.publicDomain = publicDomain;
        this.accessKeyId = accessKeyId;
        this.accessKeySecret = accessKeySecret;
    }

    @Override
    public boolean enabled() {
        return enabled
                && StringUtils.hasText(bucketName)
                && StringUtils.hasText(endpoint)
                && StringUtils.hasText(accessKeyId)
                && StringUtils.hasText(accessKeySecret);
    }

    @Override
    public String upload(Path filePath, String objectKey, String contentType) {
        if (!enabled()) {
            return "";
        }
        String normalizedKey = normalizeObjectKey(objectKey);
        String type = StringUtils.hasText(contentType)
                ? contentType
                : MediaTypeFactory.getMediaType(filePath.getFileName().toString())
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();
        String date = DateTimeFormatter.RFC_1123_DATE_TIME
                .withLocale(Locale.US)
                .format(ZonedDateTime.now(ZoneOffset.UTC));
        String canonicalResource = "/" + bucketName + "/" + normalizedKey;
        String stringToSign = "PUT\n\n" + type + "\n" + date + "\n" + canonicalResource;
        String authorization = "OSS " + accessKeyId + ":" + hmacSha1(stringToSign);
        URI uri = URI.create("https://" + bucketName + "." + endpoint + "/" + encodeObjectKey(normalizedKey));
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .header("Date", date)
                    .header("Content-Type", type)
                    .header("Authorization", authorization)
                    .PUT(HttpRequest.BodyPublishers.ofFile(filePath))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw storageFailure("上传", response.statusCode(), response.body());
            }
            return "https://" + (StringUtils.hasText(publicDomain) ? publicDomain : bucketName + "." + endpoint)
                    + "/" + encodeObjectKey(normalizedKey);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "对象存储网络请求失败，请稍后重试。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "OSS 上传被中断");
        }
    }

    @Override
    public boolean managesHost(String host) {
        return enabled() && (host.equalsIgnoreCase(bucketName + "." + endpoint)
                || host.equalsIgnoreCase(publicDomain));
    }

    @Override
    public void delete(String objectKey) {
        if (!enabled() || !StringUtils.hasText(objectKey)) {
            return;
        }
        String normalizedKey = normalizeObjectKey(objectKey);
        String date = DateTimeFormatter.RFC_1123_DATE_TIME
                .withLocale(Locale.US)
                .format(ZonedDateTime.now(ZoneOffset.UTC));
        String canonicalResource = "/" + bucketName + "/" + normalizedKey;
        String authorization = "OSS " + accessKeyId + ":" + hmacSha1("DELETE\n\n\n" + date + "\n" + canonicalResource);
        URI uri = URI.create("https://" + bucketName + "." + endpoint + "/" + encodeObjectKey(normalizedKey));
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .header("Date", date)
                    .header("Authorization", authorization)
                    .DELETE()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2 && response.statusCode() != 404) {
                throw storageFailure("删除", response.statusCode(), response.body());
            }
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), "对象存储网络请求失败，请稍后重试。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "OSS 文件删除被中断");
        }
    }

    static BusinessException storageFailure(String operation, int status, String body) {
        // Cloud XML can echo AccessKey IDs and signature details; never return it to the client.
        String reason;
        if (body != null && body.contains("<Code>InvalidAccessKeyId</Code>")) {
            reason = "对象存储凭据无效：阿里云不认可当前 AccessKey ID，请部署者检查 OSS 配置。";
        } else if (body != null && body.contains("<Code>SignatureDoesNotMatch</Code>")) {
            reason = "对象存储签名验证失败，请部署者检查 OSS 密钥配置。";
        } else if (status == 403) {
            reason = "对象存储访问被拒绝，请部署者检查凭据和存储桶权限。";
        } else {
            reason = "对象存储" + operation + "失败（HTTP " + status + "），请稍后重试。";
        }
        return new BusinessException(ErrorCode.OPERATION_ERROR.getCode(), reason);
    }

    private String hmacSha1(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(accessKeySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "OSS 签名失败");
        }
    }

    private String normalizeObjectKey(String objectKey) {
        return objectKey.replace("\\", "/").replaceAll("^/+", "");
    }

    private String encodeObjectKey(String objectKey) {
        String[] parts = objectKey.split("/");
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                builder.append('/');
            }
            builder.append(URLEncoder.encode(parts[i], StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return builder.toString();
    }
}
