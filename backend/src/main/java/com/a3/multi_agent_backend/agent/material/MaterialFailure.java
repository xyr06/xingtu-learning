package com.a3.multi_agent_backend.agent.material;

/** 稳定失败类别：写入 agent_material.failure_code，客户端和交接文档都据此判断下一步。 */
public enum MaterialFailure {
    UNSUPPORTED_TYPE("UNSUPPORTED_TYPE", "支持 PDF、PPTX、DOCX、TXT、Markdown、PNG、JPEG 和 WebP"),
    EMPTY_FILE("EMPTY_FILE", "文件为空，请重新选择"),
    FILE_TOO_LARGE("FILE_TOO_LARGE", "文件超过上传大小上限，请拆分后上传"),
    CORRUPT_FILE("CORRUPT_FILE", "文件损坏或与扩展名不符，请检查后重试"),
    ENCRYPTED_PDF("ENCRYPTED_PDF", "暂不支持加密 PDF，请先解密"),
    NO_TEXT_FOUND("NO_TEXT_FOUND", "未提取到可检索文本；扫描文件需 OCR，请部署者配置支持视觉的资料解析模型。"),
    OCR_REQUIRED("OCR_REQUIRED", "当前资料解析模型不支持 OCR，请更换支持视觉的模型后重试。"),
    REVIEW_REQUIRED("REVIEW_REQUIRED","存在不确定的符号，请核对对应页或重扫"),
    RENDER_REQUIRED("RENDER_REQUIRED","当前环境缺少安全版面转换服务，请导出为 PDF 后重传"),
    OCR_FAILED("OCR_FAILED", "资料解析模型识别失败，请检查模型配置后重试。"),
    PAGE_LIMIT("PAGE_LIMIT", "页数超过上限，请拆分后上传"),
    SEGMENT_LIMIT("SEGMENT_LIMIT", "片段数超过上限，请拆分后上传"),
    TEXT_TOO_LONG("TEXT_TOO_LONG", "文本量超过上限，请拆分后上传"),
    QUOTA_EXCEEDED("QUOTA_EXCEEDED", "资料数量已达上限，请先删除旧资料"),
    INTERRUPTED("INTERRUPTED", "服务重启导致处理中断，可重试"),
    INTERNAL_ERROR("INTERNAL_ERROR", "处理失败，请稍后重试");

    private final String code;
    private final String message;

    MaterialFailure(String code, String message) {
        this.code = code;
        this.message = message;
    }

    public String code() {
        return code;
    }

    public String message() {
        return message;
    }
}
