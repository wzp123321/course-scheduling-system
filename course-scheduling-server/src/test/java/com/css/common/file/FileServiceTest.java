package com.css.common.file;

import com.css.common.config.JwtProperties;
import com.css.common.config.UploadProperties;
import com.css.common.file.vo.UploadResultVO;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.entity.Attachment;
import com.css.common.web.BizException;
import com.css.common.web.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FileService：孤儿文件防护（W1 P2-2）与文件头魔数校验（session-security-hardening D5）。
 */
class FileServiceTest {

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};

    @TempDir
    Path uploadDir;

    private UploadProperties uploadProperties() {
        UploadProperties properties = new UploadProperties();
        properties.setDir(uploadDir.toString());
        return properties;
    }

    private static UploadUrlSigner signer(UploadProperties properties) {
        JwtProperties jwt = new JwtProperties();
        jwt.setSecret("test-secret-test-secret-test-secret-0123456789");
        return new UploadUrlSigner(jwt, properties);
    }

    private static byte[] concat(byte[] head, byte[] tail) {
        byte[] result = new byte[head.length + tail.length];
        System.arraycopy(head, 0, result, 0, head.length);
        System.arraycopy(tail, 0, result, head.length, tail.length);
        return result;
    }

    private static BizException assertUploadInvalid(FileService fileService, MockMultipartFile file) {
        BizException ex = assertThrows(BizException.class, () -> fileService.upload(file, 1L));
        assertEquals(ErrorCode.UPLOAD_INVALID, ex.getErrorCode());
        assertEquals(40005, ex.getErrorCode().getCode());
        assertEquals("文件内容与文件类型不符", ex.getMessage());
        return ex;
    }

    @Test
    void uploadDeletesWrittenFileWhenAttachmentInsertFails() throws Exception {
        UploadProperties properties = uploadProperties();
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        when(attachmentMapper.insert(any(Attachment.class)))
                .thenThrow(new IllegalStateException("insert failed"));
        FileService fileService = new FileService(properties, attachmentMapper, signer(properties));
        MockMultipartFile file = new MockMultipartFile(
                "file", "photo.png", "image/png", concat(PNG_MAGIC, new byte[]{1, 2, 3}));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> fileService.upload(file, 1L));

        assertEquals("insert failed", ex.getMessage());
        verify(attachmentMapper).insert(any(Attachment.class));
        // 目录内不应残留无 attachment 记录的文件（无论年月子目录是否已创建）
        try (Stream<Path> paths = Files.walk(uploadDir)) {
            assertEquals(0L, paths.filter(Files::isRegularFile).count(),
                    "attachment insert 失败后不应留下已写盘文件");
        }
    }

    @Test
    void uploadRejectsTextContentAsPng() {
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        FileService fileService = new FileService(uploadProperties(), attachmentMapper, signer(uploadProperties()));
        MockMultipartFile file = new MockMultipartFile(
                "file", "fake.png", "image/png", "not an image".getBytes(StandardCharsets.UTF_8));

        assertUploadInvalid(fileService, file);
        verify(attachmentMapper, never()).insert(any(Attachment.class));
    }

    @Test
    void uploadRejectsJpegContentAsPng() {
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        FileService fileService = new FileService(uploadProperties(), attachmentMapper, signer(uploadProperties()));
        MockMultipartFile file = new MockMultipartFile(
                "file", "fake.png", "image/png", JPEG_MAGIC);

        assertUploadInvalid(fileService, file);
        verify(attachmentMapper, never()).insert(any(Attachment.class));
    }

    @Test
    void uploadRejectsTooShortHeader() {
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        FileService fileService = new FileService(uploadProperties(), attachmentMapper, signer(uploadProperties()));
        // png 需要 4 字节魔数，这里只有 3 字节
        MockMultipartFile pngShort = new MockMultipartFile(
                "file", "short.png", "image/png", new byte[]{(byte) 0x89, 0x50, 0x4E});
        assertUploadInvalid(fileService, pngShort);
        // jpeg 需要 3 字节 FF D8 FF，这里只有 2 字节
        MockMultipartFile jpgShort = new MockMultipartFile(
                "file", "short.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8});
        assertUploadInvalid(fileService, jpgShort);
        // webp 需要 12 字节，这里 "RIFF" 之后不足
        MockMultipartFile webpShort = new MockMultipartFile(
                "file", "short.webp", "image/webp", "RIFF".getBytes(StandardCharsets.US_ASCII));
        assertUploadInvalid(fileService, webpShort);
        verify(attachmentMapper, never()).insert(any(Attachment.class));
    }

    @Test
    void uploadAcceptsValidMagicForAllowedTypes() {
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        when(attachmentMapper.insert(any(Attachment.class))).thenReturn(1);
        FileService fileService = new FileService(uploadProperties(), attachmentMapper, signer(uploadProperties()));

        byte[][] jpg = {concat(JPEG_MAGIC, new byte[]{1, 2})},
                png = {concat(PNG_MAGIC, new byte[]{1, 2})},
                gif = {concat("GIF87a".getBytes(StandardCharsets.US_ASCII), new byte[]{1, 2}),
                        concat("GIF89a".getBytes(StandardCharsets.US_ASCII), new byte[]{1, 2})},
                webp = {concat("RIFF".getBytes(StandardCharsets.US_ASCII),
                        concat(new byte[]{0x24, 0, 0, 0}, "WEBP".getBytes(StandardCharsets.US_ASCII)))};

        assertValidUpload(fileService, "a.jpg", "image/jpeg", jpg);
        assertValidUpload(fileService, "b.jpeg", "image/jpeg", jpg);
        assertValidUpload(fileService, "c.png", "image/png", png);
        assertValidUpload(fileService, "d.gif", "image/gif", gif);
        assertValidUpload(fileService, "e.webp", "image/webp", webp);
    }

    private static void assertValidUpload(FileService fileService, String name, String contentType, byte[][] payloads) {
        for (byte[] payload : payloads) {
            MockMultipartFile file = new MockMultipartFile("file", name, contentType, payload);
            UploadResultVO result = fileService.upload(file, 1L);
            assertTrue(result != null && result.url() != null && result.url().startsWith("/uploads/"),
                    "合法文件头应通过校验并返回访问 URL");
        }
    }
}
