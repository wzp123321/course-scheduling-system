package com.css.common.file;

import com.css.common.config.UploadProperties;
import com.css.common.log.AttachmentMapper;
import com.css.common.log.entity.Attachment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FileService 孤儿文件防护（W1 P2-2）：写盘成功但 attachment insert 失败时必须删除已写文件。
 */
class FileServiceTest {

    @TempDir
    Path uploadDir;

    @Test
    void uploadDeletesWrittenFileWhenAttachmentInsertFails() throws Exception {
        UploadProperties properties = new UploadProperties();
        properties.setDir(uploadDir.toString());
        AttachmentMapper attachmentMapper = mock(AttachmentMapper.class);
        when(attachmentMapper.insert(any(Attachment.class)))
                .thenThrow(new IllegalStateException("insert failed"));
        FileService fileService = new FileService(properties, attachmentMapper);
        MockMultipartFile file = new MockMultipartFile(
                "file", "photo.png", "image/png", new byte[]{1, 2, 3});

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
}
