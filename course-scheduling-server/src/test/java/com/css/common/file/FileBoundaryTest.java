package com.css.common.file;

import com.css.common.config.JwtProperties;
import com.css.common.config.UploadProperties;
import com.css.common.file.vo.UploadResultVO;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.entity.Attachment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 上传边界补测（backend-design §2.4 / api-contract §12.1）：
 * 恰好等于配置上限（默认 5MB）的文件可上传；超长原始文件名仅用于展示并截断到 255 字符，
 * 存储路径始终由 UUID + 白名单扩展名生成。
 */
class FileBoundaryTest {

    @TempDir
    Path uploadDir;

    @Test
    void uploadAcceptsExactlyMaxSizeAndTruncatesLongOriginalName() throws Exception {
        UploadProperties properties = new UploadProperties();
        properties.setDir(uploadDir.toString());
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        JwtProperties jwt = new JwtProperties();
        jwt.setSecret("test-secret-test-secret-test-secret-0123456789");
        UploadUrlSigner signer = new UploadUrlSigner(jwt, properties);
        FileService fileService = new FileService(properties, attachmentMapper, signer);

        byte[] maxBytes = new byte[5 * 1024 * 1024];
        // 合法 PNG 文件头魔数（89 50 4E 47），其余字节为 0，保持总大小不变
        maxBytes[0] = (byte) 0x89;
        maxBytes[1] = 0x50;
        maxBytes[2] = 0x4E;
        maxBytes[3] = 0x47;
        String longName = "a".repeat(300) + ".png";
        MockMultipartFile file = new MockMultipartFile("file", longName, "image/png", maxBytes);

        UploadResultVO result = fileService.upload(file, 7L);

        assertTrue(result.url().matches("^/uploads/\\d{4}/\\d{2}/[0-9a-f\\-]{36}\\.png\\?exp=\\d+&sig=[0-9a-f]{64}$"),
                "url=" + result.url());
        String rawUrl = result.url().substring(0, result.url().indexOf('?'));
        assertEquals(255, result.originalName().length(), "原始文件名展示值应截断到 255 字符");
        assertTrue(result.originalName().chars().allMatch(c -> c == 'a'));
        assertEquals((long) maxBytes.length, result.sizeBytes(), "恰好等于上限的大小应被接受");

        ArgumentCaptor<Attachment> captor = ArgumentCaptor.forClass(Attachment.class);
        verify(attachmentMapper).insert(captor.capture());
        Attachment saved = captor.getValue();
        assertEquals(7L, saved.getTeacherId());
        assertNull(saved.getLogId(), "上传后附件尚未绑定操作记录");
        assertEquals(rawUrl, saved.getUrl(), "库中只保存未签名相对路径");
        assertEquals(255, saved.getOriginalName().length());
        assertEquals("image/png", saved.getContentType());
        assertEquals((long) maxBytes.length, saved.getSizeBytes());

        Path diskFile = uploadDir.resolve(rawUrl.substring("/uploads/".length()));
        assertTrue(Files.exists(diskFile), "文件应落盘: " + diskFile);
        assertEquals((long) maxBytes.length, Files.size(diskFile));
    }
}
